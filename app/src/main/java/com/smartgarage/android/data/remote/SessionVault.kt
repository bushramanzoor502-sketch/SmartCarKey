package com.smartgarage.android.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the signed-in session (our backend's tokens, never Smartcar tokens) encrypted with
 * an AES-GCM key that lives in the Android Keystore and never leaves it.
 */
class SessionVault(context: Context) {
    private val prefs = context.getSharedPreferences("session_vault", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    /** Whether a session is stored, without decrypting it. */
    fun hasSession(): Boolean = prefs.contains(KEY)

    fun read(): Pair<String, String>? = runCatching {
        val blob = prefs.getString(KEY, null) ?: return null
        val bytes = Base64.decode(blob, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        val plain = String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        plain.substringBefore('\n') to plain.substringAfter('\n')
    }.getOrNull()

    fun write(accessToken: String, refreshToken: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val enc = cipher.doFinal("$accessToken\n$refreshToken".toByteArray(Charsets.UTF_8))
        prefs.edit().putString(KEY, Base64.encodeToString(cipher.iv + enc, Base64.NO_WRAP)).apply()
    }

    /** The signed-in account's email (not secret; shown in Settings). */
    fun email(): String? = prefs.getString(EMAIL, null)

    fun setEmail(email: String) { prefs.edit().putString(EMAIL, email).apply() }

    fun clear() { prefs.edit().remove(KEY).remove(EMAIL).apply() }

    private companion object {
        const val ALIAS = "smartgarage_session"
        const val KEY = "session"
        const val EMAIL = "email"
    }
}
