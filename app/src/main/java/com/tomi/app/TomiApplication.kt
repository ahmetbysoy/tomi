package com.tomi.app

import android.app.Application
import com.tomi.app.data.local.TomiDatabase
import com.tomi.app.data.local.TomiPreferences
import com.tomi.app.data.local.TomiRepository
import com.tomi.app.data.sync.AutoVaultSyncScheduler
import com.tomi.app.data.sync.GitHubVaultSyncEngine
import com.tomi.app.data.sync.HttpGitHubContentsClient
import com.tomi.app.data.sync.SyncResult
import com.tomi.app.data.sync.VaultConfig
import com.tomi.app.data.sync.VaultConfigStore
import com.tomi.app.data.sync.VaultSyncCredentials
import com.tomi.app.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TomiApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var preferences: TomiPreferences
        private set

    lateinit var repository: TomiRepository
        private set

    lateinit var vaultConfigStore: VaultConfigStore
        private set

    lateinit var vaultSyncEngine: GitHubVaultSyncEngine
        private set

    lateinit var autoSyncScheduler: AutoVaultSyncScheduler
        private set

    private val _vaultConfigFlow = MutableStateFlow(VaultConfig())
    val vaultConfigFlow: StateFlow<VaultConfig> = _vaultConfigFlow.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        preferences = TomiPreferences(this)
        val db = TomiDatabase.getInstance(this)
        repository = TomiRepository(db.clipDao(), preferences)
        vaultConfigStore = VaultConfigStore(this)
        _vaultConfigFlow.value = vaultConfigStore.read()

        vaultSyncEngine = GitHubVaultSyncEngine(
            client = HttpGitHubContentsClient(),
            loadLocalItems = { repository.getAllForSync() },
            saveMergedItems = { repository.mergeFromSync(it) },
            restoreLocalItems = { repository.restoreFromSync(it) },
            credentialsProvider = {
                val cfg = vaultConfigStore.read()
                if (!cfg.isReady) return@GitHubVaultSyncEngine null
                val token = vaultConfigStore.readToken() ?: return@GitHubVaultSyncEngine null
                val passphrase = vaultConfigStore.readPassphrase() ?: return@GitHubVaultSyncEngine null
                VaultSyncCredentials(
                    repo = cfg.repo,
                    branch = cfg.branch,
                    path = cfg.path,
                    token = token,
                    passphrase = passphrase,
                    syncSensitive = cfg.syncSensitive
                )
            }
        )

        autoSyncScheduler = AutoVaultSyncScheduler(
            scope = appScope,
            shouldSync = { sensitive ->
                val cfg = vaultConfigStore.read()
                cfg.isReady && cfg.autoSyncOnCopy && (cfg.syncSensitive || !sensitive)
            },
            runSync = { vaultSyncEngine.sync(sinceCursor = null) },
            onResult = { result -> recordVaultResult(result, prefix = null) }
        )

        NotificationHelper.createChannels(this)
    }

    fun refreshVaultConfig() {
        _vaultConfigFlow.value = vaultConfigStore.read()
    }

    fun notifyClipCaptured(sensitive: Boolean) {
        autoSyncScheduler.notifyNewClip(sensitive = sensitive)
    }

    fun recordVaultResult(result: SyncResult, prefix: String?) {
        val now = System.currentTimeMillis()
        when (result) {
            is SyncResult.Ok -> {
                val msg = if (prefix != null) {
                    "$prefix · ${result.pulled} kayıt"
                } else {
                    "Eşitlendi · ↑${result.pushed} ↓${result.pulled}"
                }
                vaultConfigStore.recordStatus(msg, syncedAtMillis = now)
            }
            is SyncResult.Offline -> vaultConfigStore.recordStatus("Bekliyor (çevrimdışı): ${result.reason}")
            is SyncResult.Unauthorized -> vaultConfigStore.recordStatus("Yetki hatası: ${result.reason}")
            is SyncResult.Failed -> vaultConfigStore.recordStatus("Hata: ${result.reason}")
        }
        refreshVaultConfig()
    }
}
