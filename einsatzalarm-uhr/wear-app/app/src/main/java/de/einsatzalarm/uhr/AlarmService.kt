package de.einsatzalarm.uhr

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Vordergrund-Dienst, der beim Alarm Ton + Vibration abspielt und die
 * Vollbild-Anzeige öffnet. Läuft, bis "Stumm"/Rückmeldung gedrückt wird oder
 * die eingestellte Klingeldauer abgelaufen ist.
 */
class AlarmService : Service() {
    private var signal: AlarmSignal? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable { silence() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val alarm = intent.getStringExtra(EXTRA_ALARM)?.let {
                    runCatching { AlarmData.fromJson(it) }.getOrNull()
                } ?: Config(this).lastAlarm
                if (alarm == null) {
                    stopSelf()
                } else {
                    startAlarm(alarm)
                }
            }
            ACTION_SILENCE -> silence()
            ACTION_STOP -> stopAll()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startAlarm(alarm: AlarmData) {
        val notification = Notifications.buildAlarm(this, alarm, ringing = true)
        ServiceCompat.startForeground(
            this, Notifications.ID_ALARM, notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
        val ringMs = Config(this).ringSeconds * 1000L
        ringTotalMs = ringMs
        ringUntil = System.currentTimeMillis() + ringMs
        ringing = true

        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "einsatzalarm:alarm")
            .apply { acquire(ringMs + 10_000) }

        if (signal == null) signal = AlarmSignal(this)
        signal?.start()

        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, ringMs)

        // Vollbild direkt öffnen (klappt, wenn erlaubt; sonst übernimmt die Benachrichtigung).
        try {
            startActivity(
                Intent(this, AlarmActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        } catch (e: Exception) {
            Log.i(TAG, "Vollbild nicht direkt startbar, nutze Benachrichtigung: ${e.message}")
        }
    }

    /** Ton und Vibration aus, Benachrichtigung bleibt (für spätere Rückmeldung). */
    private fun silence() {
        stopSignal()
        Config(this).lastAlarm?.let {
            Notifications.notify(this, Notifications.ID_ALARM, Notifications.buildAlarm(this, it, ringing = false))
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    private fun stopAll() {
        stopSignal()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        Notifications.cancel(this, Notifications.ID_ALARM)
        stopSelf()
    }

    private fun stopSignal() {
        ringing = false
        ringUntil = 0L
        handler.removeCallbacks(timeout)
        signal?.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        stopSignal()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AlarmService"
        private const val ACTION_START = "de.einsatzalarm.uhr.START"
        private const val ACTION_SILENCE = "de.einsatzalarm.uhr.SILENCE"
        private const val ACTION_STOP = "de.einsatzalarm.uhr.STOP"
        private const val EXTRA_ALARM = "alarm"

        @Volatile
        var ringing: Boolean = false
            private set

        /** Ende der Klingelzeit (ms) und Gesamtdauer – für den Restzeit-Ring. */
        @Volatile
        var ringUntil: Long = 0L
            private set

        @Volatile
        var ringTotalMs: Long = 1L
            private set

        /** Anteil der verbleibenden Klingelzeit, 0..1. */
        fun remainingFraction(): Float {
            if (!ringing) return 0f
            val left = ringUntil - System.currentTimeMillis()
            return (left.toFloat() / ringTotalMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
        }

        /** Startet den Alarm. Gibt false zurück, wenn Android den Start verweigert. */
        fun start(ctx: Context, alarm: AlarmData): Boolean {
            Config(ctx).lastAlarmJson = alarm.toJson()
            val intent = Intent(ctx, AlarmService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ALARM, alarm.toJson())
            return try {
                ContextCompat.startForegroundService(ctx, intent)
                true
            } catch (e: Exception) {
                Log.e(TAG, "Alarm-Dienst konnte nicht starten", e)
                Notifications.fallbackAlarm(ctx, alarm)
                false
            }
        }

        fun silence(ctx: Context) {
            if (!ringing) return
            send(ctx, ACTION_SILENCE)
        }

        fun stop(ctx: Context) {
            if (ringing) {
                send(ctx, ACTION_STOP)
            } else {
                Notifications.cancel(ctx, Notifications.ID_ALARM)
            }
        }

        private fun send(ctx: Context, action: String) {
            try {
                ctx.startService(Intent(ctx, AlarmService::class.java).setAction(action))
            } catch (e: Exception) {
                Log.w(TAG, "Dienst nicht erreichbar: ${e.message}")
            }
        }

        fun silenceIntent(ctx: Context): PendingIntent = PendingIntent.getService(
            ctx, 2, Intent(ctx, AlarmService::class.java).setAction(ACTION_SILENCE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
