package org.netmap.capture.record

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.io.File
import java.nio.file.Files

class PcapWriterTest {
    @Test
    fun writesValidPcapWithTruncation() {
        val dir = Files.createTempDirectory("pcap").toFile()
        val w = PcapWriter(dir)
        val small = ByteArray(40) { it.toByte() }
        val big = ByteArray(300) { 7 }
        w.onTunRead(small, 0, small.size)
        w.onTunWrite(big, 0, big.size)
        w.stop()
        val f = File(dir, PcapWriter.FILE_A)
        assertTrue(f.exists())
        DataInputStream(f.inputStream().buffered()).use { s ->
            assertEquals(0xa1b2c3d4L.toInt(), s.readInt())
            assertEquals(2, s.readUnsignedShort())
            assertEquals(4, s.readUnsignedShort())
            s.readInt(); s.readInt()
            assertEquals(PcapWriter.SNAP_LEN, s.readInt())
            assertEquals(101, s.readInt())
            s.readInt(); s.readInt()
            assertEquals(40, s.readInt())
            assertEquals(40, s.readInt())
            val p1 = ByteArray(40); s.readFully(p1)
            assertEquals(small.toList(), p1.toList())
            s.readInt(); s.readInt()
            assertEquals(PcapWriter.SNAP_LEN, s.readInt()) // incl_len gekürzt
            assertEquals(300, s.readInt()) // orig_len
            val p2 = ByteArray(PcapWriter.SNAP_LEN); s.readFully(p2)
            assertEquals(0, s.available())
        }
        dir.deleteRecursively()
    }
}
