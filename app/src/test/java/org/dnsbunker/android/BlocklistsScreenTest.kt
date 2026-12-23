package org.dnsbunker.android

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.dnsbunker.android.core.*
import org.dnsbunker.android.core.ListServer.Companion.list
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class BlocklistsScreenTest {
    private val server = ListServer { list("! Title: Test list\n||ads.example^\n||tracker.example^\nexample.com\n") }

    @After fun stop() = server.close()

    private fun screen(lang: String, prepare: (DnsSettings) -> DnsSettings = { it }, check: ScreenHarness.() -> Unit) =
        ScreenHarness(lang) { prepare(it.copy(rememberBlocked = true)) }.use { screen ->
            try {
                screen.settle()
                AppState.update { RuntimeSnapshot(status = ProtectionStatus.ACTIVE, underlayAvailable = true, androidValidated = true) }
                screen.check()
            } finally {
                BlockedLog.enabled = false
            }
        }

    private fun ScreenHarness.open() {
        tap(R.string.nav_settings)
        tap(R.string.blocklists_title)
    }

    private fun ScreenHarness.options() = UserSettings(activity).current().blocklists

    private fun ScreenHarness.add(address: String) {
        type(R.string.blocklists_address, address)
        tap(R.string.fallback_add)
    }

    private fun ScreenHarness.awaitRefusal(problem: Int, vararg values: Any) {
        await(activity.getString(problem, *values))
        assertEquals(emptyList<Blocklist>(), Blocklists.state.value.lists)
    }

    private fun SemanticsNode.isDisabled() = config.contains(SemanticsProperties.Disabled)

    private fun tour(lang: String) = screen(lang) {
        open()
        assertNull("nothing to update yet", find(R.string.blocklists_auto))
        capture("lists-empty")
        add("lists.example/pro.txt")
        await("Test list")
        assertEquals("the address is taken over", "", typed(R.string.blocklists_address))
        capture("lists")
        val scroll = nodes().firstNotNullOf { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.ScrollBy)?.action }
        scroll(0f, 9_000f)
        settle()
        capture("lists-end")
        tap(R.string.expert_title)
        capture("lists-expert")
        assertEquals(emptyList<String>(), cutTexts())
        tap(R.string.cancel)
        assertFalse(options().expert)
        tap(R.string.apps_done)
        assertFalse(dialogOpen)
        assertNotNull(find(activity.getString(R.string.blocklists_summary, 1, "2")))
    }

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-night-xxhdpi") fun tourInGerman() = tour("de")
    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-notnight-xxhdpi") fun tourInEnglish() = tour("en")
    @Test @Config(qualifiers = "es-rES-w360dp-h640dp-night-xhdpi") fun tourInSpanish() = tour("es")
    @Test @Config(qualifiers = "fr-rFR-w360dp-h640dp-notnight-xhdpi") fun tourInFrench() = tour("fr")
    @Test @Config(qualifiers = "it-rIT-w390dp-h844dp-notnight-xhdpi") fun tourInItalian() = tour("it")
    @Test @Config(qualifiers = "ru-rRU-w320dp-h568dp-night-xhdpi") fun tourInRussian() = tour("ru")

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-notnight-xhdpi") fun mistakesAreExplained() = screen("de") {
        open()
        assertTrue(requireNotNull(find(R.string.fallback_add)).isDisabled())
        add("http://lists.example/pro.txt")
        awaitRefusal(R.string.blocklist_problem_address)
        assertEquals("the typed address stays for a correction", "http://lists.example/pro.txt", typed(R.string.blocklists_address))
        capture("lists-error")
        type(R.string.blocklists_address, "https://lists.example/pro.txt")
        assertNull("typing clears the message", find(R.string.blocklist_problem_address))
        server.answer = { list("0.0.0.0 example.org") }
        tap(R.string.fallback_add)
        awaitRefusal(R.string.blocklist_problem_format)
        server.answer = { ListServer.status(404) }
        tap(R.string.fallback_add)
        awaitRefusal(R.string.blocklist_problem_unreachable)
        server.answer = { list(ListServer.rules(Blocklists.MAX_RULES + 1)) }
        tap(R.string.fallback_add)
        awaitRefusal(R.string.blocklist_problem_rules, "500.000")
        tap(R.string.apps_done)
        tap(R.string.blocklists_title)
        assertNull("an old message is gone", find(activity.getString(R.string.blocklist_problem_rules, "500.000")))
    }

    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-night-xhdpi") fun aListCanBeRefreshedAndRemoved() = screen("en") {
        open()
        add("lists.example/pro.txt")
        await("Test list")
        server.answer = { ListServer.status(500) }
        click(icon(activity.getString(R.string.blocklists_refresh) + ": Test list"))
        await(activity.getString(R.string.blocklist_problem_unreachable) + " " + activity.getString(R.string.blocklist_kept))
        capture("lists-problem")
        server.answer = { list("! Title: Next list\n||ads.example^") }
        click(icon(activity.getString(R.string.blocklists_refresh) + ": Test list"))
        await("Next list")
        click(icon(activity.getString(R.string.remove) + ": Next list"))
        assertNotNull(find(R.string.blocklists_remove_body))
        capture("lists-remove")
        tap(R.string.cancel)
        assertNotNull(find("Next list"))
        click(icon(activity.getString(R.string.remove) + ": Next list"))
        tap(R.string.remove)
        repeat(100) { if (find("Next list") != null) { Thread.sleep(10); settle() } }
        assertNull(find("Next list"))
        assertEquals(emptyList<Blocklist>(), Blocklists.state.value.lists)
    }

    @Test @Config(qualifiers = "de-rDE-w390dp-h1400dp-notnight-xhdpi") fun updatesFollowTheChosenInterval() = screen("de") {
        open()
        add("lists.example/pro.txt")
        await("Test list")
        val chosen = nodes().filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        assertEquals("12 Stunden", chosen.single().config[SemanticsProperties.Text].single().text)
        tap("3 Tage")
        assertEquals(BlocklistOptions(updateHours = 72), options())
        tap(R.string.blocklists_unmetered)
        assertEquals(BlocklistOptions(updateHours = 72, unmeteredOnly = false), options())
        tap(R.string.blocklists_never)
        assertEquals(Blocklists.NEVER, options().updateHours)
        assertNull("without updates there is nothing to wait for", find(R.string.blocklists_unmetered))
        tap("6 Stunden")
        assertEquals(6, options().updateHours)
    }

    @Test @Config(qualifiers = "de-rDE-w390dp-h1400dp-night-xhdpi") fun theExpertModeNeedsAConfirmation() = screen("de") {
        open()
        tap(R.string.expert_title)
        assertNotNull(find(R.string.expert_question))
        assertFalse(options().expert)
        back()
        assertFalse(options().expert)
        tap(R.string.expert_title)
        confirm(R.string.expert_confirm, seconds = 10)
        assertTrue(options().expert)
        server.answer = { list(ListServer.rules(Blocklists.MAX_RULES + 1)) }
        add("lists.example/huge.txt")
        await("huge.txt")
        assertNull("the expert has no limit to show", find(activity.getString(R.string.blocklists_usage, "500.001", "500.000")))
        assertNotNull(find(R.string.expert_locked))
        capture("lists-locked")
        tap(R.string.expert_title)
        assertTrue("the lists do not fit the limits", options().expert)
        server.answer = { list("||ads.example^") }
        click(icon(activity.getString(R.string.blocklists_refresh) + ": huge.txt"))
        repeat(100) { if (find(R.string.expert_locked) != null) { Thread.sleep(10); settle() } }
        tap(R.string.expert_title)
        assertFalse(options().expert)
    }

    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-notnight-xhdpi") fun manyOwnDomainsKeepTheExpertModeOn() =
        screen("en", { it.copy(blocklists = BlocklistOptions(expert = true), domainRules = DomainRules(List(101) { n -> "d$n.example" }.toSet())) }) {
            open()
            tap(R.string.expert_title)
            assertTrue(options().expert)
            assertNotNull(find(R.string.expert_locked))
        }

    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-night-xhdpi") fun filesArePickedAndReplaced() = screen("en") {
        open()
        fun pick(text: String) {
            val uri = Uri.parse("content://files/${text.hashCode()}")
            shadowOf(activity.contentResolver).registerInputStreamSupplier(uri) { text.byteInputStream() }
            val request = shadowOf(activity).nextStartedActivityForResult
            assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
            shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(uri))
        }
        tap(R.string.blocklists_file)
        pick("! Title: From a file\n||ads.example^")
        await("From a file")
        assertNotNull(find(R.string.blocklists_from_file))
        assertNull("files are never updated", find(R.string.blocklists_auto))
        capture("lists-file")
        click(icon(activity.getString(R.string.blocklists_replace) + ": From a file"))
        pick("! Title: Newer file\n||ads.example^")
        await("Newer file")
        assertEquals(1, Blocklists.state.value.lists.size)
        assertEquals(0, server.requests.size)
    }

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-night-xhdpi") fun aBlockedDomainNamesItsList() = screen("de") {
        open()
        add("lists.example/pro.txt")
        await("Test list")
        tap(R.string.apps_done)
        repeat(3) { BlockedLog.record("www.ads.example", DnsWire.BlockCategory.LIST, app = AskingApp("Browser", "test.browser")) }
        tap(R.string.nav_statistics)
        assertNotNull(find(R.string.category_list))
        tap("www.ads.example")
        assertNotNull(find(activity.getString(R.string.blocked_by_list, "Test list")))
        assertNull("HaGeZi has nothing to do with it", find(R.string.blocked_report))
        capture("list-block")
        tap(R.string.rules_allow)
        assertEquals("DNSBunker itself may answer", DomainRules(setOf("www.ads.example")), UserSettings(activity).current().domainRules)
        assertNull(find(R.string.rules_server_missing))
        capture("list-allowed")
        tap(R.string.rule_remove)
        assertEquals(DomainRules(), UserSettings(activity).current().domainRules)
    }
}
