package de.einsatzalarm.uhr

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import java.util.concurrent.TimeUnit

/** Startseite: großer Status-Kreis, Detail-Karte und Probealarm. */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        handler.removeCallbacks(rerender)
        handler.postDelayed(rerender, 150)
    }
    private val rerender = Runnable { render() }

    override fun onResume() {
        super.onResume()
        Config(this).addListener(prefListener)
        render()
    }

    override fun onPause() {
        Config(this).removeListener(prefListener)
        handler.removeCallbacksAndMessages(null)
        super.onPause()
    }

    private fun render() {
        val cfg = Config(this)
        val (scroll, col) = Ui.page(this)

        // ---- Zustand bestimmen
        val nm = getSystemService(NotificationManager::class.java)
        val notifOk = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val fullscreenOk = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
        val batteryOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val hb = cfg.lastHeartbeat
        val hbAge = if (hb == 0L) -1L else System.currentTimeMillis() - hb
        val serverStale = hbAge > HeartbeatWorker.WARN_AFTER_MS

        val (color, icon, headline) = when {
            !cfg.isConfigured -> Triple(Ui.RED, R.drawable.ic_close, "NICHT EINGERICHTET")
            !cfg.subscribed || !notifOk -> Triple(Ui.RED, R.drawable.ic_close, "NICHT BEREIT")
            serverStale -> Triple(Ui.RED, R.drawable.ic_warning, "SERVER STILL")
            !fullscreenOk || !batteryOk || hb == 0L -> Triple(Ui.AMBER, R.drawable.ic_check, "BEREIT")
            else -> Triple(Ui.GREEN_LIGHT, R.drawable.ic_check, "BEREIT")
        }

        // ---- Kopf
        col.addView(Ui.text(this, "EINSATZALARM", 12f, bold = true, color = Ui.RED).apply { letterSpacing = 0.18f })
        col.addView(Ui.statusRing(this, color, icon))
        col.addView(Ui.text(this, headline, 17f, bold = true, color = color).apply { letterSpacing = 0.08f })

        // ---- Detail-Karte
        if (cfg.isConfigured) {
            val card = Ui.card(this)
            card.addView(
                if (cfg.subscribed) Ui.row(this, R.drawable.ic_bell, Ui.GREEN_LIGHT, "Push-Empfang aktiv")
                else Ui.row(this, R.drawable.ic_bell, Ui.RED, "Push-Anmeldung fehlt"),
            )
            val serverText = when {
                hb == 0L -> "Server: wartet auf erstes Signal"
                else -> "Server: " + formatAge(TimeUnit.MILLISECONDS.toMinutes(hbAge))
            }
            val serverColor = when {
                hb == 0L -> Ui.AMBER
                serverStale -> Ui.RED
                else -> Ui.GREEN_LIGHT
            }
            card.addView(Ui.row(this, R.drawable.ic_server, serverColor, serverText))
            card.addView(Ui.row(this, R.drawable.ic_schedule, Ui.DIM, "Klingeldauer ${cfg.ringSeconds} s", Ui.DIM))
            col.addView(card)
            if (!cfg.subscribed && cfg.subscribeError.isNotEmpty()) {
                col.addView(Ui.text(this, cfg.subscribeError, 10f, color = Ui.DIM))
            }
        } else {
            col.addView(Ui.text(this, "Einrichtung per PC – siehe Anleitung, Schritt „Uhr einrichten“.", 12f, color = Ui.DIM))
        }

        // ---- Probleme mit Lösungs-Knopf
        if (cfg.isConfigured && !cfg.subscribed) {
            col.addView(Ui.button(this, "Erneut anmelden", Ui.BLUE, R.drawable.ic_refresh) { b ->
                b.isEnabled = false
                b.label = "Melde an …"
                FirebaseSetup.init(this, cfg)
                handler.postDelayed({ render() }, 8000)
            })
        }
        if (!notifOk) {
            col.addView(warnRow("Benachrichtigungen aus"))
            col.addView(Ui.button(this, "Erlauben", Ui.BLUE, R.drawable.ic_bell) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
            })
        }
        if (!fullscreenOk) {
            col.addView(warnRow("Vollbild-Alarm nicht erlaubt"))
            col.addView(Ui.button(this, "Einstellung öffnen", Ui.BLUE, R.drawable.ic_warning) { openFullScreenSettings() })
        }
        if (!batteryOk) {
            col.addView(warnRow("Akku-Optimierung aktiv"))
            col.addView(Ui.button(this, "Ausnahme anfragen", Ui.BLUE, R.drawable.ic_warning) { requestBatteryExemption() })
        }

        // ---- Aktionen
        col.addView(Ui.button(this, "Probealarm", Ui.RED, R.drawable.ic_play) {
            AlarmService.start(this, AlarmData.localTest())
        })
        if (cfg.lastAlarm != null) {
            col.addView(Ui.button(this, "Letzter Alarm", Ui.GREY, R.drawable.ic_history, outline = true) {
                startActivity(Intent(this, AlarmActivity::class.java))
            })
        }
        col.addView(Ui.text(this, "Version ${appVersion()}", 10f, color = Color.DKGRAY).apply {
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, 0)
        })

        setContentView(scroll)
        scroll.requestFocus()
    }

    private fun warnRow(s: String) = Ui.card(this).apply {
        addView(Ui.row(this@MainActivity, R.drawable.ic_warning, Ui.AMBER, s, Ui.AMBER))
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
