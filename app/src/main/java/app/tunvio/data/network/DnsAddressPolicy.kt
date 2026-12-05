package app.tunvio.data.network

import java.net.Inet6Address
import java.net.InetAddress

/** IP address family of a resolved address or of a stream URL's `ip` pin. */
internal enum class AddressFamily { IPV4, IPV6 }

internal fun isGoogleVideoHost(hostname: String): Boolean =
    hostname == "googlevideo.com" || hostname.endsWith(".googlevideo.com")

internal fun addressFamilyOf(address: InetAddress): AddressFamily =
    if (address is Inet6Address) AddressFamily.IPV6 else AddressFamily.IPV4

/**
 * Family pinned by a minted googlevideo URL's `ip` parameter, or null when
 * the parameter is absent or not an IP literal. The parameter is the public
 * address YouTube bound the URL to; a literal IPv6 value means the URL was
 * minted in an IPv6 context and its lookups must not be forced onto IPv4.
 */
internal fun addressFamilyOfIpParam(ip: String?): AddressFamily? {
    val value = ip?.trim().orEmpty().trim('[', ']').substringBefore('%')
    if (value.isBlank()) return null
    return when {
        ':' in value ->
            runCatching { InetAddress.getByName(value) }.getOrNull()
                ?.takeIf { it is Inet6Address }
                ?.let { AddressFamily.IPV6 }
        value.split('.').let { parts ->
            parts.size == 4 && parts.all { it.isNotEmpty() && it.all(Char::isDigit) }
        } -> AddressFamily.IPV4
        else -> null
    }
}

/**
 * Orders one host's DNS results for playback.
 *
 * Default is the system order untouched: IPv6 stays first where the network
 * prefers it. Two playback-specific overrides, in priority order:
 * 1. A stream URL's `ip` family pin (googlevideo hosts only) — the minted
 *    URL's own family always wins over a learned latch.
 * 2. The per-network IPv4 latch — set only after an observed IPv6 connect
 *    failure to googlevideo on the current network, so a network whose IPv6
 *    blackholes drops to IPv4-first instead of paying a connect timeout on
 *    every new connection.
 *
 * The partition is stable: order inside each family is the system's.
 */
internal fun orderDnsResults(
    hostname: String,
    addresses: List<InetAddress>,
    ipv4LatchedForNetwork: Boolean,
    pinnedFamily: AddressFamily?,
): List<InetAddress> {
    if (addresses.size < 2) return addresses
    val preferred = when {
        isGoogleVideoHost(hostname) && pinnedFamily != null -> pinnedFamily
        ipv4LatchedForNetwork -> AddressFamily.IPV4
        else -> return addresses
    }
    return addresses.filter { addressFamilyOf(it) == preferred } +
        addresses.filter { addressFamilyOf(it) != preferred }
}
