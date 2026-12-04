package de.einsatzalarm.uhr

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/** Ein Status für "Mein Status", z. B. "Verfügbar". */
data class StatusDef(val id: Int, val name: String, val color: String)

/** Ein DIVERA-Termin. participation: 0 = offen, 1 = Zusage, 2 = Unsicher, 3 = Absage. */
data class EventItem(
    val id: Int,
    val title: String,
    val text: String,
    val address: String,
    val start: Long,
    val end: Long,
    val fullday: Boolean,
    val answerable: Boolean,
    val participation: Int,
    val yes: Int,
    val maybe: Int,
    val no: Int,
    val countsVisible: Boolean,
    val responseUntil: Long,
) {
    /** Ende (oder Beginn + 1 Std.), in Sekunden. */
    val effectiveEnd: Long get() = if (end > start) end else start + 3600
}

/** Eine DIVERA-Mitteilung. */
data class NewsItem(val id: Int, val title: String, val text: String, val date: Long, val isNew: Boolean)

/** Zwischengespeicherter Stand von DIVERA (Status, Termine, Mitteilungen). */
data class Snapshot(
    val statuses: List<StatusDef>,
    val statusId: Int,
    val statusSince: Long,
    val events: List<EventItem>,
    val news: List<NewsItem>,
    val fetchedAt: Long,
) {
    val currentStatus: StatusDef? get() = statuses.firstOrNull { it.id == statusId }

    fun upcoming(nowSec: Long = System.currentTimeMillis() / 1000): List<EventItem> =
        events.filter { it.effectiveEnd >= nowSec }.sortedBy { it.start }

    fun openEvents(nowSec: Long = System.currentTimeMillis() / 1000): Int =
        upcoming(nowSec).count { it.answerable && it.participation == 0 }

    val unreadNews: Int get() = news.count { it.isNew }

    fun withParticipation(eventId: Int, p: Int): Snapshot = copy(events = events.map { e ->
        if (e.id != eventId) return@map e
        fun adj(count: Int, value: Int) = count - (if (e.participation == value) 1 else 0) + (if (p == value) 1 else 0)
        e.copy(participation = p, yes = adj(e.yes, 1).coerceAtLeast(0), maybe = adj(e.maybe, 2).coerceAtLeast(0), no = adj(e.no, 3).coerceAtLeast(0))
    })

    fun withStatus(id: Int, nowSec: Long = System.currentTimeMillis() / 1000) = copy(statusId = id, statusSince = nowSec)

    fun withNewsRead(newsId: Int) = copy(news = news.map { if (it.id == newsId) it.copy(isNew = false) else it })

    fun toJson(): String = JSONObject()
        .put("statuses", JSONArray().apply {
            statuses.forEach { put(JSONObject().put("id", it.id).put("name", it.name).put("color", it.color)) }
        })
        .put("status_id", statusId)
        .put("status_since", statusSince)
        .put("events", JSONArray().apply {
            events.forEach {
                put(
                    JSONObject().put("id", it.id).put("title", it.title).put("text", it.text)
                        .put("address", it.address).put("start", it.start).put("end", it.end)
                        .put("fullday", it.fullday).put("answerable", it.answerable)
                        .put("participation", it.participation).put("yes", it.yes).put("maybe", it.maybe)
                        .put("no", it.no).put("counts_visible", it.countsVisible).put("response_until", it.responseUntil),
                )
            }
        })
        .put("news", JSONArray().apply {
            news.forEach {
                put(JSONObject().put("id", it.id).put("title", it.title).put("text", it.text).put("date", it.date).put("new", it.isNew))
            }
        })
        .put("fetched_at", fetchedAt)
        .toString()

    companion object {
        fun fromJson(json: String): Snapshot {
            val o = JSONObject(json)
            return Snapshot(
                statuses = o.optJSONArray("statuses").objects().map {
                    StatusDef(it.optInt("id"), it.optString("name"), it.optString("color"))
                },
                statusId = o.optInt("status_id"),
                statusSince = o.optLong("status_since"),
                events = o.optJSONArray("events").objects().map {
                    EventItem(
                        id = it.optInt("id"), title = it.optString("title"), text = it.optString("text"),
                        address = it.optString("address"), start = it.optLong("start"), end = it.optLong("end"),
                        fullday = it.optBoolean("fullday"), answerable = it.optBoolean("answerable"),
                        participation = it.optInt("participation"), yes = it.optInt("yes"), maybe = it.optInt("maybe"),
                        no = it.optInt("no"), countsVisible = it.optBoolean("counts_visible"),
                        responseUntil = it.optLong("response_until"),
                    )
                },
                news = o.optJSONArray("news").objects().map {
                    NewsItem(it.optInt("id"), it.optString("title"), it.optString("text"), it.optLong("date"), it.optBoolean("new"))
                },
                fetchedAt = o.optLong("fetched_at"),
            )
        }
    }
}

internal fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { optJSONObject(it) }
}

/** Liest die Antworten von DIVERA (v2/pull/all, v2/events, v2/news) aus. */
object DiveraParse {
    /** "items" kann ein Objekt (nach ID) oder eine leere Liste sein. */
    private fun items(container: JSONObject?): List<JSONObject> {
        val items = container?.opt("items") ?: return emptyList()
        return when (items) {
            is JSONObject -> items.keys().asSequence().mapNotNull { items.optJSONObject(it) }.toList()
            is JSONArray -> items.objects()
            else -> emptyList()
        }
    }

    private fun intList(a: JSONArray?): List<Int> =
        if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).toIntOrNull() }

    private fun str(o: JSONObject, key: String): String =
        if (o.isNull(key)) "" else o.optString(key).trim()

    fun statuses(cluster: JSONObject?): List<StatusDef> {
        val defs = cluster?.optJSONObject("status") ?: return emptyList()
        fun def(id: Int): JSONObject? = defs.optJSONObject(id.toString())
        fun make(o: JSONObject, id: Int) = StatusDef(id, str(o, "name").ifEmpty { "Status $id" }, str(o, "color_hex"))

        val sorted = intList(cluster.optJSONArray("statussorting_statusgeber"))
        if (sorted.isNotEmpty()) {
            return sorted.mapNotNull { id -> def(id)?.takeUnless { it.optBoolean("hidden") }?.let { make(it, id) } }
        }
        val all = defs.keys().asSequence().mapNotNull { k ->
            val o = defs.optJSONObject(k) ?: return@mapNotNull null
            val id = o.optInt("id", k.toIntOrNull() ?: return@mapNotNull null)
            Triple(id, o, o.optInt("sorting", id))
        }.filter { (_, o, _) -> !o.optBoolean("hidden") && o.optBoolean("show_on_statusgeber", true) }
        val order = intList(cluster.optJSONArray("statussorting"))
        return all.sortedWith(compareBy<Triple<Int, JSONObject, Int>>({ order.indexOf(it.first).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.third }))
            .map { (id, o, _) -> make(o, id) }.toList()
    }

    fun events(container: JSONObject?): List<EventItem> = items(container).mapNotNull { o ->
        if (o.optBoolean("deleted") || o.optBoolean("archive") || o.optBoolean("hidden")) return@mapNotNull null
        val id = o.optInt("id", -1).takeIf { it > 0 } ?: return@mapNotNull null
        val counts = o.optJSONObject("participationcount")
        val yes = counts?.optInt("1") ?: 0
        val maybe = counts?.optInt("2") ?: 0
        val no = counts?.optInt("3") ?: 0
        val start = o.optLong("start").takeIf { it > 0 } ?: o.optLong("date")
        EventItem(
            id = id,
            title = str(o, "title").ifEmpty { "Termin" },
            text = str(o, "text"),
            address = str(o, "address"),
            start = start,
            end = o.optLong("end"),
            fullday = o.optBoolean("fullday"),
            answerable = o.optBoolean("answerable", true),
            participation = if (o.isNull("participation")) 0 else o.optInt("participation"),
            yes = yes,
            maybe = maybe,
            no = no,
            countsVisible = counts != null && o.optBoolean("access_count", true) && (yes + maybe + no) > 0,
            responseUntil = if (o.optBoolean("response_until")) o.optLong("ts_response") else 0L,
        )
    }

    fun news(container: JSONObject?): List<NewsItem> = items(container).mapNotNull { o ->
        if (o.optBoolean("deleted") || o.optBoolean("archive") || o.optBoolean("hidden")) return@mapNotNull null
        val id = o.optInt("id", -1).takeIf { it > 0 } ?: return@mapNotNull null
        NewsItem(id, str(o, "title").ifEmpty { "Mitteilung" }, str(o, "text"), o.optLong("date"), o.optBoolean("new"))
    }.sortedByDescending { it.date }

    /**
     * Baut den Stand aus v2/pull/all. Fehlen dort Termine oder Mitteilungen,
     * werden die Antworten von v2/events bzw. v2/news genutzt.
     */
    fun snapshot(pullData: JSONObject, eventsData: JSONObject?, newsData: JSONObject?, nowSec: Long): Snapshot {
        val status = pullData.optJSONObject("status")
        return Snapshot(
            statuses = statuses(pullData.optJSONObject("cluster")),
            statusId = status?.optInt("status_id") ?: 0,
            statusSince = status?.optLong("status_set_date") ?: 0L,
            events = events(pullData.optJSONObject("events") ?: eventsData),
            news = news(pullData.optJSONObject("news") ?: newsData),
            fetchedAt = nowSec,
        )
    }
}

/** Holt und speichert den DIVERA-Stand auf der Uhr (für App und Kachel). */
object DiveraStore {
    private const val TAG = "DiveraStore"
    private const val MIN_INTERVAL_MS = 60_000L
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false

    fun cached(ctx: Context): Snapshot? =
        Config(ctx).diveraCache.takeIf { it.isNotEmpty() }?.let { runCatching { Snapshot.fromJson(it) }.getOrNull() }

    fun save(ctx: Context, s: Snapshot) {
        Config(ctx).diveraCache = s.toJson()
        StatusTileService.requestUpdate(ctx)
    }

    /** Ändert den gespeicherten Stand sofort (z. B. nach einer Zusage), ohne auf DIVERA zu warten. */
    fun update(ctx: Context, change: (Snapshot) -> Snapshot) {
        cached(ctx)?.let { save(ctx, change(it)) }
    }

    /** Blockierend – nicht im UI-Thread aufrufen. */
    fun refreshBlocking(ctx: Context): Result<Snapshot> {
        val cfg = Config(ctx)
        if (cfg.accessKey.isEmpty()) return Result.failure(IllegalStateException("Nicht eingerichtet"))
        return runCatching {
            val key = cfg.accessKey
            val pull = DiveraApi.get(key, "pull/all").optJSONObject("data") ?: JSONObject()
            val events = if (pull.has("events")) null else runCatching { DiveraApi.get(key, "events").optJSONObject("data") }.getOrNull()
            val news = if (pull.has("news")) null else runCatching { DiveraApi.get(key, "news").optJSONObject("data") }.getOrNull()
            DiveraParse.snapshot(pull, events, news, System.currentTimeMillis() / 1000)
        }.onSuccess {
            save(ctx, it)
            cfg.diveraError = ""
        }.onFailure {
            Log.w(TAG, "DIVERA-Abruf fehlgeschlagen: ${it.message}")
            cfg.diveraError = it.message ?: it.javaClass.simpleName
        }
    }

    /** Aktualisiert im Hintergrund (höchstens einmal pro Minute, außer [force]). */
    fun refreshAsync(ctx: Context, force: Boolean = false, done: ((Result<Snapshot>) -> Unit)? = null) {
        val app = ctx.applicationContext
        val last = cached(app)?.fetchedAt?.times(1000) ?: 0L
        if (running || (!force && System.currentTimeMillis() - last < MIN_INTERVAL_MS)) return
        running = true
        Thread {
            val r = try {
                refreshBlocking(app)
            } finally {
                running = false
            }
            done?.let { cb -> main.post { cb(r) } }
        }.start()
    }
}
