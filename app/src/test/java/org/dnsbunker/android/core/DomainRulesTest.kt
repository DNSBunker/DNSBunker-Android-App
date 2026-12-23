package org.dnsbunker.android.core

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class DomainRulesTest {
    @Test fun aRuleCoversSubdomainsAndTheClosestOneWins() {
        val rules = DomainRules(allowed = setOf("cdn.example.org"), blocked = setOf("example.org", "ads.cdn.example.org"))
        assertEquals(DomainRules.Rule("example.org", false), rules.find("example.org"))
        assertEquals(DomainRules.Rule("example.org", false), rules.find("www.example.org"))
        assertEquals(DomainRules.Rule("cdn.example.org", true), rules.find("img.cdn.example.org"))
        assertEquals(DomainRules.Rule("ads.cdn.example.org", false), rules.find("ads.cdn.example.org"))
        for (name in listOf("notexample.org", "org", "")) assertNull(name, rules.find(name))
        assertNull(DomainRules().find("example.org"))
    }

    @Test fun aDomainIsOnOneListOnly() {
        val empty = DomainRules(server = "tls://dns.example")
        val blocked = empty.allow("example.org").block("example.org")
        assertEquals(empty.copy(blocked = setOf("example.org")), blocked)
        assertEquals(empty.copy(allowed = setOf("example.org")), blocked.allow("example.org"))
        assertEquals(empty, blocked.remove("example.org"))
    }

    @Test fun aBlockWithoutSubdomainsCoversOneName() {
        val rules = DomainRules(allowed = setOf("example.net")).block("example.org", subdomains = false).block("www.example.net", subdomains = false)
        assertEquals(DomainRules.Rule("example.org", false), rules.find("example.org"))
        assertNull(rules.find("www.example.org"))
        assertEquals(DomainRules.Rule("www.example.net", false), rules.find("www.example.net"))
        for (name in listOf("example.net", "a.www.example.net")) assertEquals(DomainRules.Rule("example.net", true), rules.find(name))
        assertEquals(DomainRules(allowed = setOf("example.net"), blockedAlone = setOf("example.org", "www.example.net")), rules)
        assertEquals(2, rules.blocks)
        assertEquals("one domain has one rule", DomainRules(blocked = setOf("example.org")), DomainRules().block("example.org", false).block("example.org"))
        assertEquals(DomainRules(blockedAlone = setOf("example.org")), DomainRules().block("example.org").block("example.org", false))
        assertEquals(DomainRules(allowed = setOf("example.org")), DomainRules().block("example.org", false).allow("example.org"))
        assertEquals(DomainRules(), DomainRules().block("example.org", false).remove("example.org"))
        val many = List(DomainRules.LIMIT) { "d$it.example" }.toSet()
        assertTrue(DomainRules(allowed = many, blocked = many - "d0.example", blockedAlone = setOf("d0.example")).withinLimits)
        assertFalse(DomainRules(blocked = many, blockedAlone = setOf("more.example")).withinLimits)
    }

    @Test fun pastedAddressesBecomePlainDomains() {
        for ((input, expected) in listOf(
            " Example.ORG. " to "example.org",
            "https://user@www.example.org:8443/path?x=1#top" to "www.example.org",
            "*.example.org" to "example.org",
            "example.org:53" to "example.org",
            "_dmarc.example.org" to "_dmarc.example.org",
            "BÜCHER.example" to "xn--bcher-kva.example",
        )) assertEquals(input, expected, DomainRules.normalize(input))
    }

    @Test fun addressesLocalNamesAndBrokenInputAreRefused() {
        for (input in listOf("", " ", "-", "example", "https://", "192.0.2.1", "2001:db8::1", "[2001:db8::1]:443", "nas.fritz.box", "printer.local",
            "a..example", "exa mple.org", "a".repeat(64) + ".example", "abcd.".repeat(60) + "example")) assertNull(input, DomainRules.normalize(input))
    }

    @Test fun rulesSurviveARestartAndAnInvalidServerIsDropped() {
        val context = RuntimeEnvironment.getApplication()
        val rules = DomainRules(setOf("allowed.example"), setOf("blocked.example", "other.example"), "https://dns.example/dns-query", setOf("alone.example"))
        for (next in listOf(rules.copy(server = DomainRules.NETWORK), rules)) {
            UserSettings(context).update { it.copy(domainRules = next) }
            assertEquals(next, UserSettings(context).current().domainRules)
        }
        val restored = UserSettings(context)
        assertEquals("dns.example", restored.current().exceptionServer?.host)
        restored.update { it.copy(domainRules = rules.copy(server = "http://dns.example")) }
        assertEquals(rules.copy(server = null), UserSettings(context).current().domainRules)
    }

    @Test fun behindAProxyOnlyServersOverTcpAreUsed() {
        val direct = DnsSettings(domainRules = DomainRules(server = "quic://dns.example"))
        val proxied = direct.copy(proxy = AppProxy(AppProxy.Kind.SOCKS5, "127.0.0.1", 1080))
        assertNotNull(direct.exceptionServer)
        assertNull(proxied.exceptionServer)
        assertNotNull(proxied.copy(domainRules = DomainRules(server = "tls://dns.example")).exceptionServer)
        val network = direct.copy(domainRules = DomainRules(server = DomainRules.NETWORK))
        assertNull(network.exceptionServer)
        assertTrue(network.exceptionsUseNetwork && network.answersExceptions)
        val hidden = network.copy(proxy = proxied.proxy)
        assertFalse(hidden.exceptionsUseNetwork || hidden.answersExceptions)
    }
}
