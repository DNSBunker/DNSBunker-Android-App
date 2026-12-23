package org.dnsbunker.android.core

object TransportMemory {
    private val slots = java.util.concurrent.ConcurrentHashMap<String, MutableMap<String, TransportPolicy.Health>>()
    fun slot(key: String?): MutableMap<String, TransportPolicy.Health>? =
        key?.let { slots.getOrPut(it) { java.util.Collections.synchronizedMap(mutableMapOf()) } }
    fun clear() = slots.clear()
}

class TransportPolicy(
    private val memory: MutableMap<String, Health>? = null,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private companion object {
        val BLOCKED_QUIC_PAUSES = longArrayOf(4_000, 8_000, 60_000, 4 * 60_000, 15 * 60_000, 30 * 60_000)
    }
    data class Health(
        val ready: Boolean = false, val failures: Int = 0, val retryAt: Long = 0, val latency: Long = Long.MAX_VALUE,
        val average: Double = 0.0, val samples: Int = 0, val failureRate: Double = 0.0, val updatedAt: Long = 0,
    )
    private fun decayed(health: Health): Double {
        val age = (nowMillis() - health.updatedAt).coerceAtLeast(0)
        return health.failureRate * Math.pow(0.5, age / 300_000.0)
    }
    private val states = mutableMapOf<String, Health>().apply {
        memory?.let { saved -> synchronized(saved) { for ((name, health) in saved) put(name, health.copy(retryAt = 0, failures = 0)) } }
    }
    private fun store(name: String, health: Health) { states[name] = health; memory?.put(name, health) }
    @Synchronized fun success(name: String, latency: Long) {
        val old = states[name] ?: Health()
        val measured = latency.takeIf { it in 0 until Long.MAX_VALUE }
        val average = when { measured == null -> old.average; old.samples == 0 -> measured.toDouble(); else -> old.average * 0.7 + measured * 0.3 }
        store(name, Health(true, 0, 0, measured ?: old.latency, average, old.samples + if (measured == null) 0 else 1, decayed(old) * 0.8, nowMillis()))
    }
    @Synchronized fun slow(name: String, elapsed: Long) {
        val old = states[name] ?: Health()
        val average = if (old.samples == 0) old.average else old.average * 0.7 + elapsed * 0.3
        store(name, old.copy(average = average, failureRate = decayed(old) * 0.8 + 0.1, updatedAt = nowMillis()))
    }
    @Synchronized fun failure(name: String) {
        val old = states[name] ?: Health()
        val failures = (old.failures + 1).coerceAtMost(6)
        store(name, old.copy(ready = false, failures = failures, retryAt = nowMillis() + pause(name, failures),
            failureRate = decayed(old) * 0.8 + 0.2, updatedAt = nowMillis()))
    }
    private fun pause(name: String, failures: Int): Long =
        if (quic(name) && states.any { (other, health) -> !quic(other) && health.ready }) BLOCKED_QUIC_PAUSES[failures - 1]
        else (2_000L shl failures).coerceAtMost(60_000)
    @Synchronized fun state(name: String) = states[name] ?: Health()
    @Synchronized fun canTry(name: String) = nowMillis() >= (states[name]?.retryAt ?: 0)
    @Synchronized fun needsProbe(name: String): Boolean {
        if (!quic(name) || !canTry(name)) return false
        val health = state(name)
        return !health.ready || (health.samples == 0 && nowMillis() - health.updatedAt >= 60_000)
    }
    private fun quic(name: String) = name.startsWith("DoQ") || name.startsWith("DoH/3")
    @Synchronized fun order(names: List<String>): List<String> {
        val usable = names.filter { canTry(it) && (!quic(it) || state(it).ready) }
        if (usable.isNotEmpty()) {
            val ranked = usable.sortedWith(compareBy<String>({ score(it) }, { staticRank(it) }))
            if (quic(ranked.first()) && ranked.size > 2 && quic(ranked[1])) {
                val tcp = ranked.firstOrNull { it.startsWith("DoH/2") } ?: ranked.firstOrNull { !quic(it) }
                if (tcp != null) return listOf(ranked.first(), tcp) + ranked.drop(1).filterNot { it == tcp }
            }
            return ranked
        }
        return names.filterNot(::quic).sortedBy { state(it).retryAt }.take(2)
    }
    @Synchronized fun paused(names: List<String>, tried: List<String>): List<String> =
        names.filterNot { it in tried || quic(it) }.sortedBy { state(it).retryAt }
    @Synchronized fun hedgeDelay(name: String): Long {
        val health = state(name)
        if (health.samples == 0) return 700
        return (health.average * 2.5 + 40).toLong().coerceIn(200, 1200)
    }
    private fun score(name: String): Double {
        val health = state(name)
        return when {
            health.samples > 0 -> health.average + decayed(health) * 600 - if (quic(name)) 5 else 0
            else -> 10_000.0 + staticRank(name) + decayed(health) * 600
        }
    }
    private fun staticRank(name: String) = when {
        name.startsWith("DoH/3") -> 0
        name.startsWith("DoQ") -> 1
        name == "DoH/2 · IP" -> 2
        name.startsWith("DoH/2") -> 3
        else -> 4
    }
}

data class UnderlayCandidate(val id: Long, val wifi: Boolean, val validated: Boolean,
    val captive: Boolean, val internet: Boolean, val unrestricted: Boolean, val vpn: Boolean = false)
object UnderlayPolicy {
    fun choose(candidates: List<UnderlayCandidate>, current: Long? = null): Long? {
        val usable = candidates.filter { it.internet && it.unrestricted && !it.vpn }
        val open = usable.filterNot { it.captive }
        val pool = open.filter { it.validated }.ifEmpty { open }
        return pool.firstOrNull { it.wifi && it.validated }?.id
            ?: pool.firstOrNull { it.id == current }?.id
            ?: pool.firstOrNull { it.wifi }?.id
            ?: pool.firstOrNull()?.id
            ?: usable.firstOrNull { it.captive }?.id
    }
}
