package de.einsatzalarm.uhr

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        val cfg = Config(this)
        if (cfg.isConfigured) FirebaseSetup.init(this, cfg)
        HeartbeatWorker.schedule(this)
    }
}

/** Nach einem Neustart der Uhr: App-Prozess starten (Firebase + Überwachung). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // App.onCreate() erledigt die eigentliche Arbeit.
    }
}

object FirebaseSetup {
    private const val TAG = "FirebaseSetup"

    /**
     * Startet Firebase mit den gespeicherten Werten und abonniert das Push-Thema.
     * Gibt false zurück, wenn Firebase bereits mit anderen Werten läuft
     * (dann muss die App neu gestartet werden).
     */
    fun init(context: Context, cfg: Config): Boolean {
        val ctx = context.applicationContext
        try {
            val apps = FirebaseApp.getApps(ctx)
            val existing = apps.firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
            if (existing == null) {
                val options = FirebaseOptions.Builder()
                    .setProjectId(cfg.fbProjectId)
                    .setApplicationId(cfg.fbAppId)
                    .setApiKey(cfg.fbApiKey)
                    .setGcmSenderId(cfg.fbSenderId)
                    .build()
                FirebaseApp.initializeApp(ctx, options)
            } else if (existing.options.applicationId != cfg.fbAppId ||
                existing.options.projectId != cfg.fbProjectId
            ) {
                return false
            }
            subscribe(cfg)
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Firebase-Start fehlgeschlagen", e)
            cfg.subscribed = false
            cfg.subscribeError = e.message ?: e.javaClass.simpleName
            return false
        }
    }

    fun subscribe(cfg: Config) {
        val topic = cfg.topic
        FirebaseMessaging.getInstance().isAutoInitEnabled = true
        FirebaseMessaging.getInstance().subscribeToTopic(topic).addOnCompleteListener { task ->
            cfg.subscribed = task.isSuccessful
            cfg.subscribeError = task.exception?.message ?: ""
            Log.i(TAG, "Thema $topic abonniert: ${task.isSuccessful}")
        }
    }
}
