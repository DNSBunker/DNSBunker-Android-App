package org.dnsbunker.android

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import org.dnsbunker.android.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class DomainRulesScreenTest {
    private val domain = "metrics.shop.example.org"
    private val server = "https://dns.example/dns-query"

    private fun screen(lang: String, rules: DomainRules = DomainRules(), expert: Boolean = false, check: ScreenHarness.() -> Unit) =
        ScreenHarness(lang) { it.copy(rememberBlocked = true, domainRules = rules, blocklists = BlocklistOptions(expert = expert)) }.use { screen ->
            try {
                screen.settle()
                AppState.update { RuntimeSnapshot(status = ProtectionStatus.ACTIVE, underlayAvailable = true, androidValidated = true) }
                BlockedLog.record("tracker.example.net", DnsWire.BlockCategory.TIF)
                repeat(3) { BlockedLog.record(domain, DnsWire.BlockCategory.PRO, app = AskingApp("Browser", "test.browser")) }
                screen.settle()
                screen.check()
            } finally {
                BlockedLog.enabled = false
            }
        }

    private fun ScreenHarness.rules() = UserSettings(activity).current().domainRules

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-night-xxhdpi")
    fun aBlockedDomainIsAllowedOnceAServerIsKnown() = screen("de") {
        tap(R.string.activity_title)
        capture("blocked-list")
        tap(domain)
        assertNotNull(find(activity.getString(R.string.blocked_apps, "Browser")))
        capture("blocked-domain")
        tap(R.string.rules_allow)
        assertNotNull(find(domain))
        assertNotNull(find(R.string.rules_server_missing))
        assertEquals(DomainRules(), rules())
        tap(R.string.rules_server_own)
        type(R.string.fallback_add_label, "http://dns.example")
        tap(R.string.fallback_save)
        assertNotNull(find(R.string.fallback_invalid))
        type(R.string.fallback_add_label, server)
        type(R.string.rules_domain, "fritz.box")
        tap(R.string.rules_block)
        assertNotNull(find(R.string.rules_domain_invalid))
        type(R.string.rules_domain, "https://Ads.Example.net/banner")
        tap(R.string.fallback_save)
        assertNotNull(find(R.string.rules_choose))
        tap(R.string.rules_block)
        tap(R.string.rules_subdomains_yes)
        capture("rules")
        tap(R.string.fallback_save)
        assertEquals(DomainRules(setOf(domain), setOf("ads.example.net"), server), rules())

        tap(domain)
        assertNull(find(R.string.rules_allow))
        capture("allowed-domain")
        tap(R.string.rule_remove)
        assertEquals(emptySet<String>(), rules().allowed)
        tap(R.string.rules_allow)
        assertEquals(setOf(domain), rules().allowed)
    }

    @Test @Config(qualifiers = "it-rIT-w390dp-h844dp-notnight-xxhdpi")
    fun theNetworksDnsCanAnswerAllowedDomains() = screen("it") {
        tap(R.string.nav_statistics)
        tap(domain)
        tap(R.string.rules_allow)
        tap(R.string.fallback_mode_system)
        assertNull(find(R.string.rules_server_missing))
        assertNotNull(find(R.string.rules_server_network_body))
        capture("rules-network")
        tap(R.string.fallback_save)
        assertEquals(DomainRules(setOf(domain), server = DomainRules.NETWORK), rules())
        tap("tracker.example.net")
        tap(R.string.rules_allow)
        assertEquals("no further question", setOf(domain, "tracker.example.net"), rules().allowed)
    }

    @Test @Config(qualifiers = "fr-rFR-w390dp-h844dp-notnight-xxhdpi")
    fun aBlockAsksAboutSubdomains() = screen("fr") {
        tap(R.string.nav_settings)
        tap(R.string.rules_title)
        type(R.string.rules_domain, "Example.org")
        tap(R.string.rules_block)
        assertNotNull(find(activity.getString(R.string.rules_subdomains_body, "example.org")))
        capture("rules-subdomains")
        back()
        assertEquals("no answer, no rule", "Example.org", typed(R.string.rules_domain))
        assertNull(find(R.string.rules_blocked))
        tap(R.string.rules_block)
        tap(R.string.rules_subdomains_no)
        assertNotNull(find(R.string.rules_alone))
        type(R.string.rules_domain, "example.net")
        tap(R.string.rules_block)
        tap(R.string.rules_subdomains_yes)
        capture("rules-alone")
        tap(R.string.fallback_save)
        assertEquals(DomainRules(blocked = setOf("example.net"), blockedAlone = setOf("example.org")), rules())
        assertNotNull(find(activity.getString(R.string.rules_summary, 2, 0)))

        tap(R.string.rules_title)
        type(R.string.rules_domain, "example.org")
        tap(R.string.rules_block)
        tap(R.string.rules_subdomains_yes)
        assertNull("the later answer counts", find(R.string.rules_alone))
        click(icon(activity.getString(R.string.rule_remove) + ": example.net"))
        tap(R.string.fallback_save)
        assertEquals(DomainRules(blocked = setOf("example.org")), rules())
    }

    @Test @Config(qualifiers = "en-rUS-w390dp-h1400dp-notnight-xhdpi")
    fun theUserChoosesAnyServerAndNoneIsPreselected() = screen("en", DomainRules(allowed = setOf(domain))) {
        fun chosen() = nodes().filter { it.config.getOrNull(SemanticsProperties.Selected) == true && it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }
            .map { it.config[SemanticsProperties.Text].first().text }
        tap(R.string.nav_settings)
        tap(R.string.rules_title)
        assertEquals(emptyList<String>(), chosen())
        assertNotNull(find(R.string.rules_server_missing))
        capture("rules-servers")
        tap(R.string.cancel)
        for (option in OpenServer.entries) {
            tap(R.string.rules_title)
            tap(option.provider)
            assertEquals(listOf(option.provider), chosen())
            assertNull(find(R.string.rules_server_missing))
            tap(R.string.fallback_save)
            assertEquals(option.spec, rules().server)
        }
        tap(R.string.rules_title)
        tap(OpenServer.entries.last().provider)
        assertEquals("a second tap takes the choice back", emptyList<String>(), chosen())
        tap(R.string.fallback_save)
        assertNull(rules().server)
    }

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-notnight-xhdpi")
    fun onlyTheExpertAddsMoreThanAHundredDomains() {
        val full = DomainRules(blocked = List(DomainRules.LIMIT - 1) { "d$it.example" }.toSet(), blockedAlone = setOf("alone.example"))
        for (expert in listOf(false, true)) screen("de", full, expert) {
            tap(R.string.nav_settings)
            tap(R.string.rules_title)
            type(R.string.rules_domain, "more.example")
            tap(R.string.rules_block)
            tap(R.string.rules_subdomains_no)
            assertEquals(!expert, find(activity.getString(R.string.rules_full, DomainRules.LIMIT)) != null)
            if (!expert) type(R.string.rules_domain, "")
            tap(R.string.fallback_save)
            assertEquals(if (expert) full.block("more.example", subdomains = false) else full, rules())
        }
    }

    @Test @Config(qualifiers = "ru-rRU-w390dp-h844dp-notnight-xxhdpi")
    fun anOwnBlockCanBeLiftedFromTheList() = screen("ru", DomainRules(blocked = setOf("example.org", "example.com"))) {
        BlockedLog.record(domain, DnsWire.BlockCategory.OWN)
        tap(R.string.nav_settings)
        assertNotNull(find(activity.getString(R.string.rules_summary, 2, 0)))
        capture("settings-rules")
        tap(R.string.rules_title)
        assertNotNull(find("example.org"))
        capture("rules")
        tap(R.string.cancel)
        assertEquals(setOf("example.org", "example.com"), rules().blocked)
        tap(R.string.nav_statistics)
        tap(domain)
        assertNull(find(R.string.blocked_report))
        capture("own-block")
        tap(R.string.rule_remove)
        assertEquals(setOf("example.com"), rules().blocked)
    }
}
