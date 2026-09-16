package de.ble1st.kalender.sync

import de.ble1st.kalender.caldav.CalDavObjectRef

data class EtagDiffResult(
    val toFetch: List<CalDavObjectRef>,
    val toDeleteHrefs: List<String>,
)

/** Reiner ETag-Vergleich ohne Netzwerk/Datenbank-Zugriff, damit die Sync-Diff-Logik isoliert von
 * OkHttp/Room testbar ist. [localEtagsByHref] enthält nur Objekte, die vom Server stammen (lokale,
 * nie synchronisierte Objekte haben keinen Href und gehören hier nicht hinein). */
object EtagDiff {
    fun compute(localEtagsByHref: Map<String, String?>, remoteRefs: List<CalDavObjectRef>): EtagDiffResult {
        val remoteHrefs = remoteRefs.map { it.href }.toSet()
        val toFetch = remoteRefs.filter { ref -> localEtagsByHref[ref.href] != ref.etag }
        val toDelete = localEtagsByHref.keys.filter { it !in remoteHrefs }
        return EtagDiffResult(toFetch, toDelete)
    }
}
