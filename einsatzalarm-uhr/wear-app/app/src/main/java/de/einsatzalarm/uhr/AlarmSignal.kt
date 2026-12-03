package de.einsatzalarm.uhr

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlin.math.PI
import kotlin.math.sin

/**
 * Lauter Alarmton (Zweiklang in Dauerschleife) und Dauervibration.
 * Der Ton läuft über den Wecker-Kanal und ist daher auch bei lautloser Uhr hörbar.
 */
class AlarmSignal(context: Context) {
    private val ctx = context.applicationContext
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private var track: AudioTrack? = null
    private var previousVolume = -1

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Vibrator::class.java)
        }

    private val alarmAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun start() {
        startSound()
        startVibration()
    }

    fun stop() {
        try {
            track?.stop()
        } catch (_: Exception) {
        }
        track?.release()
        track = null
        if (previousVolume >= 0) {
            try {
                audio.setStreamVolume(AudioManager.STREAM_ALARM, previousVolume, 0)
            } catch (_: Exception) {
            }
            previousVolume = -1
        }
        vibrator?.cancel()
    }

    private fun startSound() {
        if (track != null) return
        try {
            if (previousVolume < 0) previousVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        } catch (e: Exception) {
            Log.w(TAG, "Lautstärke konnte nicht gesetzt werden", e)
        }
        try {
            val samples = buildTone()
            val t = AudioTrack.Builder()
                .setAudioAttributes(alarmAttributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(samples.size * 2)
                .build()
            t.write(samples, 0, samples.size)
            t.setLoopPoints(0, samples.size, -1)
            t.setVolume(AudioTrack.getMaxVolume())
            t.play()
            track = t
        } catch (e: Exception) {
            Log.e(TAG, "Alarmton konnte nicht abgespielt werden", e)
        }
    }

    private fun startVibration() {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val timings = longArrayOf(0, 900, 300, 900, 300, 300, 200, 300, 600)
        val amplitudes = intArrayOf(0, 255, 0, 255, 0, 255, 0, 255, 0)
        val effect = if (v.hasAmplitudeControl()) {
            VibrationEffect.createWaveform(timings, amplitudes, 0)
        } else {
            VibrationEffect.createWaveform(timings, 0)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(effect, alarmAttributes)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Vibration fehlgeschlagen", e)
        }
    }

    /** Zweiklang: 0,45 s hoher Ton, 0,45 s tiefer Ton (gut hörbar auf kleinen Lautsprechern). */
    private fun buildTone(): ShortArray {
        val segment = (SAMPLE_RATE * 0.45).toInt()
        val out = ShortArray(segment * 2)
        var phase = 0.0
        for (i in out.indices) {
            val freq = if (i < segment) 1650.0 else 1250.0
            phase += 2 * PI * freq / SAMPLE_RATE
            if (phase > 2 * PI) phase -= 2 * PI
            // Grundton + Oberton, leicht übersteuert -> durchdringender Klang
            var s = sin(phase) + 0.35 * sin(3 * phase)
            s = (s * 1.2).coerceIn(-1.0, 1.0)
            // Weiche Übergänge an den Segmentgrenzen (vermeidet Knacken)
            val pos = i % segment
            val fade = minOf(1.0, pos / 200.0, (segment - pos) / 200.0)
            out[i] = (s * fade * Short.MAX_VALUE * 0.95).toInt().toShort()
        }
        return out
    }

    companion object {
        private const val TAG = "AlarmSignal"
        private const val SAMPLE_RATE = 22050
    }
}
