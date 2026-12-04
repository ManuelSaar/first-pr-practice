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
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Farben und Bausteine für eine runde, dunkle Wear-OS-Oberfläche (ohne XML). */
object Ui {
    val BG = Color.BLACK
    val CARD = Color.rgb(30, 30, 34)
    val RED = Color.rgb(229, 57, 53)
    val RED_DARK = Color.rgb(60, 6, 6)
    val GREEN = Color.rgb(46, 160, 67)
    val GREEN_LIGHT = Color.rgb(105, 240, 174)
    val AMBER = Color.rgb(255, 179, 0)
    val BLUE = Color.rgb(30, 136, 229)
    val GREY = Color.rgb(58, 58, 64)
    val DIM = Color.rgb(165, 165, 172)

    fun dp(ctx: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), ctx.resources.displayMetrics).toInt()

    /** Scrollbare Spalte mit Rand für runde Displays (Drehlünette scrollt mit). */
    fun page(a: Activity, background: Int = BG): Pair<ScrollView, LinearLayout> {
        val scroll = ScrollView(a).apply {
            setBackgroundColor(background)
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val side = (a.resources.displayMetrics.widthPixels * 0.11).toInt()
            setPadding(side, dp(a, 22), side, dp(a, 56))
        }
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return scroll to col
    }

    fun text(
        a: Context, s: String, sizeSp: Float = 14f, bold: Boolean = false, color: Int = Color.WHITE,
        center: Boolean = true,
    ): TextView = TextView(a).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        gravity = if (center) Gravity.CENTER_HORIZONTAL else Gravity.START
        typeface = Typeface.create("sans-serif-condensed", if (bold) Typeface.BOLD else Typeface.NORMAL)
        setPadding(0, dp(a, 2), 0, dp(a, 2))
    }

    fun rounded(fill: Int, radiusPx: Float, stroke: Int = Color.TRANSPARENT, strokePx: Int = 0) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            if (strokePx > 0) setStroke(strokePx, stroke)
        }

    /** Abgerundeter Knopf ("Pille") mit optionalem Symbol. */
    fun button(
        a: Activity, label: String, color: Int, icon: Int? = null, outline: Boolean = false,
        onClick: (Pill) -> Unit,
    ): Pill = Pill(a, label, color, icon, outline).apply { setOnClickListener { onClick(this) } }

    /** Dunkle, abgerundete Karte für Informationen. */
    fun card(a: Activity, fill: Int = CARD): LinearLayout = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(fill, dp(a, 18).toFloat())
        setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = dp(a, 8) }
    }

    /** Zeile mit Symbol und Text (für Karten). */
    fun row(a: Activity, icon: Int, iconColor: Int, s: String, textColor: Int = Color.WHITE, sizeSp: Float = 13f): LinearLayout =
        LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(a, 3), 0, dp(a, 3))
            addView(ImageView(a).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(iconColor)
                layoutParams = LinearLayout.LayoutParams(dp(a, 18), dp(a, 18)).apply { marginEnd = dp(a, 8) }
            })
            addView(text(a, s, sizeSp, color = textColor, center = false).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }

    /** Kleines farbiges Etikett, z. B. "EINSATZ" oder "SONDERRECHTE". */
    fun badge(a: Activity, s: String, fill: Int, fg: Int = Color.WHITE): TextView =
        text(a, s, 11f, bold = true, color = fg).apply {
            background = rounded(fill, dp(a, 12).toFloat())
            setPadding(dp(a, 10), dp(a, 2), dp(a, 10), dp(a, 2))
            letterSpacing = 0.12f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(a, 2); bottomMargin = dp(a, 2) }
        }

    /** Großer runder Status-Kreis mit Symbol, z. B. grüner Haken = bereit. */
    fun statusRing(a: Activity, color: Int, icon: Int, sizeDp: Int = 76): FrameLayout =
        FrameLayout(a).apply {
            val size = dp(a, sizeDp)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(40, Color.red(color), Color.green(color), Color.blue(color)))
                setStroke(dp(a, 4), color)
            }
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(a, 6); bottomMargin = dp(a, 4)
            }
            addView(ImageView(a).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(color)
            }, FrameLayout.LayoutParams(size / 2, size / 2, Gravity.CENTER))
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
    fun iconForStatus(name: String): Int {
        val n = name.lowercase()
        return when {
            "nicht" in n || "kein" in n -> R.drawable.ic_close
            "später" in n || "spaeter" in n || "min" in n -> R.drawable.ic_schedule
            "komme" in n || "ja" == n || "bestätig" in n -> R.drawable.ic_check
            else -> R.drawable.ic_bell
        }
    }
}

/** Abgerundeter Knopf mit Symbol und Text; ausgegraut, wenn deaktiviert. */
class Pill(a: Activity, label: String, color: Int, icon: Int?, outline: Boolean) : LinearLayout(a) {
    private val textView: TextView
    private val iconView: ImageView?

    var label: String
        get() = textView.text.toString()
        set(v) { textView.text = v }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        minimumHeight = Ui.dp(a, 50)
        setPadding(Ui.dp(a, 14), Ui.dp(a, 8), Ui.dp(a, 14), Ui.dp(a, 8))
        val radius = Ui.dp(a, 26).toFloat()
        val fg = if (outline) Color.WHITE else Ui.contrastOn(color)
        val content = if (outline) {
            Ui.rounded(Color.TRANSPARENT, radius, color, Ui.dp(a, 2))
        } else {
            Ui.rounded(color, radius)
        }
        background = RippleDrawable(ColorStateList.valueOf(Color.argb(90, 255, 255, 255)), content, Ui.rounded(Color.WHITE, radius))

        iconView = icon?.let { res ->
            ImageView(a).apply {
                setImageResource(res)
                imageTintList = ColorStateList.valueOf(fg)
                layoutParams = LayoutParams(Ui.dp(a, 20), Ui.dp(a, 20)).apply { marginEnd = Ui.dp(a, 8) }
            }
        }
        iconView?.let { addView(it) }
        textView = Ui.text(a, label, 15f, bold = true, color = fg).apply { maxLines = 2 }
        addView(textView)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(a, 8)
        }
    }

    fun setIcon(res: Int) {
        iconView?.setImageResource(res)
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.45f
    }
}
