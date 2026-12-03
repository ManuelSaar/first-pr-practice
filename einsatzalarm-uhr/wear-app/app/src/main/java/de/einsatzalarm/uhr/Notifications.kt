package de.einsatzalarm.uhr

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.util.Log
import androidx.core.app.NotificationCompat

object Notifications {
    const val CH_ALARM = "alarm"
    const val CH_FALLBACK = "alarm_fallback"
    const val CH_INFO = "info"

    const val ID_ALARM = 1
    const val ID_RELAY_WARNING = 2

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val alarm = NotificationChannel(CH_ALARM, "Einsatzalarm", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alarm-Anzeige (Ton und Vibration steuert die App selbst)"
            setSound(null, null)
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        // Wird nur genutzt, falls der Alarm-Dienst nicht starten darf.
        val fallback = NotificationChannel(CH_FALLBACK, "Einsatzalarm (Notfall-Modus)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Wird genutzt, wenn der normale Alarm nicht starten konnte"
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 1000, 500, 1000, 500, 1000, 500, 1000)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val info = NotificationChannel(CH_INFO, "Hinweise", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Hinweise zur Verbindung mit dem Vermittlungsdienst"
        }
        nm.createNotificationChannels(listOf(alarm, fallback, info))
    }

    fun alarmActivityIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun buildAlarm(ctx: Context, alarm: AlarmData, ringing: Boolean): Notification {
        val open = alarmActivityIntent(ctx)
        val builder = NotificationCompat.Builder(ctx, CH_ALARM)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(alarm.title)
            .setContentText(alarm.address.ifEmpty { alarm.text })
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOf(alarm.address, alarm.text).filter { it.isNotEmpty() }.joinToString("\n")))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setOngoing(ringing)
            .setAutoCancel(!ringing)
            .setOnlyAlertOnce(true)
            .setColor(0xFFC62828.toInt())
        if (ringing) {
            builder.setFullScreenIntent(open, true)
            builder.addAction(0, "Stumm", AlarmService.silenceIntent(ctx))
        }
        return builder.build()
    }

    /** Notfall: Alarm nur als Benachrichtigung mit System-Alarmton. */
    fun fallbackAlarm(ctx: Context, alarm: AlarmData) {
        val open = alarmActivityIntent(ctx)
        val n = NotificationCompat.Builder(ctx, CH_FALLBACK)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(alarm.title)
            .setContentText(alarm.address.ifEmpty { alarm.text })
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        notify(ctx, ID_ALARM, n)
    }

    fun relayWarning(ctx: Context, hours: Long) {
        val open = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CH_INFO)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("Einsatzalarm: keine Verbindung")
            .setContentText("Seit über $hours Std. kein Lebenszeichen vom Vermittlungsdienst. Alarme kommen evtl. nicht an!")
            .setStyle(NotificationCompat.BigTextStyle().bigText(
                "Seit über $hours Stunden kein Lebenszeichen vom Vermittlungsdienst. " +
                    "Alarme kommen eventuell nicht auf der Uhr an. Bitte den Server prüfen.",
            ))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        notify(ctx, ID_RELAY_WARNING, n)
    }

    fun cancel(ctx: Context, id: Int) {
        ctx.getSystemService(NotificationManager::class.java).cancel(id)
    }

    fun notify(ctx: Context, id: Int, n: Notification) {
        try {
            ctx.getSystemService(NotificationManager::class.java).notify(id, n)
        } catch (e: SecurityException) {
            Log.e("Notifications", "Benachrichtigungen nicht erlaubt", e)
        }
    }
}
