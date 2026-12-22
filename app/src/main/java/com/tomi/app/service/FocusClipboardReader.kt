package com.tomi.app.service

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean

data class ClipboardSnapshot(
    val text: String,
    val timestampMillis: Long,
    val sensitive: Boolean
)

object ClipboardReader {
    fun read(context: Context): ClipboardSnapshot? = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val desc = cm.primaryClipDescription ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        val text = clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        if (text.isEmpty()) return null
        val sensitive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true
        } else {
            false
        }
        ClipboardSnapshot(text = text, timestampMillis = desc.timestamp, sensitive = sensitive)
    }.getOrNull()

    fun currentStamp(context: Context): Long = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.primaryClipDescription?.timestamp ?: 0L
    }.getOrDefault(0L)
}

/**
 * 1x1 TYPE_ACCESSIBILITY_OVERLAY focus reader.
 * Always invokes [callback] (including when busy or timed out without focus).
 */
class FocusClipboardReader(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)

    fun read(timeoutMs: Long = 700L, callback: (ClipboardSnapshot?) -> Unit) {
        if (!busy.compareAndSet(false, true)) {
            callback(null)
            return
        }
        mainHandler.post {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val view = View(context)
            val params = WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }

            val completed = AtomicBoolean(false)
            val finish: (ClipboardSnapshot?) -> Unit = { snap ->
                if (completed.compareAndSet(false, true)) {
                    mainHandler.removeCallbacksAndMessages(view)
                    runCatching { wm.removeViewImmediate(view) }
                    busy.set(false)
                    callback(snap)
                }
            }

            val timeoutRunnable = Runnable {
                // Only return null when focus was never granted (never read blindly).
                finish(null)
            }

            view.viewTreeObserver.addOnWindowFocusChangeListener { hasFocus ->
                if (hasFocus && !completed.get()) {
                    mainHandler.postDelayed({
                        finish(ClipboardReader.read(context))
                    }, 30L)
                }
            }

            val added = runCatching { wm.addView(view, params) }.isSuccess
            if (!added) {
                busy.set(false)
                callback(null)
                return@post
            }
            mainHandler.postAtTime(timeoutRunnable, view, android.os.SystemClock.uptimeMillis() + timeoutMs)
        }
    }
}
