package app.tunvio.data.network

import java.io.IOException
import java.net.ConnectException
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.Protocol

/**
 * Feeds the DNS resolver's per-network IPv4 latch: an IPv6 connect failure
 * (timeout, refused, no route) against a googlevideo host is the signal that
 * the current network's IPv6 path blackholes, which is exactly the failure
 * the latch exists for. Stateless per call; one instance is created per call
 * by the shared client's event-listener factory, and the media and InnerTube
 * clients inherit it because they are built with `newBuilder()` from the
 * shared client.
 */
internal class PlaybackNetworkEventListener(
    private val dnsResolver: Ipv4FirstDnsResolver,
) : EventListener() {

    override fun connectFailed(
        call: Call,
        inetSocketAddress: InetSocketAddress,
        proxy: Proxy,
        protocol: Protocol?,
        ioe: IOException,
    ) {
        val address = inetSocketAddress.address ?: return
        if (address !is Inet6Address) return
        if (ioe !is ConnectException && ioe !is SocketTimeoutException) return
        dnsResolver.noteIpv6ConnectFailure(call.request().url.host)
    }
}
