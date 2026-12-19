package org.dnsbunker.android.ui

import org.dnsbunker.android.core.AppProxy
import org.dnsbunker.android.core.BlockedEntry
import org.dnsbunker.android.core.DnsWire.BlockCategory
import org.junit.Assert.*
import org.junit.Test

class ListFiltersTest {
    @Test fun categoryAndSearchApplyTogetherWithoutChangingHistory() {
        val threat = BlockedEntry("one.example", BlockCategory.CTI, 3, 10)
        val tracker = BlockedEntry("two.example", BlockCategory.PRO, 1, 15)
        val entries = listOf(tracker, threat)
        assertEquals(listOf(threat), filterBlocked(entries, " EXAMPLE. ", BlockCategory.CTI))
        assertTrue(filterBlocked(entries, "two", BlockCategory.CTI).isEmpty())
        assertEquals(entries, filterBlocked(entries, "", null))
    }

    @Test fun currentSelectionControlsFilterAndAutomaticOrbotExclusionIsHidden() {
        val car = AppItem("test.car", "Android Auto", true)
        val browser = AppItem("test.browser", "Browser", false)
        val tor = AppItem(AppProxy.ORBOT_PACKAGE, "Orbot", false)
        val apps = listOf(car, browser, tor)
        assertEquals(listOf(car), filterApps(apps, " auto ", setOf(car.pkg), true, false))
        assertTrue(filterApps(apps, "car", emptySet(), true, false).isEmpty())
        assertEquals(listOf(browser), filterApps(apps, "", setOf(tor.pkg, browser.pkg), true, true))
        assertEquals(apps, filterApps(apps, "", emptySet(), false, false))
    }
}
