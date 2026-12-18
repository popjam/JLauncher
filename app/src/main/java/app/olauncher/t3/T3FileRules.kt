package app.olauncher.t3

import java.io.InputStream
import java.io.OutputStream

/** Rules for the phone's copies of added files ([T3Files]), kept apart so they can be tested without a phone */
object T3FileRules {

    /** Image types Android can decode and [T3Files] shrinks to JPEG; anything else (SVG, GIF, unknown) is added as it is */
    private val RASTER = setOf("image/jpeg", "image/jpg", "image/pjpeg", "image/png", "image/webp", "image/bmp", "image/x-ms-bmp", "image/heic", "image/heif")

    fun raster(mime: String): Boolean = mime.lowercase().substringBefore(';').trim() in RASTER

    /** Added as a picture (shown as one in the draft): shrinkable types and GIFs; SVG and the rest are files */
    fun picture(mime: String): Boolean = raster(mime) || mime.lowercase().substringBefore(';').trim() == "image/gif"

    /**
     * Copies [input] to [output] but no more than [limit] bytes: the number copied, or -1 as soon as it goes past the limit
     * (the caller deletes what was written). For streams whose size isn't known beforehand.
     */
    fun copyBounded(input: InputStream, output: OutputStream, limit: Long): Long {
        val buf = ByteArray(64 * 1024)
        var done = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) return done
            done += n
            if (done > limit) return -1
            output.write(buf, 0, n)
        }
    }
}
