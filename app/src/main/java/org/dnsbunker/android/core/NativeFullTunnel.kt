package org.dnsbunker.android.core
import android.net.Network
import android.net.VpnService
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

object NativeFullTunnel {
 private class Callbacks(val service:VpnService,val network:Network?,val closed:()->Unit,val dns:suspend(ByteArray,Boolean,Int)->ByteArray)
 private val next=AtomicLong(0)
 private val sessions=ConcurrentHashMap<Long,Callbacks>()
 @JvmStatic external fun nativeStart(token:Long,mtu:Int,fd:Int):Boolean
 @JvmStatic external fun nativeStop(token:Long)
 @JvmStatic fun protectSocket(token:Long,fd:Int):Boolean {
  val c=sessions[token]?:return false;val network=c.network?:return false
  return try{ParcelFileDescriptor.fromFd(fd).use {p->if(!c.service.protect(p.fd))false else{Compat.bind(network,p.fileDescriptor);true}}}catch(_:Exception){false}
 }
 @JvmStatic fun tunnelClosed(token:Long) {
  val c=sessions[token]?:return
  try{c.closed()}catch(_:Exception){}
 }
 @JvmStatic fun resolveDns(token:Long,query:ByteArray,udp:Boolean,port:Int):ByteArray? {
  val c=sessions[token]?:return null
  if(!DnsWire.validQuery(query))return null
  return try{runBlocking{c.dns(query,udp,port)}}catch(_:Exception){null}
 }
 class Session internal constructor(val token:Long):Closeable {
  @Volatile private var closed=false
  @Synchronized override fun close(){if(!closed){closed=true;sessions.remove(token);nativeStop(token)}}
 }
 fun start(service:VpnService,network:Network?,tun:ParcelFileDescriptor,closed:()->Unit,dns:suspend(ByteArray,Boolean,Int)->ByteArray):Session {
  if(!NativeQuic.available)throw IOException("Native IP stack unavailable")
  val token=next.incrementAndGet();sessions[token]=Callbacks(service,network,closed,dns)
  val fd=try{tun.dup().detachFd()}catch(error:Exception){sessions.remove(token);throw IOException("Unable to share tunnel",error)}
  val ready=try{nativeStart(token,1500,fd)}catch(error:LinkageError){
   sessions.remove(token);runCatching{ParcelFileDescriptor.adoptFd(fd).close()}
   throw IOException("Native IP stack unavailable",error)
  }
  if(!ready){sessions.remove(token);throw IOException("Unable to initialize IP stack")}
  return Session(token)
 }
}
