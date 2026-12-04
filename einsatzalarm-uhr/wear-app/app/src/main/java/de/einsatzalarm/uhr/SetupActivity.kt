package de.einsatzalarm.uhr

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.content.res.ColorStateList

/**
 * Einrichtung per ADB, z. B.:
 *   adb shell am start -n de.einsatzalarm.uhr/.SetupActivity --es accesskey ... --es fb_project_id ...
 * Den kompletten Befehl erzeugt der Vermittlungsdienst ("einsatzalarm uhr").
 * Nur die ADB-Shell darf diese Seite öffnen (siehe AndroidManifest).
 */
class SetupActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cfg = Config(this)
        val e = intent

        e.getStringExtra("accesskey")?.takeIf { it.isNotBlank() }?.let { cfg.accessKey = it }
        e.getStringExtra("fb_project_id")?.takeIf { it.isNotBlank() }?.let { cfg.fbProjectId = it }
        e.getStringExtra("fb_app_id")?.takeIf { it.isNotBlank() }?.let { cfg.fbAppId = it }
        e.getStringExtra("fb_api_key")?.takeIf { it.isNotBlank() }?.let { cfg.fbApiKey = it }
        e.getStringExtra("fb_sender_id")?.takeIf { it.isNotBlank() }?.let { cfg.fbSenderId = it }
        val ring = e.getStringExtra("ring_seconds")?.toIntOrNull()
            ?: e.getIntExtra("ring_seconds", -1).takeIf { it > 0 }
        ring?.let { cfg.ringSeconds = it }

        val (color, icon, title, detail) = when {
            !cfg.isConfigured -> Quad(Ui.RED, R.drawable.ic_close, "Unvollständig",
                "Bitte den kompletten Befehl vom Server verwenden (einsatzalarm uhr).")
            FirebaseSetup.init(this, cfg) -> Quad(Ui.GREEN, R.drawable.ic_check, "Gespeichert",
                "Die Uhr meldet sich jetzt für Alarme an.\nKlingeldauer: ${cfg.ringSeconds} s")
            else -> Quad(Ui.AMBER, R.drawable.ic_refresh, "Gespeichert",
                "Bitte die Uhr einmal neu starten, damit die neuen Werte aktiv werden.")
        }
        if (cfg.isConfigured) DiveraStore.refreshAsync(this, force = true)

        val s = Screen(this, Ui.BG_HOME, topDp = 30)
        s.overlay(EdgeRing(this).apply { this.color = color })
        s.overlay(CurvedText(this).apply {
            text = "EINRICHTUNG"
            this.color = Ui.RED_TEXT
            sizeSp = 8.5f
            spacing = 0.3f
            edgeDp = 9f
        })
        s.add(FrameLayout(this).apply {
            background = Ui.oval(Ui.alpha(color, 0x28), color, Ui.dp(this@SetupActivity, 3))
            addView(ImageView(this@SetupActivity).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(color)
            }, FrameLayout.LayoutParams(Ui.dp(this@SetupActivity, 34), Ui.dp(this@SetupActivity, 34), Gravity.CENTER))
            layoutParams = Ui.wrap(Ui.dp(this@SetupActivity, 8)).apply {
                width = Ui.dp(this@SetupActivity, 70)
                height = Ui.dp(this@SetupActivity, 70)
            }
        })
        s.add(Ui.text(this, title, 16f, color, Ui.W.EXTRABOLD).apply { setPadding(0, Ui.dp(this@SetupActivity, 8), 0, 0) })
        s.add(Ui.text(this, detail, 11f, Ui.DIM, Ui.W.REGULAR).apply { setPadding(0, Ui.dp(this@SetupActivity, 4), 0, 0) })
        s.add(Pill(this, "Weiter", Ui.BLUE, R.drawable.ic_play).apply {
            setOnClickListener {
                startActivity(Intent(this@SetupActivity, MainActivity::class.java))
                finish()
            }
        })
        s.show()
    }

    private data class Quad(val color: Int, val icon: Int, val title: String, val detail: String)
}
