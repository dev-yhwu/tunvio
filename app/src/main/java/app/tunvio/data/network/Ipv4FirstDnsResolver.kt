package app.tunvio.data.network

import android.util.Log
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * DNS resolver for Realme UI / ColorOS and Indian carriers, where IPv6 (AAAA)
 * connections on SOME networks blackhole or time out, and ISP DNS resolvers
 * intermittently drop InnerTube queries.
 *
 * Address-family policy is learned per network instead of forced globally
 * (see [orderDnsResults]): lookups keep the system order until an actual
 * IPv6 connect failure to a googlevideo host is observed on the current
 * network ([noteIpv6ConnectFailure], fed by the shared client's event
 * listener) — only then does that network latch to IPv4-first. Forcing IPv4
 * everywhere was the mirror-image failure on IPv6-leaning carriers. A minted
 * stream URL's `ip` family pin ([noteStreamAddressFamily]) outranks the
 * latch for googlevideo hosts.
 *
 * Falls back to DNS-over-HTTPS (https://1.1.1.1/dns-query and
 * https://dns.google/resolve) if system DNS throws UnknownHostException,
 * times out, or fails.
 */
class Ipv4FirstDnsResolver(
    private val bootstrapClient: OkHttpClient? = null,
    private val networkIdentityProvider: () -> String = { "" },
) : Dns {

    /** Network identities whose IPv6 path to googlevideo has failed once. */
    private val ipv4LatchedNetworks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Family pinned by the most recently minted stream URL, and the network it was minted on. */
    @Volatile private var pinnedFamily: AddressFamily? = null
    @Volatile private var pinnedFamilyNetwork: String? = null

    /**
     * Records an observed IPv6 connect failure. Only googlevideo failures
     * latch: they are the playback-critical route, and one blackholed IPv6
     * path on a carrier is a property of the network, not of one host.
     */
    internal fun noteIpv6ConnectFailure(hostname: String) {
        if (!isGoogleVideoHost(hostname)) return
        val identity = networkIdentityProvider()
        if (identity.isBlank()) return
        // A stream URL's family pin outranks the latch in orderDnsResults,
        // so a pin minted while IPv6 still worked would keep every later
        // googlevideo lookup on the dead family even after this failure
        // latches the network to IPv4 (v1.18.0 hunt, C3). The failure just
        // proved the pin wrong for this network: drop it and let the latch
        // govern until a newly minted URL pins a family that works.
        if (pinnedFamily == AddressFamily.IPV6 && pinnedFamilyNetwork == identity) {
            pinnedFamily = null
            pinnedFamilyNetwork = null
            Log.i(TAG, "IPv6 connect to $hostname failed; dropping the minted-URL IPv6 pin for this network")
        }
        if (ipv4LatchedNetworks.add(identity)) {
            Log.i(TAG, "IPv6 connect to $hostname failed; latching network to IPv4-first")
        }
    }

    /** Pins googlevideo lookups to the family of the latest minted stream URL on this network. */
    internal fun noteStreamAddressFamily(family: AddressFamily?) {
        pinnedFamily = family
        pinnedFamilyNetwork = if (family != null) networkIdentityProvider() else null
    }

    /** The family currently pinned for googlevideo lookups, if any (test-visible). */
    internal val currentPinnedFamily: AddressFamily? get() = pinnedFamily

    /** Whether [identity] has latched to IPv4-first (test-visible). */
    internal fun isLatchedFor(identity: String): Boolean = identity in ipv4LatchedNetworks

    private val dohClient: OkHttpClient by lazy {
        val builder = bootstrapClient?.newBuilder() ?: OkHttpClient.Builder()
        builder
            .dns(Dns.SYSTEM)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            // No silent retries: with retry on, one flaky lookup could
            // stack two full timeout rounds per DoH provider before the
            // actual request even started.
            .retryOnConnectionFailure(false)
            .build()
    }

    // Successful lookups only, 2-minute TTL. OkHttp calls lookup() for
    // every NEW connection and this app touches many hosts (googlevideo
    // subdomains change per redirect), so without a cache a slow/flaky
    // carrier DNS — or worse, the serial DoH fallback chain — was paid
    // again and again inside a single screen load. The cache holds the RAW
    // system order; the family policy is applied per lookup so a latch or
    // pin learned mid-TTL takes effect immediately.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<List<InetAddress>, Long>>()

    override fun lookup(hostname: String): List<InetAddress> {
        cache[hostname]?.let { (addresses, atMs) ->
            if (System.currentTimeMillis() - atMs < CACHE_TTL_MS) return orderFor(hostname, addresses)
        }
        try {
            val systemAddresses = Dns.SYSTEM.lookup(hostname)
            if (systemAddresses.isNotEmpty()) {
                cache[hostname] = systemAddresses to System.currentTimeMillis()
                return orderFor(hostname, systemAddresses)
            }
        } catch (e: Exception) {
            Log.w(TAG, "System DNS lookup failed for $hostname (${e.message}), falling back to DoH")
        }

        val dohResults = resolveDoh(hostname)
        if (dohResults.isNotEmpty()) {
            cache[hostname] = dohResults to System.currentTimeMillis()
            return orderFor(hostname, dohResults)
        }

        throw UnknownHostException("Unable to resolve host '$hostname' via system DNS or DoH fallback")
    }

    private fun orderFor(hostname: String, addresses: List<InetAddress>): List<InetAddress> {
        val identity = networkIdentityProvider()
        return orderDnsResults(
            hostname = hostname,
            addresses = addresses,
            ipv4LatchedForNetwork = identity.isNotBlank() && identity in ipv4LatchedNetworks,
            pinnedFamily = pinnedFamily.takeIf { pinnedFamilyNetwork == identity },
        )
    }

    private fun resolveDoh(hostname: String): List<InetAddress> {
        val result = mutableListOf<InetAddress>()

        // 1. Try Cloudflare DoH (1.1.1.1 direct IP, avoids recursive DNS resolution)
        runCatching {
            val request = Request.Builder()
                .url("https://1.1.1.1/dns-query?name=$hostname&type=A")
                .header("Accept", "application/dns-json")
                .build()
            dohClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    parseDohAnswers(body, result)
                }
            }
        }.onFailure {
            Log.w(TAG, "Cloudflare DoH failed for $hostname", it)
        }

        if (result.isNotEmpty()) return result

        // 2. Try Google DoH (dns.google / 8.8.8.8)
        runCatching {
            val request = Request.Builder()
                .url("https://dns.google/resolve?name=$hostname&type=A")
                .header("Accept", "application/json")
                .build()
            dohClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string().orEmpty()
                    parseDohAnswers(body, result)
                }
            }
        }.onFailure {
            Log.w(TAG, "Google DoH failed for $hostname", it)
        }

        return result
    }

    private fun parseDohAnswers(jsonStr: String, out: MutableList<InetAddress>) {
        val json = JSONObject(jsonStr)
        val answers = json.optJSONArray("Answer") ?: return
        for (i in 0 until answers.length()) {
            val ans = answers.optJSONObject(i) ?: continue
            val type = ans.optInt("type")
            val data = ans.optString("data").trim()
            // type 1 = A (IPv4), type 28 = AAAA (IPv6)
            if ((type == 1 || type == 28) && data.isNotBlank()) {
                runCatching {
                    val address = InetAddress.getByName(data)
                    out.add(address)
                }
            }
        }
    }

    private companion object {
        const val TAG = "Ipv4FirstDns"
        const val CACHE_TTL_MS = 120_000L
    }
}
