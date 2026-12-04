package de.einsatzalarm.uhr

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import kotlin.math.min

/**
 * Leuchtender Bogen am Displayrand. [progress] 0..1 füllt den Bogen,
 * z. B. als "bereit"-Ring oder als Restzeit beim Klingeln.
 */
class EdgeRing(ctx: Context) : View(ctx) {
    var color: Int = Ui.GREEN
        set(v) { field = v; invalidate() }
    var progress: Float = 1f
        set(v) { val c = v.coerceIn(0f, 1f); if (c != field) { field = c; invalidate() } }
    var trackColor: Int = Color.argb(20, 255, 255, 255)
    var strokeDp: Float = 4f
    var glow: Boolean = true

    /** Start bei "8 Uhr", 300° im Uhrzeigersinn bis "4 Uhr" (unten bleibt frei). */
    var startDeg: Float = 120f
    var sweepDeg: Float = 300f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val oval = RectF()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null) // nötig für den Leuchteffekt (Blur)
    }

    override fun onDraw(c: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val sw = Ui.dpf(context, strokeDp)
        val inset = sw / 2f + Ui.dpf(context, 4f)
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        oval.set(left + inset, top + inset, left + size - inset, top + size - inset)

        paint.strokeWidth = sw
        paint.color = trackColor
        c.drawArc(oval, startDeg, sweepDeg, false, paint)
        if (progress <= 0f) return
        val sweep = sweepDeg * progress
        if (glow) {
            glowPaint.strokeWidth = sw * 2.2f
            glowPaint.color = Ui.alpha(color, 150)
            glowPaint.maskFilter = BlurMaskFilter(sw * 1.6f, BlurMaskFilter.Blur.NORMAL)
            c.drawArc(oval, startDeg, sweep, false, glowPaint)
        }
        paint.color = color
        c.drawArc(oval, startDeg, sweep, false, paint)
    }
}

/** Text, der oben oder unten dem runden Displayrand folgt. */
class CurvedText(ctx: Context) : View(ctx) {
    var text: String = ""
        set(v) { if (v != field) { field = v; invalidate() } }
    var top: Boolean = true
    var color: Int = Color.WHITE
        set(v) { field = v; invalidate() }
    var sizeSp: Float = 9f
    var spacing: Float = 0.25f
    var weight: Ui.W = Ui.W.EXTRABOLD

    /** Abstand vom Rand in dp. */
    var edgeDp: Float = 10f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val oval = RectF()

    override fun onDraw(c: Canvas) {
        if (text.isEmpty()) return
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sizeSp, resources.displayMetrics)
        paint.typeface = Ui.font(context, weight)
        paint.letterSpacing = spacing
        paint.color = color
        val fm = paint.fontMetrics
        val cx = width / 2f
        val cy = height / 2f
        val edge = Ui.dpf(context, edgeDp)
        path.reset()
        val r = if (top) {
            // Grundlinie innen, Buchstaben zeigen nach außen
            size / 2f - edge - (-fm.ascent) * 0.78f
        } else {
            // Grundlinie außen, Buchstaben zeigen zur Mitte
            size / 2f - edge - fm.descent
        }
        oval.set(cx - r, cy - r, cx + r, cy + r)
        if (top) path.addArc(oval, 180f, 180f) else path.addArc(oval, 180f, -180f)
        val length = (Math.PI * r).toFloat()
        val offset = ((length - paint.measureText(text)) / 2f).coerceAtLeast(0f)
        c.drawTextOnPath(text, path, offset, 0f, paint)
    }
}
