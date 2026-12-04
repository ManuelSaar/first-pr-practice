package de.einsatzalarm.uhr

import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Vollbild-Alarm: pulsierender roter Hintergrund, Restzeit-Ring am Rand,
 * Stichwort, Ort und große Rückmelde-Knöpfe.
 */
class AlarmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var pulse: ValueAnimator? = null
    private var flash: View? = null
    private var ring: EdgeRing? = null
    private var bottom: CurvedText? = null
    private var statusView: TextView? = null
    private var muteButton: Pill? = null
    private val responses = mutableListOf<Pair<StatusOption, View>>()
    private var sending = false
    private var alarmDate = 0L
    private var timeText = ""

    private val ticker = object : Runnable {
        override fun run() {
            updateLive()
            handler.postDelayed(this, 250)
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
        stopPulse()
        responses.clear()
        sending = false
        alarmDate = alarm.date
        timeText = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(alarm.date * 1000))

        val s = Screen(this, Ui.BG_ALARM, centerY = 0.38f, topDp = 26)
        flash = s.underlay(View(this).apply {
            background = Ui.radial(this@AlarmActivity, Ui.BG_ALARM_FLASH, 0.38f, 0.7f)
            alpha = 0f
        })
        ring = s.overlay(EdgeRing(this).apply {
            color = Color.rgb(255, 82, 82)
            trackColor = Color.argb(31, 255, 255, 255)
            strokeDp = 6f
            progress = AlarmService.remainingFraction()
        })
        bottom = s.overlay(CurvedText(this).apply {
            top = false
            color = Color.rgb(255, 205, 210)
            sizeSp = 9f
            spacing = 0.2f
        })

        // ---- Etiketten
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = Ui.wrap()
        }
        if (alarm.test) {
            chips.addView(Ui.chip(this, "PROBEALARM", Color.BLACK, dot = false, solidFill = Ui.AMBER))
        } else {
            chips.addView(Ui.chip(this, "EINSATZ", Color.rgb(198, 40, 40), dot = false, solidFill = Color.argb(242, 255, 255, 255)))
        }
        if (alarm.priority) {
            chips.addView(Ui.chip(this, "SONDERRECHTE", Ui.BLUE, dot = false).apply {
                (layoutParams as LinearLayout.LayoutParams).marginStart = Ui.dp(this@AlarmActivity, 4)
            })
        }
        s.add(chips)

        // ---- Stichwort
        val (code, keyword) = AlarmData.splitTitle(alarm.title)
        if (code.isNotEmpty()) {
            s.add(Ui.text(this, code, 12f, Color.rgb(255, 180, 174), Ui.W.EXTRABOLD, spacing = 0.1f).apply {
                setPadding(0, Ui.dp(this@AlarmActivity, 4), 0, 0)
            })
        }
        s.add(Ui.text(this, keyword, if (keyword.length > 22) 17f else 21f, Color.WHITE, Ui.W.EXTRABOLD).apply {
            setShadowLayer(12f, 0f, 2f, Color.argb(150, 0, 0, 0))
            setPadding(0, Ui.dp(this@AlarmActivity, if (code.isEmpty()) 5 else 0), 0, Ui.dp(this@AlarmActivity, 2))
        })
        if (alarm.address.isNotEmpty()) {
            s.add(Ui.row(this, R.drawable.ic_place, Color.rgb(255, 138, 128), alarm.address, Color.rgb(255, 218, 214), 10.5f, center = true))
        }

        // ---- Rückmeldungen: "Komme" und "Komme nicht" als große runde Knöpfe
        val options = if (alarm.answerable) alarm.options else emptyList()
        val positive = options.firstOrNull { Answer.classify(it.name) == Answer.POSITIVE }
        val negative = options.firstOrNull { Answer.classify(it.name) == Answer.NEGATIVE }
        val big = if (positive != null && negative != null) listOf(positive, negative) else emptyList()
        if (big.isNotEmpty()) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = Ui.wrap(Ui.dp(this@AlarmActivity, 8))
            }
            for (opt in big) {
                val isPos = opt == positive
                val label = shortLabel(opt.name, isPos)
                val color = if (isPos) Ui.BTN_GREEN else Ui.BTN_RED
                val b = RoundAction(this, label, color, if (isPos) R.drawable.ic_check else R.drawable.ic_close, 54)
                b.setOnClickListener { respond(alarm, opt) }
                rowView.addView(b, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = Ui.dp(this@AlarmActivity, 8); marginEnd = Ui.dp(this@AlarmActivity, 8) })
                responses += opt to b
            }
            s.add(rowView)
        }

        // ---- Statuszeile (Senden / Fehler / Erfolg)
        statusView = Ui.text(this, "", 12f, Ui.AMBER, Ui.W.BOLD).apply {
            visibility = View.GONE
            setPadding(0, Ui.dp(this@AlarmActivity, 6), 0, 0)
        }
        s.add(statusView!!)

        // ---- Weitere Rückmeldungen als Knöpfe
        for (opt in options.filter { it !in big }) {
            val color = Ui.parseColor(opt.color, Ui.GREY)
            val b = Pill(this, opt.name, color, Ui.iconForStatus(opt.name))
            b.setOnClickListener { respond(alarm, opt) }
            s.add(b)
            responses += opt to b
        }

        // ---- Stumm
        muteButton = Pill(this, "Stumm", Color.WHITE, R.drawable.ic_volume_off, ghost = true).also { b ->
            b.setOnClickListener {
                AlarmService.silence(this)
                b.visibility = View.GONE
                stopPulse()
            }
            s.add(b)
        }

        // ---- Meldetext
        if (alarm.text.isNotEmpty()) {
            val card = Ui.glass(this, padH = 12, padV = 9)
            card.background = Ui.rounded(Color.argb(110, 0, 0, 0), Ui.dpf(this, 20f), Color.argb(30, 255, 255, 255), Ui.dp(this, 1))
            card.addView(Ui.text(this, alarm.text, 12f, Color.rgb(235, 235, 235), Ui.W.REGULAR, center = false).apply {
                setLineSpacing(0f, 1.15f)
            })
            (card.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 10)
            s.add(card)
        }

        s.add(Pill(this, "Schließen", Ui.GREY, R.drawable.ic_close, ghost = true).apply {
            setOnClickListener {
                AlarmService.silence(this@AlarmActivity)
                finish()
            }
        })

        s.show()
        updateLive()
    }

    private fun shortLabel(name: String, positive: Boolean): String {
        val n = name.trim()
        return when {
            n.length <= 9 -> n.uppercase(Locale.GERMANY)
            positive -> "KOMME"
            else -> "NICHT"
        }
    }

    /** Läuft 4× pro Sekunde: Restzeit-Ring, Alter des Alarms, Pulsieren. */
    private fun updateLive() {
        val sec = System.currentTimeMillis() / 1000 - alarmDate
        val age = when {
            alarmDate <= 0 -> ""
            sec < 60 -> "GERADE EBEN"
            sec < 3600 -> "VOR ${sec / 60} MIN"
            else -> "VOR ${sec / 3600} STD"
        }
        bottom?.text = if (age.isEmpty()) timeText else "$timeText · $age"
        ring?.progress = AlarmService.remainingFraction()
        if (AlarmService.ringing && !sending) {
            startPulse()
            muteButton?.visibility = View.VISIBLE
        } else {
            stopPulse()
            muteButton?.visibility = View.GONE
        }
    }

    private fun startPulse() {
        if (pulse != null) return
        val target = flash ?: return
        pulse = ValueAnimator.ofFloat(0f, 0.85f).apply {
            duration = 650
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { target.alpha = it.animatedValue as Float }
            start()
        }
    }

    private fun stopPulse() {
        pulse?.cancel()
        pulse = null
        flash?.alpha = 0f
    }

    private fun showStatus(text: String, color: Int) {
        statusView?.apply {
            this.text = text
            setTextColor(color)
            visibility = View.VISIBLE
        }
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        responses.forEach { (_, v) -> v.isEnabled = enabled }
    }

    private fun respond(alarm: AlarmData, option: StatusOption) {
        if (sending) return
        sending = true
        setButtonsEnabled(false)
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
                    setButtonsEnabled(true)
                    showStatus("Fehler: ${result.exceptionOrNull()?.message ?: "unbekannt"}\nBitte erneut tippen.", Color.rgb(255, 138, 128))
                }
            }
        }.start()
    }

    private fun done(option: StatusOption, message: String) {
        showStatus("✓ $message", Ui.GREEN)
        responses.forEach { (opt, v) ->
            if (opt == option) {
                v.isEnabled = true
                v.isClickable = false
                when (v) {
                    is RoundAction -> v.setChosen(true)
                    is Pill -> v.setIcon(R.drawable.ic_check)
                }
            } else {
                v.isEnabled = false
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
