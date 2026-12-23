package org.dnsbunker.android.core

import java.net.IDN
import java.util.Locale

data class DomainRules(
    val allowed: Set<String> = emptySet(),
    val blocked: Set<String> = emptySet(),
    val server: String? = null,
    val blockedAlone: Set<String> = emptySet(),
) {
    data class Rule(val domain: String, val allows: Boolean)

    val blocks: Int get() = blocked.size + blockedAlone.size
    val withinLimits: Boolean get() = maxOf(allowed.size, blocks) <= LIMIT

    fun find(name: String): Rule? {
        if (name in blockedAlone) return Rule(name, false)
        if (allowed.isEmpty() && blocked.isEmpty()) return null
        var domain = name
        while (domain.isNotEmpty()) {
            if (domain in blocked) return Rule(domain, false)
            if (domain in allowed) return Rule(domain, true)
            domain = domain.substringAfter('.', "")
        }
        return null
    }

    fun allow(domain: String) = remove(domain).copy(allowed = allowed + domain)
    fun block(domain: String, subdomains: Boolean = true) = remove(domain).let {
        if (subdomains) it.copy(blocked = blocked + domain) else it.copy(blockedAlone = blockedAlone + domain)
    }
    fun remove(domain: String) = copy(allowed = allowed - domain, blocked = blocked - domain, blockedAlone = blockedAlone - domain)

    companion object {
        const val LIMIT = 100

        const val NETWORK = "network"

        fun validServer(spec: String): Boolean = spec == NETWORK || FallbackServer.parse(spec) != null

        fun normalize(input: String): String? {
            val host = input.trim().substringAfter("://").split('/', '?', '#').first().substringAfterLast('@')
                .replace(Regex(":\\d*$"), "").removePrefix("*").trim('.')
            val name = try { IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT) } catch (_: IllegalArgumentException) { return null }
            val labels = name.split('.')
            val valid = labels.size > 1 && name.length <= 253 && labels.last().any { it in 'a'..'z' } &&
                labels.all { label -> label.length in 1..63 && label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' } }
            return name.takeIf { valid && !DnsPrivacyPolicy.isLocal(it) }
        }
    }
}
