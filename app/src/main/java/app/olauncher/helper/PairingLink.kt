package app.olauncher.helper

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * The server and pairing key in one link, `jlauncher://pair?url=…&key=…`, which the Mac app reads from a
 * QR code (or from the link pasted whole), so neither has to be typed.
 */
object PairingLink {
    fun make(url: String, key: String): String =
        "jlauncher://pair?url=" + URLEncoder.encode(url, "UTF-8") + "&key=" + URLEncoder.encode(key, "UTF-8")

    /** The server and key in [link], or null when it isn't a pairing link */
    fun read(link: String): Pair<String, String>? {
        val text = link.trim()
        if (!text.startsWith("jlauncher://pair?")) return null
        val query = text.substringAfter('?').split('&').mapNotNull { part ->
            val (name, value) = part.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            name to URLDecoder.decode(value, "UTF-8")
        }.toMap()
        val url = query["url"]?.takeIf { it.isNotBlank() } ?: return null
        val key = query["key"]?.takeIf { it.isNotBlank() } ?: return null
        return url to key
    }

    /** [text] as a QR code [size] pixels square, black on white with a quiet border */
    fun qr(text: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2))
        val pixels = IntArray(size * size) { i -> if (matrix.get(i % size, i / size)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
