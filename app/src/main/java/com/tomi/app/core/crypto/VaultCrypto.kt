package com.tomi.app.core.crypto

import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.rules.MutationRules
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class VaultDecryptException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

@Serializable
data class VaultEnvelope(
    val v: Int,
    val alg: String,
    val kdf: String,
    val iter: Int,
    val saltB64: String,
    val ivB64: String,
    val ctB64: String
)

@Serializable
data class VaultSnapshot(
    val schema: Int = 1,
    val exportedAtMillis: Long,
    val items: List<ClipItem>
)

/**
 * Pure JVM + Android (API 26+) zero-knowledge vault encryption.
 *
 * Uses PBKDF2WithHmacSHA256 (120k iterations, random 16-byte salt) + AES-256-GCM
 * (random 12-byte nonce, 128-bit tag, versioned AAD). Raw passphrases never leave memory.
 */
object VaultCrypto {
    const val ENVELOPE_VERSION = 1
    const val ALG_AES_GCM = "AES-256-GCM"
    const val KDF_PBKDF2 = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 120_000
    const val MIN_PASSPHRASE_LENGTH = 10
    const val TOMBSTONE_RETENTION_MILLIS = 30L * 24L * 60L * 60L * 1000L

    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private val AAD_BYTES = "tomi-vault-v1".toByteArray(Charsets.UTF_8)

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }
    private val random = SecureRandom()

    fun encryptJson(
        plainJson: String,
        passphrase: CharArray,
        iterations: Int = DEFAULT_ITERATIONS
    ): String {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Kasa parolası en az $MIN_PASSPHRASE_LENGTH karakter olmalıdır."
        }
        require(iterations >= 10_000) { "KDF iterasyon sayısı en az 10000 olmalıdır." }

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val keyBytes = deriveKey(passphrase, salt, iterations)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(AAD_BYTES)
            val ct = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
            val enc = Base64.getEncoder()
            val envelope = VaultEnvelope(
                v = ENVELOPE_VERSION,
                alg = ALG_AES_GCM,
                kdf = KDF_PBKDF2,
                iter = iterations,
                saltB64 = enc.encodeToString(salt),
                ivB64 = enc.encodeToString(iv),
                ctB64 = enc.encodeToString(ct)
            )
            return json.encodeToString(envelope)
        } finally {
            Arrays.fill(keyBytes, 0.toByte())
        }
    }

    fun decryptJson(envelopeJson: String, passphrase: CharArray): String {
        if (passphrase.isEmpty()) {
            throw VaultDecryptException("Kasa parolası boş.")
        }
        val envelope = try {
            json.decodeFromString<VaultEnvelope>(envelopeJson)
        } catch (e: Exception) {
            throw VaultDecryptException("Uzak kasa zarfı geçersiz JSON biçiminde.", e)
        }
        if (envelope.v != ENVELOPE_VERSION || envelope.alg != ALG_AES_GCM || envelope.kdf != KDF_PBKDF2) {
            throw VaultDecryptException("Desteklenmeyen kasa sürümü veya algoritması.")
        }
        if (envelope.iter < 10_000 || envelope.iter > 2_000_000) {
            throw VaultDecryptException("Geçersiz KDF iterasyon sayısı.")
        }

        val dec = Base64.getDecoder()
        val salt = try {
            dec.decode(envelope.saltB64)
        } catch (e: Exception) {
            throw VaultDecryptException("Bozuk salt alanı.", e)
        }
        val iv = try {
            dec.decode(envelope.ivB64)
        } catch (e: Exception) {
            throw VaultDecryptException("Bozuk IV alanı.", e)
        }
        val ct = try {
            dec.decode(envelope.ctB64)
        } catch (e: Exception) {
            throw VaultDecryptException("Bozuk şifreli veri.", e)
        }
        if (salt.size < 16 || iv.size != IV_BYTES || ct.size < 16) {
            throw VaultDecryptException("Şifreli kasa paket boyutu geçersiz.")
        }

        val keyBytes = deriveKey(passphrase, salt, envelope.iter)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD(AAD_BYTES)
            val plain = cipher.doFinal(ct)
            return String(plain, Charsets.UTF_8)
        } catch (e: Exception) {
            throw VaultDecryptException("Kasa parolası yanlış veya uzak veri bozulmuş.", e)
        } finally {
            Arrays.fill(keyBytes, 0.toByte())
        }
    }

    fun encodeSnapshot(items: List<ClipItem>, nowMillis: Long): String =
        json.encodeToString(VaultSnapshot(schema = 1, exportedAtMillis = nowMillis, items = items))

    fun decodeSnapshot(plainJson: String): VaultSnapshot =
        try {
            json.decodeFromString<VaultSnapshot>(plainJson)
        } catch (e: Exception) {
            throw VaultDecryptException("Çözülen kasa içeriği okunamadı.", e)
        }

    /** Deterministic ID merge using MutationRules.pickNewer (tombstones win ties). */
    fun mergeClips(local: List<ClipItem>, remote: List<ClipItem>): List<ClipItem> {
        val map = LinkedHashMap<String, ClipItem>(local.size + remote.size)
        for (item in local) {
            val prev = map[item.id]
            map[item.id] = if (prev == null) item else MutationRules.pickNewer(prev, item)
        }
        for (item in remote) {
            val prev = map[item.id]
            map[item.id] = if (prev == null) item else MutationRules.pickNewer(prev, item)
        }
        return map.values.sortedWith(
            compareByDescending<ClipItem> { it.pinned }.thenByDescending { it.updatedAtMillis }
        )
    }

    /**
     * Cloud-archive safe merge (app NEVER deletes from the cloud):
     * - Remote live items are ALWAYS preserved even if deleted locally.
     * - Local live items are added or update remote items when newer / higher useCount.
     * - Local tombstones never overwrite or erase cloud entries.
     */
    fun mergeForCloudArchive(local: List<ClipItem>, remote: List<ClipItem>): List<ClipItem> {
        val map = LinkedHashMap<String, ClipItem>(remote.size + local.size)
        for (r in remote) {
            if (!r.deleted) {
                map[r.id] = r
            }
        }
        for (l in local) {
            if (l.deleted) continue
            val existing = map[l.id]
            map[l.id] = if (existing == null) l else pickNewerLive(existing, l)
        }
        return map.values.sortedWith(
            compareByDescending<ClipItem> { it.pinned }.thenByDescending { it.updatedAtMillis }
        )
    }

    /**
     * Items to pull onto THIS phone during normal sync:
     * - Adds remote live items the phone has never seen.
     * - Updates local live items when remote is newer.
     * - Never resurrects items the user explicitly deleted locally (local tombstones stay hidden until Restore).
     */
    fun selectPullForLocal(localAll: List<ClipItem>, remoteLive: List<ClipItem>): List<ClipItem> {
        val localById = localAll.associateBy { it.id }
        val result = ArrayList<ClipItem>()
        for (r in remoteLive) {
            if (r.deleted) continue
            val local = localById[r.id]
            when {
                local == null -> result.add(r)
                local.deleted -> Unit // Keep local deletion hidden on this phone; cloud stays safe.
                else -> {
                    val winner = pickNewerLive(local, r)
                    if (winner != local) result.add(winner)
                }
            }
        }
        return result
    }

    private fun pickNewerLive(a: ClipItem, b: ClipItem): ClipItem = when {
        b.updatedAtMillis > a.updatedAtMillis -> b
        b.updatedAtMillis < a.updatedAtMillis -> a
        b.useCount > a.useCount -> b
        a.useCount > b.useCount -> a
        b.pinned != a.pinned -> if (b.pinned) b else a
        else -> a
    }

    /** Drops tombstones older than retention window so vault JSON stays compact. */
    fun pruneOldTombstones(
        items: List<ClipItem>,
        nowMillis: Long,
        retentionMillis: Long = TOMBSTONE_RETENTION_MILLIS
    ): List<ClipItem> = items.filter { item ->
        !item.deleted || (nowMillis - item.updatedAtMillis) <= retentionMillis
    }

    fun validateRepoSlug(repo: String): Boolean = REPO_SLUG_REGEX.matches(repo.trim())

    fun validateVaultPath(path: String): Boolean {
        val trimmed = path.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("/") || trimmed.endsWith("/")) return false
        if (trimmed.contains("..") || trimmed.contains("\\")) return false
        if (!trimmed.endsWith(".enc")) return false
        return PATH_REGEX.matches(trimmed)
    }

    fun validateBranch(branch: String): Boolean = BRANCH_REGEX.matches(branch.trim())

    private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        try {
            val factory = SecretKeyFactory.getInstance(KDF_PBKDF2)
            return factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9._-]{1,100}$")
    private val PATH_REGEX = Regex("^[A-Za-z0-9._/-]{1,200}$")
    private val BRANCH_REGEX = Regex("^[A-Za-z0-9._/-]{1,100}$")
}
