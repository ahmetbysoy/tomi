package com.tomi.app.data.sync

import android.content.Context
import com.tomi.app.core.crypto.KeystoreCipher

data class VaultConfig(
    val enabled: Boolean = false,
    val autoSyncOnCopy: Boolean = true,
    val repo: String = "",
    val branch: String = DEFAULT_BRANCH,
    val path: String = DEFAULT_PATH,
    val syncSensitive: Boolean = false,
    val hasToken: Boolean = false,
    val hasPassphrase: Boolean = false,
    val lastSyncMillis: Long = 0L,
    val lastSyncStatus: String = "Kapalı"
) {
    val isReady: Boolean
        get() = enabled && repo.isNotBlank() && hasToken && hasPassphrase

    companion object {
        const val DEFAULT_BRANCH = "main"
        const val DEFAULT_PATH = "vault/state.enc"
    }
}

/**
 * Local credential store for GitHub Private Vault sync.
 *
 * PAT and user vault passphrase are encrypted at rest via Android Keystore AES-256-GCM.
 * Neither value is ever stored in plaintext SharedPreferences, BuildConfig, or logs.
 */
class VaultConfigStore(
    context: Context,
    private val cipher: KeystoreCipher = KeystoreCipher("tomi_vault_secret_key")
) {
    private val prefs = context.getSharedPreferences("tomi_vault_prefs", Context.MODE_PRIVATE)

    fun read(): VaultConfig = VaultConfig(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        autoSyncOnCopy = prefs.getBoolean(KEY_AUTO_SYNC, true),
        repo = prefs.getString(KEY_REPO, "").orEmpty(),
        branch = prefs.getString(KEY_BRANCH, VaultConfig.DEFAULT_BRANCH).orEmpty()
            .ifBlank { VaultConfig.DEFAULT_BRANCH },
        path = prefs.getString(KEY_PATH, VaultConfig.DEFAULT_PATH).orEmpty()
            .ifBlank { VaultConfig.DEFAULT_PATH },
        syncSensitive = prefs.getBoolean(KEY_SYNC_SENSITIVE, false),
        hasToken = !prefs.getString(KEY_ENC_TOKEN, null).isNullOrBlank(),
        hasPassphrase = !prefs.getString(KEY_ENC_PASSPHRASE, null).isNullOrBlank(),
        lastSyncMillis = prefs.getLong(KEY_LAST_SYNC_MILLIS, 0L),
        lastSyncStatus = prefs.getString(KEY_LAST_SYNC_STATUS, "Kapalı").orEmpty()
    )

    fun readToken(): String? =
        prefs.getString(KEY_ENC_TOKEN, null)?.takeIf { it.isNotBlank() }?.let(cipher::decrypt)

    fun readPassphrase(): CharArray? =
        prefs.getString(KEY_ENC_PASSPHRASE, null)?.takeIf { it.isNotBlank() }?.let(cipher::decrypt)
            ?.toCharArray()

    fun saveSettings(
        enabled: Boolean,
        autoSyncOnCopy: Boolean,
        repo: String,
        branch: String,
        path: String,
        syncSensitive: Boolean,
        newToken: String?,
        newPassphrase: String?
    ) {
        val editor = prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .putBoolean(KEY_AUTO_SYNC, autoSyncOnCopy)
            .putString(KEY_REPO, repo.trim())
            .putString(KEY_BRANCH, branch.trim().ifBlank { VaultConfig.DEFAULT_BRANCH })
            .putString(KEY_PATH, path.trim().ifBlank { VaultConfig.DEFAULT_PATH })
            .putBoolean(KEY_SYNC_SENSITIVE, syncSensitive)
        if (!newToken.isNullOrBlank()) {
            editor.putString(KEY_ENC_TOKEN, cipher.encrypt(newToken.trim()))
        }
        if (!newPassphrase.isNullOrBlank()) {
            editor.putString(KEY_ENC_PASSPHRASE, cipher.encrypt(newPassphrase))
        }
        editor.apply()
    }

    fun recordStatus(status: String, syncedAtMillis: Long? = null) {
        val editor = prefs.edit().putString(KEY_LAST_SYNC_STATUS, status)
        if (syncedAtMillis != null) {
            editor.putLong(KEY_LAST_SYNC_MILLIS, syncedAtMillis)
        }
        editor.apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_ENABLED = "vault_enabled"
        private const val KEY_AUTO_SYNC = "vault_auto_sync_on_copy"
        private const val KEY_REPO = "vault_repo"
        private const val KEY_BRANCH = "vault_branch"
        private const val KEY_PATH = "vault_path"
        private const val KEY_SYNC_SENSITIVE = "vault_sync_sensitive"
        private const val KEY_ENC_TOKEN = "vault_enc_token"
        private const val KEY_ENC_PASSPHRASE = "vault_enc_passphrase"
        private const val KEY_LAST_SYNC_MILLIS = "vault_last_sync_millis"
        private const val KEY_LAST_SYNC_STATUS = "vault_last_sync_status"
    }
}
