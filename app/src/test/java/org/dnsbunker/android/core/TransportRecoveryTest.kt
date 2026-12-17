package org.dnsbunker.android.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TransportRecoveryTest {
    private val quic = "DoQ · IP"
    private val https = "DoH/2 · IP"
    private val names = listOf(quic, https)

    @Test fun coldProbeIsRetriedOnlyAfterCooldown() {
        var now = 0L
        val policy = TransportPolicy { now }
        policy.success(quic, Long.MAX_VALUE)
        assertEquals(false, policy.needsProbe(quic))
        now += 60_000
        assertEquals(true, policy.needsProbe(quic))
        policy.success(quic, 35)
        now += 60_000
        assertEquals(false, policy.needsProbe(quic))
        assertEquals(false, policy.needsProbe(https))
    }

    @Test fun coldOnlyProbeDoesNotDisplaceMeasuredRoute() {
        val policy = TransportPolicy { 0L }
        policy.success(https, 45)
        policy.success(quic, Long.MAX_VALUE)
        assertEquals(https, policy.order(names).first())
        policy.success(quic, 20)
        assertEquals(quic, policy.order(names).first())
    }

    @Test fun stalledUntimedRouteYieldsWithoutInventingLatency() {
        var now = 0L
        val policy = TransportPolicy { now }
        policy.success(quic, Long.MAX_VALUE)
        assertEquals(quic, policy.order(names).first())
        policy.slow(quic, 900)
        assertEquals(https, policy.order(names).first())
        assertEquals(0, policy.state(quic).samples)
        assertEquals(Long.MAX_VALUE, policy.state(quic).latency)
        now += 60 * 60_000L
        assertEquals(quic, policy.order(names).first())
    }
}
