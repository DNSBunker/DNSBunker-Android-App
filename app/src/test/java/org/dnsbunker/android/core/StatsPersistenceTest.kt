package org.dnsbunker.android.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StatsPersistenceTest {
    private val clock = TestCoroutineScheduler()
    private val blank = AdvancedStatsSnapshot(enabled = true)
    private val data = MutableStateFlow(blank)
    private val status = MutableStateFlow(PersistenceStatus.OFF)
    private var mode = StorageMode.OFF
    private var reads = 0
    private var writes = 0
    private var deletes = 0
    private var stored: AdvancedStatsSnapshot? = null
    private var beforeRead = {}
    private var beforeWrite = {}
    private var deletionError = false
    private val backend = StatsBackend(
        read = { reads++; beforeRead(); stored },
        write = { beforeWrite(); writes++; stored = it },
        delete = { check(!deletionError); deletes++; stored = null },
        mark = { mode = it }
    )
    private val controller = StatsPersistence(Any(), data, status, backend, StandardTestDispatcher(clock))

    @Test fun noWritesWithoutBothConsentsAndNewQueriesAreCoalesced() {
        controller.start(StorageMode.OFF)
        controller.changed()
        data.value = AdvancedStatsSnapshot()
        controller.setPersistent(true)
        clock.advanceUntilIdle()
        assertEquals(0, reads + writes + deletes)
        data.value = blank
        controller.setPersistent(true)
        clock.runCurrent()
        assertEquals(StorageMode.ON, mode)
        assertEquals(blank, stored)
        repeat(1000) {
            data.value = data.value.copy(failures = it + 1L)
            controller.changed()
        }
        clock.advanceTimeBy(29_999)
        assertEquals(1, writes)
        clock.advanceUntilIdle()
        assertEquals(2, writes)
        assertEquals(data.value, stored)
    }

    @Test fun recordsDuringRestoreAreMergedExactlyOnce() {
        val prior = AdvancedStatsRow(AdvancedStatsSource.CACHE, null, 2, 1, 10, 8)
        val current = AdvancedStatsRow(AdvancedStatsSource.CACHE, null, 1, 1, 11, 11)
        stored = AdvancedStatsSnapshot(true, 5, 2, listOf(prior))
        beforeRead = { data.value = AdvancedStatsSnapshot(true, 2, 1, listOf(current)) }
        controller.start(StorageMode.ON)
        clock.advanceUntilIdle()
        assertEquals(1, reads)
        assertEquals(1, writes)
        assertEquals(AdvancedStatsSnapshot(true, 7, 3,
            listOf(AdvancedStatsRow(AdvancedStatsSource.CACHE, null, 3, 2, 21, 11))), stored)
        assertEquals(stored, data.value)
    }

    @Test fun resetDuringRestoreAndPendingWriteNeverResurrectOldData() {
        stored = blank.copy(failures = 15)
        beforeRead = { controller.reset() }
        controller.start(StorageMode.ON)
        clock.advanceUntilIdle()
        assertEquals(blank, stored)
        assertEquals(PersistenceStatus.ON, status.value)
        data.value = blank.copy(failures = 19)
        controller.changed()
        clock.runCurrent()
        controller.setPersistent(false)
        assertEquals(StorageMode.ERASE, mode)
        clock.advanceUntilIdle()
        assertNull(stored)
        assertEquals(StorageMode.OFF, mode)
        assertEquals(PersistenceStatus.OFF, status.value)
    }

    @Test fun disablingDuringWriteAndRestartWhileErasingNeverRestoreTheFile() {
        beforeWrite = { controller.setPersistent(false) }
        controller.setPersistent(true)
        clock.advanceUntilIdle()
        assertNull(stored)
        assertEquals(StorageMode.OFF, mode)
        stored = blank.copy(failures = 8)
        controller.start(StorageMode.ERASE)
        clock.advanceUntilIdle()
        assertNull(stored)
        assertEquals(0, reads)
        data.value = AdvancedStatsSnapshot()
        stored = blank
        controller.start(StorageMode.ON)
        clock.advanceUntilIdle()
        assertNull(stored)
        assertEquals(0, reads)
    }

    @Test fun failedStorageSuspendsWritesAndCleanupCanBeRetried() {
        beforeWrite = { error("Unavailable key") }
        controller.setPersistent(true)
        clock.advanceUntilIdle()
        assertEquals(PersistenceStatus.ERROR, status.value)
        assertEquals(StorageMode.ERASE, mode)
        beforeWrite = {}
        controller.changed()
        controller.setPersistent(true)
        clock.advanceUntilIdle()
        assertEquals(0, writes)
        deletionError = true
        controller.setPersistent(false)
        clock.advanceUntilIdle()
        assertEquals(PersistenceStatus.ERROR, status.value)
        deletionError = false
        controller.setPersistent(false)
        clock.advanceUntilIdle()
        assertEquals(PersistenceStatus.OFF, status.value)
        assertEquals(StorageMode.OFF, mode)
    }
}
