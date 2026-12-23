package org.dnsbunker.android.core

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.dnsbunker.android.vpn.DnsVpnService

@RunWith(RobolectricTestRunner::class) @Config(sdk=[29])
class FallbackAuditTest {
 private fun answer(q:ByteArray):ByteArray {
  val a=DnsWire.servfail(q).apply{this[3]=0x80.toByte();this[7]=1}
  return a+byteArrayOf(0xc0.toByte(),12,0,1,0,1,0,0,0,60,0,4,93,184.toByte(),216.toByte(),34)
 }
 private class Fake(override val name:String,val result:suspend(ByteArray)->ByteArray):DnsTransport {
  var calls=0;var closed=false
  override suspend fun query(message:ByteArray):ByteArray{calls++;return result(message)}
  override fun close(){closed=true}
 }
 @Test fun `UDP blocked after successful QUIC warmup falls back to verified HTTPS only`() = runBlocking {
  val controller=Robolectric.buildService(DnsVpnService::class.java).create();var blocked=false
  val quic=Fake("DoH/3 · IP"){if(blocked)throw java.io.IOException("UDP blocked")else answer(it)}
  val https=Fake("DoH/2 · IP"){answer(it)}
  val client=DnsClient(controller.get(),null,DnsSettings(),transportOverride=listOf(quic,https))
  try {
   assertTrue(client.probeTransport(quic.name));blocked=true
   val q=DnsWire.healthQuery();assertTrue(DnsWire.healthyResponse(q,client.resolve(q,false)))
   assertEquals(https.name,client.lastTransport);val calls=quic.calls
   client.resolve(q,false);assertEquals(calls,quic.calls)
  }finally{client.close();controller.destroy()}
  assertTrue(quic.closed&&https.closed)
 }
 @Test fun `a stalled QUIC path races HTTPS before another UDP transport`() {
  val policy = TransportPolicy()
  val names = listOf("DoQ · IP", "DoH/3 · SNI", "DoH/2 · IP", "DoH/2 · SNI", "DoT · IP")
  names.forEachIndexed { index, name -> policy.success(name, (index + 1) * 10L) }
  assertEquals(listOf(names[0], names[2], names[1], names[3], names[4]), policy.order(names))
  policy.failure(names[2])
  assertEquals(names[3], policy.order(names)[1])
  policy.failure(names[3])
  assertEquals(names[4], policy.order(names)[1])
 }

 @Test fun `fast successful DNS answers do not trigger duplicate backup requests`() = runBlocking {
  val controller=Robolectric.buildService(DnsVpnService::class.java).create()
  val primary=Fake("DoH/2 · IP"){answer(it)}
  val backup=Fake("DoT · IP"){answer(it)}
  val client=DnsClient(controller.get(),null,DnsSettings(),transportOverride=listOf(primary,backup))
  try {
   repeat(10) {
    val q=DnsWire.healthQuery()
    assertTrue(DnsWire.healthyResponse(q,client.resolve(q,false)))
   }
   assertTrue(primary.calls>0)
   assertEquals(0,backup.calls)
  }finally{client.close();controller.destroy()}
 }
 @Test fun `cancellation is never converted into fallback or a failed user query`() = runBlocking {
  val controller=Robolectric.buildService(DnsVpnService::class.java).create()
  val first=Fake("DoH/2 · IP"){throw CancellationException("stop")};val second=Fake("DoT · IP"){answer(it)}
  val client=DnsClient(controller.get(),null,DnsSettings(),transportOverride=listOf(first,second))
  val failures=AppState.snapshot.value.failures
  try {try{client.resolve(DnsWire.healthQuery());fail()}catch(_:CancellationException){};assertEquals(0,second.calls);assertEquals(failures,AppState.snapshot.value.failures)}
  finally{client.close();controller.destroy()}
 }
 @Test fun `late reply from closed network cannot be forwarded or create another connection`() = runBlocking {
  val controller=Robolectric.buildService(DnsVpnService::class.java).create();val pending=CompletableDeferred<ByteArray>()
  val first=Fake("DoH/2 · IP"){pending.await()};val second=Fake("DoT · IP"){answer(it)}
  val client=DnsClient(controller.get(),null,DnsSettings(),transportOverride=listOf(first,second));val q=DnsWire.healthQuery()
  try {
   val job=async {runCatching{client.resolve(q,false)}};yield();client.close();pending.complete(answer(q))
   assertTrue(job.await().isFailure);assertEquals(0,second.calls)
  }finally{client.close();controller.destroy()}
 }

 @Test fun `stalled first transport is hedged by the second one`() = runBlocking {
  val controller=Robolectric.buildService(DnsVpnService::class.java).create()
  val slow=Fake("DoH/2 · IP"){delay(5_000);answer(it)};val fast=Fake("DoH/2 · SNI"){answer(it)}
  val client=DnsClient(controller.get(),null,DnsSettings(),transportOverride=listOf(slow,fast))
  try {
   val started=System.nanoTime();val result=client.resolve(DnsWire.healthQuery(),false)
   val ms=(System.nanoTime()-started)/1_000_000
   assertTrue(DnsWire.validResponse(result.copyOf(2)+result.copyOfRange(2,result.size),result));assertEquals("DoH/2 · SNI",client.lastTransport)
   assertTrue("took $ms ms",ms<2_500);assertEquals(1,fast.calls)
  }finally{client.close();controller.destroy()}
 }
 @Test fun `unstable transport falls behind a stable one and memory survives a new client`() {
  val memory=TransportMemory.slot("test-network")!!
  var now=0L;val policy=TransportPolicy(memory){now}
  val names=listOf("DoQ · IP","DoH/2 · IP")
  policy.success("DoQ · IP",20);policy.success("DoH/2 · IP",60)
  assertEquals("DoQ · IP",policy.order(names).first())
  repeat(3){policy.failure("DoQ · IP");now+=70_000;policy.success("DoQ · IP",20)}
  assertEquals("DoH/2 · IP",policy.order(names).first())
  val next=TransportPolicy(TransportMemory.slot("test-network")){now}
  assertTrue(next.state("DoQ · IP").ready);assertEquals(policy.order(names),next.order(names))
  assertTrue(next.hedgeDelay("DoH/2 · IP") in 200..1200);assertEquals(700,TransportPolicy().hedgeDelay("DoT · IP"))
  now+=60*60_000;assertEquals("DoQ · IP",policy.order(names).first())
  TransportMemory.clear()
 }

 @Test fun deepSleepCountsTowardFreshAndStaleExpiry() {
  val query = DnsWire.healthQuery()
  try {
   DnsCache.store(query, answer(query))
   assertTrue(requireNotNull(DnsCache.lookup(query)).fresh)
   org.robolectric.shadows.ShadowSystemClock.simulateDeepSleep(java.time.Duration.ofSeconds(70))
   assertFalse(requireNotNull(DnsCache.lookup(query)).fresh)
   org.robolectric.shadows.ShadowSystemClock.simulateDeepSleep(java.time.Duration.ofMinutes(2))
   assertNull(DnsCache.lookup(query))
  } finally {
   DnsCache.clear()
  }
 }

 @Test fun `fresh cache hits skip the network and stale ones answer while the server stalls`() = runBlocking {
  val controller=Robolectric.buildService(DnsVpnService::class.java).create()
  val slow=Fake("DoH/2 · IP"){delay(4_000);answer(it)}
  val client=DnsClient(controller.get(),null,DnsSettings(dnsBooster=false),transportOverride=listOf(slow))
  try {
   DnsCache.clear()
   val q=DnsWire.healthQuery();val now=android.os.SystemClock.elapsedRealtime()
   DnsCache.store(q,answer(q),now)
   val fresh=client.resolve(q);assertTrue(DnsWire.validResponse(q,fresh));assertEquals(0,slow.calls)
   DnsCache.clear();DnsCache.store(q,answer(q),now-90_000)
   val started=System.nanoTime();val stale=client.resolve(DnsWire.healthQuery().also{it[0]=q[0];it[1]=q[1]})
   val ms=(System.nanoTime()-started)/1_000_000
   assertTrue(DnsWire.validResponse(q,stale));assertTrue("took $ms ms",ms in 1_500..3_000);assertEquals(1,slow.calls)
  }finally{DnsCache.clear();client.close();controller.destroy()}
 }
}
