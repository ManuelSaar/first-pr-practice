package de.einsatzalarm.uhr

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Empfängt die Push-Nachrichten des Vermittlungsdienstes. */
class AlarmMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val cfg = Config(this)
        // Jede Nachricht zählt als Lebenszeichen des Vermittlungsdienstes.
        cfg.lastHeartbeat = System.currentTimeMillis()
        if (cfg.relayWarned) {
            cfg.relayWarned = false
            Notifications.cancel(this, Notifications.ID_RELAY_WARNING)
        }

        when (data["type"]) {
            "alarm" -> {
                val alarm = AlarmData.fromMessage(data)
                if (alarm.id.isEmpty()) return
                if (!alarm.test && !cfg.markAlarmSeen(alarm.id)) {
                    Log.i(TAG, "Alarm ${alarm.id} bereits empfangen – ignoriert")
                    return
                }
                Log.i(TAG, "ALARM ${alarm.id}: ${alarm.title}")
                AlarmService.start(this, alarm)
            }
            "heartbeat" -> Log.d(TAG, "Lebenszeichen empfangen")
        }
    }

    override fun onNewToken(token: String) {
        val cfg = Config(this)
        if (cfg.isConfigured) FirebaseSetup.subscribe(cfg)
    }

    companion object {
        private const val TAG = "AlarmMessaging"
    }
}
