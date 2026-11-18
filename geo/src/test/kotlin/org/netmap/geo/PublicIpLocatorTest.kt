package org.netmap.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

class PublicIpLocatorTest {
    @Test
    fun buildsQueryAndParsesAnswer() {
        val q = PublicIpLocator.buildQuery(0x1234, "myip.opendns.com")
        // Antwort = Frage + eine A-Antwort mit Kompressionszeiger
        val ans = q.copyOf(q.size + 16)
        ans[2] = 0x81.toByte(); ans[3] = 0x80.toByte(); ans[7] = 1
        val a = byteArrayOf(0xC0.toByte(), 0x0C, 0, 1, 0, 1, 0, 0, 0, 0, 0, 4, 203.toByte(), 0, 113, 7)
        System.arraycopy(a, 0, ans, q.size, 16)
        assertEquals(InetAddress.getByName("203.0.113.7"), PublicIpLocator.parseFirstA(ans, ans.size, 0x1234))
        assertNull(PublicIpLocator.parseFirstA(ans, ans.size, 0x9999))
        assertNull(PublicIpLocator.parseFirstA(ans, 10, 0x1234))
    }
}
