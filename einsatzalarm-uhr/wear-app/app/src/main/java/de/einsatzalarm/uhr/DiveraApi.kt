package de.einsatzalarm.uhr

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Direkter Zugriff der Uhr auf DIVERA. Alle Aufrufe blockieren – nicht im UI-Thread verwenden. */
object DiveraApi {
    private const val BASE = "https://app.divera247.com/api/v2"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Führt eine Anfrage aus und gibt die JSON-Antwort zurück (wirft bei Fehlern). */
    private fun request(method: String, path: String, accessKey: String, body: JSONObject? = null): JSONObject {
        val url = URL("$BASE/$path?accesskey=${enc(accessKey)}")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", "einsatzalarm-uhr/2")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            when {
                code == 401 || code == 403 -> error("Accesskey abgelehnt (HTTP $code)")
                code !in 200..299 -> error("DIVERA-Fehler (HTTP $code)")
            }
            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (!json.optBoolean("success", true)) error("DIVERA hat abgelehnt")
            return json
        } finally {
            conn.disconnect()
        }
    }

    fun get(accessKey: String, path: String): JSONObject = request("GET", path, accessKey)

    /** Rückmeldung (z. B. "Komme") zu einem Alarm. */
    fun confirm(accessKey: String, alarmId: String, statusId: Int, note: String = ""): Result<Unit> = runCatching {
        request(
            "POST", "alarms/confirm/${enc(alarmId)}", accessKey,
            JSONObject().put("Status", JSONObject().put("id", statusId).put("note", note)),
        )
        Unit
    }

    /** Eigenen Status setzen (wie der Statusgeber in der DIVERA-App). */
    fun setStatus(accessKey: String, statusId: Int): Result<Unit> = runCatching {
        request("POST", "statusgeber/set-status", accessKey, JSONObject().put("Status", JSONObject().put("id", statusId)))
        Unit
    }

    /** Termin-Rückmeldung: 1 = Zusage, 2 = Unsicher, 3 = Absage. */
    fun confirmEvent(accessKey: String, eventId: Int, participation: Int): Result<Unit> = runCatching {
        request(
            "POST", "events/confirm/$eventId", accessKey,
            JSONObject().put("Event", JSONObject().put("participation", participation)),
        )
        Unit
    }

    /** Mitteilung als gelesen markieren. */
    fun readNews(accessKey: String, newsId: Int): Result<Unit> = runCatching {
        request("POST", "news/read/$newsId", accessKey, JSONObject())
        Unit
    }
}
