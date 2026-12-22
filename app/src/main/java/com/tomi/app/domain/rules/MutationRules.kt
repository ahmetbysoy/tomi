package com.tomi.app.domain.rules

import com.tomi.app.domain.model.ClipItem

/** Pure mutation, tombstone, and conflict-resolution rules. */
object MutationRules {

    /** Guarantees strictly monotonic timestamps even if the device clock stepped backward. */
    fun bumpedStamp(nowMillis: Long, currentStampMillis: Long): Long =
        maxOf(nowMillis, currentStampMillis + 1L)

    fun applyEdit(item: ClipItem, newText: String, nowMillis: Long): ClipItem =
        item.copy(
            text = newText,
            kind = ClipClassifier.classify(newText),
            updatedAtMillis = bumpedStamp(nowMillis, item.updatedAtMillis)
        )

    fun applyPinned(item: ClipItem, pinned: Boolean, nowMillis: Long): ClipItem =
        item.copy(
            pinned = pinned,
            updatedAtMillis = bumpedStamp(nowMillis, item.updatedAtMillis)
        )

    fun asTombstone(item: ClipItem, nowMillis: Long): ClipItem =
        if (item.deleted) {
            if (item.text.isEmpty()) item else item.copy(text = "")
        } else {
            item.copy(
                deleted = true,
                text = "",
                pinned = false,
                updatedAtMillis = bumpedStamp(nowMillis, item.updatedAtMillis)
            )
        }

    fun restore(item: ClipItem, nowMillis: Long): ClipItem =
        item.copy(
            deleted = false,
            updatedAtMillis = bumpedStamp(nowMillis, item.updatedAtMillis)
        )

    /**
     * Deterministic conflict winner:
     * 1) Higher updatedAtMillis wins.
     * 2) Higher useCount wins.
     * 3) Tombstone (deleted=true) wins ties so deletes never resurrect.
     * 4) Pinned=true wins remaining ties.
     */
    fun pickNewer(local: ClipItem, remote: ClipItem): ClipItem = when {
        remote.updatedAtMillis > local.updatedAtMillis -> remote
        remote.updatedAtMillis < local.updatedAtMillis -> local
        remote.useCount > local.useCount -> remote
        local.useCount > remote.useCount -> local
        remote.deleted != local.deleted -> if (remote.deleted) remote else local
        remote.pinned != local.pinned -> if (remote.pinned) remote else local
        else -> local
    }
}
