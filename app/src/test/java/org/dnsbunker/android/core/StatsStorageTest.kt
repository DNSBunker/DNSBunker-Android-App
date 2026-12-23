package org.dnsbunker.android.core

import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import org.junit.Assert.*
import org.junit.Test

class StatsStorageTest {
    private fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun encryptedRoundTripKeepsEveryAggregateAndExactTimingSums() {
        val secret = key()
        val rows = AdvancedStatsSource.entries.map { AdvancedStatsRow(it, null, 2, 1, 15, 8) } +
            AdvancedStats.transports.map { AdvancedStatsRow(AdvancedStatsSource.UPSTREAM, it, 3, 0, 7, 5) }
        val full = AdvancedStatsSnapshot(true, 13, rows.sumOf { it.queries }, rows)
        val encrypted = StatsEnvelope.seal(full, secret)
        assertEquals(StatsEnvelope.MAX_BYTES, encrypted.size)
        assertEquals(full, StatsEnvelope.open(encrypted, secret))
        assertFalse(encrypted.contentEquals(StatsEnvelope.seal(full, secret)))
        val empty = AdvancedStatsSnapshot(true)
        assertEquals(empty, StatsEnvelope.open(StatsEnvelope.seal(empty, secret), secret))
    }

    @Test fun filesFromOlderVersionsKeepTheirMeaning() {
        val secret = key()
        val sources = listOf(AdvancedStatsSource.CACHE, AdvancedStatsSource.FALLBACK, AdvancedStatsSource.ROUTER, AdvancedStatsSource.UPSTREAM).map { it to null } +
            listOf("DoH/2", "DoT", "DoH/3", "DoQ").flatMap { protocol -> listOf("SNI", "IP").map { AdvancedStatsSource.UPSTREAM to "$protocol · $it" } }
        val data = ByteBuffer.allocate(18 + sources.size * 33).put(1).putLong(0).putLong(sources.size.toLong()).put(sources.size.toByte())
        for (slot in sources.indices) data.put(slot.toByte()).putLong(1).putLong(0).putLong(5).putLong(5)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        cipher.updateAAD("org.dnsbunker.android.advanced-stats".toByteArray())
        val restored = StatsEnvelope.open(cipher.iv + cipher.doFinal(data.array()), secret)
        assertEquals(sources, restored.rows.map { it.source to it.transport })
    }

    @Test fun corruptTruncatedOrForeignSnapshotsCannotBeRestored() {
        val secret = key()
        val encrypted = StatsEnvelope.seal(AdvancedStatsSnapshot(true, failures = 23), secret)
        assertThrows(GeneralSecurityException::class.java) { StatsEnvelope.open(encrypted, key()) }
        for (index in listOf(0, 12, encrypted.lastIndex)) {
            val damaged = encrypted.copyOf()
            damaged[index] = (damaged[index].toInt() xor 1).toByte()
            assertThrows(GeneralSecurityException::class.java) { StatsEnvelope.open(damaged, secret) }
        }
        for (size in listOf(0, encrypted.lastIndex, StatsEnvelope.MAX_BYTES + 1)) {
            assertThrows(IllegalArgumentException::class.java) { StatsEnvelope.open(encrypted.copyOf(size), secret) }
        }
    }

    @Test fun disabledInconsistentAndUnrecognizedStatisticsCannotBeWritten() {
        val secret = key()
        val row = AdvancedStatsRow(AdvancedStatsSource.UPSTREAM, "DoQ · IP", 1, 1, 4, 4)
        val valid = AdvancedStatsSnapshot(true, 0, 1, listOf(row))
        for (snapshot in listOf(
            valid.copy(enabled = false), valid.copy(failures = -1), valid.copy(successful = 2),
            valid.copy(successful = 2, rows = listOf(row, row)),
            valid.copy(rows = listOf(row.copy(transport = "sensitive.example"))),
            valid.copy(rows = listOf(row.copy(source = AdvancedStatsSource.ROUTER))),
            valid.copy(rows = listOf(row.copy(blocked = 2))),
            valid.copy(rows = listOf(row.copy(maxMillis = 3))),
        )) assertThrows(IllegalArgumentException::class.java) { StatsEnvelope.seal(snapshot, secret) }
    }
}
