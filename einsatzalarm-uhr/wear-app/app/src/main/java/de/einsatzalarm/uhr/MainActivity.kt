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
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextClock
import java.util.concurrent.TimeUnit

/** Startseite: Uhrzeit, Bereit-Ring, eigener Status und Menü (Termine, Infos, Probealarm). */
class MainActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        handler.removeCallbacks(rerender)
        handler.postDelayed(rerender, 150)
    }
    private val rerender = Runnable { render() }
    private var savedScroll = 0

    override fun onResume() {
        super.onResume()
        Config(this).addListener(prefListener)
        render()
        if (Config(this).isConfigured) DiveraStore.refreshAsync(this)
    }

    override fun onPause() {
        AlarmSignal.stopPreview()
        Config(this).removeListener(prefListener)
        handler.removeCallbacksAndMessages(null)
        super.onPause()
    }

    private fun render() {
        val cfg = Config(this)
        val snap = DiveraStore.cached(this)

        // ---- Zustand bestimmen
        val nm = getSystemService(NotificationManager::class.java)
        val notifOk = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val fullscreenOk = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
        val batteryOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val hb = cfg.lastHeartbeat
        val hbAge = if (hb == 0L) -1L else System.currentTimeMillis() - hb
        val serverStale = hbAge > HeartbeatWorker.WARN_AFTER_MS

        val (color, headline) = when {
            !cfg.isConfigured -> Ui.RED to "NICHT EINGERICHTET"
            !cfg.subscribed || !notifOk -> Ui.RED to "NICHT BEREIT"
            serverStale -> Ui.RED to "SERVER STILL"
            !fullscreenOk || !batteryOk || hb == 0L -> Ui.AMBER to "BEREIT · PRÜFEN"
            else -> Ui.GREEN to "BEREIT · PUSH OK"
        }

        val s = Screen(this, Ui.BG_HOME, topDp = 26)
        s.overlay(EdgeRing(this).apply {
            this.color = color
            progress = 1f
            strokeDp = 4f
        })
        s.overlay(CurvedText(this).apply {
            text = "EINSATZALARM"
            this.color = Ui.RED_TEXT
            sizeSp = 8.5f
            spacing = 0.3f
            edgeDp = 9f
        })

        // ---- Uhrzeit und Datum
        s.add(TextClock(this).apply {
            format24Hour = "HH:mm"
            format12Hour = "HH:mm"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f)
            setTextColor(Color.WHITE)
            typeface = Ui.font(this@MainActivity, Ui.W.LIGHT)
            includeFontPadding = false
            letterSpacing = -0.02f
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, Ui.dp(this@MainActivity, 6), 0, 0)
        })
        s.add(TextClock(this).apply {
            format24Hour = "EEEE, d. MMM"
            format12Hour = "EEEE, d. MMM"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setTextColor(Ui.DIM)
            typeface = Ui.font(this@MainActivity, Ui.W.REGULAR)
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, Ui.dp(this@MainActivity, 2), 0, 0)
        })

        // ---- Bereit-Etikett
        s.add(Ui.chip(this, headline, color).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this@MainActivity, 7)
        })

        if (cfg.isConfigured) {
            // ---- Mein Status
            val st = snap?.currentStatus
            val stColor = st?.let { Ui.parseColor(it.color, Ui.GREEN) } ?: Ui.DIM
            val card = Ui.glass(this, padH = 10, padV = 6)
            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.CENTER_VERTICAL
            card.addView(Ui.icon(this, R.drawable.ic_person, stColor, 16).apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = Ui.dp(this@MainActivity, 8)
            })
            card.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@MainActivity, "Mein Status", 8.5f, Ui.DIM, Ui.W.REGULAR, center = false))
                addView(Ui.text(this@MainActivity, st?.name ?: if (snap == null) "Lade …" else "–", 12f, Color.WHITE, Ui.W.BOLD, center = false).apply {
                    maxLines = 1
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(Ui.icon(this, R.drawable.ic_chev, Color.rgb(102, 102, 102), 16))
            card.layoutParams = LinearLayout.LayoutParams(Ui.dp(this, 150), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = Ui.dp(this@MainActivity, 7)
            }
            Ui.clickable(card) { startActivity(Intent(this, StatusActivity::class.java)) }
            s.add(card)
        }

        // ---- Menü
        val menu = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = Ui.wrap(Ui.dp(this@MainActivity, 6))
        }
        if (cfg.isConfigured) {
            menu.addView(MenuTile(this, "Termine", Ui.BLUE, R.drawable.ic_calendar).apply {
                setBadge(snap?.openEvents() ?: 0)
                setOnClickListener { startActivity(Intent(this@MainActivity, EventsActivity::class.java)) }
            })
            menu.addView(MenuTile(this, "Infos", Ui.PURPLE, R.drawable.ic_mail).apply {
                setBadge(snap?.unreadNews ?: 0)
                setOnClickListener { startActivity(Intent(this@MainActivity, NewsActivity::class.java)) }
            })
        }
        menu.addView(MenuTile(this, "Probe", Ui.RED, R.drawable.ic_bolt).apply {
            setOnClickListener { AlarmService.start(this@MainActivity, AlarmData.localTest()) }
        })
        s.add(menu)

        // ---- Details (unterhalb, per Lünette scrollen)
        if (cfg.isConfigured) {
            val card = Ui.glass(this)
            (card.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 16)
            card.addView(
                if (cfg.subscribed) Ui.row(this, R.drawable.ic_bell, Ui.GREEN, "Push-Empfang aktiv")
                else Ui.row(this, R.drawable.ic_bell, Ui.RED, "Push-Anmeldung fehlt"),
            )
            val serverText = when {
                hb == 0L -> "Server: wartet auf Signal"
                else -> "Server: " + formatAge(TimeUnit.MILLISECONDS.toMinutes(hbAge))
            }
            val serverColor = when {
                hb == 0L -> Ui.AMBER
                serverStale -> Ui.RED
                else -> Ui.GREEN
            }
            card.addView(Ui.row(this, R.drawable.ic_server, serverColor, serverText))
            val diveraText = when {
                cfg.diveraError.isNotEmpty() -> "DIVERA: ${cfg.diveraError}"
                snap == null -> "DIVERA: lade …"
                else -> "DIVERA: " + formatAge((System.currentTimeMillis() / 1000 - snap.fetchedAt) / 60)
            }
            card.addView(Ui.row(this, R.drawable.ic_refresh, if (cfg.diveraError.isNotEmpty()) Ui.AMBER else Ui.DIM, diveraText, Ui.DIM))
            card.addView(Ui.row(this, R.drawable.ic_schedule, Ui.DIM, "Klingeldauer ${cfg.ringSeconds} s", Ui.DIM))
            s.add(card)

            // ---- Alarmton: antippen = wechseln und anhören
            val sound = AlarmSignal.Sound.of(cfg.sound)
            val soundCard = Ui.glass(this, padH = 12, padV = 7)
            soundCard.addView(Ui.row(this, R.drawable.ic_bell, Ui.RED_TEXT, "Alarmton: ${sound.title}", Color.WHITE, 12f))
            soundCard.addView(Ui.text(this, "Antippen: wechseln und anhören", 9f, Ui.DIM, Ui.W.REGULAR, center = false))
            Ui.clickable(soundCard) {
                val next = sound.next()
                cfg.sound = next.key
                AlarmSignal.preview(next)
            }
            s.add(soundCard)
            if (!cfg.subscribed && cfg.subscribeError.isNotEmpty()) {
                s.add(Ui.text(this, cfg.subscribeError, 9f, Ui.DIM, Ui.W.REGULAR))
            }
        } else {
            s.add(Ui.text(this, "Einrichtung per PC – siehe Anleitung, Schritt „Uhr einrichten“.", 11f, Ui.DIM, Ui.W.REGULAR).apply {
                setPadding(0, Ui.dp(this@MainActivity, 12), 0, 0)
            })
        }

        // ---- Probleme mit Lösungs-Knopf
        if (cfg.isConfigured && !cfg.subscribed) {
            s.add(Pill(this, "Erneut anmelden", Ui.BLUE, R.drawable.ic_refresh).apply {
                setOnClickListener {
                    isEnabled = false
                    label = "Melde an …"
                    FirebaseSetup.init(this@MainActivity, cfg)
                    handler.postDelayed({ render() }, 8000)
                }
            })
        }
        if (!notifOk) {
            s.add(warnRow("Benachrichtigungen aus"))
            s.add(Pill(this, "Erlauben", Ui.BLUE, R.drawable.ic_bell).apply {
                setOnClickListener { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
            })
        }
        if (!fullscreenOk) {
            s.add(warnRow("Vollbild-Alarm nicht erlaubt"))
            s.add(Pill(this, "Einstellung öffnen", Ui.BLUE, R.drawable.ic_warning).apply {
                setOnClickListener { openFullScreenSettings() }
            })
        }
        if (!batteryOk) {
            s.add(warnRow("Akku-Optimierung aktiv"))
            s.add(Pill(this, "Ausnahme anfragen", Ui.BLUE, R.drawable.ic_warning).apply {
                setOnClickListener { requestBatteryExemption() }
            })
        }

        if (cfg.lastAlarm != null) {
            s.add(Pill(this, "Letzter Alarm", Ui.GREY, R.drawable.ic_history, ghost = true).apply {
                setOnClickListener { startActivity(Intent(this@MainActivity, AlarmActivity::class.java)) }
            })
        }
        s.add(Ui.text(this, "Version ${appVersion()}", 9f, Ui.MUTED, Ui.W.REGULAR).apply {
            setPadding(0, Ui.dp(this@MainActivity, 10), 0, 0)
        })

        // Scroll-Position beim Neuzeichnen behalten
        val keep = savedScroll
        s.scroll.setOnScrollChangeListener { _, _, y, _, _ -> savedScroll = y }
        s.show()
        if (keep > 0) s.scroll.post { s.scroll.scrollTo(0, keep) }
    }

    private fun warnRow(text: String) = Ui.glass(this, highlight = Ui.AMBER).apply {
        addView(Ui.row(this@MainActivity, R.drawable.ic_warning, Ui.AMBER, text, Ui.AMBER))
    }

    private fun formatAge(min: Long): String = when {
        min < 1 -> "gerade eben"
        min < 60 -> "vor $min Min."
        min < 60 * 24 -> "vor ${min / 60} Std. ${min % 60} Min."
        else -> "vor ${min / (60 * 24)} Tagen"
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
