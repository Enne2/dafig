package net.enne2.dafig.ble

/**
 * Payload builders and parsers for alarms, step goal, contacts and find-phone, as reconstructed
 * from Da Fit 2.9.28 (M4/x, M4/C, M4/J, Y4/l, Y4/D) and verified on the D2.
 */
object MoyoungSettings {

    data class Alarm(
        val id: Int,
        val hour: Int,
        val minute: Int,
        val repeatMask: Int,
        val enabled: Boolean,
        val dateCode: Int = 0
    )

    data class ContactConfig(
        val supported: Boolean,
        val count: Int,
        val width: Int,
        val height: Int,
        val nameLength: Int
    )

    /** Cmd 0x61 without payload: makes the watch ring (Da Fit findBand). */
    fun findDevicePayload(): ByteArray = ByteArray(0)

    /** Cmd 0x53 payload 0x0C: direct vibration pulse (Da Fit sendBoundVibration; verified on D2). */
    fun boundVibrationPayload(): ByteArray = byteArrayOf(0x0C)

    /** Cmd 0x67: watch audio volume (sub 0x0D max, 0x0C current). */
    fun maxVolumePayload(volume: Int): ByteArray = byteArrayOf(0x0D, volume.coerceIn(0, 15).toByte())
    fun currentVolumePayload(volume: Int): ByteArray = byteArrayOf(0x0C, volume.coerceIn(0, 15).toByte())

    /** Cmd 0x7D: screen auto-lock timeout in seconds (5..30; 255 = always on if supported). */
    fun displayTimePayload(seconds: Int): ByteArray {
        val value = if (seconds >= 255) 255 else seconds.coerceIn(5, 30)
        return byteArrayOf(value.toByte())
    }

    /** Cmd 0x18: quick view / wake on wrist raise. */
    fun quickViewPayload(enabled: Boolean): ByteArray = byteArrayOf(if (enabled) 1 else 0)

    /**
     * Cmd 0x72: quick view active period. Set payload is four raw bytes
     * (startH, startM, endH, endM); the query response uses two LE minutes (Moyoung quirk).
     */
    /** Cmd 0x31: current time, 4-byte BE epoch (local wall clock parsed as GMT+8, as Da Fit C0.b) + 0x08. */
    fun timePayload(now: java.util.Date = java.util.Date()): ByteArray {
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val wall = sdf.format(now)
        sdf.timeZone = java.util.TimeZone.getTimeZone("GMT+8")
        val millis = sdf.parse(wall)?.time ?: now.time
        val secs = millis / 1000
        return byteArrayOf(
            ((secs ushr 24) and 0xFF).toByte(), ((secs ushr 16) and 0xFF).toByte(),
            ((secs ushr 8) and 0xFF).toByte(), (secs and 0xFF).toByte(), 0x08
        )
    }

    /** Cmd 0xBB: timezone, payload 0x07 0x00 + signed 32-bit LE offset seconds (Da Fit C0.c). */
    fun timezonePayload(): ByteArray {
        val off = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
        return byteArrayOf(
            0x07, 0x00,
            (off and 0xFF).toByte(), ((off shr 8) and 0xFF).toByte(),
            ((off shr 16) and 0xFF).toByte(), ((off shr 24) and 0xFF).toByte()
        )
    }

    fun quickViewRangePayload(startHour: Int = 0, startMinute: Int = 0, endHour: Int = 23, endMinute: Int = 59): ByteArray =
        byteArrayOf(
            startHour.coerceIn(0, 23).toByte(),
            startMinute.coerceIn(0, 59).toByte(),
            endHour.coerceIn(0, 23).toByte(),
            endMinute.coerceIn(0, 59).toByte()
        )

    /** Cmd 0xB8: vibration strength (0x00 set + 1..3, 0x01 query). */
    fun vibrationStrengthPayload(strength: Int): ByteArray = byteArrayOf(0x00, strength.coerceIn(1, 3).toByte())

    /** Cmd 0x1C: enables "other apps" notifications on the watch (Da Fit sendOtherMessageState). */
    fun otherMessageStatePayload(enabled: Boolean): ByteArray = byteArrayOf(if (enabled) 1 else 0)

    // -------------------------------------------------------------- alarms

    fun alarmRecord(id: Int, hour: Int, minute: Int, repeatMask: Int, enabled: Boolean, dateCode: Int = 0): ByteArray {
        val type: Int = when {
            repeatMask == 0 -> 0
            repeatMask == 127 -> 1
            else -> 2
        }
        return byteArrayOf(
            id.toByte(),
            if (enabled) 1 else 0,
            type.toByte(),
            hour.toByte(),
            minute.toByte(),
            ((dateCode shr 8) and 0xFF).toByte(),
            (dateCode and 0xFF).toByte(),
            repeatMask.toByte()
        )
    }

    fun queryAlarmsPayload(): ByteArray = byteArrayOf(0x15, 0x04)

    fun addAlarmPayload(id: Int, hour: Int, minute: Int, repeatMask: Int, enabled: Boolean): ByteArray =
        byteArrayOf(0x05, 0x00) + alarmRecord(id, hour, minute, repeatMask, enabled)

    fun deleteAlarmPayload(id: Int): ByteArray = byteArrayOf(0x05, 0x02, id.toByte())

    fun deleteAllAlarmsPayload(): ByteArray = byteArrayOf(0x05, 0x03)

    /** Response to query alarms: [0x15, ?, ?, record(8) ...]. */
    fun parseAlarmList(payload: ByteArray): List<Alarm> {
        val out = ArrayList<Alarm>()
        var i = 3
        while (i + 7 < payload.size) {
            val id = payload[i].toInt() and 0xFF
            val enabled = payload[i + 1].toInt() == 1
            val type = payload[i + 2].toInt() and 0xFF
            val hour = payload[i + 3].toInt() and 0xFF
            val minute = payload[i + 4].toInt() and 0xFF
            val dateCode = ((payload[i + 5].toInt() and 0xFF) shl 8) or (payload[i + 6].toInt() and 0xFF)
            val mask = when (type) {
                1 -> 127
                0 -> 0
                else -> payload[i + 7].toInt() and 0xFF
            }
            out.add(Alarm(id, hour, minute, mask, enabled, dateCode))
            i += 8
        }
        return out
    }

    // ------------------------------------------------------------ contacts

    fun queryContactConfigPayload(): ByteArray = byteArrayOf(0x00)

    fun queryContactCountPayload(): ByteArray = byteArrayOf((-18).toByte())

    fun deleteContactPayload(id: Int): ByteArray = byteArrayOf(0x01, id.toByte())

    /** Save contact: [02, id, 01, w, h, addr 4B BE, name 20B, number 20B] (49 bytes). */
    fun saveContactPayload(id: Int, name: String, number: String, nameLength: Int = 20): ByteArray {
        val len = nameLength.coerceAtLeast(20)
        val out = ByteArray(9 + len + 20)
        out[0] = 0x02
        out[1] = id.toByte()
        out[2] = 0x01
        out[3] = 0
        out[4] = 0
        // address at 5..8 = 0
        copyPadded(name, out, 9, len)
        copyPadded(number, out, 9 + len, 20)
        return out
    }

    private fun copyPadded(text: String, target: ByteArray, offset: Int, size: Int) {
        var bytes = text.toByteArray(Charsets.UTF_8)
        while (bytes.size > size) bytes = text.substring(0, text.length - 1).toByteArray(Charsets.UTF_8)
        System.arraycopy(bytes, 0, target, offset, bytes.size)
    }

    fun parseContactConfig(payload: ByteArray): ContactConfig? {
        if (payload.size < 4 || payload[0].toInt() != 0) return null
        val count = payload[1].toInt() and 0xFF
        val width = payload[2].toInt() and 0xFF
        val height = payload[3].toInt() and 0xFF
        val nameLength = if (payload.size >= 5) payload[4].toInt() and 0xFF else 20
        return ContactConfig(count != 0, count, width, height, nameLength)
    }

    /** Response [0xFE, id, status] → (id, success). */
    fun parseContactResult(payload: ByteArray): Pair<Int, Boolean>? {
        if (payload.size < 3 || (payload[0].toInt() and 0xFF) != 0xFE) return null
        val id = payload[1].toInt() and 0xFF
        val ok = payload[2].toInt() == 0
        return id to ok
    }

    // ------------------------- automatic heart-rate measurement (Da Fit timing heart rate)

    /**
     * Raw watch values for the automatic HR interval: 0 = off, 1/2/4/6 = 5/10/20/30 minutes.
     * Da Fit: BandTimingHeartRateProvider.HEART_RATE_INTERVAL_ARRAY = {1, 2, 4, 6}, label = value * 5 min.
     * Set: cmd 0x1F [value]; query state: cmd 0x2F no payload -> response 0x2F [value].
     */
    val HR_INTERVAL_VALUES = intArrayOf(0, 1, 2, 4, 6)

    fun hrIntervalLabel(value: Int): String = when (value) {
        0 -> "OFF"
        1 -> "5 MIN"
        2 -> "10 MIN"
        4 -> "20 MIN"
        6 -> "30 MIN"
        else -> "?"
    }

    fun hrIntervalPayload(value: Int): ByteArray =
        byteArrayOf((if (value in HR_INTERVAL_VALUES) value else 0).toByte())
}
