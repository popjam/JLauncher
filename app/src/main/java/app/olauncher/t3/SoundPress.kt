package app.olauncher.t3

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

class Wav(val rate: Int, val channels: Int, val from: Int, val length: Int) {

    companion object {
        private fun ByteArray.word(at: Int) = (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8)
        private fun ByteArray.long(at: Int) = word(at) or (word(at + 2) shl 16)
        private fun ByteArray.name(at: Int) = String(this, at, 4, Charsets.US_ASCII)

        fun read(b: ByteArray): Wav? {
            if (b.size < 44 || b.name(0) != "RIFF" || b.name(8) != "WAVE") return null
            var at = 12
            var rate = 0
            var channels = 0
            while (at + 8 <= b.size) {
                val size = b.long(at + 4)
                val body = at + 8
                if (size < 0) return null
                when (b.name(at)) {
                    "fmt " -> {
                        if (size < 16 || body + 16 > b.size || b.word(body) != 1 || b.word(body + 14) != 16) return null
                        channels = b.word(body + 2)
                        rate = b.long(body + 4)
                    }
                    "data" -> {
                        if (rate <= 0 || channels !in 1..2) return null
                        val length = minOf(size, b.size - body)
                        return Wav(rate, channels, body, length - length % (channels * 2)).takeIf { it.length > 0 }
                    }
                }
                at = body + size + size % 2
            }
            return null
        }
    }
}

object SoundPress {

    private const val BITS_EACH = 48_000
    private const val WAIT_US = 10_000L
    private const val MOST_ROUNDS = 20_000

    fun press(wav: ByteArray, to: File): Boolean {
        val sound = Wav.read(wav) ?: return false
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sound.rate, sound.channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITS_EACH * sound.channels)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val muxer = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                return run(codec, muxer, wav, sound)
            } finally {
                muxer.release()
            }
        } finally {
            codec.release()
        }
    }

    private fun run(codec: MediaCodec, muxer: MediaMuxer, wav: ByteArray, sound: Wav): Boolean {
        val info = MediaCodec.BufferInfo()
        val each = sound.channels * 2
        var sent = 0
        var ended = false
        var track = -1
        repeat(MOST_ROUNDS) {
            if (!ended) {
                val i = codec.dequeueInputBuffer(WAIT_US)
                if (i >= 0) {
                    val room = codec.getInputBuffer(i)!!
                    val size = minOf(room.remaining() / each * each, sound.length - sent)
                    room.put(wav, sound.from + sent, size)
                    ended = sent + size >= sound.length
                    codec.queueInputBuffer(i, 0, size, sent.toLong() / each * 1_000_000 / sound.rate, if (ended) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    sent += size
                }
            }
            val o = codec.dequeueOutputBuffer(info, WAIT_US)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (o >= 0) {
                val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (!config && info.size > 0 && track >= 0) muxer.writeSampleData(track, codec.getOutputBuffer(o)!!, info)
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    if (track < 0) return false
                    muxer.stop()
                    return true
                }
            }
        }
        return false
    }
}
