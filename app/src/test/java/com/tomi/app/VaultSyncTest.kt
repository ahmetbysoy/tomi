package com.tomi.app

import com.tomi.app.core.crypto.VaultCrypto
import com.tomi.app.core.crypto.VaultDecryptException
import com.tomi.app.data.sync.AutoVaultSyncScheduler
import com.tomi.app.data.sync.GitHubApiResult
import com.tomi.app.data.sync.GitHubContentsClient
import com.tomi.app.data.sync.GitHubVaultSyncEngine
import com.tomi.app.data.sync.SyncResult
import com.tomi.app.data.sync.VaultHistoryResult
import com.tomi.app.data.sync.VaultRemoteFile
import com.tomi.app.data.sync.VaultSnapshotCommit
import com.tomi.app.data.sync.VaultSyncCredentials
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.ClipKind
import com.tomi.app.domain.rules.MutationRules
import com.tomi.app.service.TomiAccessibilityService
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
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
        val historyBySha = LinkedHashMap<String, String>()
        val commits = mutableListOf<VaultSnapshotCommit>()

        override suspend fun isRepoPrivate(repo: String, token: String): GitHubApiResult<Boolean> {
            if (authErrorOnRepoCheck) return GitHubApiResult.Unauthorized(401, "Bad credentials")
            return GitHubApiResult.Ok(isPrivate)
        }

        override suspend fun getFile(
            repo: String,
            ref: String,
            path: String,
            token: String
        ): GitHubApiResult<VaultRemoteFile> {
            if (networkErrorOnGet) return GitHubApiResult.NetworkError("offline")
            val bySha = historyBySha[ref]
            if (bySha != null) {
                return GitHubApiResult.Ok(VaultRemoteFile(content = bySha, sha = ref))
            }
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
                    val merged = VaultCrypto.mergeForCloudArchive(listOf(injected), existing)
                    remoteContent = VaultCrypto.encryptJson(
                        VaultCrypto.encodeSnapshot(merged, injected.updatedAtMillis),
                        passphraseForInject.toCharArray(),
                        iterations = 10_000
                    )
                    remoteSha = "sha-injected"
                    historyBySha["sha-injected"] = remoteContent!!
                }
                return GitHubApiResult.Conflict
            }
            if (sha != remoteSha) {
                return GitHubApiResult.Conflict
            }
            remoteContent = content
            val next = "sha-${seq++}"
            remoteSha = next
            historyBySha[next] = content
            commits.add(0, VaultSnapshotCommit(next, "2026-12-23T07:00:00Z", commitMessage))
            return GitHubApiResult.Ok(next)
        }

        override suspend fun listCommits(
            repo: String,
            branch: String,
            path: String,
            token: String,
            limit: Int
        ): GitHubApiResult<List<VaultSnapshotCommit>> = GitHubApiResult.Ok(commits.take(limit))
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
    fun syncEngine_localDelete_neverDeletesFromCloud_and_neverResurrectsOnNormalSync() = runTest {
        val fake = FakeGitHubClient(isPrivate = true)
        val pass = "guclu-parola-123"
        val itemA = clip("a", "korunacak-bulut", updated = 1000L)
        fake.remoteContent = VaultCrypto.encryptJson(
            VaultCrypto.encodeSnapshot(listOf(itemA), 1000L),
            pass.toCharArray(),
            iterations = 10_000
        )
        fake.remoteSha = "sha-0"

        // User deleted "a" locally (tombstone has newer timestamp) and copied "b"
        val localAfterDelete = listOf(
            MutationRules.asTombstone(itemA, nowMillis = 5000L),
            clip("b", "yeni-kopya", updated = 6000L)
        )
        val pulledItems = mutableListOf<ClipItem>()
        val engine = GitHubVaultSyncEngine(
            client = fake,
            loadLocalItems = { localAfterDelete },
            saveMergedItems = { pulledItems.addAll(it) },
            credentialsProvider = {
                VaultSyncCredentials("owner/tomi-vault", "main", "vault/state.enc", "tok", pass.toCharArray(), true)
            },
            nowProvider = { 7000L }
        )
        val res = engine.sync(null)
        assertTrue(res is SyncResult.Ok)
        // Normal sync must NOT resurrect locally deleted "a" onto this phone
        assertTrue(pulledItems.isEmpty())

        // Cloud archive MUST still keep live "a" AND now include "b"!
        val remoteNow = VaultCrypto.decodeSnapshot(
            VaultCrypto.decryptJson(fake.remoteContent!!, pass.toCharArray())
        ).items.associateBy { it.id }
        assertFalse("Cloud entry must NOT be deleted from app!", remoteNow["a"]!!.deleted)
        assertEquals("korunacak-bulut", remoteNow["a"]!!.text)
        assertEquals("yeni-kopya", remoteNow["b"]!!.text)
    }

    @Test
    fun restoreFromCloud_overridesLocalTombstones_and_supportsHistoricalSha_withoutWriting() = runTest {
        val fake = FakeGitHubClient(isPrivate = true)
        val pass = "guclu-parola-123"
        val oldSnap = VaultCrypto.encryptJson(
            VaultCrypto.encodeSnapshot(listOf(clip("1", "eski-yedek", updated = 1000L)), 1000L),
            pass.toCharArray(),
            iterations = 10_000
        )
        val latestSnap = VaultCrypto.encryptJson(
            VaultCrypto.encodeSnapshot(listOf(clip("1", "guncel", updated = 2000L), clip("2", "iki", updated = 2001L)), 2001L),
            pass.toCharArray(),
            iterations = 10_000
        )
        fake.historyBySha["sha-old"] = oldSnap
        fake.commits.add(VaultSnapshotCommit("sha-old", "2026-12-23T06:52:08Z", "vault: sync snapshot"))
        fake.remoteContent = latestSnap
        fake.remoteSha = "sha-latest"

        val restored = mutableListOf<ClipItem>()
        val engine = GitHubVaultSyncEngine(
            client = fake,
            loadLocalItems = { listOf(clip("1", "", updated = 9000L, deleted = true)) },
            saveMergedItems = {},
            restoreLocalItems = { restored.addAll(it) },
            credentialsProvider = {
                VaultSyncCredentials("owner/tomi-vault", "main", "vault/state.enc", "tok", pass.toCharArray(), true)
            }
        )

        val hist = engine.listHistory(10)
        assertTrue(hist is VaultHistoryResult.Ok)
        assertEquals(1, (hist as VaultHistoryResult.Ok).commits.size)

        val resLatest = engine.restoreFromCloud(null)
        assertTrue(resLatest is SyncResult.Ok)
        assertEquals(2, (resLatest as SyncResult.Ok).pulled)
        assertEquals(0, fake.putCalls)
        assertEquals(setOf("1", "2"), restored.map { it.id }.toSet())

        restored.clear()
        val resOld = engine.restoreFromCloud("sha-old")
        assertTrue(resOld is SyncResult.Ok)
        assertEquals("eski-yedek", restored.single().text)
        assertEquals(0, fake.putCalls)
    }

    @Test
    fun syncEngine_409Conflict_retriesAndPreservesBothDevices() = runTest {
        val fake = FakeGitHubClient(isPrivate = true)
        val pass = "guclu-parola-123"
        val baseItem = clip("a", "eski", updated = 1000L)
        fake.remoteContent = VaultCrypto.encryptJson(
            VaultCrypto.encodeSnapshot(listOf(baseItem), 1000L),
            pass.toCharArray(),
            iterations = 10_000
        )
        fake.remoteSha = "sha-0"
        fake.failNextPutWithConflictOnce = true
        fake.concurrentItemToInjectOnConflict = clip("c", "cihaz-B", updated = 1500L)

        var localState = listOf(baseItem, clip("b", "cihaz-A", updated = 2000L))
        val engine = GitHubVaultSyncEngine(
            client = fake,
            loadLocalItems = { localState },
            saveMergedItems = { pulled -> localState = localState + pulled },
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
        assertEquals("eski", finalRemote["a"]!!.text)
        assertEquals("cihaz-A", finalRemote["b"]!!.text)
        assertEquals("cihaz-B", finalRemote["c"]!!.text)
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
    fun autoSyncScheduler_debouncesRapidCopyBurst_and_skipsSensitive() = runTest {
        var calls = 0
        val scheduler = AutoVaultSyncScheduler(
            scope = this,
            shouldSync = { sensitive -> !sensitive },
            runSync = {
                calls++
                SyncResult.Ok(pushed = 1, pulled = 0, nextCursor = "sha")
            },
            debounceMs = 3_000L
        )
        scheduler.notifyNewClip(sensitive = true)
        advanceTimeBy(5_000L)
        assertEquals(0, calls)

        scheduler.notifyNewClip(sensitive = false)
        advanceTimeBy(1_500L)
        scheduler.notifyNewClip(sensitive = false)
        advanceTimeBy(1_500L)
        scheduler.notifyNewClip(sensitive = false)
        assertEquals(0, calls)
        advanceUntilIdle()
        assertEquals(1, calls)
    }

    @Test
    fun accessibility_recognizesTurkishAndEnglishCutButtons() {
        assertTrue(TomiAccessibilityService.isCopyLabel("Kes"))
        assertTrue(TomiAccessibilityService.isCopyLabel("Cut"))
        assertTrue(TomiAccessibilityService.isCopyLabel("Kopyala"))
        assertFalse(TomiAccessibilityService.isCopyLabel("Kesinlikle"))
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
