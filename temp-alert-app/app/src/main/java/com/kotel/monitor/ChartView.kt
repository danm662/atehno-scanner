package com.kotel.monitor

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Simple temperature line chart with threshold lines. */
class ChartView @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : View(ctx, attrs) {
    private var points: List<History.Point> = emptyList()
    private var from = 0L
    private var to = 0L
    private var low: Double? = null
    private var high: Double? = null
    private var marks: List<Long> = emptyList()
    private val markLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99FFB020.toInt(); strokeWidth = 1.5f * resources.displayMetrics.density
    }
    private val markText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 12 * resources.displayMetrics.density; textAlign = Paint.Align.CENTER
    }

    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * d; color = 0xFFFF7A1A.toInt()
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF262B35.toInt(); strokeWidth = 1f * d }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * d; pathEffect = DashPathEffect(floatArrayOf(6 * d, 5 * d), 0f)
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7A8394.toInt(); textSize = 11 * d }
    private val empty = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF7A8394.toInt(); textSize = 13 * d; textAlign = Paint.Align.CENTER
    }

    fun setData(
        points: List<History.Point>, from: Long, to: Long, low: Double?, high: Double?,
        marks: List<Long> = emptyList(),
    ) {
        this.points = points; this.from = from; this.to = to; this.low = low; this.high = high
        this.marks = marks.filter { it in from..to }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val left = 34 * d
        val right = width - 8 * d
        val top = 8 * d
        val bottom = height - 20 * d
        if (points.size < 2) {
            c.drawText("Данные появятся через пару минут", width / 2f, height / 2f, empty)
            return
        }
        var minV = points.minOf { it.temp }
        var maxV = points.maxOf { it.temp }
        low?.let { if (it > minV - 10 && it < maxV + 10) { minV = minOf(minV, it); maxV = maxOf(maxV, it) } }
        high?.let { if (it > minV - 10 && it < maxV + 10) { minV = minOf(minV, it); maxV = maxOf(maxV, it) } }
        if (maxV - minV < 4) { val m = (maxV + minV) / 2; minV = m - 2; maxV = m + 2 }
        minV -= 1; maxV += 1

        fun x(t: Long) = left + (right - left) * ((t - from).toFloat() / (to - from).coerceAtLeast(1))
        fun y(v: Double) = bottom - (bottom - top) * ((v - minV) / (maxV - minV)).toFloat()

        for (i in 0..3) {
            val v = minV + (maxV - minV) * i / 3
            val yy = y(v)
            c.drawLine(left, yy, right, yy, grid)
            c.drawText(String.format(Locale.US, "%.0f°", v), 2 * d, yy + 4 * d, label)
        }
        low?.let { if (it in minV..maxV) { dash.color = GaugeView.COLOR_COLD; c.drawLine(left, y(it), right, y(it), dash) } }
        high?.let { if (it in minV..maxV) { dash.color = GaugeView.COLOR_HOT; c.drawLine(left, y(it), right, y(it), dash) } }

        // Visits ("Я был у котла") as vertical markers.
        for (m in marks) {
            val xx = x(m)
            c.drawLine(xx, top + 14 * d, xx, bottom, markLine)
            c.drawText("🪵", xx, top + 12 * d, markText)
        }

        // Downsample to roughly one point per 2 px.
        val step = (points.size / ((right - left) / (2 * d))).toInt().coerceAtLeast(1)
        val path = Path()
        var first = true
        var lastX = left
        for (i in points.indices step step) {
            val p = points[i]
            val xx = x(p.time); val yy = y(p.temp)
            if (first) { path.moveTo(xx, yy); first = false } else path.lineTo(xx, yy)
            lastX = xx
        }
        val lastP = points.last()
        path.lineTo(x(lastP.time), y(lastP.temp)); lastX = x(lastP.time)
        val area = Path(path).apply { lineTo(lastX, bottom); lineTo(x(points.first().time), bottom); close() }
        fill.shader = LinearGradient(0f, top, 0f, bottom, 0x66FF7A1A, 0x00FF7A1A, Shader.TileMode.CLAMP)
        c.drawPath(area, fill)
        c.drawPath(path, line)

        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        label.textAlign = Paint.Align.LEFT
        c.drawText(fmt.format(Date(from)), left, height - 4 * d, label)
        label.textAlign = Paint.Align.RIGHT
        c.drawText("сейчас", right, height - 4 * d, label)
        label.textAlign = Paint.Align.LEFT
    }
}
