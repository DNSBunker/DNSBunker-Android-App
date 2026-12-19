package org.dnsbunker.android.core

data class TransportSelection(
    val protocols: Set<String> = ALL_PROTOCOLS,
    val identities: Set<String> = ALL_IDENTITIES,
) {
    companion object {
        val ALL_PROTOCOLS = setOf("DoH/2", "DoH/3", "DoQ", "DoT")
        val ALL_IDENTITIES = setOf("IP", "SNI")
    }

    fun allows(protocol: String, identity: String, proxied: Boolean = false): Boolean =
        protocol in protocols && protocol in ALL_PROTOCOLS &&
            identity in identities && identity in ALL_IDENTITIES &&
            (!proxied || protocol == "DoH/2" || protocol == "DoT")

    fun compatible(proxied: Boolean, quicAvailable: Boolean = true): Boolean =
        ALL_IDENTITIES.any { identity ->
            ALL_PROTOCOLS.any { protocol ->
                allows(protocol, identity, proxied) && (quicAvailable || protocol == "DoH/2" || protocol == "DoT")
            }
        }
}
