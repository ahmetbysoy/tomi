package com.tomi.app.data.local

import android.content.Context
import com.tomi.app.core.util.Hashing
import com.tomi.app.domain.model.CaptureSource
import com.tomi.app.domain.model.ClipItem
import com.tomi.app.domain.model.PrivacyFilter
import com.tomi.app.domain.model.SensitiveKind
import com.tomi.app.domain.rules.ClipClassifier
import com.tomi.app.domain.rules.MutationRules
import com.tomi.app.domain.rules.SensitiveDetector
import com.tomi.app.domain.rules.SignalGate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class CaptureOutcome {
    data class Saved(val item: ClipItem) : CaptureOutcome()
    data class Duplicate(val item: ClipItem) : CaptureOutcome()
    data class Held(val text: String, val kind: SensitiveKind, val source: CaptureSource) : CaptureOutcome()
    data object Empty : CaptureOutcome()
}

class TomiPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("tomi_prefs", Context.MODE_PRIVATE)

    var monitoringEnabled: Boolean
        get() = prefs.getBoolean("monitoring_enabled", false)
        set(value) = prefs.edit().putBoolean("monitoring_enabled", value).apply()

    var tapToCopy: Boolean
        get() = prefs.getBoolean("tap_to_copy", true)
        set(value) = prefs.edit().putBoolean("tap_to_copy", value).apply()

    var privacyCheckEnabled: Boolean
        get() = prefs.getBoolean("privacy_check", true)
        set(value) = prefs.edit().putBoolean("privacy_check", value).apply()

    var warnPassword: Boolean
        get() = prefs.getBoolean("warn_password", true)
        set(value) = prefs.edit().putBoolean("warn_password", value).apply()

    var warnCard: Boolean
        get() = prefs.getBoolean("warn_card", true)
        set(value) = prefs.edit().putBoolean("warn_card", value).apply()

    var warnOtp: Boolean
        get() = prefs.getBoolean("warn_otp", false)
        set(value) = prefs.edit().putBoolean("warn_otp", value).apply()

    var warnSystem: Boolean
        get() = prefs.getBoolean("warn_system", true)
        set(value) = prefs.edit().putBoolean("warn_system", value).apply()

    fun privacyFilter(): PrivacyFilter = if (!privacyCheckEnabled) {
        PrivacyFilter.NONE
    } else {
        PrivacyFilter(
            passwordKeywords = warnPassword,
            cardNumber = warnCard,
            otpCode = warnOtp,
            systemFlag = warnSystem
        )
    }
}

class TomiRepository(
    private val dao: ClipDao,
    private val prefs: TomiPreferences
) {
    private val writeMutex = Mutex()
    private var lastStamp: Long = 0L
    private var lastStampText: String? = null

    val liveClips: Flow<List<ClipItem>> = dao.observeLive().toDomainFlow()

    suspend fun submit(
        text: String,
        source: CaptureSource,
        stampMillis: Long = 0L,
        systemSensitive: Boolean = false
    ): CaptureOutcome = writeMutex.withLock {
        if (text.isBlank()) return@withLock CaptureOutcome.Empty

        if (SignalGate.isSameStampRepeat(stampMillis, lastStamp, text, lastStampText)) {
            val existing = dao.findLiveByText(text)?.toDomain()
            return@withLock if (existing != null) CaptureOutcome.Duplicate(existing) else CaptureOutcome.Empty
        }

        val sensitiveKind = SensitiveDetector.detect(
            text = text,
            filter = prefs.privacyFilter(),
            systemSensitiveFlag = systemSensitive
        )
        if (sensitiveKind != null) {
            return@withLock CaptureOutcome.Held(text, sensitiveKind, source)
        }

        saveUnlocked(text, source, stampMillis, sensitive = false)
    }

    suspend fun saveApproved(
        text: String,
        source: CaptureSource,
        sensitive: Boolean = true
    ): CaptureOutcome = writeMutex.withLock {
        if (text.isBlank()) return@withLock CaptureOutcome.Empty
        saveUnlocked(text, source, stampMillis = 0L, sensitive = sensitive)
    }

    private suspend fun saveUnlocked(
        text: String,
        source: CaptureSource,
        stampMillis: Long,
        sensitive: Boolean
    ): CaptureOutcome {
        val now = System.currentTimeMillis()
        if (stampMillis > 0L) {
            lastStamp = stampMillis
            lastStampText = text
        }
        val existing = dao.findLiveByText(text)?.toDomain()
        if (existing != null) {
            val bumped = existing.copy(
                useCount = existing.useCount + 1,
                updatedAtMillis = MutationRules.bumpedStamp(now, existing.updatedAtMillis),
                source = source,
                sensitive = existing.sensitive || sensitive
            )
            dao.upsert(ClipEntity.fromDomain(bumped))
            return CaptureOutcome.Duplicate(bumped)
        }

        val item = ClipItem(
            id = Hashing.newClipId(now, text),
            text = text,
            kind = ClipClassifier.classify(text),
            source = source,
            createdAtMillis = now,
            updatedAtMillis = now,
            useCount = 1,
            pinned = false,
            deleted = false,
            sensitive = sensitive
        )
        dao.upsert(ClipEntity.fromDomain(item))
        return CaptureOutcome.Saved(item)
    }

    suspend fun markUsed(id: String) = writeMutex.withLock {
        val existing = dao.getById(id)?.toDomain() ?: return@withLock
        if (existing.deleted) return@withLock
        val now = System.currentTimeMillis()
        dao.upsert(
            ClipEntity.fromDomain(
                existing.copy(
                    useCount = existing.useCount + 1,
                    updatedAtMillis = MutationRules.bumpedStamp(now, existing.updatedAtMillis)
                )
            )
        )
    }

    /** Preserves exact whitespace/indentation unless blank, and tombstones merged duplicates. */
    suspend fun updateText(id: String, newText: String): Boolean = writeMutex.withLock {
        if (newText.isBlank()) return@withLock false
        val target = dao.getById(id)?.toDomain() ?: return@withLock false
        if (target.deleted) return@withLock false
        val now = System.currentTimeMillis()

        val duplicate = dao.findLiveByText(newText)?.toDomain()
        if (duplicate != null && duplicate.id != id) {
            val bumped = duplicate.copy(
                useCount = duplicate.useCount + 1,
                updatedAtMillis = MutationRules.bumpedStamp(now, duplicate.updatedAtMillis)
            )
            val tombstone = MutationRules.asTombstone(target, now)
            dao.upsertAll(listOf(ClipEntity.fromDomain(bumped), ClipEntity.fromDomain(tombstone)))
        } else {
            dao.upsert(ClipEntity.fromDomain(MutationRules.applyEdit(target, newText, now)))
        }
        true
    }

    suspend fun setPinned(id: String, pinned: Boolean) = writeMutex.withLock {
        val target = dao.getById(id)?.toDomain() ?: return@withLock
        if (target.deleted) return@withLock
        val now = System.currentTimeMillis()
        dao.upsert(ClipEntity.fromDomain(MutationRules.applyPinned(target, pinned, now)))
    }

    suspend fun delete(id: String): ClipItem? = writeMutex.withLock {
        val target = dao.getById(id)?.toDomain() ?: return@withLock null
        if (target.deleted) return@withLock null
        val now = System.currentTimeMillis()
        dao.upsert(ClipEntity.fromDomain(MutationRules.asTombstone(target, now)))
        target
    }

    suspend fun restore(item: ClipItem) = writeMutex.withLock {
        val current = dao.getById(item.id)?.toDomain()
        val now = System.currentTimeMillis()
        val base = current?.copy(text = item.text, kind = item.kind, sensitive = item.sensitive) ?: item
        dao.upsert(ClipEntity.fromDomain(MutationRules.restore(base, now)))
    }

    suspend fun clearAll() = writeMutex.withLock {
        val live = dao.getAllLive().map { it.toDomain() }
        if (live.isEmpty()) return@withLock
        val now = System.currentTimeMillis()
        lastStamp = 0L
        lastStampText = null
        dao.upsertAll(live.map { ClipEntity.fromDomain(MutationRules.asTombstone(it, now)) })
    }

    suspend fun getAllLive(): List<ClipItem> = dao.getAllLive().map { it.toDomain() }

    suspend fun getAllForSync(): List<ClipItem> = writeMutex.withLock {
        dao.getAllIncludingDeleted().map { it.toDomain() }
    }

    /** Merges incoming vault items atomically using MutationRules.pickNewer (preserves local-only sensitive clips). */
    suspend fun mergeFromSync(incoming: List<ClipItem>) = writeMutex.withLock {
        if (incoming.isEmpty()) return@withLock
        val existingById = dao.getAllIncludingDeleted().associate { it.id to it.toDomain() }
        val updates = ArrayList<ClipEntity>()
        for (remote in incoming) {
            val local = existingById[remote.id]
            val winner = if (local == null) remote else MutationRules.pickNewer(local, remote)
            if (local == null || winner != local) {
                updates.add(ClipEntity.fromDomain(winner))
            }
        }
        if (updates.isNotEmpty()) {
            dao.upsertAll(updates)
        }
    }

    /**
     * Explicit cloud restore: restores every live item from the cloud snapshot back to this phone,
     * overriding local tombstones/deletions (keeps highest timestamp/useCount when already live).
     */
    suspend fun restoreFromSync(incomingLive: List<ClipItem>) = writeMutex.withLock {
        val liveOnly = incomingLive.filter { !it.deleted }
        if (liveOnly.isEmpty()) return@withLock
        val now = System.currentTimeMillis()
        val existingById = dao.getAllIncludingDeleted().associate { it.id to it.toDomain() }
        val updates = ArrayList<ClipEntity>(liveOnly.size)
        for (remote in liveOnly) {
            val local = existingById[remote.id]
            val restored = when {
                local == null -> remote
                local.deleted -> remote.copy(
                    deleted = false,
                    updatedAtMillis = MutationRules.bumpedStamp(now, maxOf(local.updatedAtMillis, remote.updatedAtMillis))
                )
                else -> MutationRules.pickNewer(local, remote).copy(deleted = false)
            }
            if (local == null || restored != local) {
                updates.add(ClipEntity.fromDomain(restored))
            }
        }
        if (updates.isNotEmpty()) {
            dao.upsertAll(updates)
        }
    }
}
