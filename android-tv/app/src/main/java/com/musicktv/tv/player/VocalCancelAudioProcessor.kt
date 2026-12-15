package com.musicktv.tv.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Real-time KTV stereo audio processor:
 * - channelMode = "left": duplicate Left channel to L & R (classic KTV left-channel track)
 * - channelMode = "right": duplicate Right channel to L & R (classic KTV right-channel track)
 * - channelMode = "auto"/"swap_track":
 *     vocalMix = 1.0f -> pure passthrough (Original)
 *     vocalMix < 0.99f -> center-channel vocal reducer (Guide / Accompaniment fallback for MP3)
 */
@OptIn(UnstableApi::class)
class VocalCancelAudioProcessor : BaseAudioProcessor() {
    @Volatile
    var vocalMix: Float = 1.0f

    @Volatile
    var channelMode: String = "auto"

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount != 2) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val ch = channelMode
        val mix = vocalMix.coerceIn(0f, 1f)
        val out = replaceOutputBuffer(remaining)

        if (ch == "left") {
            while (inputBuffer.remaining() >= 4) {
                val l = inputBuffer.short
                inputBuffer.short // discard right
                out.putShort(l)
                out.putShort(l)
            }
            out.flip()
            return
        }

        if (ch == "right") {
            while (inputBuffer.remaining() >= 4) {
                inputBuffer.short // discard left
                val r = inputBuffer.short
                out.putShort(r)
                out.putShort(r)
            }
            out.flip()
            return
        }

        if (mix >= 0.99f) {
            out.put(inputBuffer)
            out.flip()
            return
        }

        val cancelWeight = 1.0f - mix
        while (inputBuffer.remaining() >= 4) {
            val l = inputBuffer.short.toFloat()
            val r = inputBuffer.short.toFloat()
            val side = (l - r) * 0.72f
            val outL = (l * mix + side * cancelWeight).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            val outR = (r * mix - side * cancelWeight).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out.putShort(outL.toShort())
            out.putShort(outR.toShort())
        }
        out.flip()
    }
}
