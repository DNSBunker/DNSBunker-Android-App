package org.dnsbunker.android.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AdvancedStatsSource { UPSTREAM, CACHE, FALLBACK, ROUTER, RULES }

data class AdvancedStatsRow(
    val source: AdvancedStatsSource,
    val transport: String?,
    val queries: Long = 0,
    val blocked: Long = 0,
    internal val totalMillis: Long = 0,
    val maxMillis: Long = 0,
) {
    val averageMillis: Long get() = if (queries == 0L) 0 else totalMillis / queries

    internal fun add(millis: Long, isBlocked: Boolean) = copy(
        queries = queries + 1,
        blocked = blocked + if (isBlocked) 1 else 0,
        totalMillis = totalMillis + millis,
        maxMillis = maxOf(maxMillis, millis),
    )
}

data class AdvancedStatsSnapshot(
    val enabled: Boolean = false,
    val failures: Long = 0,
    val successful: Long = 0,
    val rows: List<AdvancedStatsRow> = emptyList(),
)

object AdvancedStats {
    private val state = MutableStateFlow(AdvancedStatsSnapshot())
    val snapshot = state.asStateFlow()
    private val status = MutableStateFlow(PersistenceStatus.OFF)
    internal val persistence = status.asStateFlow()
    private var storage: StatsPersistence? = null
    internal val transports = setOf(
        "DoH/2 · SNI", "DoH/2 · IP", "DoT · SNI", "DoT · IP",
        "DoH/3 · SNI", "DoH/3 · IP", "DoQ · SNI", "DoQ · IP",
    )

    @Synchronized internal fun initialize(enabled: Boolean, mode: StorageMode, backend: StatsBackend) {
        state.value = AdvancedStatsSnapshot(enabled)
        storage = StatsPersistence(this, state, status, backend).also { it.start(mode) }
    }

    @Synchronized internal fun setPersistent(enabled: Boolean) {
        storage?.setPersistent(enabled)
    }

    @Synchronized fun setEnabled(enabled: Boolean) {
        if (state.value.enabled == enabled) return
        state.value = AdvancedStatsSnapshot(enabled)
        if (!enabled) storage?.setPersistent(false)
    }

    @Synchronized fun reset() {
        state.value = AdvancedStatsSnapshot(state.value.enabled)
        storage?.reset()
    }

    internal fun record(source: AdvancedStatsSource, transport: String?, elapsedMillis: Long, blocked: Boolean) {
        if (!state.value.enabled) return
        synchronized(this) {
            val current = state.value
            if (!current.enabled) return
            val name = transport?.takeIf { source == AdvancedStatsSource.UPSTREAM && it in transports }
            val index = current.rows.indexOfFirst { it.source == source && it.transport == name }
            val row = current.rows.getOrNull(index) ?: AdvancedStatsRow(source, name)
            val updated = row.add(elapsedMillis.coerceAtLeast(0), blocked)
            val rows = current.rows.toMutableList()
            if (index < 0) rows.add(updated) else rows[index] = updated
            state.value = current.copy(successful = current.successful + 1, rows = rows)
            storage?.changed()
        }
    }

    internal fun recordFailure() {
        if (!state.value.enabled) return
        synchronized(this) {
            val current = state.value
            if (!current.enabled) return
            state.value = current.copy(failures = current.failures + 1)
            storage?.changed()
        }
    }
}
