package org.dnsbunker.android.ui

import org.dnsbunker.android.core.AskingApp
import org.dnsbunker.android.core.BlockedEntry
import org.dnsbunker.android.core.DnsWire.BlockCategory
import org.junit.Assert.*
import org.junit.Test

class ListFiltersTest {
    @Test fun categoryAndSearchApplyTogetherWithoutChangingHistory() {
        val threat = BlockedEntry("one.example", BlockCategory.TIF, 3, 10)
        val tracker = BlockedEntry("two.example", BlockCategory.PRO, 1, 15)
        val entries = listOf(tracker, threat)
        assertEquals(listOf(threat), filterBlocked(entries, " EXAMPLE. ", BlockCategory.TIF))
        assertTrue(filterBlocked(entries, "two", BlockCategory.TIF).isEmpty())
        assertEquals(entries, filterBlocked(entries, "", null))
        val named = tracker.copy(apps = mapOf(AskingApp("Mail") to 1, AskingApp("Browser") to 2))
        assertEquals(listOf(named), filterBlocked(listOf(named, threat), "brow", null))
        assertTrue(filterBlocked(listOf(named, threat), "brow", BlockCategory.TIF).isEmpty())
    }

    @Test fun appsWithTheMostBlockedQueriesComeFirst() {
        val (mail, browser, game) = listOf("Mail", "Browser", "Game").map { AskingApp(it, "test." + it.lowercase()) }
        val entries = listOf(
            BlockedEntry("one.example", BlockCategory.PRO, 4, 30, mapOf(mail to 1, browser to 2)),
            BlockedEntry("two.example", BlockCategory.TIF, 3, 20, mapOf(browser to 3)),
            BlockedEntry("three.example", BlockCategory.APP, 1, 10, mapOf(game to 1)),
            BlockedEntry("four.example", BlockCategory.PRO, 9, 5),
        )
        val apps = blockedApps(entries)
        assertEquals(listOf("Browser" to 5, "Game" to 1, "Mail" to 1), apps.map { it.app.name to it.count })
        assertEquals(listOf("two.example" to 3, "one.example" to 2), apps.first().domains.map { (entry, count) -> entry.domain to count })
    }

    @Test fun currentSelectionControlsFilter() {
        val car = AppItem("test.car", "Android Auto", true)
        val browser = AppItem("test.browser", "Browser", false)
        val apps = listOf(car, browser)
        assertEquals(listOf(car), filterApps(apps, " auto ", setOf(car.pkg), true))
        assertTrue(filterApps(apps, "car", emptySet(), true).isEmpty())
        assertEquals(listOf(browser), filterApps(apps, "", setOf(browser.pkg), true))
        assertEquals(apps, filterApps(apps, "", emptySet(), false))
    }
}
