package de.einsatzalarm.uhr

import android.app.Activity
import android.content.Intent
import android.os.Bundle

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

        val (scroll, col) = Ui.page(this)
        col.addView(Ui.text(this, "EINRICHTUNG", 12f, bold = true, color = Ui.RED).apply { letterSpacing = 0.18f })
        if (!cfg.isConfigured) {
            col.addView(Ui.statusRing(this, Ui.RED, R.drawable.ic_close))
            col.addView(Ui.text(this, "Unvollständig", 17f, bold = true, color = Ui.RED))
            col.addView(Ui.text(this, "Bitte den kompletten Befehl vom Server verwenden (einsatzalarm uhr).", 12f, color = Ui.DIM))
        } else if (FirebaseSetup.init(this, cfg)) {
            col.addView(Ui.statusRing(this, Ui.GREEN_LIGHT, R.drawable.ic_check))
            col.addView(Ui.text(this, "Gespeichert", 17f, bold = true, color = Ui.GREEN_LIGHT))
            col.addView(Ui.text(this, "Die Uhr meldet sich jetzt für Alarme an.\nKlingeldauer: ${cfg.ringSeconds} s", 12f, color = Ui.DIM))
        } else {
            col.addView(Ui.statusRing(this, Ui.AMBER, R.drawable.ic_refresh))
            col.addView(Ui.text(this, "Gespeichert", 17f, bold = true, color = Ui.AMBER))
            col.addView(Ui.text(this, "Bitte die Uhr einmal neu starten, damit die neuen Werte aktiv werden.", 12f, color = Ui.DIM))
        }
        col.addView(Ui.button(this, "Weiter", Ui.BLUE, R.drawable.ic_play) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        })
        setContentView(scroll)
        scroll.requestFocus()
    }
}
