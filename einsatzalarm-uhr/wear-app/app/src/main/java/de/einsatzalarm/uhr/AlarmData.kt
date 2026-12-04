package de.einsatzalarm.uhr

import org.json.JSONArray
import org.json.JSONObject

/** Eine Rückmelde-Option der Einheit, z. B. "Komme" oder "Komme nicht". */
data class StatusOption(val id: Int, val name: String, val color: String)

/** Ein Alarm, wie er vom Vermittlungsdienst per Push geschickt wird. */
data class AlarmData(
    val id: String,
    val title: String,
    val text: String,
    val address: String,
    val date: Long,
    val priority: Boolean,
    val answerable: Boolean,
    val test: Boolean,
    val options: List<StatusOption>,
) {
    fun toJson(): String = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("text", text)
        .put("address", address)
        .put("date", date)
        .put("priority", priority)
        .put("answerable", answerable)
        .put("test", test)
        .put("options", JSONArray().apply {
            options.forEach { put(JSONObject().put("id", it.id).put("n", it.name).put("c", it.color)) }
        })
        .toString()

    companion object {
        /** Aus den Push-Daten (alle Werte sind Strings). */
        fun fromMessage(data: Map<String, String>): AlarmData = AlarmData(
            id = data["id"].orEmpty(),
            title = data["title"].orEmpty().ifEmpty { "Alarm" },
            text = data["text"].orEmpty(),
            address = data["address"].orEmpty(),
            date = data["date"]?.toLongOrNull() ?: (System.currentTimeMillis() / 1000),
            priority = data["priority"] == "1",
            answerable = data["answerable"] != "0",
            test = data["test"] == "1",
            options = parseOptions(data["options"]),
        )

        fun fromJson(json: String): AlarmData {
            val o = JSONObject(json)
            return AlarmData(
                id = o.optString("id"),
                title = o.optString("title", "Alarm"),
                text = o.optString("text"),
                address = o.optString("address"),
                date = o.optLong("date"),
                priority = o.optBoolean("priority"),
                answerable = o.optBoolean("answerable", true),
                test = o.optBoolean("test"),
                options = parseOptions(o.optJSONArray("options")?.toString()),
            )
        }

        fun parseOptions(json: String?): List<StatusOption> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    if (!o.has("id")) return@mapNotNull null
                    StatusOption(o.getInt("id"), o.optString("n", "Status"), o.optString("c", ""))
                }
            }.getOrDefault(emptyList())
        }

        private val CODE = Regex("^([A-ZÄÖÜ]{1,5}[ -]?\\d{1,2}[A-Za-z]?)\\s*[-–:|]?\\s+(.+)$")

        /** Trennt das Stichwort-Kürzel ab: "F2 – Wohnungsbrand" → ("F2", "Wohnungsbrand"). */
        fun splitTitle(title: String): Pair<String, String> {
            val t = title.trim()
            val m = CODE.find(t) ?: return "" to t
            return m.groupValues[1] to m.groupValues[2].trim()
        }

        /** Probealarm direkt auf der Uhr (ohne Server). */
        fun localTest(): AlarmData = AlarmData(
            id = "lokal-${System.currentTimeMillis()}",
            title = "Probealarm",
            text = "Lokaler Test auf der Uhr. Rückmeldungen werden nicht an DIVERA gesendet.",
            address = "Musterstraße 1, Musterstadt",
            date = System.currentTimeMillis() / 1000,
            priority = true,
            answerable = true,
            test = true,
            options = listOf(
                StatusOption(1, "Komme", "#2e7d32"),
                StatusOption(2, "Komme nicht", "#c62828"),
                StatusOption(3, "Komme später", "#f9a825"),
            ),
        )
    }
}
