package com.tomi.app.data.sync

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Strictly event-driven debounced sync scheduler (NO background polling or timers).
 *
 * Fires once after [debounceMs] whenever a new copy/cut is captured. Coalesces rapid
 * bursts into a single GitHub API write and prevents overlapping sync calls.
 */
class AutoVaultSyncScheduler(
    private val scope: CoroutineScope,
    private val shouldSync: (clipIsSensitive: Boolean) -> Boolean,
    private val runSync: suspend () -> SyncResult,
    private val onResult: (SyncResult) -> Unit = {},
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS
) {
    private val syncMutex = Mutex()
    private val lock = Any()
    private var scheduledJob: Job? = null
    private var pendingAfterCurrent = false

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    fun notifyNewClip(sensitive: Boolean = false) {
        if (!shouldSync(sensitive)) return
        synchronized(lock) {
            scheduledJob?.cancel()
            scheduledJob = scope.launch {
                delay(debounceMs)
                executeSingleFlight()
            }
        }
    }

    suspend fun runManual(action: suspend () -> SyncResult): SyncResult {
        synchronized(lock) {
            scheduledJob?.cancel()
            scheduledJob = null
        }
        return syncMutex.withLock {
            _syncing.value = true
            try {
                val res = action()
                onResult(res)
                res
            } finally {
                _syncing.value = false
            }
        }
    }

    private suspend fun executeSingleFlight() {
        val acquired = syncMutex.tryLock()
        if (!acquired) {
            synchronized(lock) { pendingAfterCurrent = true }
            return
        }
        _syncing.value = true
        try {
            var keepGoing = true
            while (keepGoing) {
                val res = runSync()
                onResult(res)
                keepGoing = synchronized(lock) {
                    val again = pendingAfterCurrent
                    pendingAfterCurrent = false
                    again
                }
            }
        } finally {
            _syncing.value = false
            syncMutex.unlock()
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 3_000L
    }
}
