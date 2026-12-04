package de.einsatzalarm.uhr

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Farben, Schrift und Bausteine für die runde, dunkle Oberfläche (ohne XML). */
object Ui {
    val GREEN = Color.rgb(0, 230, 118)
    val AMBER = Color.rgb(255, 196, 0)
    val RED = Color.rgb(255, 59, 48)
    val RED_TEXT = Color.rgb(255, 91, 82)
    val BLUE = Color.rgb(64, 196, 255)
    val PURPLE = Color.rgb(179, 136, 255)
    val GREY = Color.rgb(70, 72, 80)
    val DIM = Color.rgb(154, 160, 170)
    val MUTED = Color.rgb(107, 114, 128)
    val SOFT = Color.rgb(207, 210, 216)
    val BTN_GREEN = Color.rgb(0, 200, 83)
    val BTN_RED = Color.rgb(255, 23, 68)
    val BTN_AMBER = Color.rgb(255, 171, 0)

    // Hintergründe (Farbverlauf von der Mitte nach außen)
    val BG_HOME = intArrayOf(Color.rgb(19, 36, 28), Color.rgb(5, 8, 10))
    val BG_BLUE = intArrayOf(Color.rgb(13, 27, 42), Color.rgb(4, 7, 11))
    val BG_GREEN = intArrayOf(Color.rgb(15, 32, 24), Color.rgb(4, 7, 11))
    val BG_PURPLE = intArrayOf(Color.rgb(28, 20, 44), Color.rgb(6, 5, 10))
    val BG_ALARM = intArrayOf(Color.rgb(211, 47, 47), Color.rgb(142, 0, 0), Color.rgb(58, 0, 0))
    val BG_ALARM_FLASH = intArrayOf(Color.rgb(255, 82, 82), Color.rgb(213, 0, 0), Color.argb(0, 120, 0, 0))

    enum class W(val res: Int, val fallbackStyle: Int) {
        LIGHT(R.font.inter_light, Typeface.NORMAL),
        REGULAR(R.font.inter_regular, Typeface.NORMAL),
        SEMIBOLD(R.font.inter_semibold, Typeface.BOLD),
        BOLD(R.font.inter_bold, Typeface.BOLD),
        EXTRABOLD(R.font.inter_extrabold, Typeface.BOLD),
    }

    private val fonts = HashMap<W, Typeface>()

    fun font(ctx: Context, w: W): Typeface = fonts.getOrPut(w) {
        runCatching { ctx.resources.getFont(w.res) }.getOrNull()
            ?: Typeface.create(Typeface.SANS_SERIF, w.fallbackStyle)
    }

    fun dp(ctx: Context, v: Int): Int = dpf(ctx, v.toFloat()).toInt()
    fun dpf(ctx: Context, v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics)

    fun alpha(color: Int, a: Int): Int = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))

    fun radial(ctx: Context, colors: IntArray, centerY: Float = 0.3f, radiusFactor: Float = 0.8f) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = ctx.resources.displayMetrics.widthPixels * radiusFactor
            setGradientCenter(0.5f, centerY)
        }

    fun rounded(fill: Int, radiusPx: Float, stroke: Int = Color.TRANSPARENT, strokePx: Int = 0) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    fun oval(fill: Int, stroke: Int = Color.TRANSPARENT, strokePx: Int = 0) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        if (strokePx > 0) setStroke(strokePx, stroke)
    }

    fun text(
        ctx: Context, s: CharSequence, sizeSp: Float, color: Int = Color.WHITE, w: W = W.SEMIBOLD,
        center: Boolean = true, spacing: Float = 0f,
    ): TextView = TextView(ctx).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = font(ctx, w)
        letterSpacing = spacing
        includeFontPadding = false
        gravity = if (center) Gravity.CENTER_HORIZONTAL else Gravity.START
        setPadding(0, dp(ctx, 1), 0, dp(ctx, 1))
    }

    /** Überschrift oben auf Unterseiten, z. B. "TERMINE". */
    fun heading(ctx: Context, s: String, color: Int) = text(ctx, s, 10f, color, W.EXTRABOLD, spacing = 0.2f).apply {
        setPadding(0, 0, 0, dp(ctx, 4))
    }

    fun wrap(top: Int = 0): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = top }

    fun full(top: Int = 0): LinearLayout.LayoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = top }

    fun icon(ctx: Context, res: Int, color: Int, sizeDp: Int): ImageView = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color)
        layoutParams = LinearLayout.LayoutParams(dp(ctx, sizeDp), dp(ctx, sizeDp))
    }

    /** Kleines Etikett mit leuchtendem Punkt, z. B. "BEREIT · PUSH OK". */
    fun chip(ctx: Context, label: String, color: Int, dot: Boolean = true, solidFill: Int? = null): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4))
            background = if (solidFill != null) {
                rounded(solidFill, dpf(ctx, 20f))
            } else {
                rounded(alpha(color, 0x22), dpf(ctx, 20f), alpha(color, 0x66), dp(ctx, 1))
            }
            if (dot) {
                addView(View(ctx).apply {
                    background = oval(color)
                    elevation = dpf(ctx, 2f)
                    outlineSpotShadowColor = color
                    outlineAmbientShadowColor = color
                }, LinearLayout.LayoutParams(dp(ctx, 7), dp(ctx, 7)).apply { marginEnd = dp(ctx, 6) })
            }
            addView(text(ctx, label, 10f, color, W.EXTRABOLD, spacing = 0.06f))
            layoutParams = wrap()
        }

    /** Glasartige Karte mit leichtem Verlauf und hellem Rand. */
    fun glass(ctx: Context, highlight: Int? = null, padH: Int = 12, padV: Int = 8): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = if (highlight != null) {
            rounded(alpha(highlight, 0x24), dpf(ctx, 20f), highlight, dp(ctx, 1))
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.argb(28, 255, 255, 255), Color.argb(8, 255, 255, 255)),
            ).apply {
                cornerRadius = dpf(ctx, 20f)
                setStroke(dp(ctx, 1), Color.argb(24, 255, 255, 255))
            }
        }
        setPadding(dp(ctx, padH), dp(ctx, padV), dp(ctx, padH), dp(ctx, padV))
        layoutParams = full(dp(ctx, 6))
    }

    /** Klickbare Fläche mit Wellen-Effekt (für Karten). */
    fun clickable(v: View, radiusDp: Float = 20f, onClick: () -> Unit) {
        val ctx = v.context
        v.isClickable = true
        v.isFocusable = false
        v.foreground = RippleDrawable(
            ColorStateList.valueOf(Color.argb(70, 255, 255, 255)), null,
            rounded(Color.WHITE, dpf(ctx, radiusDp)),
        )
        v.setOnClickListener { onClick() }
    }

    /** Zeile mit Symbol und Text (für Karten). */
    fun row(
        ctx: Context, icon: Int, iconColor: Int, s: String, textColor: Int = Color.WHITE, sizeSp: Float = 12f,
        center: Boolean = false,
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or (if (center) Gravity.CENTER_HORIZONTAL else Gravity.START)
        setPadding(0, dp(ctx, 3), 0, dp(ctx, 3))
        addView(icon(ctx, icon, iconColor, (sizeSp + 4).toInt()).apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 6)
        })
        addView(text(ctx, s, sizeSp, textColor, W.SEMIBOLD, center = false).apply {
            layoutParams = if (center) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        })
    }

    fun parseColor(s: String, fallback: Int): Int {
        val c = s.trim()
        if (c.isEmpty()) return fallback
        return runCatching { Color.parseColor(if (c.startsWith("#")) c else "#$c") }.getOrDefault(fallback)
    }

    fun contrastOn(color: Int): Int {
        val l = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)
        return if (l > 170) Color.BLACK else Color.WHITE
    }

    /** Passendes Symbol für eine DIVERA-Rückmeldung anhand ihres Namens. */
    fun iconForStatus(name: String): Int = when (Answer.classify(name)) {
        Answer.NEGATIVE -> R.drawable.ic_close
        Answer.LATER -> R.drawable.ic_schedule
        Answer.POSITIVE -> R.drawable.ic_check
        else -> R.drawable.ic_bell
    }
}

/** Grobe Einordnung von Rückmelde-Namen ("Komme", "Komme nicht", ...). */
object Answer {
    const val OTHER = 0
    const val POSITIVE = 1
    const val NEGATIVE = 2
    const val LATER = 3

    fun classify(name: String): Int {
        val n = name.lowercase().trim()
        return when {
            "nicht" in n || "kein" in n || n == "nein" || "absage" in n -> NEGATIVE
            "später" in n || "spaeter" in n || "min" in n -> LATER
            n.startsWith("komme") || n == "ja" || "bestätig" in n || "zusage" in n -> POSITIVE
            else -> OTHER
        }
    }
}

/** Seite mit Farbverlauf, scrollbarer Spalte und festen Ebenen (Ring, gebogene Schrift). */
class Screen(private val activity: Activity, bg: IntArray, centerY: Float = 0.3f, topDp: Int = 30) {
    val root = FrameLayout(activity)
    val scroll = ScrollView(activity)
    val col = LinearLayout(activity)

    init {
        root.background = Ui.radial(activity, bg, centerY)
        scroll.apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            isFocusable = true
            isFocusableInTouchMode = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        col.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val side = (activity.resources.displayMetrics.widthPixels * 0.12).toInt()
            setPadding(side, Ui.dp(activity, topDp), side, Ui.dp(activity, 60))
        }
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Ebene über dem Inhalt (z. B. Leuchtring), fängt keine Berührungen ab. */
    fun <T : View> overlay(v: T): T {
        v.isClickable = false
        v.isFocusable = false
        v.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        root.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return v
    }

    /** Ebene hinter dem Inhalt (z. B. pulsierender Hintergrund). */
    fun <T : View> underlay(v: T): T {
        root.addView(v, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return v
    }

    fun add(v: View): View {
        col.addView(v)
        return v
    }

    fun show() {
        activity.setContentView(root)
        scroll.requestFocus()
    }
}

/** Länglicher Knopf mit Farbverlauf, Symbol und Text; ausgegraut, wenn deaktiviert. */
class Pill(a: Context, label: String, color: Int, icon: Int?, ghost: Boolean = false) : LinearLayout(a) {
    private val textView: TextView
    private val iconView: ImageView?

    var label: String
        get() = textView.text.toString()
        set(v) { textView.text = v }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = false
        minimumHeight = Ui.dp(a, 44)
        setPadding(Ui.dp(a, 14), Ui.dp(a, 7), Ui.dp(a, 14), Ui.dp(a, 7))
        val radius = Ui.dpf(a, 22f)
        val fg = if (ghost) Color.WHITE else Ui.contrastOn(color)
        val content = if (ghost) {
            Ui.rounded(Color.TRANSPARENT, radius, Ui.alpha(color, 0xCC), Ui.dp(a, 1) + 1)
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(color, darker(color)),
            ).apply { cornerRadius = radius }
        }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(90, 255, 255, 255)), content, Ui.rounded(Color.WHITE, radius))
        if (!ghost) {
            elevation = Ui.dpf(a, 4f)
            outlineSpotShadowColor = color
            outlineAmbientShadowColor = color
        }

        iconView = icon?.let { res ->
            Ui.icon(a, res, fg, 18).apply { (layoutParams as LayoutParams).marginEnd = Ui.dp(a, 7) }
        }
        iconView?.let { addView(it) }
        textView = Ui.text(a, label, 13f, fg, Ui.W.BOLD).apply { maxLines = 2 }
        addView(textView)
        layoutParams = Ui.full(Ui.dp(a, 7))
    }

    fun setIcon(res: Int) {
        iconView?.setImageResource(res)
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.4f
    }

    private fun darker(c: Int): Int =
        Color.rgb((Color.red(c) * 0.78).toInt(), (Color.green(c) * 0.78).toInt(), (Color.blue(c) * 0.78).toInt())
}

/** Großer runder Knopf mit Verlauf, Leuchten und Beschriftung darunter (z. B. KOMME). */
class RoundAction(a: Context, label: String, color: Int, icon: Int, sizeDp: Int) : LinearLayout(a) {
    private val circle = FrameLayout(a)
    private val labelView: TextView

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = false
        val size = Ui.dp(a, sizeDp)
        circle.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(color, Ui.alpha(color, 0xC8), Ui.alpha(color, 0x8C)),
        ).apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = size * 0.75f
            setGradientCenter(0.35f, 0.3f)
        }
        circle.foreground = RippleDrawable(ColorStateList.valueOf(Color.argb(90, 255, 255, 255)), null, Ui.oval(Color.WHITE))
        circle.elevation = Ui.dpf(a, 8f)
        circle.outlineSpotShadowColor = color
        circle.outlineAmbientShadowColor = color
        circle.addView(ImageView(a).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
        }, FrameLayout.LayoutParams(size / 2, size / 2, Gravity.CENTER))
        addView(circle, LayoutParams(size, size).apply { gravity = Gravity.CENTER_HORIZONTAL })
        labelView = Ui.text(a, label, 9.5f, Color.WHITE, Ui.W.EXTRABOLD, spacing = 0.04f).apply {
            setPadding(0, Ui.dp(a, 5), 0, 0)
        }
        addView(labelView)
        // Klick auf Kreis und Beschriftung gleichermaßen
        circle.setOnClickListener { performClick() }
        setPadding(Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4))
    }

    /** Hebt den Knopf als gewählt hervor (weißer Ring). */
    fun setChosen(chosen: Boolean) {
        circle.background = (circle.background as GradientDrawable).apply {
            if (chosen) setStroke(Ui.dp(context, 3), Color.WHITE) else setStroke(0, Color.TRANSPARENT)
        }
        alpha = 1f
    }

    fun dim(dimmed: Boolean) {
        alpha = if (dimmed) 0.4f else 1f
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        circle.isEnabled = enabled
        alpha = if (enabled) 1f else 0.35f
    }
}

/** Runde Menü-Kachel mit Symbol, Beschriftung und optionaler Zahl (z. B. offene Termine). */
class MenuTile(a: Context, label: String, color: Int, icon: Int) : LinearLayout(a) {
    private val badge: TextView

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = false
        val size = Ui.dp(a, 42)
        val frame = FrameLayout(a)
        val circle = FrameLayout(a).apply {
            background = Ui.oval(Ui.alpha(color, 0x2A), Ui.alpha(color, 0x77), Ui.dp(a, 1))
            foreground = RippleDrawable(ColorStateList.valueOf(Color.argb(80, 255, 255, 255)), null, Ui.oval(Color.WHITE))
            addView(ImageView(a).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(color)
            }, FrameLayout.LayoutParams(Ui.dp(a, 21), Ui.dp(a, 21), Gravity.CENTER))
            setOnClickListener { this@MenuTile.performClick() }
        }
        frame.addView(circle, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        badge = Ui.text(a, "", 9f, Color.WHITE, Ui.W.EXTRABOLD).apply {
            gravity = Gravity.CENTER
            minWidth = Ui.dp(a, 16)
            setPadding(Ui.dp(a, 3), Ui.dp(a, 1), Ui.dp(a, 3), Ui.dp(a, 1))
            background = Ui.rounded(Ui.RED, Ui.dpf(a, 8f))
            visibility = View.GONE
        }
        frame.addView(badge, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END,
        ))
        addView(frame, LayoutParams(size + Ui.dp(a, 8), size + Ui.dp(a, 4)))
        addView(Ui.text(a, label, 9f, Ui.SOFT, Ui.W.SEMIBOLD))
        layoutParams = LayoutParams(Ui.dp(a, 54), ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    fun setBadge(n: Int) {
        badge.text = if (n > 9) "9+" else n.toString()
        badge.visibility = if (n > 0) View.VISIBLE else View.GONE
    }
}
