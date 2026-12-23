package org.dnsbunker.android.core

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal enum class PersistenceStatus { OFF, ON, BUSY, ERROR }
internal enum class StorageMode { OFF, ON, ERASE }

internal class StatsBackend(
    val read: () -> AdvancedStatsSnapshot?,
    val write: (AdvancedStatsSnapshot) -> Unit,
    val delete: () -> Unit,
    val mark: (StorageMode) -> Unit,
)

internal class StatsPersistence(
    private val lock: Any,
    private val state: MutableStateFlow<AdvancedStatsSnapshot>,
    private val status: MutableStateFlow<PersistenceStatus>,
    private val storage: StatsBackend,
    dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var generation = 0L
    private var wanted = false
    private var scheduled: Job? = null

    fun start(mode: StorageMode) {
        when {
            mode == StorageMode.OFF -> status.value = PersistenceStatus.OFF
            mode == StorageMode.ON && state.value.enabled -> change(true, restore = true)
            else -> change(false)
        }
    }

    fun setPersistent(enabled: Boolean) {
        if (enabled && (!state.value.enabled || status.value != PersistenceStatus.OFF)) return
        if (!enabled && status.value == PersistenceStatus.OFF) return
        change(enabled)
    }

    fun reset() {
        if (status.value != PersistenceStatus.OFF) change(wanted && state.value.enabled)
    }

    fun changed() {
        if (status.value != PersistenceStatus.ON || scheduled != null) return
        val version = generation
        scheduled = scope.launch {
            delay(30_000)
            val snapshot = synchronized(lock) {
                if (version != generation) return@launch
                scheduled = null
                state.value
            }
            try {
                storage.write(snapshot)
            } catch (_: Exception) {
                fail(version)
            }
        }
    }

    private fun change(enable: Boolean, restore: Boolean = false) {
        val version = ++generation
        scheduled?.cancel()
        scheduled = null
        wanted = enable
        status.value = PersistenceStatus.BUSY
        if (!restore) storage.mark(StorageMode.ERASE)
        scope.launch {
            try {
                if (synchronized(lock) { version != generation }) return@launch
                if (!restore) storage.delete()
                val saved = if (restore) storage.read() else null
                val snapshot = synchronized(lock) {
                    if (version != generation) return@launch
                    if (saved != null) state.value = saved.merge(state.value)
                    state.value
                }
                if (enable && snapshot != saved) storage.write(snapshot)
                synchronized(lock) {
                    if (version != generation) return@launch
                    storage.mark(if (enable) StorageMode.ON else StorageMode.OFF)
                    status.value = if (enable) PersistenceStatus.ON else PersistenceStatus.OFF
                    if (enable && snapshot !== state.value) changed()
                }
            } catch (_: Exception) {
                fail(version)
            }
        }
    }

    private fun fail(version: Long) = synchronized(lock) {
        if (generation != version) return@synchronized
        ++generation
        scheduled?.cancel()
        scheduled = null
        wanted = false
        storage.mark(StorageMode.ERASE)
        status.value = PersistenceStatus.ERROR
    }

    private fun AdvancedStatsSnapshot.merge(other: AdvancedStatsSnapshot): AdvancedStatsSnapshot {
        val combined = rows.toMutableList()
        for (incoming in other.rows) {
            val index = combined.indexOfFirst { it.source == incoming.source && it.transport == incoming.transport }
            if (index < 0) combined.add(incoming)
            else {
                val row = combined[index]
                combined[index] = row.copy(
                    queries = row.queries + incoming.queries,
                    blocked = row.blocked + incoming.blocked,
                    totalMillis = row.totalMillis + incoming.totalMillis,
                    maxMillis = maxOf(row.maxMillis, incoming.maxMillis)
                )
            }
        }
        return AdvancedStatsSnapshot(true, failures + other.failures, successful + other.successful, combined)
    }
}
