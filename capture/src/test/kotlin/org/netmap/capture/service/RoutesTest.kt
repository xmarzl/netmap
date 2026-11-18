package org.netmap.capture.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutesTest {
    private val routes = Routes.complement(Routes.LOCAL_V4)

    private fun covered(ip: String): Boolean {
        val a = Routes.parse("$ip/32").address
        return routes.any { r ->
            val mask = if (r.length == 0) 0L else (0xFFFFFFFFL shl (32 - r.length)) and 0xFFFFFFFFL
            (a and mask) == (r.address and mask)
        }
    }

    @Test
    fun publicAddressesAreRouted() {
        for (ip in listOf("1.1.1.1", "8.8.8.8", "9.9.9.9", "93.184.216.34", "142.250.0.1", "223.255.255.255", "11.0.0.1", "172.32.0.1")) {
            assertTrue(ip, covered(ip))
        }
    }

    @Test
    fun localAddressesAreExcluded() {
        for (ip in listOf("10.1.2.3", "192.168.178.1", "172.16.5.5", "127.0.0.1", "169.254.1.1", "224.0.0.251", "239.255.255.250", "255.255.255.255", "100.64.0.1")) {
            assertFalse(ip, covered(ip))
        }
    }

    @Test
    fun routesDoNotOverlapAndCoverExactly() {
        val total = routes.sumOf { 1L shl (32 - it.length) }
        val excluded = Routes.LOCAL_V4.sumOf { 1L shl (32 - it.length) }
        assertEquals((1L shl 32) - excluded, total)
    }
}
