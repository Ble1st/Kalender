package de.ble1st.kalender.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Verschlüsselt kleine Geheimnisse (DB-Passphrase, CalDAV-Passwort) mit einem AES-256-GCM-Schlüssel
 * im Android Keystore – nicht extrahierbar, verlässt das Gerät nie. Gleiches Muster wie `CryptoBox`
 * im Galerie-Projekt und Ersatz für das abgekündigte `androidx.security:security-crypto`
 * (EncryptedSharedPreferences: bekannte "Keyset-Korruption" auf einigen OEM-Geräten, die ohne
 * Abfangen die ganze App beim Start abstürzen ließ – Audit 2026-09-23, M5).
 *
 * Format: Base64(IV || Chiffrat inkl. GCM-Tag), ein String pro Wert.
 */
internal object KeystoreCipher {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "kalender_credentials_v2"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val IV_LENGTH_BYTES = 12

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Kein wiederverwendeter IV: der Cipher erzeugt je Aufruf einen frischen Zufalls-IV, der
        // dem Chiffrat vorangestellt wird; decrypt() liest genau diesen IV wieder aus.
        // nosemgrep: kotlin.lang.security.gcm-detection.gcm-detection
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain)
        return Base64.encodeToString(iv + cipherText, Base64.NO_WRAP)
    }

    /** Wirft bei manipuliertem Chiffrat (GCM-Tag) oder verlorenem Keystore-Schlüssel – der Aufrufer
     * entscheidet, wie er mit einem unlesbaren Geheimnis umgeht. */
    fun decrypt(encoded: String): ByteArray {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > IV_LENGTH_BYTES) { "Chiffrat zu kurz" }
        val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
        val cipherText = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // IV stammt aus genau diesem Chiffrat (siehe encrypt), nicht aus einer Konstante.
        // nosemgrep: kotlin.lang.security.gcm-detection.gcm-detection
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        return cipher.doFinal(cipherText)
    }
}
