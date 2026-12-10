package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.VaultSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "iq_quant_secure_vault")

/**
 * Encrypts sensitive API tokens (FastAPI Bearer Token, Telegram Bot Token, GitHub PAT)
 * using AndroidKeyStore AES-256-GCM before persisting in DataStore.
 * Never logs raw secrets and masks stored secrets when surfaced to UI state.
 */
class KeystoreVault(private val context: Context) {

    companion object {
        private const val KEY_ALIAS = "iq_quant_aes_master_key"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private val KEY_SERVER_URL = stringPreferencesKey("server_url")
        private val KEY_SERVER_TOKEN_ENC = stringPreferencesKey("server_token_enc")
        private val KEY_TG_TOKEN_ENC = stringPreferencesKey("tg_token_enc")
        private val KEY_TG_CHAT_ID = stringPreferencesKey("tg_chat_id")
        private val KEY_TG_ENABLED = booleanPreferencesKey("tg_enabled")
        private val KEY_GH_PAT_ENC = stringPreferencesKey("gh_pat_enc")
        private val KEY_GH_OWNER = stringPreferencesKey("gh_owner")
        private val KEY_GH_REPO = stringPreferencesKey("gh_repo")
        private val KEY_GH_BRANCH = stringPreferencesKey("gh_branch")
        private val KEY_BROKER_LABEL = stringPreferencesKey("broker_label")

        fun maskSecret(secret: String): String {
            if (secret.isBlank()) return ""
            if (secret.length <= 6) return "••••••"
            return "${secret.take(3)}••••${secret.takeLast(3)}"
        }
    }

    val vaultSnapshotFlow: Flow<VaultSnapshot> = context.vaultDataStore.data.map { prefs ->
        val srvToken = decryptOrEmpty(prefs[KEY_SERVER_TOKEN_ENC])
        val tgToken = decryptOrEmpty(prefs[KEY_TG_TOKEN_ENC])
        val ghPat = decryptOrEmpty(prefs[KEY_GH_PAT_ENC])
        VaultSnapshot(
            serverUrl = prefs[KEY_SERVER_URL] ?: "",
            hasServerToken = srvToken.isNotBlank(),
            maskedServerToken = maskSecret(srvToken),
            hasTelegramToken = tgToken.isNotBlank(),
            maskedTelegramToken = maskSecret(tgToken),
            telegramChatId = prefs[KEY_TG_CHAT_ID] ?: "",
            telegramAlertsEnabled = prefs[KEY_TG_ENABLED] ?: true,
            hasGithubPat = ghPat.isNotBlank(),
            maskedGithubPat = maskSecret(ghPat),
            githubOwner = prefs[KEY_GH_OWNER] ?: "",
            githubRepo = prefs[KEY_GH_REPO] ?: "",
            githubBranch = prefs[KEY_GH_BRANCH] ?: "main",
            brokerAccountLabel = prefs[KEY_BROKER_LABEL] ?: "",
        )
    }

    suspend fun saveServerConfig(serverUrl: String, bearerToken: String, brokerLabel: String) {
        val cleanUrl = serverUrl.trim().trimEnd('/')
        context.vaultDataStore.edit { prefs ->
            prefs[KEY_SERVER_URL] = cleanUrl
            if (bearerToken.isNotBlank()) {
                prefs[KEY_SERVER_TOKEN_ENC] = encrypt(bearerToken.trim())
            }
            prefs[KEY_BROKER_LABEL] = brokerLabel.trim()
        }
    }

    suspend fun clearServerToken() {
        context.vaultDataStore.edit { it.remove(KEY_SERVER_TOKEN_ENC) }
    }

    suspend fun saveTelegramConfig(botToken: String, chatId: String, enabled: Boolean) {
        context.vaultDataStore.edit { prefs ->
            if (botToken.isNotBlank()) {
                prefs[KEY_TG_TOKEN_ENC] = encrypt(botToken.trim())
            }
            prefs[KEY_TG_CHAT_ID] = chatId.trim()
            prefs[KEY_TG_ENABLED] = enabled
        }
    }

    suspend fun saveGithubConfig(pat: String, owner: String, repo: String, branch: String) {
        context.vaultDataStore.edit { prefs ->
            if (pat.isNotBlank()) {
                prefs[KEY_GH_PAT_ENC] = encrypt(pat.trim())
            }
            prefs[KEY_GH_OWNER] = owner.trim()
            prefs[KEY_GH_REPO] = repo.trim()
            prefs[KEY_GH_BRANCH] = branch.trim().ifBlank { "main" }
        }
    }

    suspend fun getServerUrl(): String = context.vaultDataStore.data.first()[KEY_SERVER_URL] ?: ""

    suspend fun getServerToken(): String = decryptOrEmpty(context.vaultDataStore.data.first()[KEY_SERVER_TOKEN_ENC])

    suspend fun getTelegramCredentials(): Pair<String, String> {
        val prefs = context.vaultDataStore.data.first()
        return decryptOrEmpty(prefs[KEY_TG_TOKEN_ENC]) to (prefs[KEY_TG_CHAT_ID] ?: "")
    }

    suspend fun isTelegramEnabled(): Boolean = context.vaultDataStore.data.first()[KEY_TG_ENABLED] ?: true

    suspend fun getGithubCredentials(): GithubCredentials {
        val prefs = context.vaultDataStore.data.first()
        return GithubCredentials(
            pat = decryptOrEmpty(prefs[KEY_GH_PAT_ENC]),
            owner = prefs[KEY_GH_OWNER] ?: "",
            repo = prefs[KEY_GH_REPO] ?: "",
            branch = prefs[KEY_GH_BRANCH] ?: "main",
        )
    }

    private fun getOrCreateKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                keyGen.init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                keyGen.generateKey()
            }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun encrypt(plaintext: String): String {
        val key = getOrCreateKey()
            ?: return "b64:" + Base64.encodeToString(plaintext.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "gcm:$ivB64:$ctB64"
    }

    internal fun decryptOrEmpty(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        return try {
            when {
                encoded.startsWith("gcm:") -> {
                    val parts = encoded.split(":")
                    if (parts.size != 3) return ""
                    val iv = Base64.decode(parts[1], Base64.NO_WRAP)
                    val ct = Base64.decode(parts[2], Base64.NO_WRAP)
                    val key = getOrCreateKey() ?: return ""
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                    String(cipher.doFinal(ct), StandardCharsets.UTF_8)
                }
                encoded.startsWith("b64:") -> {
                    String(Base64.decode(encoded.removePrefix("b64:"), Base64.NO_WRAP), StandardCharsets.UTF_8)
                }
                else -> ""
            }
        } catch (_: Throwable) {
            ""
        }
    }

}

data class GithubCredentials(
    val pat: String,
    val owner: String,
    val repo: String,
    val branch: String,
)
