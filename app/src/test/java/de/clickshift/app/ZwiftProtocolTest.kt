package de.clickshift.app

import de.clickshift.app.ZwiftProtocol.Button
import de.clickshift.app.ZwiftProtocol.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZwiftProtocolTest {
    /** Builds a button frame the way the controller sends it (active low). */
    private fun rideFrame(vararg pressed: Button): ByteArray {
        var map = 0xFFFFFFFFL
        pressed.forEach { map = map and it.mask.inv() }
        val out = mutableListOf(0x23.toByte(), 0x08)
        var v = map
        while (true) {
            val b = (v and 0x7F).toInt()
            v = v ushr 7
            if (v == 0L) { out += b.toByte(); break }
            out += (b or 0x80).toByte()
        }
        return out.toByteArray()
    }

    @Test
    fun releasedFrameHasNoButtons() {
        // Exact "released" frame used by BikeControl: 0x23 08 FF FF FF FF 0F
        val frame = byteArrayOf(0x23, 0x08, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x0F)
        assertEquals(Message.Buttons(emptySet()), ZwiftProtocol.parse(frame))
    }

    @Test
    fun plusAndBAreDetected() {
        assertEquals(Message.Buttons(setOf(Button.SHIFT_UP_RIGHT)), ZwiftProtocol.parse(rideFrame(Button.SHIFT_UP_RIGHT)))
        assertEquals(Message.Buttons(setOf(Button.B)), ZwiftProtocol.parse(rideFrame(Button.B)))
        assertEquals(
            Message.Buttons(setOf(Button.A, Button.Y)),
            ZwiftProtocol.parse(rideFrame(Button.A, Button.Y)),
        )
    }

    @Test
    fun frameWithAnalogPaddlesStillParsesButtons() {
        // field 3 (length-delimited) after the button map must be skipped
        val frame = rideFrame(Button.B) + byteArrayOf(0x1A, 0x04, 0x08, 0x00, 0x10, 0x00)
        assertEquals(Message.Buttons(setOf(Button.B)), ZwiftProtocol.parse(frame))
    }

    @Test
    fun handshakeReplyIsRecognised() {
        val frame = ZwiftProtocol.RIDE_ON + byteArrayOf(0x02, 0x03, 0x11, 0x22)
        assertTrue(ZwiftProtocol.parse(frame) is Message.HandshakeReply)
    }

    @Test
    fun batteryLevel() {
        // Ride style: field 1 = charging state, field 2 = percent
        assertEquals(Message.Battery(87), ZwiftProtocol.parse(byteArrayOf(0x19, 0x08, 0x00, 0x10, 87)))
        // Click v1 style: field 1 = percent
        assertEquals(Message.Battery(55), ZwiftProtocol.parse(byteArrayOf(0x19, 0x08, 55)))
    }

    @Test
    fun clickV1Frame() {
        // plus pressed (field1 = 0), minus released (field2 = 1)
        val frame = byteArrayOf(0x37, 0x08, 0x00, 0x10, 0x01)
        assertEquals(Message.Buttons(setOf(Button.SHIFT_UP_RIGHT)), ZwiftProtocol.parse(frame))
    }

    @Test
    fun trackerReportsPressAndRelease() {
        val t = ButtonTracker()
        assertEquals(ButtonTracker.Change(listOf(Button.Y), emptyList()), t.update(setOf(Button.Y)))
        // repeated identical frame -> nothing new
        assertEquals(ButtonTracker.Change(emptyList(), emptyList()), t.update(setOf(Button.Y)))
        // second button added while first held
        assertEquals(ButtonTracker.Change(listOf(Button.Z), emptyList()), t.update(setOf(Button.Y, Button.Z)))
        assertEquals(ButtonTracker.Change(emptyList(), listOf(Button.Y, Button.Z)), t.update(emptySet()))
        assertEquals(emptySet<Button>(), t.held)
    }
}
