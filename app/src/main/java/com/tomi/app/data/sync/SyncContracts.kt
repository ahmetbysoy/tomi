package com.tomi.app.data.sync

import com.tomi.app.domain.model.ClipItem

/**
 * Clean sync boundary implemented by GitHubVaultSyncEngine (v0.2.0) and open to
 * future transports (e.g. Supabase Auth + E2EE).
 *
 * Intentionally contains ZERO hardcoded URLs, keys, or Apps Script code.
 */
interface SyncEngine {
    suspend fun sync(sinceCursor: String?): SyncResult
}

data class EncryptedClipPayload(
    val id: String,
    val cipherTextBase64: String,
    val updatedAtMillis: Long,
    val deleted: Boolean
)

sealed class SyncResult {
    data class Ok(
        val pushed: Int,
        val pulled: Int,
        val nextCursor: String?
    ) : SyncResult()

    data class Offline(val reason: String) : SyncResult()
    data class Unauthorized(val reason: String) : SyncResult()
    data class Failed(val reason: String) : SyncResult()
}

/** Local-only no-op implementation used in v0.1.0. */
object LocalOnlySyncEngine : SyncEngine {
    override suspend fun sync(sinceCursor: String?): SyncResult =
        SyncResult.Offline("Local-only build (v0.1.0): cloud sync not configured.")
}

@Suppress("unused")
fun interface ClipEncryptor {
    fun encrypt(item: ClipItem): EncryptedClipPayload
}
