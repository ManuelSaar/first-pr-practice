package de.einsatzalarm.uhr

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Direkter Zugriff der Uhr auf DIVERA (nur für die Rückmeldung). */
object DiveraApi {
    private const val BASE = "https://app.divera247.com/api/v2"

    /** Sendet die Rückmeldung (z. B. "Komme") zu einem Alarm. Läuft blockierend – nicht im UI-Thread aufrufen. */
    fun confirm(accessKey: String, alarmId: String, statusId: Int, note: String = ""): Result<Unit> = runCatching {
        val url = URL(
            "$BASE/alarms/confirm/${URLEncoder.encode(alarmId, "UTF-8")}" +
                "?accesskey=${URLEncoder.encode(accessKey, "UTF-8")}",
        )
        val body = JSONObject()
            .put("Status", JSONObject().put("id", statusId).put("note", note))
            .toString()
            .toByteArray(Charsets.UTF_8)
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "einsatzalarm-uhr/1.0")
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            when {
                code == 401 || code == 403 -> error("Accesskey abgelehnt (HTTP $code)")
                code !in 200..299 -> error("DIVERA-Fehler (HTTP $code)")
            }
            val success = runCatching { JSONObject(text).optBoolean("success", true) }.getOrDefault(true)
            if (!success) error("DIVERA hat die Rückmeldung abgelehnt")
        } finally {
            conn.disconnect()
        }
    }
}
