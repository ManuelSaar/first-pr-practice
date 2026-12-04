package de.einsatzalarm.uhr

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Datums- und Zeitangaben auf Deutsch. */
object Fmt {
    private val de = Locale.GERMANY
    private fun f(pattern: String, sec: Long) = SimpleDateFormat(pattern, de).format(Date(sec * 1000))
    private fun short(pattern: String, sec: Long) = f(pattern, sec).replace(".", "").uppercase(de)

    fun weekday(sec: Long) = short("EE", sec)
    fun day(sec: Long) = f("d", sec)
    fun month(sec: Long) = short("MMM", sec)
    fun time(sec: Long) = f("HH:mm", sec)

    /** "DO · 11. DEZ" */
    fun dateLong(sec: Long) = "${weekday(sec)} · ${day(sec)}. ${month(sec)}"

    private fun sameDay(a: Long, b: Long): Boolean {
        val ca = Calendar.getInstance().apply { timeInMillis = a * 1000 }
        val cb = Calendar.getInstance().apply { timeInMillis = b * 1000 }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }

    fun eventTime(e: EventItem): String = when {
        e.fullday -> "ganztägig"
        e.end <= e.start -> "ab ${time(e.start)}"
        sameDay(e.start, e.end) -> "${time(e.start)} – ${time(e.end)}"
        else -> "${time(e.start)} – ${f("dd.MM.", e.end)} ${time(e.end)}"
    }

    /** "vor 5 Min.", "vor 2 Std.", "vor 3 Tagen" */
    fun age(sec: Long, nowSec: Long = System.currentTimeMillis() / 1000): String {
        val d = (nowSec - sec).coerceAtLeast(0)
        return when {
            d < 60 -> "gerade eben"
            d < 3600 -> "vor ${d / 60} Min."
            d < 86_400 -> "vor ${d / 3600} Std."
            else -> "vor ${d / 86_400} Tagen"
        }
    }

    /** "heute 14:02", "gestern 09:10", "11.12.2024" */
    fun newsDate(sec: Long, nowSec: Long = System.currentTimeMillis() / 1000): String = when {
        sec <= 0 -> ""
        sameDay(sec, nowSec) -> "heute ${time(sec)}"
        sameDay(sec, nowSec - 86_400) -> "gestern ${time(sec)}"
        else -> f("dd.MM.yyyy", sec)
    }
}

/** Gemeinsame Grundlage: zeichnet neu, wenn neue DIVERA-Daten ankommen. */
abstract class DataActivity : Activity() {
    protected val handler = Handler(Looper.getMainLooper())
    protected var busy = false
    private var savedScroll = 0
    private val rerender = Runnable { if (!busy && !isFinishing) render() }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key.startsWith("divera")) {
            handler.removeCallbacks(rerender)
            handler.postDelayed(rerender, 120)
        }
    }

    abstract fun render()

    override fun onResume() {
        super.onResume()
        Config(this).addListener(listener)
        render()
        DiveraStore.refreshAsync(this)
    }

    override fun onPause() {
        Config(this).removeListener(listener)
        handler.removeCallbacks(rerender)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** Zeigt die Seite und behält die Scroll-Position bei. */
    protected fun show(s: Screen) {
        val keep = savedScroll
        s.scroll.setOnScrollChangeListener { _, _, y, _, _ -> savedScroll = y }
        s.show()
        if (keep > 0) s.scroll.post { s.scroll.scrollTo(0, keep) }
    }

    protected fun hint(text: String, color: Int = Ui.DIM) = Ui.text(this, text, 11f, color, Ui.W.REGULAR).apply {
        setPadding(0, Ui.dp(this@DataActivity, 10), 0, 0)
    }

    protected fun message(text: String, color: Int) = Ui.text(this, text, 11f, color, Ui.W.BOLD).apply {
        setPadding(0, Ui.dp(this@DataActivity, 8), 0, 0)
    }

    /** Leuchtender Farbpunkt. */
    protected fun dot(color: Int, sizeDp: Int = 10) = View(this).apply {
        background = Ui.oval(color)
        elevation = Ui.dpf(this@DataActivity, 3f)
        outlineSpotShadowColor = color
        outlineAmbientShadowColor = color
        layoutParams = LinearLayout.LayoutParams(Ui.dp(this@DataActivity, sizeDp), Ui.dp(this@DataActivity, sizeDp)).apply {
            marginEnd = Ui.dp(this@DataActivity, 9)
        }
    }

    protected val errorColor = Color.rgb(255, 138, 128)
}

/** "Mein Status": eigenen Status wie in der DIVERA-App setzen. */
class StatusActivity : DataActivity() {
    private var pendingId = 0
    private var msg: Pair<String, Int>? = null

    override fun render() {
        val snap = DiveraStore.cached(this)
        val s = Screen(this, Ui.BG_GREEN, topDp = 30)
        s.add(Ui.heading(this, "MEIN STATUS", Ui.GREEN))
        if (snap == null || snap.statuses.isEmpty()) {
            s.add(hint(if (snap == null) "Lade Daten von DIVERA …" else "Keine Status in deiner Einheit"))
            Config(this).diveraError.takeIf { it.isNotEmpty() }?.let { s.add(message(it, errorColor)) }
            show(s)
            return
        }
        val current = if (pendingId != 0) pendingId else snap.statusId
        for (st in snap.statuses) {
            val c = Ui.parseColor(st.color, Ui.DIM)
            val selected = st.id == current
            val card = Ui.glass(this, highlight = if (selected) c else null, padH = 13, padV = 10)
            card.orientation = LinearLayout.HORIZONTAL
            card.gravity = Gravity.CENTER_VERTICAL
            card.addView(dot(c))
            card.addView(Ui.text(this, st.name, 12.5f, Color.WHITE, Ui.W.BOLD, center = false).apply {
                maxLines = 2
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (selected) card.addView(Ui.icon(this, R.drawable.ic_check, c, 16))
            Ui.clickable(card) { choose(st) }
            s.add(card)
        }
        msg?.let { s.add(message(it.first, it.second)) }
        if (snap.statusSince > 0 && pendingId == 0) {
            s.add(Ui.text(this, "gesetzt ${Fmt.age(snap.statusSince)}", 8.5f, Ui.MUTED, Ui.W.REGULAR).apply {
                setPadding(0, Ui.dp(this@StatusActivity, 8), 0, 0)
            })
        }
        show(s)
    }

    private fun choose(st: StatusDef) {
        if (busy) return
        busy = true
        pendingId = st.id
        msg = "Sende …" to Ui.AMBER
        render()
        val key = Config(this).accessKey
        Thread {
            val r = DiveraApi.setStatus(key, st.id)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                pendingId = 0
                if (r.isSuccess) {
                    DiveraStore.update(this) { it.withStatus(st.id) }
                    msg = "✓ Status gesetzt" to Ui.GREEN
                    handler.postDelayed({ if (!isFinishing) finish() }, 1200)
                } else {
                    msg = "Fehler: ${r.exceptionOrNull()?.message ?: "unbekannt"}" to errorColor
                }
                render()
            }
        }.start()
    }
}

/** Farbe und Symbol einer Termin-Rückmeldung. */
private fun participationStyle(p: Int): Pair<Int, Int> = when (p) {
    1 -> Ui.BTN_GREEN to R.drawable.ic_check
    2 -> Ui.BTN_AMBER to R.drawable.ic_help
    3 -> Ui.BTN_RED to R.drawable.ic_close
    else -> Ui.DIM to R.drawable.ic_help
}

/** Liste der anstehenden Termine. */
class EventsActivity : DataActivity() {
    override fun render() {
        val snap = DiveraStore.cached(this)
        val s = Screen(this, Ui.BG_BLUE, topDp = 28)
        s.add(Ui.heading(this, "TERMINE", Ui.BLUE))
        val list = snap?.upcoming()?.take(25)
        when {
            snap == null -> s.add(hint("Lade Termine von DIVERA …"))
            list.isNullOrEmpty() -> s.add(hint("Keine anstehenden Termine"))
            else -> list.orEmpty().forEach { s.add(eventCard(it)) }
        }
        Config(this).diveraError.takeIf { it.isNotEmpty() && snap == null }?.let { s.add(message(it, errorColor)) }
        if (!list.isNullOrEmpty()) {
            s.add(Ui.text(this, "${list.size} anstehend", 8.5f, Ui.MUTED, Ui.W.SEMIBOLD, spacing = 0.15f).apply {
                setPadding(0, Ui.dp(this@EventsActivity, 8), 0, 0)
            })
        }
        show(s)
    }

    private fun eventCard(e: EventItem): View {
        val card = Ui.glass(this, padH = 10, padV = 7)
        card.orientation = LinearLayout.HORIZONTAL
        card.gravity = Gravity.CENTER_VERTICAL

        val dateBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(Ui.text(this@EventsActivity, Fmt.weekday(e.start), 8f, Ui.BLUE, Ui.W.EXTRABOLD))
            addView(Ui.text(this@EventsActivity, Fmt.day(e.start), 17f, Color.WHITE, Ui.W.EXTRABOLD))
            addView(Ui.text(this@EventsActivity, Fmt.month(e.start), 7.5f, Ui.DIM, Ui.W.SEMIBOLD))
        }
        card.addView(dateBlock, LinearLayout.LayoutParams(Ui.dp(this, 30), LinearLayout.LayoutParams.WRAP_CONTENT))
        card.addView(View(this).apply { setBackgroundColor(Color.argb(30, 255, 255, 255)) },
            LinearLayout.LayoutParams(Ui.dp(this, 1), Ui.dp(this, 30)).apply {
                marginStart = Ui.dp(this@EventsActivity, 6); marginEnd = Ui.dp(this@EventsActivity, 8)
            })
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(Ui.text(this@EventsActivity, e.title, 11.5f, Color.WHITE, Ui.W.BOLD, center = false).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(Ui.text(this@EventsActivity, Fmt.eventTime(e), 9f, Ui.DIM, Ui.W.REGULAR, center = false).apply {
                maxLines = 1
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        if (e.answerable || e.participation != 0) {
            val (c, icon) = participationStyle(e.participation)
            card.addView(FrameLayout(this).apply {
                background = Ui.oval(Ui.alpha(c, 0x2A))
                addView(Ui.icon(this@EventsActivity, icon, c, 13), FrameLayout.LayoutParams(
                    Ui.dp(this@EventsActivity, 13), Ui.dp(this@EventsActivity, 13), Gravity.CENTER,
                ))
            }, LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)).apply { marginStart = Ui.dp(this@EventsActivity, 4) })
        }
        Ui.clickable(card) {
            startActivity(Intent(this, EventActivity::class.java).putExtra(EventActivity.EXTRA_ID, e.id))
        }
        return card
    }
}

/** Ein Termin mit Zusage / Unsicher / Absage. */
class EventActivity : DataActivity() {
    private var msg: Pair<String, Int>? = null

    override fun render() {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val e = DiveraStore.cached(this)?.events?.firstOrNull { it.id == id }
        val ringColor = if (e != null && e.participation != 0) participationStyle(e.participation).first else Ui.BLUE
        val s = Screen(this, Ui.BG_BLUE, centerY = 0.2f, topDp = 24)
        s.overlay(EdgeRing(this).apply {
            color = ringColor
            strokeDp = 3f
            glow = e != null && e.participation != 0
            progress = if (e != null && e.participation != 0) 1f else 0.35f
            trackColor = Color.argb(15, 255, 255, 255)
        })
        if (e == null) {
            s.add(hint("Termin nicht gefunden"))
            show(s)
            return
        }
        s.add(Ui.text(this, Fmt.dateLong(e.start), 9.5f, Ui.BLUE, Ui.W.EXTRABOLD, spacing = 0.14f).apply {
            setPadding(0, Ui.dp(this@EventActivity, 6), 0, 0)
        })
        s.add(Ui.text(this, e.title, if (e.title.length > 20) 15f else 19f, Color.WHITE, Ui.W.EXTRABOLD).apply {
            setPadding(0, Ui.dp(this@EventActivity, 3), 0, Ui.dp(this@EventActivity, 2))
        })
        s.add(Ui.row(this, R.drawable.ic_schedule, Ui.DIM, Fmt.eventTime(e), Ui.SOFT, 10f, center = true))
        if (e.address.isNotEmpty()) s.add(Ui.row(this, R.drawable.ic_place, Ui.DIM, e.address, Ui.SOFT, 10f, center = true))

        if (e.answerable) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = Ui.wrap(Ui.dp(this@EventActivity, 8))
            }
            val buttons = listOf(
                Triple(1, "ZUSAGE", Ui.BTN_GREEN),
                Triple(2, "UNSICHER", Ui.BTN_AMBER),
                Triple(3, "ABSAGE", Ui.BTN_RED),
            ).map { (value, label, color) ->
                val icon = participationStyle(value).second
                RoundAction(this, label, color, icon, 42).apply {
                    if (e.participation != 0) {
                        if (e.participation == value) setChosen(true) else dim(true)
                    }
                    setOnClickListener { answer(e, value) }
                    isEnabled = !busy
                }
            }
            buttons.forEach { row.addView(it) }
            s.add(row)
        }
        msg?.let { s.add(message(it.first, it.second)) }

        if (e.countsVisible) {
            val parts = buildList {
                add("${e.yes} zugesagt")
                if (e.maybe > 0) add("${e.maybe} unsicher")
                add("${e.no} abgesagt")
            }
            s.add(Ui.row(this, R.drawable.ic_group, Ui.MUTED, parts.joinToString(" · "), Ui.DIM, 9f, center = true).apply {
                setPadding(0, Ui.dp(this@EventActivity, 6), 0, 0)
            })
        }
        if (e.responseUntil > 0) {
            s.add(Ui.text(this, "Rückmeldung bis ${Fmt.weekday(e.responseUntil)} ${Fmt.day(e.responseUntil)}. ${Fmt.month(e.responseUntil)} ${Fmt.time(e.responseUntil)}", 9f, Ui.AMBER, Ui.W.SEMIBOLD).apply {
                setPadding(0, Ui.dp(this@EventActivity, 4), 0, 0)
            })
        }
        if (e.text.isNotEmpty()) {
            val card = Ui.glass(this, padH = 12, padV = 9)
            (card.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 10)
            card.addView(Ui.text(this, e.text, 11.5f, Color.rgb(225, 228, 233), Ui.W.REGULAR, center = false).apply {
                setLineSpacing(0f, 1.15f)
            })
            s.add(card)
        }
        show(s)
    }

    private fun answer(e: EventItem, value: Int) {
        if (busy) return
        busy = true
        msg = "Sende …" to Ui.AMBER
        render()
        val key = Config(this).accessKey
        Thread {
            val r = DiveraApi.confirmEvent(key, e.id, value)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                if (r.isSuccess) {
                    DiveraStore.update(this) { it.withParticipation(e.id, value) }
                    msg = when (value) {
                        1 -> "✓ Zusage gesendet"
                        2 -> "✓ „Unsicher“ gesendet"
                        else -> "✓ Absage gesendet"
                    } to Ui.GREEN
                } else {
                    msg = "Fehler: ${r.exceptionOrNull()?.message ?: "unbekannt"}" to errorColor
                }
                render()
            }
        }.start()
    }

    companion object {
        const val EXTRA_ID = "event_id"
    }
}

/** Mitteilungen ("Infos"): Liste und Einzelansicht. */
class NewsActivity : DataActivity() {
    private var marked = false

    override fun render() {
        val id = intent.getIntExtra(EXTRA_ID, 0)
        val snap = DiveraStore.cached(this)
        val s = Screen(this, Ui.BG_PURPLE, topDp = if (id == 0) 28 else 26)
        if (id == 0) {
            s.add(Ui.heading(this, "INFOS", Ui.PURPLE))
            val list = snap?.news?.take(20)
            when {
                snap == null -> s.add(hint("Lade Mitteilungen von DIVERA …"))
                list.isNullOrEmpty() -> s.add(hint("Keine Mitteilungen"))
                else -> list.orEmpty().forEach { s.add(newsCard(it)) }
            }
            show(s)
            return
        }
        val n = snap?.news?.firstOrNull { it.id == id }
        if (n == null) {
            s.add(hint("Mitteilung nicht gefunden"))
            show(s)
            return
        }
        s.add(Ui.text(this, Fmt.newsDate(n.date).uppercase(Locale.GERMANY), 9f, Ui.PURPLE, Ui.W.EXTRABOLD, spacing = 0.12f).apply {
            setPadding(0, Ui.dp(this@NewsActivity, 6), 0, 0)
        })
        s.add(Ui.text(this, n.title, if (n.title.length > 24) 14f else 16f, Color.WHITE, Ui.W.EXTRABOLD).apply {
            setPadding(0, Ui.dp(this@NewsActivity, 3), 0, 0)
        })
        if (n.text.isNotEmpty()) {
            val card = Ui.glass(this, padH = 12, padV = 9)
            (card.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 8)
            card.addView(Ui.text(this, n.text, 11.5f, Color.rgb(225, 228, 233), Ui.W.REGULAR, center = false).apply {
                setLineSpacing(0f, 1.15f)
            })
            s.add(card)
        }
        show(s)
        if (n.isNew && !marked) {
            marked = true
            DiveraStore.update(this) { it.withNewsRead(n.id) }
            val key = Config(this).accessKey
            Thread { DiveraApi.readNews(key, n.id) }.start()
        }
    }

    private fun newsCard(n: NewsItem): View {
        val card = Ui.glass(this, padH = 12, padV = 8)
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(Ui.text(this, n.title, 11.5f, Color.WHITE, if (n.isNew) Ui.W.EXTRABOLD else Ui.W.SEMIBOLD, center = false).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (n.isNew) top.addView(dot(Ui.PURPLE, 8).apply {
            (layoutParams as LinearLayout.LayoutParams).apply { marginEnd = 0; marginStart = Ui.dp(this@NewsActivity, 6) }
        })
        card.addView(top)
        card.addView(Ui.text(this, Fmt.newsDate(n.date), 9f, Ui.DIM, Ui.W.REGULAR, center = false))
        Ui.clickable(card) {
            startActivity(Intent(this, NewsActivity::class.java).putExtra(EXTRA_ID, n.id))
        }
        return card
    }

    companion object {
        const val EXTRA_ID = "news_id"
    }
}
