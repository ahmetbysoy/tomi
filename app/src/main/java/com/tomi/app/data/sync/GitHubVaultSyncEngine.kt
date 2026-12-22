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

sealed class GitHubApiResult<out T> {
    data class Ok<T>(val value: T) : GitHubApiResult<T>()
    data object NotFound : GitHubApiResult<Nothing>()
    data object Conflict : GitHubApiResult<Nothing>()
    data class Unauthorized(val code: Int, val message: String) : GitHubApiResult<Nothing>()
    data class NetworkError(val message: String) : GitHubApiResult<Nothing>()
    data class HttpError(val code: Int, val message: String) : GitHubApiResult<Nothing>()
}

/** Testable boundary for GitHub Contents + Repo privacy REST endpoints. */
interface GitHubContentsClient {
    suspend fun isRepoPrivate(repo: String, token: String): GitHubApiResult<Boolean>
    suspend fun getFile(repo: String, branch: String, path: String, token: String): GitHubApiResult<VaultRemoteFile>
    suspend fun putFile(
        repo: String,
        branch: String,
        path: String,
        token: String,
        content: String,
        sha: String?,
        commitMessage: String
    ): GitHubApiResult<String>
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
        branch: String,
        path: String,
        token: String
    ): GitHubApiResult<VaultRemoteFile> {
        val encodedPath = path.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val encodedBranch = URLEncoder.encode(branch, "UTF-8").replace("+", "%20")
        val url = "https://api.github.com/repos/$repo/contents/$encodedPath?ref=$encodedBranch"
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
                setRequestProperty("User-Agent", "tomi-android/0.2.0")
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
 * Zero-knowledge sync engine backed by a dedicated PRIVATE GitHub repository.
 *
 * Guarantees:
 * - Hard-refuses non-private repositories (public repo guard).
 * - Encrypts the entire snapshot client-side with PBKDF2WithHmacSHA256 + AES-256-GCM.
 * - Never overwrites an existing remote snapshot if decryption fails (wrong passphrase).
 * - Retries HTTP 409 SHA conflicts up to 3 times using deterministic pickNewer + tombstone merge.
 */
class GitHubVaultSyncEngine(
    private val client: GitHubContentsClient,
    private val loadLocalItems: suspend () -> List<ClipItem>,
    private val saveMergedItems: suspend (List<ClipItem>) -> Unit,
    private val credentialsProvider: () -> VaultSyncCredentials?,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val maxAttempts: Int = 3
) : SyncEngine {

    override suspend fun sync(sinceCursor: String?): SyncResult {
        val creds = credentialsProvider()
            ?: return SyncResult.Offline("GitHub Private Vault yapılandırılmadı.")
        try {
            if (!VaultCrypto.validateRepoSlug(creds.repo)) {
                return SyncResult.Failed("Repo biçimi geçersiz (örnek: kullanici/tomi-vault).")
            }
            if (!VaultCrypto.validateBranch(creds.branch)) {
                return SyncResult.Failed("Branch adı geçersiz.")
            }
            if (!VaultCrypto.validateVaultPath(creds.path)) {
                return SyncResult.Failed("Kasa dosya yolu '.enc' ile bitmeli ve '..' içermemelidir.")
            }
            if (creds.passphrase.size < VaultCrypto.MIN_PASSPHRASE_LENGTH) {
                return SyncResult.Failed("Kasa parolası en az ${VaultCrypto.MIN_PASSPHRASE_LENGTH} karakter olmalıdır.")
            }

            // Hard privacy guard: never send vault data (even encrypted) to a public repository.
            when (val priv = client.isRepoPrivate(creds.repo, creds.token)) {
                is GitHubApiResult.Ok -> if (!priv.value) {
                    return SyncResult.Failed("Güvenlik engeli: '${creds.repo}' PRIVATE değil! Pano verisi public repoya yazılmaz.")
                }
                GitHubApiResult.NotFound ->
                    return SyncResult.Failed("Repo bulunamadı veya token erişemiyor (${creds.repo}).")
                is GitHubApiResult.Unauthorized ->
                    return SyncResult.Unauthorized(priv.message)
                is GitHubApiResult.NetworkError ->
                    return SyncResult.Offline(priv.message)
                is GitHubApiResult.HttpError ->
                    return SyncResult.Failed(priv.message)
                GitHubApiResult.Conflict ->
                    return SyncResult.Failed("Repo kontrolü çakıştı.")
            }

            repeat(maxAttempts) {
                val now = nowProvider()
                val localRaw = loadLocalItems()
                val localForSync = if (creds.syncSensitive) {
                    localRaw
                } else {
                    localRaw.filter { it.deleted || !it.sensitive }
                }

                val remoteRes = client.getFile(creds.repo, creds.branch, creds.path, creds.token)
                val (remoteItems, currentSha) = when (remoteRes) {
                    is GitHubApiResult.Ok -> {
                        val decoded = try {
                            val plain = VaultCrypto.decryptJson(remoteRes.value.content, creds.passphrase)
                            VaultCrypto.decodeSnapshot(plain).items
                        } catch (e: VaultDecryptException) {
                            // Fail closed: NEVER overwrite remote bytes when decryption fails!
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

                val merged = VaultCrypto.pruneOldTombstones(
                    VaultCrypto.mergeClips(localForSync, remoteItems),
                    now
                )

                val localById = localForSync.associateBy { it.id }
                val remoteById = remoteItems.associateBy { it.id }
                val pushedCount = merged.count { item -> remoteById[item.id] != item }
                val pulledCount = merged.count { item -> localById[item.id] != item }

                if (pulledCount > 0) {
                    saveMergedItems(merged)
                }

                // Skip unnecessary commit when remote is already identical.
                if (pushedCount == 0 && currentSha != null) {
                    return SyncResult.Ok(pushed = 0, pulled = pulledCount, nextCursor = currentSha)
                }

                val envelopeJson = VaultCrypto.encryptJson(
                    plainJson = VaultCrypto.encodeSnapshot(merged, now),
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
                            pulled = pulledCount,
                            nextCursor = putRes.value
                        )
                    }
                    GitHubApiResult.Conflict -> {
                        // Another device pushed concurrently — loop, re-pull, re-merge, retry!
                        return@repeat
                    }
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
}
