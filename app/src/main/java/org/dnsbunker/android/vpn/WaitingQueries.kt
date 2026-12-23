package org.dnsbunker.android.vpn

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.supervisorScope

internal class WaitingQueries(
    private val patienceMillis: Long = 1_000,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    companion object { const val LIMIT = 128 }

    private val waiting = LinkedHashMap<Job, Long>()

    suspend fun <T : Any> ask(query: suspend () -> T): T? = supervisorScope {
        val answer = async(start = CoroutineStart.LAZY) { query() }
        if (!enter(answer)) {
            answer.cancel()
            return@supervisorScope null
        }
        try {
            answer.await()
        } catch (_: CancellationException) {
            ensureActive()
            null
        } finally {
            synchronized(waiting) { waiting.remove(answer) }
        }
    }

    private fun enter(query: Job): Boolean {
        val oldest = synchronized(waiting) {
            val now = nowMillis()
            val first = if (waiting.size < LIMIT) null else waiting.entries.first()
            if (first != null && now - first.value < patienceMillis) return false
            first?.let { waiting.remove(it.key) }
            waiting[query] = now
            first?.key
        }
        oldest?.cancel()
        return true
    }
}
