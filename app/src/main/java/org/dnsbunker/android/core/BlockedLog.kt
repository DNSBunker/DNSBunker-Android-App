package org.dnsbunker.android.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BlockedEntry(val domain: String, val category: DnsWire.BlockCategory, val count: Int, val lastSeen: Long)

object BlockedLog {
    const val LIMIT = 200
    private val history = MutableStateFlow<List<BlockedEntry>>(emptyList())
    val entries = history.asStateFlow()

    @Volatile
    @set:Synchronized
    var enabled = false
        set(value) {
            field = value
            if (!value) clear()
        }

    @Synchronized
    fun record(domain: String, category: DnsWire.BlockCategory, now: Long = System.currentTimeMillis()) {
        if (!enabled || category == DnsWire.BlockCategory.NONE) return
        val name = domain.trimEnd('.').lowercase(java.util.Locale.ROOT)
        if (name.isEmpty()) return
        val list = history.value
        val old = list.firstOrNull { it.domain == name }
        history.value = buildList(minOf(LIMIT, list.size + 1)) {
            add(BlockedEntry(name, category, (old?.count ?: 0) + 1, now))
            for (entry in list) {
                if (size == LIMIT) break
                if (entry !== old) add(entry)
            }
        }
    }

    @Synchronized
    fun clear() { history.value = emptyList() }
}
