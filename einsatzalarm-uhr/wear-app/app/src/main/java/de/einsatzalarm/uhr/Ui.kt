package de.einsatzalarm.uhr

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Kleine Helfer für einfache, runde-Display-taugliche Oberflächen ohne XML. */
object Ui {
    fun dp(a: Activity, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), a.resources.displayMetrics).toInt()

    /** Scrollbare Spalte mit Rand für runde Displays (Drehlünette scrollt mit). */
    fun page(a: Activity, background: Int = Color.BLACK): Pair<ScrollView, LinearLayout> {
        val scroll = ScrollView(a).apply {
            setBackgroundColor(background)
            isFillViewport = true
            isVerticalScrollBarEnabled = true
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val side = (a.resources.displayMetrics.widthPixels * 0.12).toInt()
            setPadding(side, dp(a, 28), side, dp(a, 48))
        }
        scroll.addView(col, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return scroll to col
    }

    fun text(a: Activity, s: String, sizeSp: Float = 14f, bold: Boolean = false, color: Int = Color.WHITE): TextView =
        TextView(a).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            gravity = Gravity.CENTER_HORIZONTAL
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(a, 2), 0, dp(a, 2))
        }

    fun button(a: Activity, label: String, color: Int, onClick: (View) -> Unit): Button =
        Button(a).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (isLight(color)) Color.BLACK else Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(color)
            minHeight = dp(a, 52)
            setOnClickListener(onClick)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(a, 6) }
        }

    fun parseColor(s: String, fallback: Int): Int {
        val c = s.trim()
        if (c.isEmpty()) return fallback
        return runCatching { Color.parseColor(if (c.startsWith("#")) c else "#$c") }.getOrDefault(fallback)
    }

    private fun isLight(color: Int): Boolean {
        val l = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)
        return l > 170
    }
}
