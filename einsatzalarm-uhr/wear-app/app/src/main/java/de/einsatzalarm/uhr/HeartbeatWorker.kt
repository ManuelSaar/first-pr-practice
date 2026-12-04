package de.einsatzalarm.uhr

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Stündlich: DIVERA-Daten nachladen und prüfen, ob der Vermittlungsdienst
 * sich gemeldet hat. Wenn nicht, erscheint eine Warnung auf der Uhr.
 */
class HeartbeatWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val cfg = Config(applicationContext)
        // Termine, Status und Mitteilungen für App und Kachel aktuell halten
        if (cfg.isConfigured) DiveraStore.refreshBlocking(applicationContext)
        if (!cfg.isConfigured || cfg.lastHeartbeat == 0L) return Result.success()
        val age = System.currentTimeMillis() - cfg.lastHeartbeat
        if (age > WARN_AFTER_MS && !cfg.relayWarned) {
            cfg.relayWarned = true
            Notifications.relayWarning(applicationContext, TimeUnit.MILLISECONDS.toHours(WARN_AFTER_MS))
        }
        return Result.success()
    }

    companion object {
        val WARN_AFTER_MS: Long = TimeUnit.HOURS.toMillis(3)

        fun schedule(ctx: Context) {
            val request = PeriodicWorkRequestBuilder<HeartbeatWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(ctx)
                .enqueueUniquePeriodicWork("relay-heartbeat-check", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
