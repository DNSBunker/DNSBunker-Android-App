package org.dnsbunker.android.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class FeatureAuditTest {
    private fun ip(text: String) = InetAddress.getByName(text)

    @Test fun `only public unicast server addresses are accepted`() {
        listOf("185.250.250.61", "2a0a:51c1:a:ea::", "1.1.1.1").forEach { assertTrue(it, DnsEndpoint.usable(ip(it))) }
        listOf("10.0.0.1", "192.168.1.1", "172.16.0.1", "127.0.0.1", "100.64.0.1", "198.18.0.1", "169.254.1.1", "0.0.0.0",
            "224.0.0.1", "fd77:db4b::1", "fe80::1", "::1", "64:ff9b::b9fa:fa3d", "2001:db8::1").forEach {
            assertFalse(it, DnsEndpoint.usable(ip(it)))
        }
        assertNull(DnsEndpoint.literal("dnsbunker.org"))
        assertNull(DnsEndpoint.literal("dead.beef"))
        assertNull(DnsEndpoint.literal("185.61"))
        assertNull(DnsEndpoint.literal("185.250.250.061"))
        assertNull(DnsEndpoint.literal("10.0.0.1"))
        assertEquals("185.250.250.61", DnsEndpoint.literal(" 185.250.250.61 ")?.hostAddress)
    }

    @Test fun `address selection keeps at most two per family and interleaves them`() {
        val picked = DnsEndpoint.select(listOf(ip("1.1.1.1"), ip("1.0.0.1"), ip("9.9.9.9"), ip("2606:4700::1111"), ip("10.0.0.1"), ip("1.1.1.1")))
        assertEquals(listOf("1.1.1.1", "2606:4700:0:0:0:0:0:1111", "1.0.0.1"), picked.map { it.hostAddress })
    }

    @Test fun `server addresses are read back from encrypted A and AAAA answers`() {
        val query = DnsWire.addressQuery("dnsbunker.org", 1)
        assertTrue(DnsWire.validQuery(query))
        assertEquals("dnsbunker.org", DnsWire.firstQuestionName(query).trimEnd('.'))
        val answer = query.copyOf().also { it[2] = 0x81.toByte(); it[3] = 0x80.toByte(); it[7] = 2 } +
            byteArrayOf(0xc0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 185.toByte(), 250.toByte(), 250.toByte(), 61) +
            byteArrayOf(0xc0.toByte(), 12, 0, 28, 0, 1, 0, 0, 0, 60, 0, 16, 0x2a, 0x0a, 0x51, 0xc1.toByte(), 0, 0x0a, 0, 0xea.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        assertEquals(listOf("185.250.250.61", "2a0a:51c1:a:ea:0:0:0:0"), DnsWire.answerAddresses(answer).map { it.hostAddress })
        val nx = answer.copyOf().also { it[3] = 0x83.toByte() }
        assertTrue(DnsWire.answerAddresses(nx).isEmpty())
        assertTrue(DnsWire.answerAddresses(answer.copyOf(answer.size - 3)).isEmpty())
    }

    @Test fun `blocked domain log is opt in, deduplicated and bounded`() {
        BlockedLog.enabled = false
        BlockedLog.record("ads.example.", DnsWire.BlockCategory.PRO)
        assertTrue(BlockedLog.entries.value.isEmpty())
        BlockedLog.enabled = true
        BlockedLog.record("Ads.Example.", DnsWire.BlockCategory.PRO, 1)
        BlockedLog.record("bad.example", DnsWire.BlockCategory.TIF, 2)
        BlockedLog.record("ads.example", DnsWire.BlockCategory.PRO, 3)
        BlockedLog.record("fine.example", DnsWire.BlockCategory.NONE, 4)
        assertEquals(listOf("ads.example" to 2, "bad.example" to 1), BlockedLog.entries.value.map { it.domain to it.count })
        repeat(BlockedLog.LIMIT + 20) { BlockedLog.record("d$it.example", DnsWire.BlockCategory.PRO) }
        assertEquals(BlockedLog.LIMIT, BlockedLog.entries.value.size)
        BlockedLog.enabled = false
        assertTrue(BlockedLog.entries.value.isEmpty())
    }

    @Test fun `server status messages are localised, cleaned and limited`() {
        val json = """{"message":{"en":"Planned maintenance\u0007 tonight","de":"Wartung heute Nacht"}}"""
        assertEquals("Wartung heute Nacht", ServerCheck.message(json, "de"))
        assertEquals("Planned maintenance tonight", ServerCheck.message(json, "fr"))
        assertNull(ServerCheck.message("""{"message":{}}""", "de"))
        assertNull(ServerCheck.message("not json", "de"))
        assertEquals(500, ServerCheck.message("""{"message":{"en":"${"x".repeat(900)}"}}""", "en")?.length)
    }

    @Test fun `router search domains become local only when safe`() {
        assertEquals(listOf("fritz.box", "localdomain"), DnsPrivacyPolicy.networkSuffixes("fritz.box localdomain"))
        assertEquals(listOf("acme.corp"), DnsPrivacyPolicy.networkSuffixes("Acme.CORP."))
        assertTrue(DnsPrivacyPolicy.networkSuffixes("com").isEmpty())
        assertTrue(DnsPrivacyPolicy.networkSuffixes("bad_domain.lan a..lan").isEmpty())
        assertTrue(DnsPrivacyPolicy.networkSuffixes("google.com bank.example Home.Example.com.").isEmpty())
        val zones = DnsPrivacyPolicy.localSuffixes("home.arpa, Corp.Example.", listOf("acme.corp"))
        assertTrue(DnsPrivacyPolicy.isLocal("nas.acme.corp", zones))
        assertTrue(DnsPrivacyPolicy.isLocal("db.corp.example", zones))
        assertTrue(DnsPrivacyPolicy.isLocal("router.fritz.box", zones))
        assertFalse(DnsPrivacyPolicy.isLocal("www.google.com", zones))
        assertTrue(DnsPrivacyPolicy.isLocal("nas.fritz.box"))
        assertTrue(DnsPrivacyPolicy.isLocal("printer.home.example.com", "home.arpa,home.example.com"))
        assertFalse(DnsPrivacyPolicy.isLocal("www.example.com", "home.arpa,home.example.com"))
    }

    @Test fun `fallback servers are parsed strictly`() {
        assertEquals("tls://dns.example", FallbackServer.parse("tls://DNS.example")?.spec)
        assertEquals(FallbackKind.DOQ, FallbackServer.parse("quic://dns.example:8853")?.kind)
        assertEquals(8853, FallbackServer.parse("quic://dns.example:8853")?.port)
        assertEquals("/dns-query", FallbackServer.parse("https://dns.example")?.path)
        assertEquals("/resolve", FallbackServer.parse("h3://dns.example/resolve")?.path)
        assertEquals("[2001:db8::1]", FallbackServer.parse("tls://[2001:db8::1]")?.spec?.removePrefix("tls://"))
        assertEquals("192.168.1.2", FallbackServer.parse("tls://192.168.1.2")?.host)
        listOf("http://dns.example", "udp://9.9.9.9", "https://user@dns.example", "https://dns.example/q?x=1", "tls://dns.example/path",
            "tls://bad_host.example", "tls://dns.example:0", "tls://127.0.0.1", "quic://", "dns.example", "").forEach {
            assertNull(it, FallbackServer.parse(it))
        }
        assertEquals(FallbackMode.KILLSWITCH, FallbackMode.of(null))
        assertEquals(FallbackMode.CUSTOM, FallbackMode.of("custom"))
    }

    @Test fun `carrier and benchmark ranges stay outside comprehensive routes`() {
        fun covered(ip: String): Boolean {
            val b = InetAddress.getByName(ip).address
            return RoutePlan.publicRoutes.any { r -> b.size == r.address.address.size &&
                java.math.BigInteger(1, b).shiftRight(b.size * 8 - r.prefix) == java.math.BigInteger(1, r.address.address).shiftRight(b.size * 8 - r.prefix) }
        }
        listOf("100.64.0.1", "100.127.255.254", "192.0.0.4", "198.18.0.1", "198.19.255.1").forEach { assertFalse(it, covered(it)) }
        listOf("100.128.0.1", "1.1.1.1", "198.20.0.1").forEach { assertTrue(it, covered(it)) }
    }

    @Test fun `server addresses break only after the scheme and before path segments`() {
        assertEquals("h3://\u200Bcloudflare-dns.com\u200B/dns-query", org.dnsbunker.android.ui.breakable("h3://cloudflare-dns.com/dns-query"))
        assertEquals("tls://\u200B1.1.1.1", org.dnsbunker.android.ui.breakable("tls://1.1.1.1"))
    }

    @Test fun proxyFallbackModeReflectsReachableProtocolsWithoutErasingSettings() {
        val servers = listOf("quic://dns.example", "h3://dns.example/dns-query")
        val original = DnsSettings(fallbackMode = FallbackMode.CUSTOM, fallbackServers = servers)
        for (kind in AppProxy.Kind.entries) {
            val proxied = original.copy(proxy = AppProxy(kind, "127.0.0.1", 9050))
            assertEquals(FallbackMode.KILLSWITCH, proxied.effectiveFallbackMode)
            assertEquals(FallbackMode.KILLSWITCH, proxied.copy(fallbackMode = FallbackMode.SYSTEM).effectiveFallbackMode)
            val mixed = proxied.copy(fallbackServers = servers + listOf("tls://dns.example", "tls://dns.example", "https://dns.example"))
            assertEquals(FallbackMode.CUSTOM, mixed.effectiveFallbackMode)
            assertEquals(listOf(FallbackKind.DOT, FallbackKind.DOH), mixed.usableFallbackServers.map { it.kind })
            assertEquals(2, proxied.copy(proxy = null).usableFallbackServers.size)
        }
    }
}
