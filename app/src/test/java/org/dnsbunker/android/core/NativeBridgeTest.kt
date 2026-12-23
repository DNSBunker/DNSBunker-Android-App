package org.dnsbunker.android.core

import java.io.File
import java.lang.invoke.MethodType
import java.lang.reflect.Modifier
import org.junit.Assert.*
import org.junit.Test

class NativeBridgeTest {
    private val source = File("../native/quic/bridge_android.c").readText()

    @Test fun everyCallbackExistsWithItsSignature() {
        val wanted = Regex("""GetStaticMethodID\(e,cls,"(\w+)","([^"]+)"\)""").findAll(source).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(setOf("protectSocket", "resolveDns", "tunnelClosed", "checkConnection"), wanted.keys)
        for ((name, signature) in wanted) {
            val method = NativeFullTunnel::class.java.declaredMethods.single { it.name == name }
            assertTrue(name, Modifier.isStatic(method.modifiers) && Modifier.isPublic(method.modifiers))
            assertEquals(name, signature, MethodType.methodType(method.returnType, method.parameterTypes).toMethodDescriptorString())
        }
    }

    @Test fun bothSidesKnowTheSameAnswers() {
        val numbers = Regex("""#define BRIDGE_(\w+) (\d+)""").findAll(File("../native/quic/bridge.h").readText()).associate { it.groupValues[1] to it.groupValues[2].toInt() }
        assertEquals(mapOf("ALLOWED" to NativeFullTunnel.ALLOWED, "BLOCKED" to NativeFullTunnel.BLOCKED, "UNKNOWN" to NativeFullTunnel.UNKNOWN), numbers)
        assertEquals("without a session nobody knows the app", NativeFullTunnel.UNKNOWN,
            NativeFullTunnel.checkConnection(-1, true, byteArrayOf(1, 2, 3, 4), 5, byteArrayOf(1, 2, 3, 4), 6))
    }

    @Test fun everyNativeMethodHasItsFunction() {
        val functions = Regex("""JNICALL Java_org_dnsbunker_android_core_(\w+?)_(\w+)\(([^)]*)\)""").findAll(source)
            .associate { it.groupValues[1] + "." + it.groupValues[2] to it.groupValues[3].split(',').size - 2 }
        val methods = listOf(NativeQuic::class.java, NativeFullTunnel::class.java).flatMap { type ->
            type.declaredMethods.filter { Modifier.isNative(it.modifiers) }.map { "${type.simpleName}.${it.name}" to it.parameterCount }
        }.toMap()
        assertEquals(methods.toSortedMap(), functions.toSortedMap())
    }
}
