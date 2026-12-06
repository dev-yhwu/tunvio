package app.tunvio.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.18.0 hunt, C3: a minted-URL IPv6 pin outranks the per-network IPv4
 * latch in [orderDnsResults]. Before the fix, a pin minted while IPv6
 * still worked kept every googlevideo lookup on the dead family after
 * the network latched — the latch could never take effect for the hosts
 * it exists for. An observed IPv6 connect failure on the pin's own
 * network must drop the pin and latch; a failure on a DIFFERENT network
 * must do neither to this network's pin.
 */
class Ipv4PinLatchTest {

    private val googleVideoHost = "rr1---sn-abc.googlevideo.com"

    @Test fun ipv6FailureOnPinnedNetworkDropsPinAndLatches() {
        val resolver = Ipv4FirstDnsResolver(networkIdentityProvider = { "net-a" })
        resolver.noteStreamAddressFamily(AddressFamily.IPV6)
        assertEquals(AddressFamily.IPV6, resolver.currentPinnedFamily)

        resolver.noteIpv6ConnectFailure(googleVideoHost)

        assertNull("a proven-dead IPv6 pin must be dropped", resolver.currentPinnedFamily)
        assertTrue(resolver.isLatchedFor("net-a"))
    }

    @Test fun ipv6FailureOnOtherNetworkKeepsPin() {
        var identity = "net-a"
        val resolver = Ipv4FirstDnsResolver(networkIdentityProvider = { identity })
        resolver.noteStreamAddressFamily(AddressFamily.IPV6)

        identity = "net-b"
        resolver.noteIpv6ConnectFailure(googleVideoHost)

        assertEquals(AddressFamily.IPV6, resolver.currentPinnedFamily)
        assertTrue(resolver.isLatchedFor("net-b"))
    }

    @Test fun ipv4PinIsNotDroppedByIpv6Failure() {
        val resolver = Ipv4FirstDnsResolver(networkIdentityProvider = { "net-a" })
        resolver.noteStreamAddressFamily(AddressFamily.IPV4)
        resolver.noteIpv6ConnectFailure(googleVideoHost)
        assertEquals(AddressFamily.IPV4, resolver.currentPinnedFamily)
    }

    @Test fun nonGoogleVideoFailureDoesNotLatch() {
        val resolver = Ipv4FirstDnsResolver(networkIdentityProvider = { "net-a" })
        resolver.noteIpv6ConnectFailure("music.youtube.com")
        assertTrue(!resolver.isLatchedFor("net-a"))
    }
}
