package org.dnsbunker.android.core

internal object TestAnswers {
    fun address(query: ByteArray, last: Int = 7): ByteArray = DnsWire.servfail(query).apply { this[3] = 0x80.toByte(); this[7] = 1 } +
        byteArrayOf(0xc0.toByte(), 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 192.toByte(), 0, 2, last.toByte())

    fun blocked(query: ByteArray): ByteArray {
        fun name(text: String) = text.split('.').fold(byteArrayOf()) { all, label -> all + label.length.toByte() + label.toByteArray() } + 0
        val soa = name("ns.example") + name("hostmaster.example") + ByteArray(19) + 60
        return DnsWire.servfail(query).apply { this[3] = 0x83.toByte(); this[9] = 1 } +
            name("pro.rpz.dnsbunker.org") + byteArrayOf(0, 6, 0, 1, 0, 0, 0, 60, 0, soa.size.toByte()) + soa
    }
}
