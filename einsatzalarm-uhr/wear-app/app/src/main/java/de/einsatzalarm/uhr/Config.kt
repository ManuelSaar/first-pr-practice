package de.einsatzalarm.uhr

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

/** Gespeicherte Einstellungen der App (liegen nur auf der Uhr). */
class Config(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("config", Context.MODE_PRIVATE)

    var accessKey: String
        get() = prefs.getString(K_ACCESS, "") ?: ""
        set(v) = prefs.edit().putString(K_ACCESS, v.trim()).apply()
    var fbProjectId: String
        get() = prefs.getString(K_FB_PROJECT, "") ?: ""
        set(v) = prefs.edit().putString(K_FB_PROJECT, v.trim()).apply()
    var fbAppId: String
        get() = prefs.getString(K_FB_APP, "") ?: ""
        set(v) = prefs.edit().putString(K_FB_APP, v.trim()).apply()
    var fbApiKey: String
        get() = prefs.getString(K_FB_KEY, "") ?: ""
        set(v) = prefs.edit().putString(K_FB_KEY, v.trim()).apply()
    var fbSenderId: String
        get() = prefs.getString(K_FB_SENDER, "") ?: ""
        set(v) = prefs.edit().putString(K_FB_SENDER, v.trim()).apply()

    /** Wie lange Ton und Vibration maximal laufen (Sekunden). */
    var ringSeconds: Int
        get() = prefs.getInt(K_RING, 120)
        set(v) = prefs.edit().putInt(K_RING, v.coerceIn(10, 900)).apply()

    /** Alarmton: "martinshorn" (Standard) oder "doppelton". */
    var sound: String
        get() = prefs.getString(K_SOUND, AlarmSignal.Sound.MARTINSHORN.key) ?: AlarmSignal.Sound.MARTINSHORN.key
        set(v) = prefs.edit().putString(K_SOUND, v).apply()

    var lastHeartbeat: Long
        get() = prefs.getLong(K_HEARTBEAT, 0L)
        set(v) = prefs.edit().putLong(K_HEARTBEAT, v).apply()
    var relayWarned: Boolean
        get() = prefs.getBoolean(K_WARNED, false)
        set(v) = prefs.edit().putBoolean(K_WARNED, v).apply()
    var subscribed: Boolean
        get() = prefs.getBoolean(K_SUBSCRIBED, false)
        set(v) = prefs.edit().putBoolean(K_SUBSCRIBED, v).apply()
    var subscribeError: String
        get() = prefs.getString(K_SUB_ERR, "") ?: ""
        set(v) = prefs.edit().putString(K_SUB_ERR, v).apply()

    /** Der zuletzt empfangene Alarm als JSON (damit die Anzeige auch nach Neustart funktioniert). */
    var lastAlarmJson: String
        get() = prefs.getString(K_LAST_ALARM, "") ?: ""
        set(v) = prefs.edit().putString(K_LAST_ALARM, v).commit().let { }

    /** Zwischengespeicherter DIVERA-Stand (Status, Termine, Mitteilungen) als JSON. */
    var diveraCache: String
        get() = prefs.getString(K_DIVERA_CACHE, "") ?: ""
        set(v) = prefs.edit().putString(K_DIVERA_CACHE, v).apply()
    var diveraError: String
        get() = prefs.getString(K_DIVERA_ERR, "") ?: ""
        set(v) { if (v != diveraError) prefs.edit().putString(K_DIVERA_ERR, v).apply() }

    val lastAlarm: AlarmData?
        get() = lastAlarmJson.takeIf { it.isNotEmpty() }?.let { runCatching { AlarmData.fromJson(it) }.getOrNull() }

    val isConfigured: Boolean
        get() = accessKey.isNotEmpty() && fbProjectId.isNotEmpty() && fbAppId.isNotEmpty() &&
            fbApiKey.isNotEmpty() && fbSenderId.isNotEmpty()

    val topic: String get() = topicFor(accessKey)

    /** Benachrichtigt bei Änderungen (z. B. Push-Anmeldung fertig). Listener stark referenzieren! */
    fun addListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(l)

    fun removeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(l)

    /**
     * Merkt sich eine Alarm-ID. Gibt false zurück, wenn der Alarm schon einmal
     * empfangen wurde (Schutz gegen doppelte Zustellung).
     */
    @Synchronized
    fun markAlarmSeen(id: String): Boolean {
        val seen = (prefs.getString(K_SEEN, "") ?: "").split(',').filter { it.isNotEmpty() }
        if (id in seen) return false
        val updated = (seen + id).takeLast(50).joinToString(",")
        prefs.edit().putString(K_SEEN, updated).commit()
        return true
    }

    companion object {
        private const val K_ACCESS = "accesskey"
        private const val K_FB_PROJECT = "fb_project_id"
        private const val K_FB_APP = "fb_app_id"
        private const val K_FB_KEY = "fb_api_key"
        private const val K_FB_SENDER = "fb_sender_id"
        private const val K_RING = "ring_seconds"
        private const val K_SOUND = "sound"
        private const val K_HEARTBEAT = "last_heartbeat"
        private const val K_WARNED = "relay_warned"
        private const val K_SUBSCRIBED = "subscribed"
        private const val K_SUB_ERR = "subscribe_error"
        private const val K_LAST_ALARM = "last_alarm"
        private const val K_SEEN = "seen_alarms"
        private const val K_DIVERA_CACHE = "divera_cache"
        private const val K_DIVERA_ERR = "divera_error"

        /** Muss exakt zu topic_for() im Vermittlungsdienst passen. */
        fun topicFor(accessKey: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(accessKey.trim().toByteArray(Charsets.UTF_8))
            return "alarm_" + digest.joinToString("") { "%02x".format(it) }.take(32)
        }
    }
}
