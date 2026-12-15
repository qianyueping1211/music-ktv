package com.musicktv.tv.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

class VoiceRecorder {
    private val recording = AtomicBoolean(false)

    val isRecording: Boolean get() = recording.get()

    fun stop() {
        recording.set(false)
    }

    @SuppressLint("MissingPermission")
    suspend fun recordWav16k(maxDurationMs: Long = 5000L): ByteArray? = withContext(Dispatchers.IO) {
        if (!recording.compareAndSet(false, true)) return@withContext null
        val sampleRate = 16000
        val channelConfig = AudioFormat.CHANNEL_IN_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (minBuf <= 0) {
            recording.set(false)
            return@withContext null
        }

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                channelConfig,
                audioFormat,
                minBuf * 2
            ).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                ?: AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    minBuf * 2
                )
        } catch (_: Exception) {
            recording.set(false)
            return@withContext null
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            recording.set(false)
            return@withContext null
        }

        val pcmOut = ByteArrayOutputStream()
        val buf = ByteArray(minBuf)
        val deadline = System.currentTimeMillis() + maxDurationMs

        try {
            recorder.startRecording()
            while (recording.get() && System.currentTimeMillis() < deadline) {
                val read = recorder.read(buf, 0, buf.size)
                if (read > 0) {
                    pcmOut.write(buf, 0, read)
                }
            }
        } catch (_: Exception) {
        } finally {
            recording.set(false)
            try {
                recorder.stop()
            } catch (_: Exception) {
            }
            recorder.release()
        }

        val pcm = pcmOut.toByteArray()
        if (pcm.size < 1600) return@withContext null
        wrapWavHeader(pcm, sampleRate, 1, 16)
    }

    private fun wrapWavHeader(pcm: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = (channels * bitsPerSample / 8).toShort()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + pcm.size)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(bitsPerSample.toShort())
            put("data".toByteArray())
            putInt(pcm.size)
        }.array()
        return header + pcm
    }
}
