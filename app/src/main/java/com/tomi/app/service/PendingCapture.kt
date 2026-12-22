package com.tomi.app.service

import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.SensitiveKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class PendingItem(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val kind: SensitiveKind,
    val source: CaptureSource,
    val createdAtMillis: Long = System.currentTimeMillis()
)

/**
 * Queue-aware holder for pending sensitive captures (never silently overwrites earlier items).
 */
object PendingCapture {
    const val MAX_AGE_MS = 30L * 60 * 1000

    private val _items = MutableStateFlow<List<PendingItem>>(emptyList())
    val items: StateFlow<List<PendingItem>> = _items.asStateFlow()

    @Synchronized
    fun enqueue(text: String, kind: SensitiveKind, source: CaptureSource, nowMillis: Long = System.currentTimeMillis()): PendingItem {
        pruneExpired(nowMillis)
        val existing = _items.value.firstOrNull { it.text == text }
        if (existing != null) return existing
        val item = PendingItem(text = text, kind = kind, source = source, createdAtMillis = nowMillis)
        _items.value = _items.value + item
        return item
    }

    @Synchronized
    fun remove(id: String): PendingItem? {
        val target = _items.value.firstOrNull { it.id == id } ?: return null
        _items.value = _items.value.filterNot { it.id == id }
        return target
    }

    @Synchronized
    fun shouldSkipRead(incomingText: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        pruneExpired(nowMillis)
        return _items.value.any { it.text == incomingText }
    }

    @Synchronized
    fun clear() {
        _items.value = emptyList()
    }

    private fun pruneExpired(nowMillis: Long) {
        _items.value = _items.value.filter { nowMillis - it.createdAtMillis < MAX_AGE_MS }
    }
}
