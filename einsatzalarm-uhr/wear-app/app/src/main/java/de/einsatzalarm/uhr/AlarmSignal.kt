package de.einsatzalarm.uhr

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Lauter Alarmton (Martinshorn oder Doppelton in Dauerschleife) und Dauervibration.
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
            track = play(buildTone(Sound.of(Config(ctx).sound)), -1)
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

    enum class Sound(val key: String, val title: String) {
        MARTINSHORN("martinshorn", "Martinshorn"),
        DOPPELTON("doppelton", "Hoher Doppelton"),
        ;

        fun next(): Sound = entries[(ordinal + 1) % entries.size]

        companion object {
            fun of(key: String): Sound = entries.firstOrNull { it.key == key } ?: MARTINSHORN
        }
    }

    companion object {
        private const val TAG = "AlarmSignal"
        private const val SAMPLE_RATE = 22050

        private val alarmAttributes: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        private var previewTrack: AudioTrack? = null
        private val main = Handler(Looper.getMainLooper())

        /** Spielt den Ton in Schleife ab (loops = -1: endlos). */
        private fun play(samples: ShortArray, loops: Int): AudioTrack {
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
            if (loops != 0) t.setLoopPoints(0, samples.size, loops)
            t.setVolume(AudioTrack.getMaxVolume())
            t.play()
            return t
        }

        /** Kurze Hörprobe (ca. 3 s) in der eingestellten Wecker-Lautstärke. */
        fun preview(sound: Sound) {
            main.removeCallbacksAndMessages(null)
            stopPreview()
            try {
                val samples = buildTone(sound)
                val t = play(samples, 1)
                previewTrack = t
                val ms = samples.size * 2 * 1000L / SAMPLE_RATE
                main.postDelayed({ if (previewTrack === t) stopPreview() }, ms + 100)
            } catch (e: Exception) {
                Log.e(TAG, "Hörprobe fehlgeschlagen", e)
            }
        }

        fun stopPreview() {
            previewTrack?.let {
                try {
                    it.stop()
                } catch (_: Exception) {
                }
                it.release()
            }
            previewTrack = null
        }

        fun buildTone(sound: Sound): ShortArray = when (sound) {
            Sound.MARTINSHORN -> martinshorn()
            Sound.DOPPELTON -> doppelton()
        }

        /**
         * "Lalü-lala": tiefer und hoher Ton im Quartabstand (a' = 440 Hz, d'' = 587 Hz),
         * je 0,7 s, mit kurzem Gleiten dazwischen. Viele Obertöne, damit der Klang auf
         * dem kleinen Uhren-Lautsprecher laut und hornartig wirkt.
         */
        private fun martinshorn(): ShortArray {
            val segment = (SAMPLE_RATE * 0.7).toInt()
            val n = segment * 2
            val glide = (SAMPLE_RATE * 0.035).toInt()
            val low = 440.0
            val high = 587.33
            val harmonics = doubleArrayOf(0.6, 1.0, 0.8, 0.7, 0.5, 0.35, 0.25, 0.15, 0.1)
            val out = ShortArray(n)
            var phase = 0.0
            for (i in 0 until n) {
                val pos = i % segment
                val target = if (i < segment) low else high
                val prev = if (i < segment) high else low
                val f = if (pos < glide) prev + (target - prev) * (pos.toDouble() / glide) else target
                phase += 2 * PI * f / SAMPLE_RATE
                if (phase > 2 * PI) phase -= 2 * PI
                var s = 0.0
                for (h in harmonics.indices) s += harmonics[h] * sin((h + 1) * phase)
                s = tanh(s * 0.9)
                // Weicher Übergang nur an der Schleifenstelle (vermeidet Knacken)
                val fade = minOf(1.0, i / 300.0, (n - i) / 300.0)
                out[i] = (s * fade * Short.MAX_VALUE * 0.95).toInt().toShort()
            }
            return out
        }

        /** Zweiklang: 0,45 s hoher Ton, 0,45 s tiefer Ton (sehr durchdringend). */
        private fun doppelton(): ShortArray {
            val segment = (SAMPLE_RATE * 0.45).toInt()
            val out = ShortArray(segment * 2)
            var phase = 0.0
            for (i in out.indices) {
                val freq = if (i < segment) 1650.0 else 1250.0
                phase += 2 * PI * freq / SAMPLE_RATE
                if (phase > 2 * PI) phase -= 2 * PI
                var s = sin(phase) + 0.35 * sin(3 * phase)
                s = (s * 1.2).coerceIn(-1.0, 1.0)
                val pos = i % segment
                val fade = minOf(1.0, pos / 200.0, (segment - pos) / 200.0)
                out[i] = (s * fade * Short.MAX_VALUE * 0.95).toInt().toShort()
            }
            return out
        }
    }
}
