package de.einsatzalarm.uhr

import android.app.Activity
import android.content.Intent
import android.graphics.Color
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
        if (!cfg.isConfigured) {
            col.addView(Ui.text(this, "Einrichtung unvollständig", 16f, bold = true, color = Color.rgb(255, 82, 82)))
            col.addView(Ui.text(this, "Bitte den kompletten Befehl vom Server verwenden (einsatzalarm uhr).", 13f))
        } else if (FirebaseSetup.init(this, cfg)) {
            col.addView(Ui.text(this, "✓ Gespeichert", 18f, bold = true, color = Color.rgb(105, 240, 174)))
            col.addView(Ui.text(this, "Die Uhr meldet sich jetzt für Alarme an. Klingeldauer: ${cfg.ringSeconds} s", 13f))
        } else {
            col.addView(Ui.text(this, "Gespeichert", 18f, bold = true, color = Color.YELLOW))
            col.addView(Ui.text(this, "Bitte die Uhr einmal neu starten, damit die neuen Firebase-Werte aktiv werden.", 13f))
        }
        col.addView(Ui.button(this, "Weiter", Color.rgb(21, 101, 192)) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
        })
        setContentView(scroll)
        scroll.requestFocus()
    }
}
