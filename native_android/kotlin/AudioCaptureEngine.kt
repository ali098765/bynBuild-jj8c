package com.fayrooz.translator

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

class AudioCaptureEngine(
    private val mediaProjection: MediaProjection?,
    private val onAudioChunkReady: suspend (ByteArray) -> Unit
) {
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null

    private val sampleRate = 16000
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    @SuppressLint("MissingPermission")
    fun start(scope: CoroutineScope) {
        stop()
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat).coerceAtLeast(3200)

        audioRecord = try {
            if (mediaProjection != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val config = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(audioFormat)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelConfig)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setAudioPlaybackCaptureConfig(config)
                    .build()
            } else {
                createMicFallback(minBuf)
            }
        } catch (_: Exception) {
            createMicFallback(minBuf)
        }

        if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord = createMicFallback(minBuf)
        }

        audioRecord?.startRecording()

        captureJob = scope.launch(Dispatchers.IO) {
            val readBuffer = ShortArray(1600)
            val pcmCollector = ByteArrayOutputStream()
            var silentFrames = 0
            var speechFrames = 0

            val maxFramesPerChunk = 12
            val minSpeechFrames = 3
            val whisperThresholdRms = 45.0

            while (isActive && audioRecord?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val readCount = audioRecord?.read(readBuffer, 0, readBuffer.size) ?: 0
                if (readCount <= 0) continue

                var sumSq = 0.0
                var peak = 0
                for (i in 0 until readCount) {
                    val s = readBuffer[i].toInt()
                    sumSq += s * s
                    peak = max(peak, abs(s))
                }
                val rms = sqrt(sumSq / readCount)

                val gain = when {
                    peak in 1..2500 -> (16000.0 / peak).coerceAtMost(8.5)
                    peak in 2501..9000 -> (20000.0 / peak).coerceAtMost(3.2)
                    else -> 1.0
                }

                for (i in 0 until readCount) {
                    val boosted = (readBuffer[i] * gain).toInt().coerceIn(-32768, 32767).toShort()
                    pcmCollector.write(boosted.toInt() and 0xFF)
                    pcmCollector.write((boosted.toInt() shr 8) and 0xFF)
                }

                if (rms >= whisperThresholdRms) {
                    speechFrames++
                    silentFrames = 0
                } else {
                    silentFrames++
                }

                val totalFrames = speechFrames + silentFrames
                val readyOnPause = speechFrames >= minSpeechFrames && silentFrames >= 2
                val readyOnMax = speechFrames >= minSpeechFrames && totalFrames >= maxFramesPerChunk

                if (readyOnPause || readyOnMax) {
                    val wavBytes = wrapPcmAsWav(pcmCollector.toByteArray(), sampleRate, 1, 16)
                    pcmCollector.reset()
                    speechFrames = 0
                    silentFrames = 0
                    onAudioChunkReady(wavBytes)
                } else if (speechFrames == 0 && silentFrames > 6) {
                    pcmCollector.reset()
                    silentFrames = 0
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createMicFallback(minBuf: Int): AudioRecord {
        return AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            channelConfig,
            audioFormat,
            minBuf * 2
        )
    }

    private fun wrapPcmAsWav(pcmData: ByteArray, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val totalDataLen = pcmData.size + 36
        val out = ByteArrayOutputStream(pcmData.size + 44)

        fun writeString(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeInt(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShort(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }

        writeString("RIFF")
        writeInt(totalDataLen)
        writeString("WAVE")
        writeString("fmt ")
        writeInt(16)
        writeShort(1)
        writeShort(channels)
        writeInt(sampleRate)
        writeInt(byteRate)
        writeShort(channels * bitsPerSample / 8)
        writeShort(bitsPerSample)
        writeString("data")
        writeInt(pcmData.size)
        out.write(pcmData)
        return out.toByteArray()
    }

    fun stop() {
        captureJob?.cancel()
        captureJob = null
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
    }
}
