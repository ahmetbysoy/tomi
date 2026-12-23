package com.tomi.app.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.tomi.app.TomiApplication
import com.tomi.app.core.util.ClipboardWriter
import com.tomi.app.data.local.CaptureOutcome
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.rules.SensitiveDetector
import com.tomi.app.domain.rules.SignalGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Thread-safe local-time event ring buffer (never logs copied text). */
object CaptureLog {
    private const val MAX_LINES = 25
    private val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val buffer = ArrayDeque<String>(MAX_LINES)
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    @Synchronized
    fun add(message: String, nowMillis: Long = System.currentTimeMillis()) {
        val stamp = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).format(timeFmt)
        if (buffer.size >= MAX_LINES) buffer.removeFirst()
        buffer.addLast("$stamp  $message")
        _lines.value = buffer.toList()
    }

    @Synchronized
    fun clear() {
        buffer.clear()
        _lines.value = emptyList()
    }
}

object AccessibilityHelper {
    fun isEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val expected = ComponentName(context, TomiAccessibilityService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }
}

class TomiAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var reader: FocusClipboardReader

    private var lastAttemptAt = 0L
    private var lastObservedStamp = 0L
    private var triesForStamp = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        reader = FocusClipboardReader(this)
        CaptureLog.add("Accessibility connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val app = application as TomiApplication
        if (!app.preferences.monitoringEnabled) return

        val now = System.currentTimeMillis()
        if (now - lastAttemptAt < THROTTLE_MS) return

        val signal = detectSignal(event)
        val stamp = ClipboardReader.currentStamp(this)
        val stampChanged = stamp > 0L && stamp != lastObservedStamp
        if (stampChanged) {
            lastObservedStamp = stamp
            triesForStamp = 0
        }
        val exhausted = triesForStamp >= SignalGate.MAX_TRIES_PER_STAMP

        when (val decision = SignalGate.decide(signal, stampChanged, exhausted)) {
            SignalGate.Decision.Idle, SignalGate.Decision.Exhausted -> return
            is SignalGate.Decision.Attempt -> {
                lastAttemptAt = now
                triesForStamp++
                CaptureLog.add("${decision.reason} ← ${event.packageName ?: "?"}")
                attemptRead()
            }
        }
    }

    private fun attemptRead() {
        val app = application as TomiApplication
        reader.read { snapshot ->
            if (snapshot == null) {
                CaptureLog.add("Clipboard read returned null")
                return@read
            }
            if (ClipboardWriter.isSelfCopy(snapshot.text)) return@read
            if (PendingCapture.shouldSkipRead(snapshot.text)) return@read

            scope.launch {
                when (val outcome = app.repository.submit(
                    text = snapshot.text,
                    source = CaptureSource.ACCESSIBILITY,
                    stampMillis = snapshot.timestampMillis,
                    systemSensitive = snapshot.sensitive
                )) {
                    is CaptureOutcome.Saved -> {
                        triesForStamp = SignalGate.MAX_TRIES_PER_STAMP
                        CaptureLog.add("Saved (${snapshot.text.length} chars)")
                        NotificationHelper.showSaved(this@TomiAccessibilityService)
                        app.notifyClipCaptured(sensitive = outcome.item.sensitive)
                    }
                    is CaptureOutcome.Duplicate -> {
                        triesForStamp = SignalGate.MAX_TRIES_PER_STAMP
                        CaptureLog.add("Duplicate skipped/bumped")
                        app.notifyClipCaptured(sensitive = outcome.item.sensitive)
                    }
                    is CaptureOutcome.Held -> {
                        val pending = PendingCapture.enqueue(outcome.text, outcome.kind, outcome.source)
                        CaptureLog.add("Held for privacy approval (${outcome.kind})")
                        NotificationHelper.showHeldWarning(
                            this@TomiAccessibilityService,
                            pending,
                            outcome.kind.name
                        )
                    }
                    CaptureOutcome.Empty -> Unit
                }
            }
        }
    }

    private fun detectSignal(event: AccessibilityEvent): SignalGate.Signal? = when (event.eventType) {
        AccessibilityEvent.TYPE_VIEW_CLICKED -> {
            if (hasCopyLabel(event)) SignalGate.Signal.COPY_BUTTON else null
        }
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
            val pkg = event.packageName?.toString().orEmpty()
            val cls = event.className?.toString().orEmpty()
            if (pkg in CLIPBOARD_PACKAGES && cls.contains("clip", ignoreCase = true)) {
                SignalGate.Signal.CLIPBOARD_WINDOW
            } else {
                null
            }
        }
        AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
            val hit = event.text.filterNotNull().any { raw ->
                val norm = SensitiveDetector.normalizeForMatch(raw.toString())
                TOAST_TERMS.any { norm.contains(it) }
            }
            if (hit) SignalGate.Signal.COPIED_TOAST else null
        }
        else -> null
    }

    private fun hasCopyLabel(event: AccessibilityEvent): Boolean {
        val candidates = mutableListOf<CharSequence>()
        event.contentDescription?.let { candidates += it }
        candidates.addAll(event.text.filterNotNull())

        val source: AccessibilityNodeInfo? = runCatching { event.source }.getOrNull()
        try {
            source?.text?.let { candidates += it }
            source?.contentDescription?.let { candidates += it }
        } finally {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                source?.recycle()
            }
        }
        return candidates.any { isCopyLabel(it.toString()) }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val THROTTLE_MS = 200L
        private val CLIPBOARD_PACKAGES = setOf(
            "com.android.systemui",
            "com.miui.phrase",
            "com.miui.securitycenter"
        )
        private val COPY_TERMS = listOf("kopyala", "kopya", "copy", "kes", "cut", "kopieren", "copiar", "copier")
        private val TOAST_TERMS = listOf("kopyalandi", "panoya kopyalandi", "kesildi", "copied", "kopiert", "copiado")

        fun isCopyLabel(raw: String): Boolean {
            val normalized = SensitiveDetector.normalizeForMatch(raw.trim())
            if (normalized.isEmpty() || normalized.length > 32) return false
            return COPY_TERMS.any { term ->
                normalized == term || normalized.startsWith("$term ") || normalized.startsWith("$term:")
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as TomiApplication
        if (app.preferences.monitoringEnabled) {
            runCatching { TomiMonitorService.start(app) }
        }
    }
}

class CaptureActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingId = intent.getStringExtra(EXTRA_PENDING_ID) ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)
        if (notifId >= 0) NotificationHelper.cancel(context, notifId)

        when (intent.action) {
            ACTION_SKIP -> PendingCapture.remove(pendingId)
            ACTION_SAVE -> {
                val pending = PendingCapture.remove(pendingId) ?: return
                val result = goAsync()
                val app = context.applicationContext as TomiApplication
                CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                    try {
                        app.repository.saveApproved(pending.text, CaptureSource.NOTIFICATION_CONFIRM, sensitive = true)
                        NotificationHelper.showSaved(app)
                        app.notifyClipCaptured(sensitive = true)
                    } finally {
                        result.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_SAVE = "com.tomi.app.action.SAVE_PENDING"
        const val ACTION_SKIP = "com.tomi.app.action.SKIP_PENDING"
        const val EXTRA_PENDING_ID = "pending_id"
        const val EXTRA_NOTIF_ID = "notif_id"
    }
}
