package org.dnsbunker.android.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

class HealthWatch {
    companion object {
        fun interval(active: Boolean, settling: Boolean, interactive: Boolean): Long = when {
            active -> if (interactive) 60_000L else 300_000L
            settling -> 3_000L
            interactive -> 10_000L
            else -> 60_000L
        }

        fun needed(steady: Boolean, interactive: Boolean, answered: Boolean) = !steady || interactive || answered
    }

    private val hints = Channel<Unit>(Channel.CONFLATED)

    fun hint() { hints.trySend(Unit) }

    suspend fun pause(active: Boolean, settling: Boolean, interactive: Boolean): Boolean {
        val total = interval(active, settling, interactive)
        val quiet = minOf(total, if (active) 15_000L else 10_000L)
        hints.tryReceive()
        delay(quiet)
        return total > quiet && withTimeoutOrNull(total - quiet) { hints.receive() } != null
    }
}
