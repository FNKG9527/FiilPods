package moe.chenxy.fiilpods.f048

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class F048RecordingProtocolTest {

    @Test
    fun wrapAndExtract55aaMixedWithMate() {
        val inner = F048RecordingProtocol.buildInnerFrame(
            F048RecordingProtocol.CMD_TYPE_AUDIO,
            byteArrayOf(0x1E, 0x00, 0x01),
            msgId = 1,
        )
        val frame = F048RecordingProtocol.wrap55aa(inner)
        val mate = byteArrayOf(0x04, 0x27, 0x02, 0x00, 0x05, 0x01, 0x03, 0x5A, 0x5A, 0x46)

        val (inners, rest) = F048RecordingProtocol.extract55aaFromBuffer(frame + mate)
        assertEquals(1, inners.size)
        assertArrayEquals(inner, inners[0])
        assertArrayEquals(mate, rest)

        // Half-packet test
        val (a, ra) = F048RecordingProtocol.extract55aaFromBuffer(frame.copyOfRange(0, 6))
        assertTrue(a.isEmpty())
        val (b, rb) = F048RecordingProtocol.extract55aaFromBuffer(ra + frame.copyOfRange(6, frame.size) + mate)
        assertEquals(1, b.size)
        assertArrayEquals(inner, b[0])
        assertArrayEquals(mate, rb)
    }

    @Test
    fun parseSurplusAndEqAndKeys() {
        val bb = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        bb.putInt(10 * 60 * 2048)
        bb.putInt(25 * 60 * 2048)
        val surplus = F048RecordingProtocol.parseRecordSurplus(bb.array())
        assertNotNull(surplus)
        assertEquals(10, surplus!!.leftMinutes)
        assertEquals(25, surplus.rightMinutes)

        val eq = F048RecordingProtocol.parseF048Eq(byteArrayOf(5, 15, -6, -2, 0, 3, 6))
        assertNotNull(eq)
        assertEquals("自定义", eq!!.modeLabel)
        assertEquals(listOf(-6, -2, 0, 3, 6), eq.bands)
        assertArrayEquals(byteArrayOf(5, 15, -6, -2, 0, 3, 6), eq.toBytes())
    }

    @Test
    fun rawOpusToOggContainsHeaders() {
        val fake = ByteArray(120) { if (it % 40 == 0) 0xB8.toByte() else 0x00 }
        val ogg = F048RecordingProtocol.rawOpusToOgg(fake)
        val text = String(ogg, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("OggS"))
        assertTrue(text.contains("OpusHead"))
        assertTrue(text.contains("OpusTags"))
    }
}
