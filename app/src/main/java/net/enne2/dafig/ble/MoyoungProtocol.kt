package net.enne2.dafig.ble

import java.util.UUID

/**
 * Moyoung V2 BLE protocol, as reconstructed from the Da Fit APK (com.crrepa.band.dafit 2.9.28)
 * and verified against the D2 watch (firmware MOY-B4E2-2.0.2, manufacturer MOYOUNG-V2).
 */
object MoyoungProtocol {

    private fun uuid(s: String): UUID = UUID.fromString("0000$s-0000-1000-8000-00805f9b34fb")

    // FEEA application service: FEE1 activity/status, FEE2 command write, FEE3 response notify.
    val SERVICE_DATA: UUID = uuid("feea")
    val CHAR_STATUS: UUID = uuid("fee1")
    val CHAR_WRITE: UUID = uuid("fee2")
    /** Secondary write characteristic used for large transfers (watchface packages). */
    val CHAR_WRITE_CHUNK: UUID = uuid("fee6")
    val CHAR_NOTIFY: UUID = uuid("fee3")

    // Standard GATT services exposed by the watch.
    val SERVICE_DEVICE_INFO: UUID = uuid("180a")
    val CHAR_MODEL: UUID = uuid("2a24")
    val CHAR_SERIAL: UUID = uuid("2a25")
    val CHAR_FIRMWARE_REV: UUID = uuid("2a26")
    val CHAR_HARDWARE_REV: UUID = uuid("2a27")
    val CHAR_SOFTWARE_REV: UUID = uuid("2a28")
    val CHAR_MANUFACTURER: UUID = uuid("2a29")

    val SERVICE_BATTERY: UUID = uuid("180f")
    val CHAR_BATTERY: UUID = uuid("2a19")

    val SERVICE_HEART_RATE: UUID = uuid("180d")
    val CHAR_HEART_RATE: UUID = uuid("2a37")

    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_DEVICE_QUERY: Int = 0x5A
    const val SUB_MANUFACTURER: Int = 0x00
    const val SUB_FIRMWARE: Int = 0x01
    const val SUB_APP_VERSION: Int = 0x08

    const val FRAME_HEADER_0: Byte = 0xFE.toByte()
    const val FRAME_HEADER_1: Byte = 0xEA.toByte()

    /** Builds a Moyoung V2 frame: FE EA <sizeHi> <sizeLo> <cmd> <payload...>, size = payload + 5. */
    fun encode(cmd: Int, payload: ByteArray = ByteArray(0), mtu20: Boolean = false): ByteArray {
        val size = payload.size + 5
        val out = ByteArray(size)
        out[0] = FRAME_HEADER_0
        out[1] = FRAME_HEADER_1
        out[2] = if (mtu20) 0x10 else (((size shr 8) + 0x20) and 0xFF).toByte()
        out[3] = (size and 0xFF).toByte()
        out[4] = cmd.toByte()
        if (payload.isNotEmpty()) payload.copyInto(out, 5)
        return out
    }

    data class Frame(val cmd: Int, val payload: ByteArray)

    /**
     * Reassembles frames across BLE notifications.
     * Size decoding matches Da Fit's parser: 0x10 means "MTU 20 mode, one byte length",
     * otherwise size = ((hi & 1) << 8) | lo.
     */
    class FrameParser {
        private val buffer = ArrayList<Byte>(512)

        fun feed(chunk: ByteArray): List<Frame> {
            chunk.forEach { buffer.add(it) }
            val frames = ArrayList<Frame>()
            while (buffer.size >= 4) {
                if (buffer[0] != FRAME_HEADER_0 || buffer[1] != FRAME_HEADER_1) {
                    buffer.removeAt(0)
                    continue
                }
                val hi = buffer[2].toInt() and 0xFF
                val lo = buffer[3].toInt() and 0xFF
                val size = if (hi == 0x10) lo else (((hi and 1) shl 8) or lo)
                if (size < 5) {
                    buffer.removeAt(0)
                    continue
                }
                if (buffer.size < size) break
                val frame = ByteArray(size) { buffer[it] }
                repeat(size) { buffer.removeAt(0) }
                frames.add(Frame(frame[4].toInt() and 0xFF, frame.copyOfRange(5, size)))
            }
            return frames
        }

        fun reset() = buffer.clear()
    }

    /** Advertisement device info, from the 0x16 service-data record (UUID FEEA little endian). */
    data class AdvInfo(
        val firmwareType: String,
        val platform: Int,
        val chipId: Int,
        val function: Int
    ) {
        val platformLabel: String
            get() = when (platform) {
                1 -> "NORDIC"
                2 -> "HUNTERSUN"
                3 -> "REALTEK"
                4 -> "GOODIX"
                5 -> "SIFLI"
                6 -> "JIELI"
                7 -> "BLUETRUM"
                8 -> "HISILICON"
                else -> "SCONOSCIUTA"
            }
    }

    fun parseAdvInfo(scanRecord: ByteArray?): AdvInfo? {
        if (scanRecord == null) return null
        var i = 0
        while (i + 1 < scanRecord.size) {
            val len = scanRecord[i].toInt() and 0xFF
            if (len == 0) break
            val type = scanRecord[i + 1].toInt() and 0xFF
            val dataStart = i + 2
            val dataEnd = minOf(i + 1 + len, scanRecord.size)
            if (type == 0x16 && dataEnd - dataStart >= 8) {
                val d = scanRecord.copyOfRange(dataStart, dataEnd)
                if (d[0] == 0xEA.toByte() && d[1] == 0xFE.toByte()) {
                    val fwType = String(d, 2, 3, Charsets.US_ASCII)
                    val platform = d[5].toInt() and 0xFF
                    val chipId = d[6].toInt() and 0xFF
                    val function = ((d[8].toInt() and 0xFF) shl 8) or (d[7].toInt() and 0xFF)
                    return AdvInfo(fwType, platform, chipId, function)
                }
            }
            i += 1 + len
        }
        return null
    }

    fun hex(bytes: ByteArray): String =
        bytes.joinToString(" ") { "%02X".format(it) }
}
