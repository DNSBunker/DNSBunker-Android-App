package org.dnsbunker.android.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AskingApp(val name: String, val pkg: String? = null)

data class BlockedEntry(
    val domain: String,
    val category: DnsWire.BlockCategory,
    val count: Int,
    val lastSeen: Long,
    val apps: Map<AskingApp, Int> = emptyMap(),
) {
    val appBlocked: Boolean get() = category == DnsWire.BlockCategory.APP
}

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
    fun record(domain: String, category: DnsWire.BlockCategory, now: Long = System.currentTimeMillis(), app: AskingApp? = null) {
        if (!enabled || category == DnsWire.BlockCategory.NONE) return
        val name = domain.trimEnd('.').lowercase(java.util.Locale.ROOT)
        if (name.isEmpty()) return
        val list = history.value
        val old = list.firstOrNull { it.domain == name && it.appBlocked == (category == DnsWire.BlockCategory.APP) }
        val known = old?.apps.orEmpty()
        val apps = if (app == null) known else mapOf(app to (known[app] ?: 0) + 1) + (known - app)
        history.value = buildList(minOf(LIMIT, list.size + 1)) {
            add(BlockedEntry(name, category, (old?.count ?: 0) + 1, now, apps))
            for (entry in list) {
                if (size == LIMIT) break
                if (entry !== old) add(entry)
            }
        }
    }

    @Synchronized
    fun clear() { history.value = emptyList() }
}
