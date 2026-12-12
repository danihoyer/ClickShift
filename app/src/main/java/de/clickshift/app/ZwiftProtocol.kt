package de.clickshift.app

import java.util.UUID

/**
 * Minimal implementation of the BLE protocol spoken by Zwift controllers
 * (Click v2, Ride, Play). Only what is needed to read button presses.
 *
 * Frame layout on the "async" characteristic: first byte = message type,
 * the rest is a protobuf message. For the Click v2 / Ride the button frame is
 * type 0x23 with field 1 = 32-bit button map, where a bit set to 0 means
 * "pressed" (active low).
 */
object ZwiftProtocol {
    const val MANUFACTURER_ID = 0x094A // Zwift, Inc.

    val SERVICE_UUID: UUID = UUID.fromString("00000001-19ca-4651-86e5-fa29dcdd09d1")
    val RIDE_SERVICE_UUID: UUID = UUID.fromString("0000fc82-0000-1000-8000-00805f9b34fb")
    val ASYNC_CHAR_UUID: UUID = UUID.fromString("00000002-19ca-4651-86e5-fa29dcdd09d1")
    val SYNC_RX_CHAR_UUID: UUID = UUID.fromString("00000003-19ca-4651-86e5-fa29dcdd09d1")
    val SYNC_TX_CHAR_UUID: UUID = UUID.fromString("00000004-19ca-4651-86e5-fa29dcdd09d1")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    /** "RideOn" in ASCII. */
    val RIDE_ON = byteArrayOf(0x52, 0x69, 0x64, 0x65, 0x4f, 0x6e)

    /** Handshake for the Click v2: "RideOn" + 0x02 0x03. */
    val CLICK_V2_START = RIDE_ON + byteArrayOf(0x02, 0x03)

    // Message types (first byte of a frame)
    const val TYPE_RIDE_BUTTONS = 0x23
    const val TYPE_CLICK_V1_BUTTONS = 0x37
    const val TYPE_EMPTY = 0x15
    const val TYPE_BATTERY = 0x19

    // Device types (first byte of the manufacturer data in the advertisement)
    const val DEVICE_PLAY_RIGHT = 0x02
    const val DEVICE_PLAY_LEFT = 0x03
    const val DEVICE_RIDE_RIGHT = 0x07
    const val DEVICE_RIDE_LEFT = 0x08
    const val DEVICE_CLICK_V1 = 0x09
    const val DEVICE_CLICK_V2_RIGHT = 0x0A
    const val DEVICE_CLICK_V2_LEFT = 0x0B

    fun deviceTypeLabel(type: Int?): String = when (type) {
        DEVICE_CLICK_V2_RIGHT -> "Click v2 RECHTS (Buchstaben + Plus)"
        DEVICE_CLICK_V2_LEFT -> "Click v2 LINKS (Pfeile + Minus) – braucht Zwift-Freischaltung"
        DEVICE_CLICK_V1 -> "Click v1"
        DEVICE_RIDE_LEFT, DEVICE_RIDE_RIGHT -> "Zwift Ride"
        DEVICE_PLAY_LEFT, DEVICE_PLAY_RIGHT -> "Zwift Play"
        null -> "unbekannt"
        else -> "Typ 0x%02X".format(type)
    }

    /** Buttons as bit masks inside the Ride/Click-v2 button map. */
    enum class Button(val mask: Long, val label: String) {
        LEFT(0x00001, "Pfeil links"),
        UP(0x00002, "Pfeil hoch"),
        RIGHT(0x00004, "Pfeil rechts"),
        DOWN(0x00008, "Pfeil runter"),
        A(0x00010, "A"),
        B(0x00020, "B"),
        Y(0x00040, "Y"),
        Z(0x00080, "Z"),
        SHIFT_UP_LEFT(0x00100, "Minus (links)"),
        SHIFT_DOWN_LEFT(0x00200, "Schalter links unten"),
        POWERUP_LEFT(0x00400, "Powerup links"),
        ONOFF_LEFT(0x00800, "An/Aus links"),
        SHIFT_UP_RIGHT(0x01000, "Plus (rechts)"),
        SHIFT_DOWN_RIGHT(0x02000, "Schalter rechts unten"),
        POWERUP_RIGHT(0x04000, "Powerup rechts"),
        ONOFF_RIGHT(0x08000, "An/Aus rechts"),
    }

    sealed class Message {
        /** Set of buttons currently held down. */
        data class Buttons(val pressed: Set<Button>) : Message()
        data class Battery(val percent: Int) : Message()
        object HandshakeReply : Message()
        object Empty : Message()
        data class Unknown(val type: Int) : Message()
    }

    fun parse(frame: ByteArray): Message {
        if (frame.isEmpty()) return Message.Empty
        if (frame.size >= RIDE_ON.size && frame.copyOfRange(0, RIDE_ON.size).contentEquals(RIDE_ON)) {
            return Message.HandshakeReply
        }
        val type = frame[0].toInt() and 0xFF
        val body = frame.copyOfRange(1, frame.size)
        return when (type) {
            TYPE_RIDE_BUTTONS -> {
                val fields = readVarintFields(body)
                // Field 1 = button map; missing field means 0 = everything pressed,
                // which never happens in practice, so treat "missing" as "nothing pressed".
                val map = fields[1] ?: 0xFFFFFFFFL
                Message.Buttons(Button.values().filter { (map and it.mask) == 0L }.toSet())
            }
            TYPE_CLICK_V1_BUTTONS -> {
                // Click v1 style: field 1 = plus, field 2 = minus, value 0 = pressed.
                val fields = readVarintFields(body)
                val pressed = mutableSetOf<Button>()
                if (fields[1] == 0L) pressed += Button.SHIFT_UP_RIGHT
                if (fields[2] == 0L) pressed += Button.SHIFT_UP_LEFT
                Message.Buttons(pressed)
            }
            TYPE_BATTERY -> {
                val fields = readVarintFields(body)
                // Ride/Click v2: field 2 = percent (field 1 = charging state).
                // Click v1: field 1 = percent.
                val level = fields[2] ?: fields[1] ?: -1L
                Message.Battery(level.toInt())
            }
            TYPE_EMPTY -> Message.Empty
            else -> Message.Unknown(type)
        }
    }

    /**
     * Reads the top-level varint fields of a protobuf message. Fields of other
     * wire types are skipped. Malformed input stops parsing and returns what
     * was read so far.
     */
    fun readVarintFields(data: ByteArray): Map<Int, Long> {
        val result = HashMap<Int, Long>()
        var pos = 0
        fun readVarint(): Long? {
            var shift = 0
            var value = 0L
            while (pos < data.size && shift < 64) {
                val b = data[pos++].toInt() and 0xFF
                value = value or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return value
                shift += 7
            }
            return null
        }
        while (pos < data.size) {
            val key = readVarint() ?: break
            val field = (key ushr 3).toInt()
            when ((key and 0x7).toInt()) {
                0 -> result[field] = readVarint() ?: break
                1 -> pos += 8
                2 -> {
                    val len = readVarint() ?: break
                    pos += len.toInt()
                }
                5 -> pos += 4
                else -> break
            }
        }
        return result
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02x".format(it) }
}
