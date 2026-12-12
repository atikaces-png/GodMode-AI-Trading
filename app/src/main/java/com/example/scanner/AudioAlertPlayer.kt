package com.example.scanner

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.example.engine.AudioAlertTone
import com.example.model.UserProfile
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.sin

object AudioAlertPlayer {

    private const val SAMPLE_RATE = 44_100
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var lastPlayedMillis: Long = 0L

    fun playAlert(
        profile: UserProfile,
        isVolatility: Boolean,
        bypassCooldown: Boolean = false
    ) {
        val tone = if (isVolatility && profile.audioAlertTone == AudioAlertTone.SONAR_PING.code) {
            AudioAlertTone.URGENT_ALERT
        } else {
            AudioAlertTone.fromCode(profile.audioAlertTone)
        }
        playTone(
            tone = tone,
            volumePct = profile.audioAlertVolumePct.toInt().coerceIn(10, 100),
            isVolatility = isVolatility,
            bypassCooldown = bypassCooldown
        )
    }

    fun playTone(
        tone: AudioAlertTone,
        volumePct: Int,
        isVolatility: Boolean = false,
        bypassCooldown: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        if (!bypassCooldown && now - lastPlayedMillis < 1200L) return
        lastPlayedMillis = now

        val amp = (volumePct.coerceIn(10, 100) / 100.0) * 0.45
        executor.execute {
            runCatching {
                val pcm = buildPcmSamples(tone, isVolatility, amp)
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf, pcm.size * 2)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = (pcm.size * 1000L) / SAMPLE_RATE + 120L
                Thread.sleep(durationMs)
                track.stop()
                track.release()
            }
        }
    }

    internal fun buildPcmSamples(
        tone: AudioAlertTone,
        isVolatility: Boolean,
        amplitude: Double
    ): ShortArray {
        val segments: List<Pair<Double, Int>> = when (tone) {
            AudioAlertTone.SONAR_PING -> listOf(
                880.0 to 110,
                0.0 to 35,
                1320.0 to 180
            )
            AudioAlertTone.CHIME_PULSE -> listOf(
                523.25 to 95,
                659.25 to 95,
                783.99 to 150,
                1046.50 to 210
            )
            AudioAlertTone.TERMINAL_BELL -> listOf(
                1046.50 to 130,
                0.0 to 25,
                1567.98 to 230
            )
            AudioAlertTone.URGENT_ALERT -> if (isVolatility) {
                listOf(
                    987.77 to 90,
                    0.0 to 35,
                    1479.98 to 110,
                    0.0 to 45,
                    987.77 to 90,
                    0.0 to 35,
                    1479.98 to 140
                )
            } else {
                listOf(
                    932.33 to 105,
                    0.0 to 35,
                    1396.91 to 170
                )
            }
        }

        val totalSamples = segments.sumOf { (_, ms) -> (SAMPLE_RATE * ms) / 1000 }
        val out = ShortArray(totalSamples)
        var cursor = 0
        for ((freq, ms) in segments) {
            val count = (SAMPLE_RATE * ms) / 1000
            if (freq <= 0.0) {
                cursor += count
                continue
            }
            val attackSamples = (SAMPLE_RATE * 12) / 1000
            val releaseSamples = (SAMPLE_RATE * 35) / 1000
            for (i in 0 until count) {
                val env = when {
                    i < attackSamples -> i.toDouble() / attackSamples
                    i > count - releaseSamples -> (count - i).toDouble() / releaseSamples
                    else -> 1.0
                }.coerceIn(0.0, 1.0)
                val t = i.toDouble() / SAMPLE_RATE
                val fundamental = sin(2.0 * PI * freq * t)
                val harmonic = 0.25 * sin(2.0 * PI * (freq * 2.0) * t)
                val sample = ((fundamental + harmonic) * 0.8 * amplitude * env * Short.MAX_VALUE)
                    .toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[cursor + i] = sample.toShort()
            }
            cursor += count
        }
        return out
    }
}
