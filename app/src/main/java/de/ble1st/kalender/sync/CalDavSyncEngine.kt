package de.ble1st.kalender.sync

import de.ble1st.kalender.caldav.CalDavClient
import de.ble1st.kalender.caldav.CalDavConfig
import de.ble1st.kalender.caldav.CalDavConflictException
import de.ble1st.kalender.data.crypto.CredentialStore
import de.ble1st.kalender.data.db.AppDatabase
import de.ble1st.kalender.data.db.CalendarEntity
import de.ble1st.kalender.data.db.CalendarObjectEntity
import de.ble1st.kalender.ical.IcsCalendar

/**
 * ETag-Diff-Sync pro Kalender: lokale Änderungen zuerst hochladen (damit sie nicht vom
 * nachfolgenden Download überschrieben werden), dann den Serverzustand herunterladen und mit dem
 * lokalen Stand abgleichen. Konfliktbehandlung v1: Last-Write-Wins – ein 412 beim Hochladen
 * verwirft die lokale Änderung, die Server-Version wird im Download-Schritt übernommen.
 */
class CalDavSyncEngine(private val database: AppDatabase, private val credentialStore: CredentialStore) {

    sealed interface SyncResult {
        data object NoAccount : SyncResult
        data object Success : SyncResult
        data class Failure(val message: String) : SyncResult
    }

    suspend fun sync(): SyncResult {
        val account = database.accountDao().getAccount() ?: return SyncResult.NoAccount
        val password = credentialStore.getAccountPassword()
            ?: return SyncResult.Failure("Kein Passwort für das CalDAV-Konto gespeichert")

        val client = try {
            CalDavClient(CalDavConfig(account.serverUrl, account.username, password, cleartextConfirmed = true))
        } catch (e: Exception) {
            return SyncResult.Failure(e.message ?: "Verbindung konnte nicht aufgebaut werden")
        }

        var hadError = false
        for (calendar in database.calendarDao().forAccount(account.id)) {
            val url = calendar.url ?: continue
            uploadDirtyObjects(client, calendar, url)
            uploadDeletions(client, calendar)
            val result = downloadCalendar(client, calendar, url)
            if (result is SyncResult.Failure) hadError = true
        }
        return if (hadError) SyncResult.Failure("Mindestens ein Kalender konnte nicht synchronisiert werden") else SyncResult.Success
    }

    private suspend fun downloadCalendar(client: CalDavClient, calendar: CalendarEntity, url: String): SyncResult {
        val remoteRefs = client.listObjects(url).getOrElse {
            return SyncResult.Failure(it.message ?: "Auflisten fehlgeschlagen")
        }
        val localObjects = database.calendarObjectDao().forCalendar(calendar.id).filter { !it.deletedPendingSync }
        val localByHref = localObjects.filter { it.href != null }.associateBy { it.href!! }
        val diff = EtagDiff.compute(localByHref.mapValues { it.value.etag }, remoteRefs)

        for (ref in diff.toFetch) {
            val local = localByHref[ref.href]
            val ics = client.getObject(ref.href).getOrNull() ?: continue
            val index = runCatching { IcsCalendar.indexFields(ics) }.getOrNull() ?: continue
            val uid = runCatching { IcsCalendar.uidOf(ics) }.getOrNull() ?: continue

            if (local != null) {
                database.calendarObjectDao().update(
                    local.copy(
                        rawIcs = ics,
                        etag = ref.etag,
                        dtStartUtcMillis = index.dtStartUtcMillis,
                        dtEndUtcMillis = index.dtEndUtcMillis,
                        isRecurring = index.isRecurring,
                        dirty = false,
                    ),
                )
            } else {
                database.calendarObjectDao().upsert(
                    CalendarObjectEntity(
                        calendarId = calendar.id,
                        href = ref.href,
                        etag = ref.etag,
                        uid = uid,
                        rawIcs = ics,
                        dtStartUtcMillis = index.dtStartUtcMillis,
                        dtEndUtcMillis = index.dtEndUtcMillis,
                        isRecurring = index.isRecurring,
                        dirty = false,
                    ),
                )
            }
        }

        // Lokal noch vorhandene, vom Server stammende Objekte, die dort nicht mehr gelistet
        // werden, wurden extern gelöscht.
        for (href in diff.toDeleteHrefs) {
            localByHref[href]?.let { database.calendarObjectDao().delete(it) }
        }

        return SyncResult.Success
    }

    private suspend fun uploadDirtyObjects(client: CalDavClient, calendar: CalendarEntity, url: String) {
        for (obj in database.calendarObjectDao().dirtyObjects(calendar.id)) {
            val href = obj.href ?: buildHref(url, obj.uid)
            client.putObject(href, obj.rawIcs, obj.etag)
                .onSuccess { put ->
                    database.calendarObjectDao().update(obj.copy(href = href, etag = put.etag, dirty = false))
                }
                .onFailure { error ->
                    if (error is CalDavConflictException) {
                        // Last-Write-Wins: der nachfolgende Download-Schritt übernimmt die Server-Version.
                        database.calendarObjectDao().update(obj.copy(dirty = false))
                    }
                }
        }
    }

    private suspend fun uploadDeletions(client: CalDavClient, calendar: CalendarEntity) {
        for (obj in database.calendarObjectDao().pendingDeletions(calendar.id)) {
            val href = obj.href
            if (href == null) {
                database.calendarObjectDao().delete(obj)
                continue
            }
            client.deleteObject(href, obj.etag).onSuccess {
                database.calendarObjectDao().delete(obj)
            }
        }
    }

    private fun buildHref(calendarUrl: String, uid: String): String {
        val base = if (calendarUrl.endsWith("/")) calendarUrl else "$calendarUrl/"
        return "$base$uid.ics"
    }
}
