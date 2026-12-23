package org.dnsbunker.android.core

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class StatsStorage(context: Context) {
    private val app = context.applicationContext
    private val file by lazy { AtomicFile(File(checkNotNull(app.noBackupFilesDir), "advanced-stats.bin")) }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "org.dnsbunker.android.advanced-stats.v1"
        val lock = Any()
    }

    private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun createKey(): SecretKey {
        if (Build.VERSION.SDK_INT < 23) throw UnsupportedOperationException()
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec)
            generateKey()
        }
    }

    private fun bytes(): ByteArray = file.openRead().use { input ->
        val size = input.channel.size()
        require(size in 1L..StatsEnvelope.MAX_BYTES.toLong())
        ByteArray(size.toInt()).also { DataInputStream(input).readFully(it) }
    }

    fun read(): AdvancedStatsSnapshot? = synchronized(lock) {
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return@synchronized null
        val key = checkNotNull(store().getKey(ALIAS, null) as? SecretKey)
        StatsEnvelope.open(bytes(), key)
    }

    fun write(snapshot: AdvancedStatsSnapshot) = synchronized(lock) {
        val key = store().getKey(ALIAS, null) as? SecretKey ?: createKey()
        val encrypted = StatsEnvelope.seal(snapshot, key)
        val output = file.startWrite()
        try {
            output.write(encrypted)
            output.fd.sync()
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        check(bytes().contentEquals(encrypted))
    }

    fun delete() = synchronized(lock) {
        try {
            val keys = store()
            if (keys.containsAlias(ALIAS)) keys.deleteEntry(ALIAS)
        } finally {
            file.delete()
            check(listOf("", ".bak", ".new").none { File(file.baseFile.path + it).exists() })
        }
    }
}

internal object StatsEnvelope {
    private const val NONCE = 12
    private const val TAG = 16
    private const val HEADER = 18
    private const val ROW = 33
    private const val VERSION = 1
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private val context = "org.dnsbunker.android.advanced-stats".toByteArray()
    private val slots = listOf(
        AdvancedStatsSource.CACHE to null,
        AdvancedStatsSource.FALLBACK to null,
        AdvancedStatsSource.ROUTER to null,
        AdvancedStatsSource.UPSTREAM to null,
        AdvancedStatsSource.UPSTREAM to "DoH/2 · SNI",
        AdvancedStatsSource.UPSTREAM to "DoH/2 · IP",
        AdvancedStatsSource.UPSTREAM to "DoT · SNI",
        AdvancedStatsSource.UPSTREAM to "DoT · IP",
        AdvancedStatsSource.UPSTREAM to "DoH/3 · SNI",
        AdvancedStatsSource.UPSTREAM to "DoH/3 · IP",
        AdvancedStatsSource.UPSTREAM to "DoQ · SNI",
        AdvancedStatsSource.UPSTREAM to "DoQ · IP",
        AdvancedStatsSource.RULES to null,
    )
    val MAX_BYTES = NONCE + TAG + HEADER + slots.size * ROW

    private fun validate(snapshot: AdvancedStatsSnapshot) {
        require(snapshot.enabled && snapshot.failures >= 0 && snapshot.successful >= 0)
        require(snapshot.rows.size <= slots.size)
        val seen = mutableSetOf<Pair<AdvancedStatsSource, String?>>()
        var remaining = snapshot.successful
        for (row in snapshot.rows) {
            val slot = row.source to row.transport
            require(slot in slots && seen.add(slot))
            require(row.queries in 1..remaining && row.blocked in 0..row.queries)
            require(row.maxMillis in 0..row.totalMillis)
            require(row.averageMillis < row.maxMillis ||
                row.averageMillis == row.maxMillis && row.totalMillis % row.queries == 0L)
            remaining -= row.queries
        }
        require(remaining == 0L)
    }

    fun seal(snapshot: AdvancedStatsSnapshot, key: SecretKey): ByteArray {
        validate(snapshot)
        val data = ByteBuffer.allocate(HEADER + snapshot.rows.size * ROW)
        data.put(VERSION.toByte()).putLong(snapshot.failures).putLong(snapshot.successful).put(snapshot.rows.size.toByte())
        for (row in snapshot.rows) {
            data.put(slots.indexOf(row.source to row.transport).toByte())
            data.putLong(row.queries).putLong(row.blocked).putLong(row.totalMillis).putLong(row.maxMillis)
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(context)
        val iv = cipher.iv
        require(iv.size == NONCE)
        return iv + cipher.doFinal(data.array())
    }

    fun open(encrypted: ByteArray, key: SecretKey): AdvancedStatsSnapshot {
        require(encrypted.size in NONCE + TAG + HEADER..MAX_BYTES)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG * 8, encrypted, 0, NONCE))
        cipher.updateAAD(context)
        val data = ByteBuffer.wrap(cipher.doFinal(encrypted, NONCE, encrypted.size - NONCE))
        require(data.get().toInt() == VERSION)
        val failures = data.long
        val successful = data.long
        val count = data.get().toInt()
        require(count in 0..slots.size && data.remaining() == count * ROW)
        val rows = List(count) {
            val (source, transport) = requireNotNull(slots.getOrNull(data.get().toInt()))
            AdvancedStatsRow(source, transport, data.long, data.long, data.long, data.long)
        }
        return AdvancedStatsSnapshot(true, failures, successful, rows).also(::validate)
    }
}
