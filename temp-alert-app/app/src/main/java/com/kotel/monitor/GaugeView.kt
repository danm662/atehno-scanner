package com.kotel.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Round temperature gauge with coloured threshold zones. */
class GaugeView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    var temp: Double? = null
        set(v) { field = v; invalidate() }
    var low = 30.0
    var high = 80.0
    var lowEnabled = true
    var highEnabled = true
    var online = true
        set(v) { field = v; invalidate() }
    var subtitle = ""
        set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0xFF2A2F3A.toInt()
    }
    private val zone = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val value = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9AA3B2.toInt(); textAlign = Paint.Align.CENTER }
    private val oval = RectF()

    private val start = 150f
    private val sweep = 240f

    private fun range(): Pair<Double, Double> {
        val lo = (if (lowEnabled) low else (temp ?: 20.0)) - 15
        val hi = (if (highEnabled) high else (temp ?: 80.0)) + 15
        val t = temp
        return min(lo, t ?: lo) to maxOf(hi, t ?: hi)
    }

    private fun angleOf(v: Double): Float {
        val (lo, hi) = range()
        val f = ((v - lo) / (hi - lo)).coerceIn(0.0, 1.0)
        return start + (sweep * f).toFloat()
    }

    fun stateColor(): Int {
        val t = temp
        return when {
            !online || t == null -> 0xFF7A8394.toInt()
            highEnabled && t >= high -> COLOR_HOT
            lowEnabled && t <= low -> COLOR_COLD
            highEnabled && t >= high - 5 -> COLOR_WARN
            else -> COLOR_OK
        }
    }

    override fun onMeasure(w: Int, h: Int) {
        val size = MeasureSpec.getSize(w)
        setMeasuredDimension(size, (size * 0.86f).toInt())
    }

    override fun onDraw(c: Canvas) {
        val stroke = width * 0.055f
        val r = min(width, (height / 0.86f).toInt()) / 2f - stroke
        val cx = width / 2f
        val cy = r + stroke
        oval.set(cx - r, cy - r, cx + r, cy + r)

        track.strokeWidth = stroke
        c.drawArc(oval, start, sweep, false, track)

        // Threshold zones as a thin inner ring.
        zone.strokeWidth = stroke * 0.25f
        val inner = RectF(oval).apply { inset(stroke * 1.1f, stroke * 1.1f) }
        val endA = start + sweep
        val lowA = if (lowEnabled) angleOf(low) else start
        val highA = if (highEnabled) angleOf(high) else endA
        zone.color = COLOR_COLD; c.drawArc(inner, start, lowA - start, false, zone)
        zone.color = COLOR_OK; c.drawArc(inner, lowA, highA - lowA, false, zone)
        zone.color = COLOR_HOT; c.drawArc(inner, highA, endA - highA, false, zone)

        val t = temp
        val col = stateColor()
        if (t != null) {
            val a = angleOf(t)
            value.strokeWidth = stroke
            value.color = col
            c.drawArc(oval, start, a - start, false, value)
            val rad = Math.toRadians(a.toDouble())
            c.drawCircle(cx + (r * cos(rad)).toFloat(), cy + (r * sin(rad)).toFloat(), stroke * 0.32f, dot)
        }

        big.textSize = r * 0.62f
        big.color = if (t == null) 0xFF7A8394.toInt() else 0xFFFFFFFF.toInt()
        val text = if (t == null) "—" else String.format(Locale.US, "%.1f°", t)
        c.drawText(text, cx, cy + big.textSize * 0.3f, big)

        small.textSize = r * 0.14f
        small.color = col
        c.drawText(subtitle, cx, cy + big.textSize * 0.3f + small.textSize * 1.8f, small)

        small.color = 0xFF6B7385.toInt()
        small.textSize = r * 0.11f
        val (lo, hi) = range()
        val by = cy + r * 0.82f
        c.drawText(String.format(Locale.US, "%.0f°", lo), cx - r * 0.62f, by, small)
        c.drawText(String.format(Locale.US, "%.0f°", hi), cx + r * 0.62f, by, small)
    }

    companion object {
        const val COLOR_OK = 0xFF34C77B.toInt()
        const val COLOR_WARN = 0xFFFFB020.toInt()
        const val COLOR_HOT = 0xFFFF4D4D.toInt()
        const val COLOR_COLD = 0xFF4DA3FF.toInt()
    }
}
