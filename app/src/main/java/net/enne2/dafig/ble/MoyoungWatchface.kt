package net.enne2.dafig.ble

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.min

/**
 * Moyoung V2 custom watchface ("customize watchface 0") support for the D2.
 *
 * The D2 exposes one editable watchface slot (watchface 0) whose background can be replaced with a
 * 240x240 image; the watch renders its own clock/date elements over it.
 *
 * Reconstructed from Da Fit 2.9.28 and verified against the watch log:
 * - layout query: cmd 0x39 -> response parsed by Y4.C2756b (240x240, thumb 140x140, ORIGINAL)
 * - layout update: cmd 0x38 (M4.C2689j) payload = [timePosition, timeTopContent, timeBottomContent,
 *   RGB565 text color BE(2), md5(32 ASCII)]
 * - background upload: L4.b / com.crrepa.n0.b transfer, data = raw big-endian RGB565 pixels
 *   (R4.b.a(bitmap,false).f(): main image first, then 140x140 thumbnail, both top-down).
 *   Transport: cmd 0x6E size BE4, cmd 0xBA 01 -> packet length, watch requests chunks with
 *   0xB7 [01, index LE4] (written to FEE6 with write-with-response), then 0xB7 [02, crc]
 *   and 0x6E 00 00 00 00 / FF FF FF FF CRC result.
 */
object MoyoungWatchface {

    const val CMD_LAYOUT_SET = 0x38
    const val CMD_LAYOUT_QUERY = 0x39
    const val CMD_TRANSFER = 0xB7
    const val CMD_TRANSFER_SIZE = 0x6E
    const val CMD_INFO = 0xBA

    const val DEFAULT_MAIN_SIZE = 240
    const val DEFAULT_THUMB_SIZE = 140

    data class Info(val apiVersion: Int, val feature: Int)

    data class Layout(
        val timePosition: Int = 0,
        val timeTopContent: Int = 0,
        val timeBottomContent: Int = 1,
        val textColor565: Int = 0xFFFF,
        val md5: String = "0".repeat(32),
        val width: Int = DEFAULT_MAIN_SIZE,
        val height: Int = DEFAULT_MAIN_SIZE,
        val thumbWidth: Int = DEFAULT_THUMB_SIZE,
        val thumbHeight: Int = DEFAULT_THUMB_SIZE,
        val compression: Int = 255 // ORIGINAL
    )

    /** Cmd 0xBA payload 02 -> JieLi watchface apiVersion/feature. */
    fun parseInfo(payload: ByteArray): Info? {
        if (payload.size < 3 || (payload[0].toInt() and 0xFF) != 0x02) return null
        return Info(payload[1].toInt() and 0xFF, payload[2].toInt() and 0xFF)
    }

    /** Cmd 0x39 has no payload. */
    fun layoutQueryPayload(): ByteArray = ByteArray(0)

    /**
     * Cmd 0x38 payload (37 bytes): time layout fields, RGB565 color big-endian, 32-byte md5.
     * Mirrors M4.C2689j.a(CRPWatchFaceLayoutInfo): RGBUtils.rgb565(color) -> int2twoBytesOfBig.
     */
    fun layoutSetPayload(layout: Layout, md5: String): ByteArray {
        val b = ByteArray(37)
        b[0] = (layout.timePosition and 0xFF).toByte()
        b[1] = (layout.timeTopContent and 0xFF).toByte()
        b[2] = (layout.timeBottomContent and 0xFF).toByte()
        var color = layout.textColor565 and 0xFFFF
        if (color == 0x0821) color += 1 // Da Fit avoids COMPRESSION_HEAD (2081) collision
        b[3] = ((color ushr 8) and 0xFF).toByte()
        b[4] = (color and 0xFF).toByte()
        val mdText = md5.lowercase().padEnd(32, '0').take(32)
        for (i in 0 until 32) {
            val nibble = Character.digit(mdText[i], 16).coerceAtLeast(0)
            b[5 + i] = nibble.toByte()
        }
        return b
    }

    /** Parses the cmd 0x39 response exactly like Y4.C2756b.a. */
    fun parseLayoutResponse(payload: ByteArray): Layout? {
        if (payload.size < 37) return null
        val timePos = payload[0].toInt() and 0xFF
        val top = payload[1].toInt() and 0xFF
        val bottom = payload[2].toInt() and 0xFF
        val color = ((payload[3].toInt() and 0xFF) shl 8) or (payload[4].toInt() and 0xFF)
        val md5 = (5 until 37).joinToString("") { "%X".format(payload[it].toInt() and 0x0F) }
        val extra = payload.size - 37
        if (extra == 4) {
            return Layout(
                timePosition = timePos,
                timeTopContent = top,
                timeBottomContent = bottom,
                textColor565 = color,
                md5 = md5,
                width = 240,
                height = 240,
                thumbWidth = 140,
                thumbHeight = 140,
                compression = 0 // LZO
            )
        }
        if (extra != 9) {
            return Layout(
                timePosition = timePos,
                timeTopContent = top,
                timeBottomContent = bottom,
                textColor565 = color,
                md5 = md5,
                width = 240,
                height = 240,
                thumbWidth = 140,
                thumbHeight = 140,
                compression = 255 // ORIGINAL
            )
        }
        val width = ((payload[37].toInt() and 0xFF) shl 8) or (payload[38].toInt() and 0xFF)
        val thumbWidth = ((payload[39].toInt() and 0xFF) shl 8) or (payload[40].toInt() and 0xFF)
        val height = ((payload[41].toInt() and 0xFF) shl 8) or (payload[42].toInt() and 0xFF)
        val thumbHeight = ((payload[43].toInt() and 0xFF) shl 8) or (payload[44].toInt() and 0xFF)
        val compression = payload[45].toInt() and 0xFF
        return Layout(
            timePosition = timePos,
            timeTopContent = top,
            timeBottomContent = bottom,
            textColor565 = color,
            md5 = md5,
            width = width,
            height = height,
            thumbWidth = thumbWidth,
            thumbHeight = thumbHeight,
            compression = compression
        )
    }

    /** Cmd 0x6E payload: total upload length, big-endian 4 bytes. */
    fun transferSizePayload(length: Int): ByteArray = byteArrayOf(
        ((length ushr 24) and 0xFF).toByte(),
        ((length ushr 16) and 0xFF).toByte(),
        ((length ushr 8) and 0xFF).toByte(),
        (length and 0xFF).toByte()
    )

    /** Cmd 0x6E payload after CRC check: 00 00 00 00 ok, FF FF FF FF fail. */
    fun transferCheckPayload(ok: Boolean): ByteArray =
        if (ok) ByteArray(4) else ByteArray(4) { 0xFF.toByte() }

    /**
     * Builds the ORIGINAL (uncompressed) watchface background payload:
     * main bitmap pixels then thumbnail pixels, row-major top-down, each pixel RGB565 big-endian.
     * Matches R4.b.a(bitmap,false).f() (c()) and the concatenation in com.crrepa.n0.b.
     */
    fun buildBackgroundData(bitmap: Bitmap, thumb: Bitmap): ByteArray {
        val main = rgb565BigEndian(bitmap)
        val th = rgb565BigEndian(thumb)
        val out = ByteArray(main.size + th.size)
        System.arraycopy(main, 0, out, 0, main.size)
        System.arraycopy(th, 0, out, main.size, th.size)
        return out
    }

    private fun rgb565BigEndian(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val out = ByteArray(w * h * 2)
        var o = 0
        for (c in px) {
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            var v = ((r shr 3) shl 11) or ((g shr 2) shl 5) or (b shr 3)
            if (v == 2081) v += 1
            out[o++] = ((v ushr 8) and 0xFF).toByte()
            out[o++] = (v and 0xFF).toByte()
        }
        return out
    }

    /** MD5 (32 lowercase hex chars) of the bitmap encoded as PNG, as Da Fit stores it in the layout. */
    fun md5OfPng(bitmap: Bitmap): String {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        val digest = MessageDigest.getInstance("MD5").digest(baos.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Center-crops src into w×h, applies circle / rounded mask (black outside), returns ARGB_8888. */
    fun prepareBitmap(src: Bitmap, w: Int, h: Int, cornerRadius: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        val sw = src.width
        val sh = src.height
        val side = min(sw, sh)
        val sx = (sw - side) / 2
        val sy = (sh - side) / 2
        val srcRect = Rect(sx, sy, sx + side, sy + side)
        val dstRect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.save()
        if (cornerRadius > 0) {
            val path = Path()
            val r = cornerRadius.toFloat().coerceAtMost(min(w, h) / 2f)
            path.addRoundRect(dstRect, r, r, Path.Direction.CW)
            canvas.clipPath(path)
        }
        canvas.drawBitmap(src, srcRect, dstRect, paint)
        canvas.restore()
        return out
    }

    /** CRC-16 as implemented by com.crrepa.n0.e.a(bytes, 0xFEEA): returns [hi, lo]. */
    fun crc16(data: ByteArray, start: Int, end: Int, init: Int = 0xFEEA): ByteArray {
        var crc = init and 0xFFFF
        for (i in start until end) {
            val b = data[i].toInt() and 0xFF
            val swapped = ((crc and 0xFF) shl 8) or ((crc and 0xFF00) ushr 8)
            var x = swapped xor b
            x = x xor ((x and 0xFF) ushr 4)
            x = x xor ((x and 0xFF) shl 12)
            crc = (x xor ((x and 0xFF) shl 5)) and 0xFFFF
        }
        return byteArrayOf(((crc ushr 8) and 0xFF).toByte(), (crc and 0xFF).toByte())
    }

    fun crc16Value(data: ByteArray): Int {
        val c = crc16(data, 0, data.size)
        return ((c[0].toInt() and 0xFF) shl 8) or (c[1].toInt() and 0xFF)
    }
}
