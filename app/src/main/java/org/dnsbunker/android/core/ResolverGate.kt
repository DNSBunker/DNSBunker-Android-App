package org.dnsbunker.android.core

import android.os.SystemClock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

class ResolverGate(private val nowMillis: () -> Long = { SystemClock.elapsedRealtime() }) {
    companion object { const val WAIT_MS = 2_500L }

    private val changes = MutableStateFlow(0L)
    @Volatile private var deadline = 0L

    fun expect() { deadline = nowMillis() + WAIT_MS }
    fun changed() = changes.update { it + 1 }

    suspend fun <T : Any, R : Any> ask(current: () -> T?, query: suspend (T) -> R): R? {
        val started = nowMillis()
        do {
            val target = await(current) ?: return null
            try {
                val answer = query(target)
                if (target === current()) return answer
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                if (target === current()) return null
            }
        } while (nowMillis() - started < WAIT_MS)
        return null
    }

    private suspend fun <T : Any> await(current: () -> T?): T? {
        current()?.let { return it }
        val left = deadline - nowMillis()
        if (left <= 0) return null
        return withTimeoutOrNull(left) { changes.mapNotNull { current() }.first() }
    }
}
