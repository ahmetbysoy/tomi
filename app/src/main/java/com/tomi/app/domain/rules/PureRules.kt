package com.tomi.app.domain.rules

import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.ClipKind

/** Pure search, filter, export, pagination, and signal-gating rules. */
object SearchMatcher {
    fun matches(
        item: ClipItem,
        query: String,
        selectedKind: ClipKind? = null,
        pinnedOnly: Boolean = false
    ): Boolean {
        if (item.deleted) return false
        if (pinnedOnly && !item.pinned) return false
        if (selectedKind != null && item.kind != selectedKind) return false
        val q = SensitiveDetector.normalizeForMatch(query.trim())
        if (q.isEmpty()) return true
        return SensitiveDetector.normalizeForMatch(item.text).contains(q)
    }
}

object ExportRules {
    fun exportable(items: List<ClipItem>): List<ClipItem> =
        items.filter { !it.deleted && it.text.isNotEmpty() }

    /** Protects spreadsheet exports against CSV/Sheets formula injection. */
    fun sanitizeFormulaCell(value: String): String {
        if (value.isEmpty()) return value
        val first = value[0]
        return if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            "'$value"
        } else {
            value
        }
    }
}

object PageRules {
    const val DEFAULT_PAGE_SIZE = 20

    fun pageCount(totalItems: Int, pageSize: Int = DEFAULT_PAGE_SIZE): Int {
        if (totalItems <= 0 || pageSize <= 0) return 1
        return (totalItems + pageSize - 1) / pageSize
    }

    fun clampPage(page: Int, totalItems: Int, pageSize: Int = DEFAULT_PAGE_SIZE): Int =
        page.coerceIn(1, pageCount(totalItems, pageSize))

    fun <T> slice(items: List<T>, page: Int, pageSize: Int = DEFAULT_PAGE_SIZE): List<T> {
        if (items.isEmpty() || pageSize <= 0) return emptyList()
        val safePage = clampPage(page, items.size, pageSize)
        val from = (safePage - 1) * pageSize
        val to = minOf(from + pageSize, items.size)
        return items.subList(from, to)
    }
}

object SignalGate {
    const val MAX_TRIES_PER_STAMP = 3

    enum class Signal(val label: String) {
        COPY_BUTTON("Copy button"),
        CLIPBOARD_WINDOW("Clipboard preview"),
        COPIED_TOAST("Copied toast")
    }

    sealed class Decision {
        data object Idle : Decision()
        data object Exhausted : Decision()
        data class Attempt(val reason: String) : Decision()
    }

    fun decide(signal: Signal?, stampChanged: Boolean, exhausted: Boolean): Decision = when {
        signal != null && exhausted -> Decision.Exhausted
        signal != null -> Decision.Attempt(signal.label)
        stampChanged && !exhausted -> Decision.Attempt("Clipboard timestamp changed")
        else -> Decision.Idle
    }

    fun isSameStampRepeat(
        stamp: Long,
        lastStamp: Long,
        text: String,
        lastText: String?
    ): Boolean = stamp > 0L && stamp == lastStamp && text == lastText
}
