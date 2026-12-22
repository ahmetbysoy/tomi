package com.tomi.app.core.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

object Hashing {
    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) append("%02x".format(b))
        }
    }

    /** Collision-resistant ID (never uses 32-bit String.hashCode). */
    fun newClipId(createdAtMillis: Long, text: String): String =
        sha256Hex("$createdAtMillis:$text").take(24)
}

object ForegroundTracker {
    private val visibleActivities = AtomicInteger(0)

    fun onActivityResumed() {
        visibleActivities.incrementAndGet()
    }

    fun onActivityPaused() {
        visibleActivities.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
    }

    fun isAppVisible(): Boolean = visibleActivities.get() > 0
}

object ClipboardWriter {
    @Volatile
    private var lastSelfCopyHash: String? = null

    @Volatile
    private var lastSelfCopyAtMillis: Long = 0L

    private const val SELF_COPY_WINDOW_MS = 4_000L

    /** Always marks self-copy and preserves EXTRA_IS_SENSITIVE on API 33+. */
    fun copy(context: Context, text: String, sensitive: Boolean = false): Boolean = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("tomi", text)
        if (sensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        lastSelfCopyHash = Hashing.sha256Hex(text)
        lastSelfCopyAtMillis = System.currentTimeMillis()
        cm.setPrimaryClip(clip)
        true
    }.getOrDefault(false)

    fun isSelfCopy(text: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val hash = lastSelfCopyHash ?: return false
        if (nowMillis - lastSelfCopyAtMillis > SELF_COPY_WINDOW_MS) return false
        return Hashing.sha256Hex(text) == hash
    }
}
