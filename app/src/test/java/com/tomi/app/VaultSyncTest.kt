package com.tomi.app

import com.tomi.app.core.crypto.VaultCrypto
import com.tomi.app.core.crypto.VaultDecryptException
import com.tomi.app.data.sync.GitHubApiResult
import com.tomi.app.data.sync.GitHubContentsClient
import com.tomi.app.data.sync.GitHubVaultSyncEngine
import com.tomi.app.data.sync.SyncResult
import com.tomi.app.data.sync.VaultRemoteFile
import com.tomi.app.data.sync.VaultSyncCredentials
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.ClipKind
import com.tomi.app.domain.rules.MutationRules
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class VaultSyncTest {

    private fun clip(
        id: String,
        text: String,
        updated: Long = 1000L,
        useCount: Int = 1,
        pinned: Boolean = false,
        deleted: Boolean = false,
        sensitive: Boolean = false
    ) = ClipItem(
        id = id,
        text = text,
        kind = ClipKind.PLAIN,
        source = CaptureSource.MANUAL,
        createdAtMillis = 500L,
        updatedAtMillis = updated,
        useCount = useCount,
        pinned = pinned,
        deleted = deleted,
        sensitive = sensitive
    )

    private class FakeGitHubClient(
        var isPrivate: Boolean = true,
        var remoteContent: String? = null,
        var remoteSha: String? = null,
        var failNextPutWithConflictOnce: Boolean = false,
        var concurrentItemToInjectOnConflict: ClipItem? = null,
        var passphraseForInject: String = "guclu-parola-123",
        var authErrorOnRepoCheck: Boolean = false,
        var networkErrorOnGet: Boolean = false
    ) : GitHubContentsClient {
        var putCalls = 0
        private var seq = 1

        override suspend fun isRepoPrivate(repo: String, token: String): GitHubApiResult<Boolean> {
            if (authErrorOnRepoCheck) return GitHubApiResult.Unauthorized(401, "Bad credentials")
            return GitHubApiResult.Ok(isPrivate)
        }

        override suspend fun getFile(
            repo: String,
            branch: String,
            path: String,
            token: String
        ): GitHubApiResult<VaultRemoteFile> {
            if (networkErrorOnGet) return GitHubApiResult.NetworkError("offline")
            val body = remoteContent ?: return GitHubApiResult.NotFound
            val sha = remoteSha ?: "sha-0"
            return GitHubApiResult.Ok(VaultRemoteFile(content = body, sha = sha))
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
            putCalls++
            if (failNextPutWithConflictOnce) {
                failNextPutWithConflictOnce = false
                concurrentItemToInjectOnConflict?.let { injected ->
                    val existing = remoteContent?.let {
                        VaultCrypto.decodeSnapshot(
                            VaultCrypto.decryptJson(it, passphraseForInject.toCharArray())
                        ).items
                    }.orEmpty()
                    val merged = VaultCrypto.mergeClips(existing, listOf(injected))
                    remoteContent = VaultCrypto.encryptJson(
                        VaultCrypto.encodeSnapshot(merged, injected.updatedAtMillis),
                        passphraseForInject.toCharArray()
                    )
                    remoteSha = "sha-injected"
                }
                return GitHubApiResult.Conflict
            }
            if (sha != remoteSha) {
                return GitHubApiResult.Conflict
            }
            remoteContent = content
            val next = "sha-${seq++}"
            remoteSha = next
            return GitHubApiResult.Ok(next)
        }
    }

    @Test
    fun encryptDecrypt_roundTrip_preservesTurkishUnicodeAndUsesFreshRandomness() {
        val sample = """{"msg":"Şifre değil: ÇĞİÖŞÜ çğıöşü İstanbul 🚀"}"""
        val pass = "cok-guclu-kasa-parolasi"
        val env1 = VaultCrypto.encryptJson(sample, pass.toCharArray(), iterations = 10_000)
        val env2 = VaultCrypto.encryptJson(sample, pass.toCharArray(), iterations = 10_000)

        assertNotEquals(env1, env2)
        assertFalse(env1.contains("İstanbul"))
        assertEquals(sample, VaultCrypto.decryptJson(env1, pass.toCharArray()))
        assertEquals(sample, VaultCrypto.decryptJson(env2, pass.toCharArray()))
    }

    @Test
    fun decrypt_wrongPassphrase_and_tamperedCiphertext_failClosed() {
        val env = VaultCrypto.encryptJson("gizli metin", "dogru-parola-99".toCharArray(), iterations = 10_000)

        try {
            VaultCrypto.decryptJson(env, "yanlis-parola-99".toCharArray())
            fail("Expected VaultDecryptException for wrong passphrase")
        } catch (_: VaultDecryptException) {
            // expected
        }

        val tampered = env.replace(Regex(""""ctB64":"([^"]+)"""")) { m ->
            val raw = Base64.getDecoder().decode(m.groupValues[1])
            raw[0] = (raw[0].toInt() xor 0xFF).toByte()
            """"ctB64":"${Base64.getEncoder().encodeToString(raw)}""""
        }
        try {
            VaultCrypto.decryptJson(tampered, "dogru-parola-99".toCharArray())
            fail("Expected VaultDecryptException for tampered ciphertext")
        } catch (_: VaultDecryptException) {
            // expected
        }
    }

    @Test
    fun validators_rejectUnsafeInputs() {
        assertTrue(VaultCrypto.validateRepoSlug("ahmetbysoy/tomi-vault"))
        assertFalse(VaultCrypto.validateRepoSlug("https://github.com/ahmetbysoy/tomi-vault"))
        assertFalse(VaultCrypto.validateRepoSlug("onlyname"))
        assertFalse(VaultCrypto.validateRepoSlug("a/b/c"))

        assertTrue(VaultCrypto.validateVaultPath("vault/state.enc"))
        assertFalse(VaultCrypto.validateVaultPath("/vault/state.enc"))
        assertFalse(VaultCrypto.validateVaultPath("vault/../state.enc"))
        assertFalse(VaultCrypto.validateVaultPath("vault/state.json"))

        assertTrue(VaultCrypto.validateBranch("main"))
        assertFalse(VaultCrypto.validateBranch(""))
    }

    @Test
    fun syncEngine_hardBlocksPublicRepository() = runTest {
        val fake = FakeGitHubClient(isPrivate = false)
        val engine = GitHubVaultSyncEngine(
            client = fake,
            loadLocalItems = { listOf(clip("1", "hello")) },
            saveMergedItems = {},
            credentialsProvider = {
                VaultSyncCredentials("owner/public-repo", "main", "vault/state.enc", "tok", "guclu-parola-123".toCharArray(), false)
            }
        )
        val res = engine.sync(null)
        assertTrue(res is SyncResult.Failed)
        assertTrue((res as SyncResult.Failed).reason.contains("PRIVATE"))
        assertEquals(0, fake.putCalls)
    }

    @Test
    fun syncEngine_firstPush_encryptsPayload_and_skipsSensitiveWhenDisabled() = runTest {
        val fake = FakeGitHubClient(isPrivate = true)
        val local = listOf(
            clip("1", "merhaba dünya", updated = 2000L, sensitive = false),
            clip("2", "ultra-gizli-not", updated = 2001L, sensitive = true)
        )
        val engine = GitHubVaultSyncEngine(
            client = fake,
            loadLocalItems = { local },
            saveMergedItems = {},
            credentialsProvider = {
                VaultSyncCredentials("owner/tomi-vault", "main", "vault/state.enc", "tok", "guclu-parola-123".toCharArray(), syncSensitive = false)
            },
            nowProvider = { 3000L }
        )
        val res = engine.sync(null)
        assertTrue(res is SyncResult.Ok)
        assertEquals(1, (res as SyncResult.Ok).pushed)
        assertEquals(0, res.pulled)
        val uploaded = fake.remoteContent!!
        assertFalse(uploaded.contains("merhaba dünya"))
        assertFalse(uploaded.contains("ultra-gizli-not"))

        val decrypted = VaultCrypto.decodeSnapshot(VaultCrypto.decryptJson(uploaded, "guclu-parola-123".toCharArray()))
        assertEquals(1, decrypted.items.size)
        assertEquals("1", decrypted.items.first().id)
    }

    @Test
    fun syncEngine_409Conflict_retriesAndMergesConcurrentDeviceWithTombstoneSafety() = runTest {
        val fake = FakeGitHubClient(isPrivate = true)
        val pass = "guclu-parola-123"
        val baseItem = clip("a", "eski", updated = 1000L)
        fake.remoteContent = VaultCrypto.encryptJson(
            VaultCrypto.encodeSnapshot(listOf(baseItem), 1000L),
            pass.toCharArray(),
            iterations = 10_000
        )
        fake.remoteSha = "sha-0"
        // Device B sneaks in a tombstone at equal timestamp while Device A pushes item "b"
        fake.failNextPutWithConflictOnce = true
        fake.concurrentItemToInjectOnConflict = MutationRules.asTombstone(baseItem, 1000L).copy(updatedAtMillis = 1000L)

        var localState = listOf(baseItem, clip("b", "cihaz-A", updated = 2000L))
        val engine = GitHubVaultSyncEngine(
            client = fake,
            loadLocalItems = { localState },
            saveMergedItems = { localState = it },
            credentialsProvider = {
                VaultSyncCredentials("owner/tomi-vault", "main", "vault/state.enc", "tok", pass.toCharArray(), true)
            },
            nowProvider = { 3000L }
        )
        val res = engine.sync(null)
        assertTrue(res is SyncResult.Ok)
        assertEquals(2, fake.putCalls)

        val finalRemote = VaultCrypto.decodeSnapshot(
            VaultCrypto.decryptJson(fake.remoteContent!!, pass.toCharArray())
        ).items.associateBy { it.id }
        assertTrue("Tombstone must win ties on merge", finalRemote["a"]!!.deleted)
        assertEquals("cihaz-A", finalRemote["b"]!!.text)
    }

    @Test
    fun syncEngine_wrongPassphrase_neverOverwritesExistingVault() = runTest {
        val fake = FakeGitHubClient(isPrivate = true)
        val original = VaultCrypto.encryptJson(
            VaultCrypto.encodeSnapshot(listOf(clip("1", "keep-me")), 1000L),
            "dogru-parola-111".toCharArray(),
            iterations = 10_000
        )
        fake.remoteContent = original
        fake.remoteSha = "sha-orig"

        val engine = GitHubVaultSyncEngine(
            client = fake,
            loadLocalItems = { listOf(clip("2", "new")) },
            saveMergedItems = {},
            credentialsProvider = {
                VaultSyncCredentials("owner/tomi-vault", "main", "vault/state.enc", "tok", "yanlis-parola-222".toCharArray(), true)
            }
        )
        val res = engine.sync(null)
        assertTrue(res is SyncResult.Failed)
        assertEquals(0, fake.putCalls)
        assertEquals(original, fake.remoteContent)
    }

    @Test
    fun syncEngine_mapsAuthAndNetworkErrorsCleanly() = runTest {
        val authFake = FakeGitHubClient(authErrorOnRepoCheck = true)
        val authRes = GitHubVaultSyncEngine(
            client = authFake,
            loadLocalItems = { emptyList() },
            saveMergedItems = {},
            credentialsProvider = {
                VaultSyncCredentials("owner/tomi-vault", "main", "vault/state.enc", "bad", "guclu-parola-123".toCharArray(), false)
            }
        ).sync(null)
        assertTrue(authRes is SyncResult.Unauthorized)

        val netFake = FakeGitHubClient(networkErrorOnGet = true)
        val netRes = GitHubVaultSyncEngine(
            client = netFake,
            loadLocalItems = { emptyList() },
            saveMergedItems = {},
            credentialsProvider = {
                VaultSyncCredentials("owner/tomi-vault", "main", "vault/state.enc", "tok", "guclu-parola-123".toCharArray(), false)
            }
        ).sync(null)
        assertTrue(netRes is SyncResult.Offline)
    }

    @Test
    fun pruneOldTombstones_keepsRecentAndDropsExpired() {
        val now = 100L * 24L * 60L * 60L * 1000L
        val recentDel = clip("r", "", updated = now - 5L * 86_400_000L, deleted = true)
        val expiredDel = clip("e", "", updated = now - 40L * 86_400_000L, deleted = true)
        val live = clip("l", "alive", updated = 1L, deleted = false)

        val kept = VaultCrypto.pruneOldTombstones(listOf(recentDel, expiredDel, live), now).map { it.id }.toSet()
        assertEquals(setOf("r", "l"), kept)
    }
}
