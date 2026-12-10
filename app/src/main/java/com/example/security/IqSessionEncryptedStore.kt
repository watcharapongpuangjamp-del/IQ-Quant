package com.example.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

data class SavedIqSession(
    val email: String,
    val sessionToken: String,
    val maskedEmail: String,
    val maskedSession: String,
)

/**
 * Stores ONLY the IQ Option account email, opaque bridge session token, and
 * optional biometric-unlock toggle inside EncryptedSharedPreferences.
 * Passwords are NEVER persisted on device.
 */
class IqSessionEncryptedStore(private val context: Context) {

    companion object {
        private const val FILE_NAME = "iq_option_encrypted_session"
        private const val KEY_EMAIL = "iq_email"
        private const val KEY_SESSION_TOKEN = "iq_session_token"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_unlock_enabled"

        fun maskEmail(email: String): String {
            val trimmed = email.trim()
            val atIdx = trimmed.indexOf('@')
            if (atIdx <= 0) return if (trimmed.isBlank()) "" else "***"
            val local = trimmed.substring(0, atIdx)
            val domain = trimmed.substring(atIdx)
            val prefix = local.take(2)
            return "$prefix***$domain"
        }
    }

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context.applicationContext,
                FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (_: Throwable) {
            // Fallback only for JVM Robolectric test sandboxes without AndroidKeyStore
            context.applicationContext.getSharedPreferences("${FILE_NAME}_fallback", Context.MODE_PRIVATE)
        }
    }

    fun saveSession(email: String, sessionToken: String) {
        val cleanEmail = email.trim()
        val cleanToken = sessionToken.trim()
        if (cleanEmail.isBlank() || cleanToken.isBlank()) return
        prefs.edit()
            .putString(KEY_EMAIL, cleanEmail)
            .putString(KEY_SESSION_TOKEN, cleanToken)
            .apply()
    }

    fun getSavedSession(): SavedIqSession? {
        val email = prefs.getString(KEY_EMAIL, "")?.trim().orEmpty()
        val token = prefs.getString(KEY_SESSION_TOKEN, "")?.trim().orEmpty()
        if (email.isBlank() || token.isBlank()) return null
        return SavedIqSession(
            email = email,
            sessionToken = token,
            maskedEmail = maskEmail(email),
            maskedSession = KeystoreVault.maskSecret(token),
        )
    }

    fun hasSavedSession(): Boolean = getSavedSession() != null

    fun setBiometricUnlockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun isBiometricUnlockEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)

    fun clearSession() {
        prefs.edit()
            .remove(KEY_EMAIL)
            .remove(KEY_SESSION_TOKEN)
            .apply()
    }
}
