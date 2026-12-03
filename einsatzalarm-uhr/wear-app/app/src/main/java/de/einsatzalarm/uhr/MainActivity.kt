package de.einsatzalarm.uhr

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import java.util.concurrent.TimeUnit

/** Startseite: zeigt, ob alles bereit ist, und bietet einen Probealarm. */
class MainActivity : Activity() {

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val cfg = Config(this)
        val (scroll, col) = Ui.page(this)
        col.addView(Ui.text(this, "Einsatzalarm", 18f, bold = true, color = Color.rgb(255, 82, 82)))

        val ok = Color.rgb(105, 240, 174)
        val warn = Color.rgb(255, 213, 79)
        val bad = Color.rgb(255, 82, 82)

        if (!cfg.isConfigured) {
            col.addView(Ui.text(this, "Noch nicht eingerichtet", 14f, bold = true, color = bad))
            col.addView(Ui.text(this, "Einrichtung per PC/ADB – siehe Anleitung, Schritt „Uhr einrichten“.", 12f))
        } else {
            if (cfg.subscribed) {
                col.addView(Ui.text(this, "✓ Push-Empfang aktiv", 14f, bold = true, color = ok))
            } else {
                col.addView(Ui.text(this, "✗ Push-Anmeldung fehlt", 14f, bold = true, color = bad))
                if (cfg.subscribeError.isNotEmpty()) col.addView(Ui.text(this, cfg.subscribeError, 11f, color = Color.LTGRAY))
                col.addView(Ui.button(this, "Erneut anmelden", Color.rgb(21, 101, 192)) {
                    FirebaseSetup.init(this, cfg)
                    it.postDelayed({ render() }, 3000)
                })
            }
            val hb = cfg.lastHeartbeat
            if (hb == 0L) {
                col.addView(Ui.text(this, "Noch kein Lebenszeichen vom Server", 12f, color = warn))
            } else {
                val ageMin = TimeUnit.MILLISECONDS.toMinutes(System.currentTimeMillis() - hb)
                val color = if (System.currentTimeMillis() - hb > HeartbeatWorker.WARN_AFTER_MS) bad else ok
                col.addView(Ui.text(this, "Server zuletzt: " + formatAge(ageMin), 12f, color = color))
            }
        }

        // Berechtigungen prüfen
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            col.addView(Ui.text(this, "Benachrichtigungen nicht erlaubt", 12f, bold = true, color = bad))
            col.addView(Ui.button(this, "Erlauben", Color.rgb(21, 101, 192)) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            })
        }
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            col.addView(Ui.text(this, "Vollbild-Alarm nicht erlaubt", 12f, bold = true, color = warn))
            col.addView(Ui.button(this, "Einstellung öffnen", Color.rgb(21, 101, 192)) { openFullScreenSettings() })
        }
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
            col.addView(Ui.text(this, "Akku-Optimierung aktiv (siehe Anleitung)", 12f, color = warn))
            col.addView(Ui.button(this, "Ausnahme anfragen", Color.rgb(21, 101, 192)) { requestBatteryExemption() })
        }

        col.addView(Ui.button(this, "Probealarm (nur Uhr)", Color.rgb(198, 40, 40)) {
            AlarmService.start(this, AlarmData.localTest())
        })
        if (cfg.lastAlarm != null) {
            col.addView(Ui.button(this, "Letzter Alarm", Color.rgb(60, 60, 60)) {
                startActivity(Intent(this, AlarmActivity::class.java))
            })
        }
        col.addView(Ui.text(this, "Klingeldauer: ${cfg.ringSeconds} s", 11f, color = Color.GRAY))
        col.addView(Ui.text(this, "Version ${appVersion()}", 10f, color = Color.GRAY))

        setContentView(scroll)
        scroll.requestFocus()
    }

    private fun formatAge(min: Long): String = when {
        min < 1 -> "gerade eben"
        min < 60 -> "vor $min Min."
        else -> "vor ${min / 60} Std. ${min % 60} Min."
    }

    private fun appVersion(): String =
        runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "?"

    private fun openFullScreenSettings() {
        val intents = buildList {
            if (Build.VERSION.SDK_INT >= 34) {
                add(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
            }
            add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        for (i in intents) {
            if (runCatching { startActivity(i) }.isSuccess) return
        }
    }

    @SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        val intents = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
        )
        for (i in intents) {
            if (runCatching { startActivity(i) }.isSuccess) return
        }
    }
}
