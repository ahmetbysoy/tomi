package com.tomi.app.data.sync

import com.tomi.app.core.crypto.VaultCrypto
import com.tomi.app.core.crypto.VaultDecryptException
import com.tomi.app.domain.model.ClipItem
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Arrays
import java.util.Base64

data class VaultRemoteFile(
    val content: String,
    val sha: String
)

data class VaultSnapshotCommit(
    val sha: String,
    val isoDate: String,
    val message: String
)

sealed class VaultHistoryResult {
    data class Ok(val commits: List<VaultSnapshotCommit>) : VaultHistoryResult()
    data class Unauthorized(val reason: String) : VaultHistoryResult()
    data class Offline(val reason: String) : VaultHistoryResult()
    data class Failed(val reason: String) : VaultHistoryResult()
}

sealed class GitHubApiResult<out T> {
    data class Ok<T>(val value: T) : GitHubApiResult<T>()
    data object NotFound : GitHubApiResult<Nothing>()
    data object Conflict : GitHubApiResult<Nothing>()
    data class Unauthorized(val code: Int, val message: String) : GitHubApiResult<Nothing>()
    data class NetworkError(val message: String) : GitHubApiResult<Nothing>()
    data class HttpError(val code: Int, val message: String) : GitHubApiResult<Nothing>()
}

/** Testable boundary for GitHub Contents, Commit History, and Repo privacy REST endpoints. */
interface GitHubContentsClient {
    suspend fun isRepoPrivate(repo: String, token: String): GitHubApiResult<Boolean>
    suspend fun getFile(repo: String, ref: String, path: String, token: String): GitHubApiResult<VaultRemoteFile>
    suspend fun putFile(
        repo: String,
        branch: String,
        path: String,
        token: String,
        content: String,
        sha: String?,
        commitMessage: String
    ): GitHubApiResult<String>

    suspend fun listCommits(
        repo: String,
        branch: String,
        path: String,
        token: String,
        limit: Int = 10
    ): GitHubApiResult<List<VaultSnapshotCommit>> = GitHubApiResult.Ok(emptyList())
}

@Serializable
private data class GitHubRepoResponse(
    @SerialName("private") val isPrivate: Boolean = false
)

@Serializable
private data class GitHubContentGetResponse(
    val sha: String = "",
    val content: String = "",
    val encoding: String = ""
)

@Serializable
private data class GitHubContentPutRequest(
    val message: String,
    val content: String,
    val branch: String,
    val sha: String? = null
)

@Serializable
private data class GitHubContentPutResponse(
    val content: GitHubPutContentMeta? = null
)

@Serializable
private data class GitHubPutContentMeta(
    val sha: String = ""
)

@Serializable
private data class GitHubCommitItem(
    val sha: String = "",
    val commit: GitHubCommitMeta = GitHubCommitMeta()
)

@Serializable
private data class GitHubCommitMeta(
    val message: String = "",
    val author: GitHubCommitAuthor = GitHubCommitAuthor()
)

@Serializable
private data class GitHubCommitAuthor(
    val date: String = ""
)

/** Minimal dependency-free HTTPS GitHub REST client (zero extra APK bloat). */
class HttpGitHubContentsClient : GitHubContentsClient {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override suspend fun isRepoPrivate(repo: String, token: String): GitHubApiResult<Boolean> {
        val url = "https://api.github.com/repos/$repo"
        return when (val res = request("GET", url, token, body = null)) {
            is HttpOutcome.Ok -> runCatching {
                json.decodeFromString<GitHubRepoResponse>(res.body).isPrivate
            }.fold(
                onSuccess = { GitHubApiResult.Ok(it) },
                onFailure = { GitHubApiResult.HttpError(res.code, "Repo bilgisi çözülemedi.") }
            )
            HttpOutcome.NotFound -> GitHubApiResult.NotFound
            HttpOutcome.Conflict -> GitHubApiResult.Conflict
            is HttpOutcome.Auth -> GitHubApiResult.Unauthorized(res.code, res.message)
            is HttpOutcome.Net -> GitHubApiResult.NetworkError(res.message)
            is HttpOutcome.Err -> GitHubApiResult.HttpError(res.code, res.message)
        }
    }

    override suspend fun getFile(
        repo: String,
        ref: String,
        path: String,
        token: String
    ): GitHubApiResult<VaultRemoteFile> {
        val encodedPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val encodedRef = URLEncoder.encode(ref, "UTF-8").replace("+", "%20")
        val url = "https://api.github.com/repos/$repo/contents/$encodedPath?ref=$encodedRef"
        return when (val res = request("GET", url, token, body = null)) {
            is HttpOutcome.Ok -> runCatching {
                val payload = json.decodeFromString<GitHubContentGetResponse>(res.body)
                val cleanB64 = payload.content.replace("\n", "").replace("\r", "")
                val decoded = String(Base64.getDecoder().decode(cleanB64), Charsets.UTF_8)
                VaultRemoteFile(content = decoded, sha = payload.sha)
            }.fold(
                onSuccess = { GitHubApiResult.Ok(it) },
                onFailure = { GitHubApiResult.HttpError(res.code, "Uzak dosya çözülemedi.") }
            )
            HttpOutcome.NotFound -> GitHubApiResult.NotFound
            HttpOutcome.Conflict -> GitHubApiResult.Conflict
            is HttpOutcome.Auth -> GitHubApiResult.Unauthorized(res.code, res.message)
            is HttpOutcome.Net -> GitHubApiResult.NetworkError(res.message)
            is HttpOutcome.Err -> GitHubApiResult.HttpError(res.code, res.message)
        }
    }

    override suspend fun putFile(
        repo: String,
        branch: String,
        path: String,
        token: String,
        content: String,
        sha: String?,
        commitMessage: String
    ): GitHubApiResult<String> {
        val encodedPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val url = "https://api.github.com/repos/$repo/contents/$encodedPath"
        val reqBody = json.encodeToString(
            GitHubContentPutRequest(
                message = commitMessage,
                content = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)),
                branch = branch,
                sha = sha
            )
        )
        return when (val res = request("PUT", url, token, body = reqBody)) {
            is HttpOutcome.Ok -> runCatching {
                json.decodeFromString<GitHubContentPutResponse>(res.body).content?.sha.orEmpty()
            }.fold(
                onSuccess = { GitHubApiResult.Ok(it) },
                onFailure = { GitHubApiResult.HttpError(res.code, "Kayıt yanıtı okunamadı.") }
            )
            HttpOutcome.NotFound -> GitHubApiResult.NotFound
            HttpOutcome.Conflict -> GitHubApiResult.Conflict
            is HttpOutcome.Auth -> GitHubApiResult.Unauthorized(res.code, res.message)
            is HttpOutcome.Net -> GitHubApiResult.NetworkError(res.message)
            is HttpOutcome.Err -> GitHubApiResult.HttpError(res.code, res.message)
        }
    }

    override suspend fun listCommits(
        repo: String,
        branch: String,
        path: String,
        token: String,
        limit: Int
    ): GitHubApiResult<List<VaultSnapshotCommit>> {
        val encodedBranch = URLEncoder.encode(branch, "UTF-8").replace("+", "%20")
        val encodedPath = URLEncoder.encode(path, "UTF-8").replace("+", "%20")
        val safeLimit = limit.coerceIn(1, 20)
        val url = "https://api.github.com/repos/$repo/commits?sha=$encodedBranch&path=$encodedPath&per_page=$safeLimit"
        return when (val res = request("GET", url, token, body = null)) {
            is HttpOutcome.Ok -> runCatching {
                json.decodeFromString<List<GitHubCommitItem>>(res.body).map {
                    VaultSnapshotCommit(
                        sha = it.sha,
                        isoDate = it.commit.author.date,
                        message = it.commit.message.lineSequence().firstOrNull().orEmpty()
                    )
                }
            }.fold(
                onSuccess = { GitHubApiResult.Ok(it) },
                onFailure = { GitHubApiResult.HttpError(res.code, "Yedek geçmişi okunamadı.") }
            )
            HttpOutcome.NotFound -> GitHubApiResult.NotFound
            HttpOutcome.Conflict -> GitHubApiResult.Conflict
            is HttpOutcome.Auth -> GitHubApiResult.Unauthorized(res.code, res.message)
            is HttpOutcome.Net -> GitHubApiResult.NetworkError(res.message)
            is HttpOutcome.Err -> GitHubApiResult.HttpError(res.code, res.message)
        }
    }

    private sealed class HttpOutcome {
        data class Ok(val code: Int, val body: String) : HttpOutcome()
        data object NotFound : HttpOutcome()
        data object Conflict : HttpOutcome()
        data class Auth(val code: Int, val message: String) : HttpOutcome()
        data class Net(val message: String) : HttpOutcome()
        data class Err(val code: Int, val message: String) : HttpOutcome()
    }

    private fun request(method: String, urlString: String, token: String, body: String?): HttpOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "tomi-android/0.2.1")
                setRequestProperty("Authorization", "Bearer $token")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            when (code) {
                in 200..299 -> HttpOutcome.Ok(code, text)
                401, 403 -> HttpOutcome.Auth(code, "Token geçersiz, süresi dolmuş veya yetkisiz (HTTP $code).")
                404 -> HttpOutcome.NotFound
                409, 422 -> HttpOutcome.Conflict
                else -> HttpOutcome.Err(code, "GitHub API hatası (HTTP $code).")
            }
        } catch (e: IOException) {
            HttpOutcome.Net("Bağlantı hatası: ${e.message ?: "ağ ulaşılamadı"}")
        } finally {
            conn?.disconnect()
        }
    }
}

data class VaultSyncCredentials(
    val repo: String,
    val branch: String,
    val path: String,
    val token: String,
    val passphrase: CharArray,
    val syncSensitive: Boolean
)

/**
 * Zero-knowledge cloud archive sync engine backed by a dedicated PRIVATE GitHub repository.
 *
 * Guarantees (v0.2.1):
 * - App NEVER deletes entries from the cloud: local deletes stay local (tombstones are NOT pushed).
 * - Hard-refuses non-private repositories (public repo guard).
 * - Encrypts snapshots client-side with PBKDF2WithHmacSHA256 + AES-256-GCM.
 * - Never overwrites remote bytes if decryption fails (fail-closed).
 * - Explicit restoreFromCloud(refSha?) pulls live cloud clips back, overriding local deletions.
 * - Retries HTTP 409 SHA conflicts up to 3 times.
 */
class GitHubVaultSyncEngine(
    private val client: GitHubContentsClient,
    private val loadLocalItems: suspend () -> List<ClipItem>,
    private val saveMergedItems: suspend (List<ClipItem>) -> Unit,
    private val restoreLocalItems: suspend (List<ClipItem>) -> Unit = saveMergedItems,
    private val credentialsProvider: () -> VaultSyncCredentials?,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val maxAttempts: Int = 3
) : SyncEngine {

    /**
     * Archive-safe sync:
     * - Pushes new/updated local LIVE items to cloud while keeping every remote live item untouched.
     * - Pulls remote live items unseen on this phone (or newer for local live items), without
     *   resurrecting cards the user explicitly deleted locally.
     */
    override suspend fun sync(sinceCursor: String?): SyncResult {
        val creds = credentialsProvider()
            ?: return SyncResult.Offline("GitHub Private Vault yapılandırılmadı.")
        try {
            val validationError = validateCreds(creds)
            if (validationError != null) return SyncResult.Failed(validationError)

            val guard = ensurePrivateRepo(creds)
            if (guard != null) return guard

            repeat(maxAttempts) {
                val now = nowProvider()
                val localAll = loadLocalItems()
                val localLiveForSync = localAll.filter { !it.deleted && (creds.syncSensitive || !it.sensitive) }

                val remoteRes = client.getFile(creds.repo, creds.branch, creds.path, creds.token)
                val (remoteLive, currentSha) = when (remoteRes) {
                    is GitHubApiResult.Ok -> {
                        val decoded = try {
                            val plain = VaultCrypto.decryptJson(remoteRes.value.content, creds.passphrase)
                            VaultCrypto.decodeSnapshot(plain).items.filter { !it.deleted }
                        } catch (e: VaultDecryptException) {
                            return SyncResult.Failed(e.message ?: "Uzak kasa çözülemedi.")
                        }
                        decoded to remoteRes.value.sha
                    }
                    GitHubApiResult.NotFound -> emptyList<ClipItem>() to null
                    is GitHubApiResult.Unauthorized -> return SyncResult.Unauthorized(remoteRes.message)
                    is GitHubApiResult.NetworkError -> return SyncResult.Offline(remoteRes.message)
                    is GitHubApiResult.HttpError -> return SyncResult.Failed(remoteRes.message)
                    GitHubApiResult.Conflict -> return@repeat
                }

                // 1) Pull unseen/newer live remote items locally WITHOUT resurrecting local tombstones.
                val toPullLocally = VaultCrypto.selectPullForLocal(localAll, remoteLive)
                if (toPullLocally.isNotEmpty()) {
                    saveMergedItems(toPullLocally)
                }

                // 2) Build cloud archive snapshot: NEVER deletes or overwrites remote live items with tombstones!
                val cloudArchive = VaultCrypto.mergeForCloudArchive(localLiveForSync, remoteLive)
                val remoteById = remoteLive.associateBy { it.id }
                val pushedCount = cloudArchive.count { item -> remoteById[item.id] != item }

                if (pushedCount == 0 && currentSha != null) {
                    return SyncResult.Ok(
                        pushed = 0,
                        pulled = toPullLocally.size,
                        nextCursor = currentSha
                    )
                }

                // If nothing live to push and remote doesn't exist yet, skip empty file creation.
                if (cloudArchive.isEmpty() && currentSha == null) {
                    return SyncResult.Ok(pushed = 0, pulled = 0, nextCursor = null)
                }

                val envelopeJson = VaultCrypto.encryptJson(
                    plainJson = VaultCrypto.encodeSnapshot(cloudArchive, now),
                    passphrase = creds.passphrase
                )

                when (
                    val putRes = client.putFile(
                        repo = creds.repo,
                        branch = creds.branch,
                        path = creds.path,
                        token = creds.token,
                        content = envelopeJson,
                        sha = currentSha,
                        commitMessage = "vault: sync snapshot"
                    )
                ) {
                    is GitHubApiResult.Ok -> {
                        return SyncResult.Ok(
                            pushed = pushedCount,
                            pulled = toPullLocally.size,
                            nextCursor = putRes.value
                        )
                    }
                    GitHubApiResult.Conflict -> return@repeat
                    is GitHubApiResult.Unauthorized -> return SyncResult.Unauthorized(putRes.message)
                    is GitHubApiResult.NetworkError -> return SyncResult.Offline(putRes.message)
                    is GitHubApiResult.HttpError -> return SyncResult.Failed(putRes.message)
                    GitHubApiResult.NotFound ->
                        return SyncResult.Failed("Kasa dosyası yazılamadı (repo veya branch kontrol edin).")
                }
            }
            return SyncResult.Failed("Eşzamanlı çakışma nedeniyle senkron $maxAttempts denemede tamamlanamadı.")
        } finally {
            Arrays.fill(creds.passphrase, '\u0000')
        }
    }

    /**
     * Read-only cloud restore (NEVER writes to GitHub):
     * Pulls [refSha] (or latest branch HEAD) and restores every live cloud clip onto this phone,
     * overriding local deletions/tombstones.
     */
    suspend fun restoreFromCloud(refSha: String? = null): SyncResult {
        val creds = credentialsProvider()
            ?: return SyncResult.Offline("GitHub Private Vault yapılandırılmadı.")
        try {
            val validationError = validateCreds(creds)
            if (validationError != null) return SyncResult.Failed(validationError)

            val guard = ensurePrivateRepo(creds)
            if (guard != null) return guard

            val ref = refSha?.takeIf { it.isNotBlank() } ?: creds.branch
            val remoteRes = client.getFile(creds.repo, ref, creds.path, creds.token)
            val remoteFile = when (remoteRes) {
                is GitHubApiResult.Ok -> remoteRes.value
                GitHubApiResult.NotFound ->
                    return SyncResult.Failed("Bulutta geri yüklenecek yedek bulunamadı.")
                is GitHubApiResult.Unauthorized -> return SyncResult.Unauthorized(remoteRes.message)
                is GitHubApiResult.NetworkError -> return SyncResult.Offline(remoteRes.message)
                is GitHubApiResult.HttpError -> return SyncResult.Failed(remoteRes.message)
                GitHubApiResult.Conflict -> return SyncResult.Failed("Uzak yedek okunamadı.")
            }

            val remoteLive = try {
                val plain = VaultCrypto.decryptJson(remoteFile.content, creds.passphrase)
                VaultCrypto.decodeSnapshot(plain).items.filter { !it.deleted }
            } catch (e: VaultDecryptException) {
                return SyncResult.Failed(e.message ?: "Uzak kasa çözülemedi.")
            }

            if (remoteLive.isNotEmpty()) {
                restoreLocalItems(remoteLive)
            }
            return SyncResult.Ok(pushed = 0, pulled = remoteLive.size, nextCursor = remoteFile.sha)
        } finally {
            Arrays.fill(creds.passphrase, '\u0000')
        }
    }

    suspend fun listHistory(limit: Int = 10): VaultHistoryResult {
        val creds = credentialsProvider()
            ?: return VaultHistoryResult.Offline("GitHub Private Vault yapılandırılmadı.")
        try {
            val validationError = validateCreds(creds)
            if (validationError != null) return VaultHistoryResult.Failed(validationError)

            when (val guard = ensurePrivateRepo(creds)) {
                is SyncResult.Unauthorized -> return VaultHistoryResult.Unauthorized(guard.reason)
                is SyncResult.Offline -> return VaultHistoryResult.Offline(guard.reason)
                is SyncResult.Failed -> return VaultHistoryResult.Failed(guard.reason)
                else -> Unit
            }

            return when (val res = client.listCommits(creds.repo, creds.branch, creds.path, creds.token, limit)) {
                is GitHubApiResult.Ok -> VaultHistoryResult.Ok(res.value)
                GitHubApiResult.NotFound -> VaultHistoryResult.Ok(emptyList())
                is GitHubApiResult.Unauthorized -> VaultHistoryResult.Unauthorized(res.message)
                is GitHubApiResult.NetworkError -> VaultHistoryResult.Offline(res.message)
                is GitHubApiResult.HttpError -> VaultHistoryResult.Failed(res.message)
                GitHubApiResult.Conflict -> VaultHistoryResult.Failed("Geçmiş listesi alınamadı.")
            }
        } finally {
            Arrays.fill(creds.passphrase, '\u0000')
        }
    }

    private fun validateCreds(creds: VaultSyncCredentials): String? = when {
        !VaultCrypto.validateRepoSlug(creds.repo) -> "Repo biçimi geçersiz (örnek: kullanici/tomi-vault)."
        !VaultCrypto.validateBranch(creds.branch) -> "Branch adı geçersiz."
        !VaultCrypto.validateVaultPath(creds.path) -> "Kasa dosya yolu '.enc' ile bitmeli ve '..' içermemelidir."
        creds.passphrase.size < VaultCrypto.MIN_PASSPHRASE_LENGTH ->
            "Kasa parolası en az ${VaultCrypto.MIN_PASSPHRASE_LENGTH} karakter olmalıdır."
        else -> null
    }

    private suspend fun ensurePrivateRepo(creds: VaultSyncCredentials): SyncResult? =
        when (val priv = client.isRepoPrivate(creds.repo, creds.token)) {
            is GitHubApiResult.Ok -> if (!priv.value) {
                SyncResult.Failed("Güvenlik engeli: '${creds.repo}' PRIVATE değil! Pano verisi public repoya yazılmaz.")
            } else {
                null
            }
            GitHubApiResult.NotFound -> SyncResult.Failed("Repo bulunamadı veya token erişemiyor (${creds.repo}).")
            is GitHubApiResult.Unauthorized -> SyncResult.Unauthorized(priv.message)
            is GitHubApiResult.NetworkError -> SyncResult.Offline(priv.message)
            is GitHubApiResult.HttpError -> SyncResult.Failed(priv.message)
            GitHubApiResult.Conflict -> SyncResult.Failed("Repo kontrolü çakıştı.")
        }
}
