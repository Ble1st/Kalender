package de.ble1st.kalender.data.crypto

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

/**
 * Verwahrt zwei geheime Werte verschlüsselt: die SQLCipher-Datenbank-Passphrase und das Passwort
 * des CalDAV-Kontos. EncryptedSharedPreferences nutzt einen eigenen, Android-Keystore-gestützten
 * Schlüssel – keiner der beiden Werte landet je im Klartext auf der Platte.
 */
class CredentialStore(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "kalender_credentials",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    fun getOrCreateDatabasePassphrase(): ByteArray {
        val existing = prefs.getString(KEY_DB_PASSPHRASE, null)
        if (existing != null) {
            return existing.decodeHex()
        }
        val generated = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString(KEY_DB_PASSPHRASE, generated.toHex()).apply()
        return generated
    }

    fun getAccountPassword(): String? = prefs.getString(KEY_ACCOUNT_PASSWORD, null)

    fun setAccountPassword(password: String) {
        prefs.edit().putString(KEY_ACCOUNT_PASSWORD, password).apply()
    }

    fun clearAccountPassword() {
        prefs.edit().remove(KEY_ACCOUNT_PASSWORD).apply()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.decodeHex(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private companion object {
        const val KEY_DB_PASSPHRASE = "db_passphrase"
        const val KEY_ACCOUNT_PASSWORD = "account_password"
    }
}
