package app.tunvio.data.network

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsAddressPolicyTest {

    private val v4a = InetAddress.getByName("1.2.3.4")
    private val v4b = InetAddress.getByName("5.6.7.8")
    private val v6a = InetAddress.getByName("2001:db8::1")
    private val v6b = InetAddress.getByName("2001:db8::2")

    @Test fun googleVideoHostMatching() {
        assertTrue(isGoogleVideoHost("googlevideo.com"))
        assertTrue(isGoogleVideoHost("rr1---sn-abc.googlevideo.com"))
        assertFalse(isGoogleVideoHost("music.youtube.com"))
        assertFalse(isGoogleVideoHost("notgooglevideo.com"))
        assertFalse(isGoogleVideoHost("googlevideo.com.evil.test"))
    }

    @Test fun systemOrderIsUntouchedWithoutLatchOrPin() {
        val addresses = listOf(v6a, v4a, v6b, v4b)
        assertEquals(
            addresses,
            orderDnsResults("rr1---sn-abc.googlevideo.com", addresses, ipv4LatchedForNetwork = false, pinnedFamily = null),
        )
    }

    @Test fun latchPrefersIpv4KeepingOrderWithinFamilies() {
        val addresses = listOf(v6a, v4a, v6b, v4b)
        assertEquals(
            listOf(v4a, v4b, v6a, v6b),
            orderDnsResults("example.com", addresses, ipv4LatchedForNetwork = true, pinnedFamily = null),
        )
    }

    @Test fun ipv6PinOutranksTheLatchOnGoogleVideo() {
        val addresses = listOf(v4a, v6a, v4b, v6b)
        assertEquals(
            listOf(v6a, v6b, v4a, v4b),
            orderDnsResults(
                "rr1---sn-abc.googlevideo.com",
                addresses,
                ipv4LatchedForNetwork = true,
                pinnedFamily = AddressFamily.IPV6,
            ),
        )
    }

    @Test fun pinDoesNotApplyToOtherHosts() {
        val addresses = listOf(v4a, v6a)
        assertEquals(
            addresses,
            orderDnsResults("music.youtube.com", addresses, ipv4LatchedForNetwork = false, pinnedFamily = AddressFamily.IPV6),
        )
    }

    @Test fun ipv4PinPrefersIpv4OnGoogleVideo() {
        val addresses = listOf(v6a, v4a, v6b)
        assertEquals(
            listOf(v4a, v6a, v6b),
            orderDnsResults(
                "rr1---sn-abc.googlevideo.com",
                addresses,
                ipv4LatchedForNetwork = false,
                pinnedFamily = AddressFamily.IPV4,
            ),
        )
    }

    @Test fun ipParamFamilyParsing() {
        assertEquals(AddressFamily.IPV4, addressFamilyOfIpParam("203.0.113.7"))
        assertEquals(AddressFamily.IPV6, addressFamilyOfIpParam("2001:db8:85a3::8a2e:370:7334"))
        assertEquals(AddressFamily.IPV6, addressFamilyOfIpParam("[2001:db8::1]"))
        assertNull(addressFamilyOfIpParam(null))
        assertNull(addressFamilyOfIpParam(""))
        assertNull(addressFamilyOfIpParam("not-an-ip"))
        assertNull(addressFamilyOfIpParam("999.1.2.3.4"))
        assertNull(addressFamilyOfIpParam("example.com"))
    }
}
