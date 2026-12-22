package com.tomi.app

import android.app.Application
import com.tomi.app.data.local.TomiDatabase
import com.tomi.app.data.local.TomiPreferences
import com.tomi.app.data.local.TomiRepository
import com.tomi.app.data.sync.GitHubVaultSyncEngine
import com.tomi.app.data.sync.HttpGitHubContentsClient
import com.tomi.app.data.sync.VaultConfigStore
import com.tomi.app.data.sync.VaultSyncCredentials
import com.tomi.app.service.NotificationHelper

class TomiApplication : Application() {

    lateinit var preferences: TomiPreferences
        private set

    lateinit var repository: TomiRepository
        private set

    lateinit var vaultConfigStore: VaultConfigStore
        private set

    lateinit var vaultSyncEngine: GitHubVaultSyncEngine
        private set

    override fun onCreate() {
        super.onCreate()
        preferences = TomiPreferences(this)
        val db = TomiDatabase.getInstance(this)
        repository = TomiRepository(db.clipDao(), preferences)
        vaultConfigStore = VaultConfigStore(this)
        vaultSyncEngine = GitHubVaultSyncEngine(
            client = HttpGitHubContentsClient(),
            loadLocalItems = { repository.getAllForSync() },
            saveMergedItems = { repository.mergeFromSync(it) },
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
        NotificationHelper.createChannels(this)
    }
}
