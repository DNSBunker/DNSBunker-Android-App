package org.dnsbunker.android.core

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.dnsbunker.android.vpn.DnsVpnService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class TransportSelectionTest {
    private class Fake(override val name: String) : DnsTransport {
        var calls = 0
        override suspend fun query(message: ByteArray): ByteArray {
            calls++
            val answer = DnsWire.servfail(message).apply { this[3] = 0x80.toByte(); this[7] = 1 }
            return answer + byteArrayOf(-64, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 93, -72, -40, 34)
        }
    }

    @Test fun defaultsAndNetworkConstraints() {
        val all = TransportSelection()
        for (protocol in listOf("DoH/2", "DoH/3", "DoQ", "DoT")) {
            for (identity in listOf("IP", "SNI")) {
                assertTrue(all.allows(protocol, identity))
                val tcp = protocol == "DoH/2" || protocol == "DoT"
                val single = TransportSelection(setOf(protocol), setOf(identity))
                assertEquals(tcp, single.compatible(proxied = true))
                assertEquals(tcp, single.compatible(proxied = false, quicAvailable = false))
                assertTrue(single.compatible(proxied = false))
            }
        }
        assertFalse(TransportSelection(emptySet()).compatible(false))
        assertFalse(TransportSelection(identities = emptySet()).compatible(false))
        assertFalse(TransportSelection(setOf("unknown")).compatible(false))
        assertFalse(TransportSelection(identities = setOf("unknown")).compatible(false))
    }

    @Test fun productionClientConstructsOnlyPermittedPaths() {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        try {
            val network = ShadowNetwork.newInstance(59)
            val selection = TransportSelection(setOf("DoH/3", "DoQ", "DoT"), setOf("SNI"))
            val proxy = AppProxy(AppProxy.Kind.ORBOT, "127.0.0.1", 9050)
            DnsClient(controller.get(), network, DnsSettings(proxy = proxy, transportSelection = selection)).use {
                assertEquals(listOf("DoT · SNI"), it.transportNames())
            }
            val https = TransportSelection(setOf("DoH/2"), setOf("IP"))
            DnsClient(controller.get(), network, DnsSettings(transportSelection = https)).use {
                assertEquals(listOf("DoH/2 · IP"), it.transportNames())
            }
        } finally {
            controller.destroy()
        }
    }

    @Test fun quicOnlyClientCanStartBeforeBackgroundWarmup() = runBlocking {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        try {
            val settings = DnsSettings(transportSelection = TransportSelection(setOf("DoQ"), setOf("IP")))
            val allowed = Fake("DoQ · IP")
            val disabled = listOf(Fake("DoQ · SNI"), Fake("DoH/2 · IP"), Fake("DoT · IP"))
            DnsClient(controller.get(), null, settings, transportOverride = disabled + allowed).use { client ->
                assertTrue(client.probe())
                assertEquals(1, allowed.calls)
                for (other in disabled) {
                    assertFalse(client.probeTransport(other.name))
                    assertEquals(0, other.calls)
                }
            }
        } finally {
            controller.destroy()
        }
    }

    @Test fun incompatibleSelectionCannotActivateFallbackOrBypassProxy() = runBlocking {
        val controller = Robolectric.buildService(DnsVpnService::class.java).create()
        try {
            val settings = DnsSettings(
                transportSelection = TransportSelection(setOf("DoQ")),
                proxy = AppProxy(AppProxy.Kind.HTTP, "127.0.0.1", 8080),
                fallbackMode = FallbackMode.CUSTOM,
                fallbackServers = listOf("tls://dns.example"),
            )
            val fake = Fake("DoQ · IP")
            DnsClient(controller.get(), ShadowNetwork.newInstance(60), settings, transportOverride = listOf(fake)).use { client ->
                assertTrue(client.transportNames().isEmpty())
                assertFalse(client.probe())
                val error = runCatching { client.resolve(DnsWire.healthQuery()) }.exceptionOrNull()
                assertTrue(error is IOException)
                assertEquals("No compatible DNS transport", error?.message)
                assertEquals(0, fake.calls)
            }
        } finally {
            controller.destroy()
        }
    }
}
