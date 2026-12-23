package com.tomi.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tomi.app.core.util.ForegroundTracker
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.ClipKind
import com.tomi.app.ui.theme.TomiTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val SYNC_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM HH:mm:ss")

private fun formatSyncTime(millis: Long): String =
    if (millis <= 0L) "" else Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(SYNC_TIME_FMT)

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            TomiTheme {
                TomiApp(viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ForegroundTracker.onActivityResumed()
        viewModel.refreshPermissions()
    }

    override fun onPause() {
        ForegroundTracker.onActivityPaused()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) viewModel.captureFromClipboard(CaptureSource.APP_OPEN)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TomiApp(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshPermissions() }

    LaunchedEffect(Unit) {
        viewModel.events.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = when (selectedTab) {
                                0 -> "Tomi"
                                1 -> "Geçmiş"
                                else -> "Ayarlar"
                            },
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = when {
                                !state.monitoring -> "Pasif"
                                state.accessibilityOn -> "Aktif · Arka plan açık"
                                else -> "Sınırlı · Yalnızca uygulama açıkken"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Filled.Home, contentDescription = "Ana") },
                    label = { Text("Ana") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Filled.History, contentDescription = "Geçmiş") },
                    label = { Text("Geçmiş") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = "Ayarlar") },
                    label = { Text("Ayarlar") }
                )
            }
        }
    ) { innerPadding ->
        when (selectedTab) {
            0 -> HomeTab(
                state = state,
                modifier = Modifier.padding(innerPadding),
                onToggleMonitoring = viewModel::toggleMonitoring,
                onCaptureNow = { viewModel.captureFromClipboard(CaptureSource.MANUAL) },
                onApprovePending = viewModel::approvePending,
                onRejectPending = viewModel::rejectPending,
                onOpenAccessibility = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                },
                onSyncNow = viewModel::syncVaultNow
            )
            1 -> HistoryTab(
                state = state,
                modifier = Modifier.padding(innerPadding),
                onQueryChange = viewModel::updateQuery,
                onSelectKind = viewModel::selectKind,
                onTogglePinnedOnly = viewModel::togglePinnedOnly,
                onPageChange = viewModel::setPage,
                onCardTap = viewModel::onCardTap,
                onCopy = viewModel::copyItem,
                onEdit = viewModel::openEditor,
                onPin = viewModel::togglePin,
                onShare = viewModel::shareItem,
                onDelete = { item ->
                    viewModel.deleteItem(item) { removed ->
                        scope.launch {
                            val res = snackbarHostState.showSnackbar(
                                message = "Kart silindi.",
                                actionLabel = "Geri al",
                                duration = SnackbarDuration.Long
                            )
                            if (res == SnackbarResult.ActionPerformed) {
                                viewModel.restoreItem(removed)
                            }
                        }
                    }
                },
                onExport = viewModel::exportJsonAndShare,
                onClearAll = viewModel::clearAll
            )
            else -> SettingsTab(
                state = state,
                modifier = Modifier.padding(innerPadding),
                onOpenAccessibility = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                },
                onRequestNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            )
                        }
                    }
                },
                onOpenBattery = {
                    @SuppressLint("BatteryLife")
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        .setData(Uri.parse("package:${context.packageName}"))
                    runCatching { context.startActivity(intent) }
                },
                onTapToCopy = viewModel::setTapToCopy,
                onPrivacyCheck = viewModel::setPrivacyCheck,
                onWarnPassword = viewModel::setWarnPassword,
                onWarnCard = viewModel::setWarnCard,
                onWarnOtp = viewModel::setWarnOtp,
                onWarnSystem = viewModel::setWarnSystem,
                onSaveVault = viewModel::saveVaultConfig,
                onSyncVaultNow = viewModel::syncVaultNow,
                onRestoreVault = { viewModel.restoreVaultFromCloud(null) },
                onOpenVaultHistory = viewModel::openVaultHistory,
                onClearVault = viewModel::clearVaultSecrets,
                onClearLogs = viewModel::clearLogs
            )
        }
    }

    state.previewItem?.let { item ->
        AlertDialog(
            onDismissRequest = viewModel::closeDialogs,
            title = { Text(item.kind.name) },
            text = { Text(item.text, maxLines = 14, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.copyItem(item)
                    viewModel.closeDialogs()
                }) { Text("Kopyala") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::closeDialogs) { Text("Kapat") }
            }
        )
    }

    state.editingItem?.let { item ->
        var text by remember(item.id) { mutableStateOf(item.text) }
        AlertDialog(
            onDismissRequest = viewModel::closeDialogs,
            title = { Text("Kartı düzenle") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 8
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.saveEdit(item.id, text) }) { Text("Kaydet") }
            },
            dismissButton = {
                TextButton(onClick = viewModel::closeDialogs) { Text("İptal") }
            }
        )
    }

    if (state.historyDialogOpen) {
        AlertDialog(
            onDismissRequest = viewModel::closeVaultHistory,
            title = { Text("Bulut Yedek Geçmişi") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    when {
                        state.historyLoading -> Text("Yedekler yükleniyor...")
                        state.historyError != null -> Text(
                            state.historyError!!,
                            color = MaterialTheme.colorScheme.error
                        )
                        state.historyCommits.isEmpty() -> Text("Henüz bulutta yedek kaydı yok.")
                        else -> {
                            Text(
                                "Seçtiğin yedek yalnızca bu telefona geri yüklenir; bulut değişmez.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            state.historyCommits.forEach { commit ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.restoreVaultFromCloud(commit.sha) }
                                ) {
                                    Column(Modifier.padding(10.dp)) {
                                        Text(
                                            "${commit.isoDate.take(19).replace('T', ' ')} · ${commit.sha.take(7)}",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            commit.message.ifBlank { "snapshot" },
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::closeVaultHistory) { Text("Kapat") }
            }
        )
    }
}

@Composable
private fun HomeTab(
    state: TomiUiState,
    modifier: Modifier,
    onToggleMonitoring: () -> Unit,
    onCaptureNow: () -> Unit,
    onApprovePending: (com.tomi.app.service.PendingItem) -> Unit,
    onRejectPending: (com.tomi.app.service.PendingItem) -> Unit,
    onOpenAccessibility: () -> Unit,
    onSyncNow: () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (state.monitoring) "İzleme açık" else "İzleme kapalı",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (state.vaultConfig.isReady) {
                        val stamp = formatSyncTime(state.vaultConfig.lastSyncMillis)
                        val stampPart = if (stamp.isNotEmpty()) " · $stamp" else ""
                        "v0.2.1 — Arşiv Kasa aktif (${state.vaultConfig.lastSyncStatus}$stampPart). Silme bulutu etkilemez."
                    } else {
                        "v0.2.1 — Yerel mod (Room). Otomatik E2EE Private Vault Ayarlar'dan açılır."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onToggleMonitoring, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.monitoring) "İzlemeyi durdur" else "İzlemeyi başlat")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCaptureNow, modifier = Modifier.weight(1f)) {
                        Text("Panoyu kaydet")
                    }
                    if (state.vaultConfig.isReady) {
                        OutlinedButton(
                            onClick = onSyncNow,
                            enabled = !state.vaultSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (state.vaultSyncing) "Eşitleniyor..." else "Şimdi Eşitle")
                        }
                    }
                }
                if (!state.accessibilityOn) {
                    OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) {
                        Text("Erişilebilirlik iznini aç (arka plan yakalama için)")
                    }
                }
            }
        }

        if (state.pendingItems.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Onay bekleyen hassas içerik (${state.pendingItems.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    state.pendingItems.forEach { pending ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${pending.kind.name} (${pending.text.length} kr.)", Modifier.weight(1f))
                            TextButton(onClick = { onRejectPending(pending) }) { Text("Atla") }
                            TextButton(onClick = { onApprovePending(pending) }) { Text("Kaydet") }
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Toplam kayıt: ${state.totalLive}", style = MaterialTheme.typography.titleMedium)
                state.latestItem?.let {
                    Text(
                        text = it.text.take(200),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium
                    )
                } ?: Text(
                    text = "Henüz kayıt yok.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HistoryTab(
    state: TomiUiState,
    modifier: Modifier,
    onQueryChange: (String) -> Unit,
    onSelectKind: (ClipKind?) -> Unit,
    onTogglePinnedOnly: () -> Unit,
    onPageChange: (Int) -> Unit,
    onCardTap: (ClipItem) -> Unit,
    onCopy: (ClipItem) -> Unit,
    onEdit: (ClipItem) -> Unit,
    onPin: (ClipItem) -> Unit,
    onShare: (ClipItem) -> Unit,
    onDelete: (ClipItem) -> Unit,
    onExport: () -> Unit,
    onClearAll: () -> Unit
) {
    Column(modifier = modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Geçmişte ara (Türkçe uyumlu)") },
            singleLine = true
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = state.selectedKind == null && !state.pinnedOnly,
                onClick = { onSelectKind(null) },
                label = { Text("Tümü") }
            )
            FilterChip(
                selected = state.pinnedOnly,
                onClick = onTogglePinnedOnly,
                label = { Text("Sabitli") }
            )
            ClipKind.entries.forEach { kind ->
                FilterChip(
                    selected = state.selectedKind == kind,
                    onClick = { onSelectKind(kind) },
                    label = { Text(kind.name) }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(state.visibleItems, key = { it.id }) { item ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onCardTap(item) }
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${item.kind.name}${if (item.sensitive) " · GİZLİ" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${item.useCount}x",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.text.take(400).replace('\n', ' '),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = { onCopy(item) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Kopyala")
                            }
                            IconButton(onClick = { onEdit(item) }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Düzenle")
                            }
                            IconButton(onClick = { onPin(item) }) {
                                Icon(
                                    if (item.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = "Sabitle"
                                )
                            }
                            IconButton(onClick = { onShare(item) }) {
                                Icon(Icons.Filled.Share, contentDescription = "Paylaş")
                            }
                            IconButton(onClick = { onDelete(item) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Sil")
                            }
                        }
                    }
                }
            }
        }
        if (state.pageCount > 1) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(enabled = state.page > 1, onClick = { onPageChange(state.page - 1) }) {
                    Text("‹ Önceki")
                }
                Text("Sayfa ${state.page} / ${state.pageCount}")
                TextButton(enabled = state.page < state.pageCount, onClick = { onPageChange(state.page + 1) }) {
                    Text("Sonraki ›")
                }
            }
        }
        var confirmClearOpen by remember { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TextButton(onClick = onExport) { Text("JSONL Dışa Aktar") }
            TextButton(onClick = { confirmClearOpen = true }) {
                Text("Temizle", color = MaterialTheme.colorScheme.error)
            }
        }
        if (confirmClearOpen) {
            AlertDialog(
                onDismissRequest = { confirmClearOpen = false },
                title = { Text("Telefondaki geçmiş temizlensin mi?") },
                text = {
                    Text("Kayıtlar yalnızca bu telefondan temizlenir. GitHub bulutundaki şifreli yedekler silinmez; istediğin zaman Ayarlar → Buluttan Geri Yükle ile alabilirsin.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClearOpen = false
                        onClearAll()
                    }) {
                        Text("Temizle", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearOpen = false }) { Text("Vazgeç") }
                }
            )
        }
    }
}

@Composable
private fun SettingsTab(
    state: TomiUiState,
    modifier: Modifier,
    onOpenAccessibility: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenBattery: () -> Unit,
    onTapToCopy: (Boolean) -> Unit,
    onPrivacyCheck: (Boolean) -> Unit,
    onWarnPassword: (Boolean) -> Unit,
    onWarnCard: (Boolean) -> Unit,
    onWarnOtp: (Boolean) -> Unit,
    onWarnSystem: (Boolean) -> Unit,
    onSaveVault: (Boolean, Boolean, String, String, String, Boolean, String, String) -> Unit,
    onSyncVaultNow: () -> Unit,
    onRestoreVault: () -> Unit,
    onOpenVaultHistory: () -> Unit,
    onClearVault: () -> Unit,
    onClearLogs: () -> Unit
) {
    val cfg = state.vaultConfig
    var vaultEnabled by remember(cfg.enabled) { mutableStateOf(cfg.enabled) }
    var vaultAutoSync by remember(cfg.autoSyncOnCopy) { mutableStateOf(cfg.autoSyncOnCopy) }
    var vaultRepo by remember(cfg.repo) { mutableStateOf(cfg.repo) }
    var vaultBranch by remember(cfg.branch) { mutableStateOf(cfg.branch) }
    var vaultPath by remember(cfg.path) { mutableStateOf(cfg.path) }
    var vaultSyncSensitive by remember(cfg.syncSensitive) { mutableStateOf(cfg.syncSensitive) }
    var vaultTokenInput by remember { mutableStateOf("") }
    var vaultPassInput by remember { mutableStateOf("") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Durum & İzinler", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        SettingRow("Erişilebilirlik servisi", if (state.accessibilityOn) "Açık" else "Kapalı", onOpenAccessibility)
        SettingRow("Bildirim izni", if (state.notificationsOn) "Açık" else "Kapalı", onRequestNotifications)
        SettingRow("Pil muafiyeti", if (state.batteryExempt) "Muaf" else "Muaf değil", onOpenBattery)

        Spacer(Modifier.height(6.dp))
        Text("Davranış", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        ToggleRow("Karta dokununca kopyala (kapalıysa önizler)", state.tapToCopy, onTapToCopy)

        Spacer(Modifier.height(6.dp))
        Text("Gizlilik", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        ToggleRow("Hassas içerik uyarısı", state.privacyCheck, onPrivacyCheck)
        ToggleRow("Parola / API_KEY / PIN", state.warnPassword, onWarnPassword, enabled = state.privacyCheck)
        ToggleRow("Kart numarası (Luhn)", state.warnCard, onWarnCard, enabled = state.privacyCheck)
        ToggleRow("OTP kodu", state.warnOtp, onWarnOtp, enabled = state.privacyCheck)
        ToggleRow("Android hassas işareti", state.warnSystem, onWarnSystem, enabled = state.privacyCheck)

        Spacer(Modifier.height(6.dp))
        Text("Bulut Senkron (GitHub Private Vault · E2EE)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Sıfır-bilgi (PBKDF2 + AES-256-GCM): veriler cihazdan şifreli çıkar. Uygulamada silmek buluttakini silmez; bulut güvenli arşiv olarak kalır.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                ToggleRow("Private Vault senkronu aktif", vaultEnabled, { vaultEnabled = it })
                ToggleRow("Kopyala / Kes sonrası otomatik eşitle (3 sn)", vaultAutoSync, { vaultAutoSync = it })
                OutlinedTextField(
                    value = vaultRepo,
                    onValueChange = { vaultRepo = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Private repo (owner/repo)") },
                    placeholder = { Text("kullanici/tomi-vault") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = vaultBranch,
                        onValueChange = { vaultBranch = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Branch") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = vaultPath,
                        onValueChange = { vaultPath = it },
                        modifier = Modifier.weight(1.6f),
                        label = { Text("Dosya (.enc)") },
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = vaultTokenInput,
                    onValueChange = { vaultTokenInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(if (cfg.hasToken) "Fine-grained PAT (kayıtlı · yenilemek için yaz)" else "Fine-grained PAT (Contents R/W)")
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = vaultPassInput,
                    onValueChange = { vaultPassInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(if (cfg.hasPassphrase) "Kasa parolası (kayıtlı · değiştirmek için yaz)" else "Kasa parolası (en az 10 karakter)")
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                ToggleRow(
                    "Hassas işaretli kayıtları da şifreleyip eşitle",
                    vaultSyncSensitive,
                    { vaultSyncSensitive = it }
                )
                val stampText = formatSyncTime(cfg.lastSyncMillis)
                Text(
                    "Durum: ${cfg.lastSyncStatus}${if (stampText.isNotEmpty()) " ($stampText)" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onSaveVault(
                                vaultEnabled,
                                vaultAutoSync,
                                vaultRepo,
                                vaultBranch,
                                vaultPath,
                                vaultSyncSensitive,
                                vaultTokenInput,
                                vaultPassInput
                            )
                            vaultTokenInput = ""
                            vaultPassInput = ""
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Kaydet") }
                    OutlinedButton(
                        onClick = onSyncVaultNow,
                        enabled = cfg.isReady && !state.vaultSyncing,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (state.vaultSyncing) "Eşitleniyor..." else "Şimdi Eşitle")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRestoreVault,
                        enabled = cfg.isReady && !state.vaultSyncing,
                        modifier = Modifier.weight(1f)
                    ) { Text("Buluttan Geri Yükle") }
                    OutlinedButton(
                        onClick = onOpenVaultHistory,
                        enabled = cfg.isReady && !state.vaultSyncing,
                        modifier = Modifier.weight(1f)
                    ) { Text("Yedek Geçmişi") }
                }
                if (cfg.hasToken || cfg.hasPassphrase || cfg.repo.isNotBlank()) {
                    TextButton(onClick = {
                        vaultTokenInput = ""
                        vaultPassInput = ""
                        onClearVault()
                    }) {
                        Text("Kasa Bilgilerini Sil", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Son Olay Günlüğü", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            TextButton(onClick = onClearLogs) { Text("Temizle") }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                if (state.logLines.isEmpty()) {
                    Text("Henüz olay yok.", style = MaterialTheme.typography.bodySmall)
                } else {
                    state.logLines.takeLast(10).forEach { line ->
                        Text(line, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(title: String, status: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable { onClick() }) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(status, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
