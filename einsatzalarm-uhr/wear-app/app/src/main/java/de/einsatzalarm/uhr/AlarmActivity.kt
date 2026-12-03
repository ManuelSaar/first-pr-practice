package de.einsatzalarm.uhr

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Vollbild-Alarm mit Stichwort, Adresse, Meldung und Rückmelde-Knöpfen. */
class AlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusView: TextView
    private val responseButtons = mutableListOf<Button>()
    private var sending = false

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

    private fun render() {
        val cfg = Config(this)
        val alarm = cfg.lastAlarm
        if (alarm == null) {
            finish()
            return
        }
        responseButtons.clear()
        sending = false

        val (scroll, col) = Ui.page(this, Color.rgb(25, 0, 0))
        if (alarm.test) col.addView(Ui.text(this, "PROBEALARM", 12f, bold = true, color = Color.YELLOW))
        col.addView(Ui.text(this, alarm.title, 20f, bold = true, color = Color.rgb(255, 82, 82)))
        val time = SimpleDateFormat("HH:mm 'Uhr', dd.MM.", Locale.GERMANY).format(Date(alarm.date * 1000))
        col.addView(Ui.text(this, time + if (alarm.priority) "  •  Sonderrechte" else "", 12f, color = Color.LTGRAY))
        if (alarm.address.isNotEmpty()) col.addView(Ui.text(this, alarm.address, 15f, bold = true))
        if (alarm.text.isNotEmpty()) col.addView(Ui.text(this, alarm.text, 13f, color = Color.rgb(230, 230, 230)))

        statusView = Ui.text(this, "", 13f, bold = true, color = Color.YELLOW)
        col.addView(statusView)

        if (alarm.answerable && alarm.options.isNotEmpty()) {
            for (opt in alarm.options) {
                val color = Ui.parseColor(opt.color, Color.DKGRAY)
                val b = Ui.button(this, opt.name, color) { respond(alarm, opt) }
                responseButtons += b
                col.addView(b)
            }
        }
        if (AlarmService.ringing) {
            col.addView(Ui.button(this, "Stumm", Color.rgb(70, 70, 70)) {
                AlarmService.silence(this)
                it.isEnabled = false
                (it as Button).text = "Stummgeschaltet"
            })
        }
        col.addView(Ui.button(this, "Schließen", Color.rgb(40, 40, 40)) {
            AlarmService.silence(this)
            finish()
        })

        setContentView(scroll)
        scroll.requestFocus()
    }

    private fun respond(alarm: AlarmData, option: StatusOption) {
        if (sending) return
        sending = true
        responseButtons.forEach { it.isEnabled = false }
        AlarmService.silence(this)
        statusView.text = "Sende „${option.name}“ …"

        if (alarm.test) {
            handler.postDelayed({ done(option, "✓ Probealarm: „${option.name}“ (nicht gesendet)") }, 600)
            return
        }
        val accessKey = Config(this).accessKey
        Thread {
            var result = DiveraApi.confirm(accessKey, alarm.id, option.id)
            if (result.isFailure) {
                Thread.sleep(1500) // ein zweiter Versuch, z. B. nach Netzwechsel
                result = DiveraApi.confirm(accessKey, alarm.id, option.id)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.isSuccess) {
                    done(option, "✓ Gesendet: „${option.name}“")
                } else {
                    sending = false
                    responseButtons.forEach { it.isEnabled = true }
                    statusView.text = "Fehler: ${result.exceptionOrNull()?.message ?: "unbekannt"}\nBitte erneut tippen."
                }
            }
        }.start()
    }

    private fun done(option: StatusOption, message: String) {
        statusView.text = message
        statusView.setTextColor(Color.rgb(105, 240, 174))
        responseButtons.forEach { b ->
            b.isEnabled = false
            if (b.text.toString() == option.name) b.text = "✓ ${option.name}"
        }
        AlarmService.stop(this)
        handler.postDelayed({ if (!isFinishing) finish() }, 5000)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
