package de.einsatzalarm.uhr

import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Vollbild-Alarm: pulsierender Hintergrund, Stichwort, Ort, Meldung und Rückmelde-Knöpfe. */
class AlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var root: ScrollView? = null
    private var pulse: ValueAnimator? = null
    private lateinit var statusView: TextView
    private lateinit var ageView: TextView
    private var muteButton: Pill? = null
    private val responseButtons = mutableListOf<Pill>()
    private var sending = false
    private var alarmDate = 0L

    private val ticker = object : Runnable {
        override fun run() {
            updateLive()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun render() {
        val alarm = Config(this).lastAlarm
        if (alarm == null) {
            finish()
            return
        }
        responseButtons.clear()
        sending = false
        alarmDate = alarm.date

        val (scroll, col) = Ui.page(this, Ui.RED_DARK)
        root = scroll

        // ---- Kopf: Etiketten
        col.addView(
            if (alarm.test) Ui.badge(this, "PROBEALARM", Ui.AMBER, Color.BLACK)
            else Ui.badge(this, "EINSATZ", Color.WHITE, Ui.RED),
        )
        if (alarm.priority) col.addView(Ui.badge(this, "SONDERRECHTE", Ui.BLUE))

        // ---- Stichwort
        col.addView(Ui.text(this, alarm.title, 24f, bold = true).apply {
            setShadowLayer(8f, 0f, 0f, Color.BLACK)
            setPadding(0, Ui.dp(this@AlarmActivity, 4), 0, 0)
        })

        // ---- Uhrzeit + "vor X Min."
        val time = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(alarm.date * 1000))
        col.addView(Ui.text(this, "$time Uhr", 15f, bold = true, color = Color.rgb(255, 205, 210)))
        ageView = Ui.text(this, "", 11f, color = Color.rgb(239, 154, 154))
        col.addView(ageView)

        // ---- Ort und Meldung in Karten
        if (alarm.address.isNotEmpty() || alarm.text.isNotEmpty()) {
            val card = Ui.card(this, Color.argb(150, 0, 0, 0))
            if (alarm.address.isNotEmpty()) {
                card.addView(Ui.row(this, R.drawable.ic_place, Ui.RED, alarm.address, Color.WHITE, 14f))
            }
            if (alarm.text.isNotEmpty()) {
                card.addView(Ui.text(this, alarm.text, 12f, color = Color.rgb(224, 224, 224), center = false).apply {
                    setPadding(0, Ui.dp(this@AlarmActivity, 4), 0, Ui.dp(this@AlarmActivity, 2))
                })
            }
            col.addView(card)
        }

        // ---- Statuszeile (Senden / Fehler / Erfolg)
        statusView = Ui.text(this, "", 13f, bold = true, color = Ui.AMBER).apply { visibility = View.GONE }
        col.addView(statusView)

        // ---- Rückmeldungen
        if (alarm.answerable && alarm.options.isNotEmpty()) {
            for (opt in alarm.options) {
                val color = Ui.parseColor(opt.color, Ui.GREY)
                val b = Ui.button(this, opt.name, color, Ui.iconForStatus(opt.name)) { respond(alarm, opt) }
                responseButtons += b
                col.addView(b)
            }
        }

        // ---- Stumm / Schließen
        muteButton = Ui.button(this, "Stumm", Color.WHITE, R.drawable.ic_volume_off, outline = true) { b ->
            AlarmService.silence(this)
            b.isEnabled = false
            b.label = "Stumm"
            stopPulse()
        }
        col.addView(muteButton)
        col.addView(Ui.button(this, "Schließen", Ui.GREY, R.drawable.ic_close, outline = true) {
            AlarmService.silence(this)
            finish()
        })

        setContentView(scroll)
        scroll.requestFocus()
        updateLive()
    }

    /** Läuft jede Sekunde: Alter des Alarms, Pulsieren nur solange es klingelt. */
    private fun updateLive() {
        if (!::ageView.isInitialized) return
        val sec = System.currentTimeMillis() / 1000 - alarmDate
        ageView.text = when {
            alarmDate <= 0 -> ""
            sec < 60 -> "gerade eben"
            sec < 3600 -> "vor ${sec / 60} Min."
            else -> "vor ${sec / 3600} Std."
        }
        if (AlarmService.ringing) {
            startPulse()
            muteButton?.visibility = View.VISIBLE
        } else {
            stopPulse()
            muteButton?.visibility = View.GONE
        }
    }

    private fun startPulse() {
        if (pulse != null) return
        val target = root ?: return
        pulse = ValueAnimator.ofArgb(Ui.RED_DARK, Color.rgb(183, 28, 28)).apply {
            duration = 650
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { target.setBackgroundColor(it.animatedValue as Int) }
            start()
        }
    }

    private fun stopPulse() {
        pulse?.cancel()
        pulse = null
        root?.setBackgroundColor(Ui.RED_DARK)
    }

    private fun showStatus(text: String, color: Int) {
        statusView.text = text
        statusView.setTextColor(color)
        statusView.visibility = View.VISIBLE
    }

    private fun respond(alarm: AlarmData, option: StatusOption) {
        if (sending) return
        sending = true
        responseButtons.forEach { it.isEnabled = false }
        AlarmService.silence(this)
        stopPulse()
        showStatus("Sende „${option.name}“ …", Ui.AMBER)

        if (alarm.test) {
            handler.postDelayed({ done(option, "Probealarm: „${option.name}“\n(nicht gesendet)") }, 600)
            return
        }
        val accessKey = Config(this).accessKey
        Thread {
            var result = DiveraApi.confirm(accessKey, alarm.id, option.id)
            if (result.isFailure) {
                Thread.sleep(1500) // zweiter Versuch, z. B. nach Netzwechsel
                result = DiveraApi.confirm(accessKey, alarm.id, option.id)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.isSuccess) {
                    done(option, "Gesendet: „${option.name}“")
                } else {
                    sending = false
                    responseButtons.forEach { it.isEnabled = true }
                    showStatus("Fehler: ${result.exceptionOrNull()?.message ?: "unbekannt"}\nBitte erneut tippen.", Color.rgb(255, 138, 128))
                }
            }
        }.start()
    }

    private fun done(option: StatusOption, message: String) {
        showStatus("✓ $message", Ui.GREEN_LIGHT)
        responseButtons.forEach { b ->
            if (b.label == option.name) {
                b.isEnabled = true
                b.alpha = 1f
                b.isClickable = false
                b.setIcon(R.drawable.ic_check)
            } else {
                b.isEnabled = false
            }
        }
        AlarmService.stop(this)
        handler.postDelayed({ if (!isFinishing) finish() }, 5000)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopPulse()
        super.onDestroy()
    }
}
