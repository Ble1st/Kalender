package de.ble1st.kalender.data.crypto

import android.content.Context
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * Verwahrt zwei geheime Werte verschlüsselt: die SQLCipher-Datenbank-Passphrase und das Passwort
 * des CalDAV-Kontos. Beide liegen als [KeystoreCipher]-Chiffrat (AES-256-GCM, Schlüssel im Android
 * Keystore) in einer normalen, app-privaten SharedPreferences-Datei – die Sicherheit kommt vom
 * Schlüssel, nicht vom Speicherort.
 *
 * Bewusst SharedPreferences mit `commit()` statt DataStore: [AppDatabase.create] braucht die
 * Passphrase synchron, und ein DataStore-Zugriff an dieser Stelle hieße `runBlocking`. `commit()`
 * statt `apply()`, weil eine neu erzeugte Passphrase auf der Platte stehen MUSS, bevor die Datenbank
 * damit verschlüsselt wird – sonst ist die DB nach einem Prozessende im falschen Moment für immer
 * unlesbar (Audit 2026-09-23, M3).
 *
 * Frühere Versionen nutzten EncryptedSharedPreferences ("kalender_credentials"); deren Werte werden
 * beim ersten Zugriff einmalig übernommen, siehe [migrateLegacyIfNeeded].
 */
class CredentialStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    init {
        synchronized(LOCK) { migrateLegacyIfNeeded() }
    }

    /** Ergebnis von [getOrCreateDatabasePassphrase]. [newlyCreated] = es gab bisher keine (lesbare)
     * Passphrase – eine bereits vorhandene Datenbankdatei ist mit dieser neuen Passphrase dann
     * NICHT zu öffnen und muss vom Aufrufer beiseitegelegt werden. */
    class DatabasePassphrase(val bytes: ByteArray, val newlyCreated: Boolean)

    fun getOrCreateDatabasePassphrase(): DatabasePassphrase = synchronized(LOCK) {
        readSecret(KEY_DB_PASSPHRASE)?.let { return DatabasePassphrase(it, newlyCreated = false) }
        val generated = ByteArray(32).also { SecureRandom().nextBytes(it) }
        check(writeSecret(KEY_DB_PASSPHRASE, generated)) { "DB-Passphrase konnte nicht gespeichert werden" }
        Log.w(TAG, "Neue Datenbank-Passphrase erzeugt")
        DatabasePassphrase(generated, newlyCreated = true)
    }

    fun getAccountPassword(): String? = synchronized(LOCK) {
        readSecret(KEY_ACCOUNT_PASSWORD)?.toString(Charsets.UTF_8)
    }

    fun setAccountPassword(password: String) {
        synchronized(LOCK) {
            if (!writeSecret(KEY_ACCOUNT_PASSWORD, password.toByteArray(Charsets.UTF_8))) {
                Log.e(TAG, "CalDAV-Passwort konnte nicht gespeichert werden")
            }
        }
    }

    fun clearAccountPassword() {
        synchronized(LOCK) { prefs.edit().remove(KEY_ACCOUNT_PASSWORD).commit() }
    }

    /** `null`, wenn nicht vorhanden oder nicht entschlüsselbar (Keystore-Schlüssel verloren,
     * Datei manipuliert). Ein unlesbarer Wert wird entfernt, damit er nicht bei jedem Start erneut
     * scheitert. */
    private fun readSecret(key: String): ByteArray? {
        val encoded = prefs.getString(key, null) ?: return null
        return try {
            KeystoreCipher.decrypt(encoded)
        } catch (e: GeneralSecurityException) {
            Log.e(TAG, "Gespeicherter Wert '$key' nicht entschlüsselbar – wird verworfen", e)
            prefs.edit().remove(key).commit()
            null
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Keystore-Schlüssel für '$key' nicht nutzbar – Wert wird verworfen", e)
            prefs.edit().remove(key).commit()
            null
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Gespeicherter Wert '$key' ist beschädigt – wird verworfen", e)
            prefs.edit().remove(key).commit()
            null
        }
    }

    private fun writeSecret(key: String, value: ByteArray): Boolean =
        prefs.edit().putString(key, KeystoreCipher.encrypt(value)).commit()

    /**
     * Übernimmt Passphrase und Passwort aus der alten EncryptedSharedPreferences-Datei. Scheitert das
     * Öffnen zweimal hintereinander (typisch: "Keyset-Korruption" – dauerhaft, nicht vorübergehend),
     * wird die alte Datei zu `.corrupt` umbenannt statt gelöscht (für eine spätere Analyse) und nicht
     * erneut versucht; die Datenbank-Passphrase gilt dann als verloren, siehe
     * [DatabasePassphrase.newlyCreated].
     */
    private fun migrateLegacyIfNeeded() {
        if (prefs.getBoolean(KEY_LEGACY_MIGRATED, false)) return
        val legacyFile = File(appContext.dataDir, "shared_prefs/$LEGACY_PREFS_FILE.xml")
        if (!legacyFile.exists()) {
            prefs.edit().putBoolean(KEY_LEGACY_MIGRATED, true).commit()
            return
        }

        val legacy = openLegacy() ?: openLegacy()
        if (legacy == null) {
            val target = File(legacyFile.path + ".corrupt")
            val renamed = legacyFile.renameTo(target)
            Log.e(TAG, "Alte verschlüsselte Zugangsdaten nicht lesbar – Datei ${if (renamed) "nach ${target.name} verschoben" else "konnte nicht verschoben werden"}")
            prefs.edit().putBoolean(KEY_LEGACY_MIGRATED, true).commit()
            return
        }

        val passphraseHex = legacy.getString(LEGACY_KEY_DB_PASSPHRASE, null)
        val password = legacy.getString(LEGACY_KEY_ACCOUNT_PASSWORD, null)
        var ok = true
        if (passphraseHex != null) ok = ok && writeSecret(KEY_DB_PASSPHRASE, passphraseHex.decodeHex())
        if (password != null) ok = ok && writeSecret(KEY_ACCOUNT_PASSWORD, password.toByteArray(Charsets.UTF_8))
        if (!ok) {
            // Nichts löschen – beim nächsten Start neuer Versuch.
            Log.e(TAG, "Übernahme der alten Zugangsdaten fehlgeschlagen, alte Datei bleibt erhalten")
            return
        }
        prefs.edit().putBoolean(KEY_LEGACY_MIGRATED, true).commit()
        appContext.deleteSharedPreferences(LEGACY_PREFS_FILE)
        Log.i(TAG, "Zugangsdaten aus EncryptedSharedPreferences übernommen (Passphrase: ${passphraseHex != null}, Passwort: ${password != null})")
    }

    private fun openLegacy() = try {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        @Suppress("DEPRECATION")
        EncryptedSharedPreferences.create(
            appContext,
            LEGACY_PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    } catch (e: Exception) {
        Log.w(TAG, "EncryptedSharedPreferences '$LEGACY_PREFS_FILE' nicht zu öffnen", e)
        null
    }

    private fun String.decodeHex(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private companion object {
        const val TAG = "CredentialStore"
        /** Prozessweit: [AppDatabase.create] und [de.ble1st.kalender.KalenderApp.credentialStore]
         * erzeugen je eine eigene Instanz – Migration und Neuerzeugung dürfen sich nicht überholen. */
        val LOCK = Any()
        const val PREFS_FILE = "kalender_secrets"
        const val KEY_DB_PASSPHRASE = "db_passphrase"
        // nosemgrep: generic.secrets.gitleaks.hashicorp-tf-password.hashicorp-tf-password
        const val KEY_ACCOUNT_PASSWORD = "account_password"
        const val KEY_LEGACY_MIGRATED = "legacy_esp_migrated"

        const val LEGACY_PREFS_FILE = "kalender_credentials"
        const val LEGACY_KEY_DB_PASSPHRASE = "db_passphrase"
        // nosemgrep: generic.secrets.gitleaks.hashicorp-tf-password.hashicorp-tf-password
        const val LEGACY_KEY_ACCOUNT_PASSWORD = "account_password"
    }
}
