package org.dnsbunker.android.core

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BlockedLogTest {
    @Before fun start() {
        BlockedLog.clear()
        BlockedLog.enabled = true
    }

    @After fun stop() {
        BlockedLog.enabled = false
    }

    @Test fun concurrentWritersPreserveCounts() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = List(4) {
                pool.submit { repeat(100) { BlockedLog.record("ad.example", DnsWire.BlockCategory.PRO) } }
            }
            tasks.forEach { it.get(5, TimeUnit.SECONDS) }
            assertEquals(400, BlockedLog.entries.value.single().count)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun disablingDuringWritesLeavesNoHistory() {
        val pool = Executors.newFixedThreadPool(4)
        val started = CountDownLatch(4)
        try {
            val tasks = List(4) { writer ->
                pool.submit {
                    BlockedLog.record("first$writer.example", DnsWire.BlockCategory.TIF)
                    started.countDown()
                    repeat(500) { BlockedLog.record("$writer-$it.example", DnsWire.BlockCategory.PRO) }
                }
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            BlockedLog.enabled = false
            tasks.forEach { it.get(5, TimeUnit.SECONDS) }
            assertTrue(BlockedLog.entries.value.isEmpty())
            BlockedLog.enabled = true
            BlockedLog.record("new.example", DnsWire.BlockCategory.PRO)
            assertEquals("new.example", BlockedLog.entries.value.single().domain)
        } finally {
            pool.shutdownNow()
        }
    }
}
