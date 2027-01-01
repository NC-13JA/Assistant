package com.yourname.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

class UltronOrbView(context: Context) : View(context) {
    private data class Point3(val x: Float, val y: Float, val z: Float)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var phase = 0f
    private var level = .08f
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 14000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { phase = it.animatedValue as Float; invalidate() }
    }

    fun setLevel(value: Float) { level = value.coerceIn(0f, 1f); postInvalidateOnAnimation() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); animator.start() }
    override fun onDetachedFromWindow() { animator.cancel(); super.onDetachedFromWindow() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width * .43f, height * .43f) * (1f + level * .025f)
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, radius * 1.28f,
                intArrayOf(Color.argb((55 + level * 70).toInt(), 255, 18, 28), Color.argb(18, 130, 0, 8), Color.TRANSPARENT),
                floatArrayOf(0f, .58f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawCircle(cx, cy, radius * 1.3f, halo)

        val latCount = 15
        val lonCount = 28
        val points = Array(latCount + 1) { arrayOfNulls<Point3>(lonCount) }
        val projected = Array(latCount + 1) { arrayOfNulls<Pair<Float, Float>>(lonCount) }
        for (lat in 0..latCount) {
            val theta = -Math.PI / 2 + Math.PI * lat / latCount
            for (lon in 0 until lonCount) {
                val phi = 2.0 * Math.PI * lon / lonCount
                val x0 = cos(theta) * cos(phi)
                val y0 = sin(theta)
                val z0 = cos(theta) * sin(phi)
                val x = x0 * cos(phase.toDouble()) - z0 * sin(phase.toDouble())
                val z = x0 * sin(phase.toDouble()) + z0 * cos(phase.toDouble())
                points[lat][lon] = Point3(x.toFloat(), y0.toFloat(), z.toFloat())
                val perspective = 1.0 / (1.0 + z * .20)
                projected[lat][lon] = (cx + x * radius * perspective).toFloat() to (cy + y0 * radius * perspective).toFloat()
            }
        }

        for (lat in 0..latCount) for (lon in 0 until lonCount) {
            val p = points[lat][lon]!!
            val q = projected[lat][lon]!!
            val next = projected[lat][(lon + 1) % lonCount]!!
            val front = ((p.z + 1f) / 2f).coerceIn(0f, 1f)
            line.color = Color.argb((45 + front * 145).toInt(), 255, (30 + front * 28).toInt(), (38 + front * 35).toInt())
            line.strokeWidth = .65f + front * .65f + level * .5f
            canvas.drawLine(q.first, q.second, next.first, next.second, line)
            if (lat < latCount) {
                val down = projected[lat + 1][lon]!!
                canvas.drawLine(q.first, q.second, down.first, down.second, line)
                if (lon % 2 == 0) {
                    val diagonal = projected[lat + 1][(lon + 1) % lonCount]!!
                    line.color = Color.argb((35 + front * 95).toInt(), 255, 55, 62)
                    canvas.drawLine(q.first, q.second, diagonal.first, diagonal.second, line)
                }
            }
            if (lat in 1 until latCount && lon % 2 == 0) {
                dot.color = Color.argb((80 + front * 175).toInt(), 255, 100, 105)
                val size = (1.2f + front * 1.7f + level * 1.3f)
                canvas.drawCircle(q.first, q.second, size, dot)
            }
        }

        line.color = Color.argb(115, 255, 70, 75)
        line.strokeWidth = 2f
        for (i in 0 until 96) {
            val a = i * Math.PI * 2 / 96
            val inner = radius * 1.10f
            val outer = radius * if (i % 4 == 0) 1.20f else 1.15f
            canvas.drawLine(
                cx + cos(a).toFloat() * inner, cy + sin(a).toFloat() * inner,
                cx + cos(a).toFloat() * outer, cy + sin(a).toFloat() * outer, line
            )
        }

        dot.color = Color.argb((55 + level * 80).toInt(), 255, 0, 12)
        canvas.drawCircle(cx, cy, 34f + level * 22f, dot)
        dot.color = Color.WHITE
        dot.setShadowLayer(18f + level * 16f, 0f, 0f, Color.RED)
        canvas.drawCircle(cx, cy, 13f + level * 5f, dot)
        dot.clearShadowLayer()
    }
}
