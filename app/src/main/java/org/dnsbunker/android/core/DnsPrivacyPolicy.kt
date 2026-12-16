package org.dnsbunker.android.core

object DnsPrivacyPolicy {
    private val suffixes = setOf("localhost", "local", "lan", "home", "internal", "home.arpa", "onion", "invalid", "test",
        "localdomain", "fritz.box", "speedport.ip")
    private val privateZones = suffixes - setOf("localhost", "onion", "invalid", "test") + setOf("corp", "intranet", "private")

    private fun normalize(name: String) = name.trim().trim('.').lowercase(java.util.Locale.ROOT)

    fun networkSuffixes(raw: String?): List<String> =
        raw.orEmpty().split(',', ' ', ';', '\t', '\n').map(::normalize)
            .filter { name ->
                name.isNotEmpty() && name.length <= 253 && name.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '.' } &&
                    name.split('.').all { it.isNotEmpty() && it.length <= 63 }
            }
            .filter { name -> privateZones.any { name == it || name.endsWith(".$it") } }
            .distinct().take(4)

    fun localSuffixes(configured: String, extra: List<String> = emptyList()): Set<String> =
        suffixes + configured.split(',').map(::normalize).filter { it.isNotEmpty() } + extra

    fun isLocal(name: String, configuredSuffixes: String = ""): Boolean = isLocal(name, localSuffixes(configuredSuffixes))
    fun isLocal(name: String, zones: Set<String>): Boolean {
        val qname = name.trimEnd('.').lowercase(java.util.Locale.ROOT)
        if (!qname.contains('.')) return true
        if (zones.any { qname == it || qname.endsWith(".$it") }) return true
        if (qname.endsWith(".in-addr.arpa")) {
            val octets = qname.removeSuffix(".in-addr.arpa").split('.').reversed().map { it.toIntOrNull() }
            val a = octets.getOrNull(0); val b = octets.getOrNull(1)
            return a == 0 || a == 10 || a == 127 || (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) || (a == 169 && b == 254) || (a == 100 && b in 64..127)
        }
        if (qname.endsWith(".ip6.arpa")) {
            val prefix = qname.removeSuffix(".ip6.arpa").split('.').reversed().joinToString("")
            return prefix.startsWith("fc") || prefix.startsWith("fd") ||
                listOf("fe8", "fe9", "fea", "feb").any(prefix::startsWith) ||
                prefix == "00000000000000000000000000000001" || prefix.all { it == '0' }
        }
        return false
    }
}

object WifiPolicy {
    fun normalizeSsid(raw: String?): String? = raw?.removeSurrounding("\"")?.takeUnless {
        it.isBlank() || it.startsWith('"') || it.endsWith('"') ||
            it.trim().equals("<unknown ssid>", ignoreCase = true) || it.trim().equals("0x", ignoreCase = true)
    }
    fun exempt(ssid: String?, configured: Set<String>, lockdown: Boolean): Boolean =
        !lockdown && normalizeSsid(ssid)?.let { it in configured } == true
    fun allowLocal(ssid: String?, configured: Set<String>, consent: Boolean): Boolean =
        consent && normalizeSsid(ssid)?.let { it in configured } == true
}
