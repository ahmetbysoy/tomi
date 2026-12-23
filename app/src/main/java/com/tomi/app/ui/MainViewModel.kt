package com.tomi.app.ui

import android.app.Application
import android.content.Intent
import android.os.PowerManager
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tomi.app.TomiApplication
import com.tomi.app.core.crypto.VaultCrypto
import com.tomi.app.core.util.ClipboardWriter
import com.tomi.app.data.local.CaptureOutcome
import com.tomi.app.data.sync.SyncResult
import com.tomi.app.data.sync.VaultConfig
import com.tomi.app.data.sync.VaultHistoryResult
import com.tomi.app.data.sync.VaultSnapshotCommit
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.ClipKind
import com.tomi.app.domain.rules.ExportRules
import com.tomi.app.domain.rules.PageRules
import com.tomi.app.domain.rules.SearchMatcher
import com.tomi.app.service.AccessibilityHelper
import com.tomi.app.service.CaptureLog
import com.tomi.app.service.ClipboardReader
import com.tomi.app.service.NotificationHelper
import com.tomi.app.service.PendingCapture
import com.tomi.app.service.PendingItem
import com.tomi.app.service.TomiMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

data class TomiUiState(
    val monitoring: Boolean = false,
    val accessibilityOn: Boolean = false,
    val notificationsOn: Boolean = false,
    val batteryExempt: Boolean = false,
    val tapToCopy: Boolean = true,
    val privacyCheck: Boolean = true,
    val warnPassword: Boolean = true,
    val warnCard: Boolean = true,
    val warnOtp: Boolean = false,
    val warnSystem: Boolean = true,
    val query: String = "",
    val selectedKind: ClipKind? = null,
    val pinnedOnly: Boolean = false,
    val page: Int = 1,
    val pageCount: Int = 1,
    val totalLive: Int = 0,
    val visibleItems: List<ClipItem> = emptyList(),
    val latestItem: ClipItem? = null,
    val pendingItems: List<PendingItem> = emptyList(),
    val logLines: List<String> = emptyList(),
    val previewItem: ClipItem? = null,
    val editingItem: ClipItem? = null,
    val vaultConfig: VaultConfig = VaultConfig(),
    val vaultSyncing: Boolean = false,
    val historyDialogOpen: Boolean = false,
    val historyLoading: Boolean = false,
    val historyCommits: List<VaultSnapshotCommit> = emptyList(),
    val historyError: String? = null
)

private data class SettingsSnapshot(
    val monitoring: Boolean,
    val accessibilityOn: Boolean,
    val notificationsOn: Boolean,
    val batteryExempt: Boolean,
    val tapToCopy: Boolean,
    val privacyCheck: Boolean,
    val warnPassword: Boolean,
    val warnCard: Boolean,
    val warnOtp: Boolean,
    val warnSystem: Boolean
)

private data class FilterState(
    val query: String = "",
    val selectedKind: ClipKind? = null,
    val pinnedOnly: Boolean = false,
    val page: Int = 1
)

private data class DialogState(
    val previewItem: ClipItem? = null,
    val editingItem: ClipItem? = null
)

private data class HistoryDialogState(
    val open: Boolean = false,
    val loading: Boolean = false,
    val commits: List<VaultSnapshotCommit> = emptyList(),
    val error: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TomiApplication
    private val prefs = app.preferences
    private val repo = app.repository
    private val vaultStore = app.vaultConfigStore
    private val vaultSync = app.vaultSyncEngine
    private val autoSync = app.autoSyncScheduler
    private val json = Json { prettyPrint = false }

    private val settingsFlow = MutableStateFlow(readSettings())
    private val filterFlow = MutableStateFlow(FilterState())
    private val dialogFlow = MutableStateFlow(DialogState())
    private val historyFlow = MutableStateFlow(HistoryDialogState())

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val uiState: StateFlow<TomiUiState> = combine(
        combine(repo.liveClips, settingsFlow, filterFlow) { clips, settings, filter ->
            Triple(clips, settings, filter)
        },
        combine(PendingCapture.items, CaptureLog.lines, dialogFlow) { pending, logs, dialog ->
            Triple(pending, logs, dialog)
        },
        combine(app.vaultConfigFlow, autoSync.syncing, historyFlow) { vaultCfg, syncing, history ->
            Triple(vaultCfg, syncing, history)
        }
    ) { (clips, settings, filter), (pending, logs, dialog), (vaultCfg, syncing, history) ->
        val filtered = clips.filter {
            SearchMatcher.matches(it, filter.query, filter.selectedKind, filter.pinnedOnly)
        }
        val safePage = PageRules.clampPage(filter.page, filtered.size)
        TomiUiState(
            monitoring = settings.monitoring,
            accessibilityOn = settings.accessibilityOn,
            notificationsOn = settings.notificationsOn,
            batteryExempt = settings.batteryExempt,
            tapToCopy = settings.tapToCopy,
            privacyCheck = settings.privacyCheck,
            warnPassword = settings.warnPassword,
            warnCard = settings.warnCard,
            warnOtp = settings.warnOtp,
            warnSystem = settings.warnSystem,
            query = filter.query,
            selectedKind = filter.selectedKind,
            pinnedOnly = filter.pinnedOnly,
            page = safePage,
            pageCount = PageRules.pageCount(filtered.size),
            totalLive = clips.size,
            visibleItems = PageRules.slice(filtered, safePage),
            latestItem = clips.firstOrNull { !it.pinned } ?: clips.firstOrNull(),
            pendingItems = pending,
            logLines = logs,
            previewItem = dialog.previewItem,
            editingItem = dialog.editingItem,
            vaultConfig = vaultCfg,
            vaultSyncing = syncing,
            historyDialogOpen = history.open,
            historyLoading = history.loading,
            historyCommits = history.commits,
            historyError = history.error
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TomiUiState())

    fun refreshPermissions() {
        settingsFlow.value = readSettings()
    }

    fun captureFromClipboard(source: CaptureSource) {
        if (!prefs.monitoringEnabled && source == CaptureSource.APP_OPEN) return
        val snap = ClipboardReader.read(app) ?: return
        if (ClipboardWriter.isSelfCopy(snap.text)) return
        viewModelScope.launch {
            when (val outcome = repo.submit(snap.text, source, snap.timestampMillis, snap.sensitive)) {
                is CaptureOutcome.Held -> PendingCapture.enqueue(outcome.text, outcome.kind, outcome.source)
                is CaptureOutcome.Saved -> {
                    app.notifyClipCaptured(sensitive = outcome.item.sensitive)
                    if (source == CaptureSource.MANUAL) _events.tryEmit("Kaydedildi.")
                }
                is CaptureOutcome.Duplicate -> {
                    app.notifyClipCaptured(sensitive = outcome.item.sensitive)
                    if (source == CaptureSource.MANUAL) _events.tryEmit("Aynı metin zaten listede.")
                }
                CaptureOutcome.Empty -> if (source == CaptureSource.MANUAL) _events.tryEmit("Pano boş.")
            }
        }
    }

    fun toggleMonitoring() {
        if (prefs.monitoringEnabled) {
            TomiMonitorService.stop(app)
            _events.tryEmit("İzleme durduruldu.")
        } else {
            TomiMonitorService.start(app)
            _events.tryEmit("İzleme başlatıldı.")
        }
        refreshPermissions()
    }

    fun onCardTap(item: ClipItem) {
        if (prefs.tapToCopy) {
            copyItem(item)
        } else {
            // Properly honors tapToCopy = false (opens preview dialog instead of copying).
            dialogFlow.value = dialogFlow.value.copy(previewItem = item)
        }
    }

    fun copyItem(item: ClipItem) {
        val ok = ClipboardWriter.copy(app, item.text, sensitive = item.sensitive)
        if (ok) {
            viewModelScope.launch { repo.markUsed(item.id) }
            _events.tryEmit("Panoya kopyalandı.")
        } else {
            _events.tryEmit("Panoya kopyalanamadı.")
        }
    }

    fun openEditor(item: ClipItem) {
        dialogFlow.value = dialogFlow.value.copy(editingItem = item, previewItem = null)
    }

    fun closeDialogs() {
        dialogFlow.value = DialogState()
    }

    fun saveEdit(itemId: String, newText: String) {
        viewModelScope.launch {
            val ok = repo.updateText(itemId, newText)
            if (ok) {
                closeDialogs()
                _events.tryEmit("Kart güncellendi.")
            } else {
                _events.tryEmit("Metin boş olamaz.")
            }
        }
    }

    fun togglePin(item: ClipItem) {
        viewModelScope.launch {
            repo.setPinned(item.id, !item.pinned)
        }
    }

    fun deleteItem(item: ClipItem, onUndoReady: (ClipItem) -> Unit) {
        viewModelScope.launch {
            val removed = repo.delete(item.id)
            if (removed != null) onUndoReady(removed)
        }
    }

    fun restoreItem(item: ClipItem) {
        viewModelScope.launch { repo.restore(item) }
    }

    fun clearAll() {
        viewModelScope.launch {
            repo.clearAll()
            _events.tryEmit("Tüm kayıtlar temizlendi.")
        }
    }

    fun approvePending(item: PendingItem) {
        PendingCapture.remove(item.id)
        viewModelScope.launch {
            repo.saveApproved(item.text, item.source, sensitive = true)
            app.notifyClipCaptured(sensitive = true)
            _events.tryEmit("Hassas kayıt onaylandı ve gizli işaretlendi.")
        }
    }

    fun rejectPending(item: PendingItem) {
        PendingCapture.remove(item.id)
    }

    fun updateQuery(query: String) {
        filterFlow.value = filterFlow.value.copy(query = query, page = 1)
    }

    fun selectKind(kind: ClipKind?) {
        filterFlow.value = filterFlow.value.copy(selectedKind = kind, pinnedOnly = false, page = 1)
    }

    fun togglePinnedOnly() {
        filterFlow.value = filterFlow.value.copy(pinnedOnly = !filterFlow.value.pinnedOnly, selectedKind = null, page = 1)
    }

    fun setPage(page: Int) {
        filterFlow.value = filterFlow.value.copy(page = page)
    }

    fun setTapToCopy(enabled: Boolean) {
        prefs.tapToCopy = enabled
        refreshPermissions()
    }

    fun setPrivacyCheck(enabled: Boolean) {
        prefs.privacyCheckEnabled = enabled
        refreshPermissions()
    }

    fun setWarnPassword(enabled: Boolean) {
        prefs.warnPassword = enabled
        refreshPermissions()
    }

    fun setWarnCard(enabled: Boolean) {
        prefs.warnCard = enabled
        refreshPermissions()
    }

    fun setWarnOtp(enabled: Boolean) {
        prefs.warnOtp = enabled
        refreshPermissions()
    }

    fun setWarnSystem(enabled: Boolean) {
        prefs.warnSystem = enabled
        refreshPermissions()
    }

    fun clearLogs() = CaptureLog.clear()

    fun saveVaultConfig(
        enabled: Boolean,
        autoSyncOnCopy: Boolean,
        repo: String,
        branch: String,
        path: String,
        syncSensitive: Boolean,
        newToken: String,
        newPassphrase: String
    ) {
        val cleanRepo = repo.trim()
        val cleanBranch = branch.trim().ifBlank { VaultConfig.DEFAULT_BRANCH }
        val cleanPath = path.trim().ifBlank { VaultConfig.DEFAULT_PATH }
        val cleanToken = newToken.trim()

        if (enabled && !VaultCrypto.validateRepoSlug(cleanRepo)) {
            _events.tryEmit("Repo biçimi geçersiz (örnek: kullanici/tomi-vault).")
            return
        }
        if (enabled && !VaultCrypto.validateBranch(cleanBranch)) {
            _events.tryEmit("Branch adı geçersiz.")
            return
        }
        if (enabled && !VaultCrypto.validateVaultPath(cleanPath)) {
            _events.tryEmit("Dosya yolu '.enc' ile bitmeli ve '..' içermemelidir.")
            return
        }
        if (newPassphrase.isNotEmpty() && newPassphrase.length < VaultCrypto.MIN_PASSPHRASE_LENGTH) {
            _events.tryEmit("Kasa parolası en az ${VaultCrypto.MIN_PASSPHRASE_LENGTH} karakter olmalıdır.")
            return
        }

        val current = vaultStore.read()
        if (enabled && cleanToken.isEmpty() && !current.hasToken) {
            _events.tryEmit("Private repo erişimi için Fine-grained PAT girin.")
            return
        }
        if (enabled && newPassphrase.isEmpty() && !current.hasPassphrase) {
            _events.tryEmit("En az ${VaultCrypto.MIN_PASSPHRASE_LENGTH} karakterlik Kasa Parolası belirleyin.")
            return
        }

        runCatching {
            vaultStore.saveSettings(
                enabled = enabled,
                autoSyncOnCopy = autoSyncOnCopy,
                repo = cleanRepo,
                branch = cleanBranch,
                path = cleanPath,
                syncSensitive = syncSensitive,
                newToken = cleanToken.ifEmpty { null },
                newPassphrase = newPassphrase.ifEmpty { null }
            )
            if (!enabled) vaultStore.recordStatus("Kapalı")
            app.refreshVaultConfig()
            _events.tryEmit("Kasa ayarları Keystore ile şifrelenip kaydedildi.")
        }.onFailure {
            _events.tryEmit("Kasa ayarları kaydedilemedi.")
        }
    }

    fun syncVaultNow() {
        if (autoSync.syncing.value) return
        val cfg = vaultStore.read()
        if (!cfg.isReady) {
            _events.tryEmit("Önce Kasa ayarlarını (repo, PAT, parola) kaydedin ve etkinleştirin.")
            return
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                autoSync.runManual { vaultSync.sync(sinceCursor = null) }
            }
            when (result) {
                is SyncResult.Ok -> _events.tryEmit("Eşitlendi · ↑${result.pushed} ↓${result.pulled}")
                is SyncResult.Offline -> _events.tryEmit(result.reason)
                is SyncResult.Unauthorized -> _events.tryEmit(result.reason)
                is SyncResult.Failed -> _events.tryEmit(result.reason)
            }
        }
    }

    fun restoreVaultFromCloud(refSha: String? = null) {
        if (autoSync.syncing.value) return
        val cfg = vaultStore.read()
        if (!cfg.isReady) {
            _events.tryEmit("Önce Kasa ayarlarını kaydedin ve etkinleştirin.")
            return
        }
        historyFlow.value = HistoryDialogState()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                autoSync.runManual { vaultSync.restoreFromCloud(refSha) }
            }
            when (result) {
                is SyncResult.Ok -> {
                    val label = if (refSha != null) "Yedekten (${refSha.take(7)})" else "Buluttan"
                    _events.tryEmit("$label geri yüklendi: ${result.pulled} kayıt.")
                }
                is SyncResult.Offline -> _events.tryEmit(result.reason)
                is SyncResult.Unauthorized -> _events.tryEmit(result.reason)
                is SyncResult.Failed -> _events.tryEmit(result.reason)
            }
        }
    }

    fun openVaultHistory() {
        val cfg = vaultStore.read()
        if (!cfg.isReady) {
            _events.tryEmit("Önce Kasa ayarlarını kaydedin ve etkinleştirin.")
            return
        }
        historyFlow.value = HistoryDialogState(open = true, loading = true)
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { vaultSync.listHistory(limit = 10) }
            historyFlow.value = when (res) {
                is VaultHistoryResult.Ok -> HistoryDialogState(open = true, commits = res.commits)
                is VaultHistoryResult.Unauthorized -> HistoryDialogState(open = true, error = res.reason)
                is VaultHistoryResult.Offline -> HistoryDialogState(open = true, error = res.reason)
                is VaultHistoryResult.Failed -> HistoryDialogState(open = true, error = res.reason)
            }
        }
    }

    fun closeVaultHistory() {
        historyFlow.value = HistoryDialogState()
    }

    fun clearVaultSecrets() {
        vaultStore.clearAll()
        app.refreshVaultConfig()
        _events.tryEmit("Kasa ayarları ve şifreli anahtarlar cihazdan silindi.")
    }

    fun shareItem(item: ClipItem) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, item.text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            app.startActivity(Intent.createChooser(intent, "Paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { _events.tryEmit("Paylaşılamadı.") }
    }

    fun exportJsonAndShare() {
        viewModelScope.launch {
            val exportItems = ExportRules.exportable(repo.getAllLive())
            if (exportItems.isEmpty()) {
                _events.tryEmit("Dışa aktarılacak canlı kayıt yok.")
                return@launch
            }
            val file = withContext(Dispatchers.IO) {
                val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                // Clean old temp exports before creating a new one.
                dir.listFiles()?.forEach { it.delete() }
                val target = File(dir, "tomi-export.jsonl")
                target.writeText(exportItems.joinToString("\n") { json.encodeToString(it) })
                target
            }
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/jsonl"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                app.startActivity(Intent.createChooser(intent, "Dışa aktar").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { _events.tryEmit("Paylaşım hazırlanamadı.") }
        }
    }

    private fun readSettings(): SettingsSnapshot {
        val pm = app.getSystemService(PowerManager::class.java)
        return SettingsSnapshot(
            monitoring = prefs.monitoringEnabled,
            accessibilityOn = AccessibilityHelper.isEnabled(app),
            notificationsOn = NotificationHelper.canPostNotifications(app),
            batteryExempt = pm?.isIgnoringBatteryOptimizations(app.packageName) == true,
            tapToCopy = prefs.tapToCopy,
            privacyCheck = prefs.privacyCheckEnabled,
            warnPassword = prefs.warnPassword,
            warnCard = prefs.warnCard,
            warnOtp = prefs.warnOtp,
            warnSystem = prefs.warnSystem
        )
    }
}
