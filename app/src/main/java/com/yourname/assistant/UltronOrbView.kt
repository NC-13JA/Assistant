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

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var phase = 0f
    private var level = .08f
    private var visualState = VisualState.IDLE
    private var seriousMode = false
    private val accent: Int get() = if (seriousMode) Color.rgb(255, 55, 65) else Color.rgb(55, 165, 255)
    private val accentSoft: Int get() = if (seriousMode) Color.rgb(255, 125, 130) else Color.rgb(125, 205, 255)

    fun setMode(mode: String) {
        seriousMode = mode.equals("serious", ignoreCase = true)
        postInvalidateOnAnimation()
    }

    private enum class VisualState { IDLE, LISTENING, THINKING, SPEAKING }

    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 14000L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    fun setLevel(value: Float) {
        level = value.coerceIn(0f, 1f)
        postInvalidateOnAnimation()
    }

    fun setStatus(status: String) {
        val value = status.lowercase()
        visualState = when {
            listOf("thinking", "processing", "جارٍ التفكير", "معالجة").any { value.contains(it) } -> VisualState.THINKING
            listOf("speaking", "تحدث", "يتحدث").any { value.contains(it) } -> VisualState.SPEAKING
            listOf("listening", "activated", "استماع", "أسمعك", "معك").any { value.contains(it) } -> VisualState.LISTENING
            else -> VisualState.IDLE
        }
        postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private fun tint(color: Int, alpha: Int) = Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        // Keep the complete animated halo inside compact floating-window bounds.
        val radius = minOf(width * .34f, height * .34f) * (1f + level * .025f)
        val stateBoost = when (visualState) {
            VisualState.IDLE -> .10f
            VisualState.LISTENING -> .24f
            VisualState.THINKING -> .38f
            VisualState.SPEAKING -> .32f
        }
        val pulse = stateBoost + level * .20f

        // Three expanding HUD rings; their motion is drawn live, never a static asset.
        for (i in 0..2) {
            val travel = ((phase / (Math.PI * 2).toFloat() + i / 3f) % 1f)
            val waveRadius = radius * (1.08f + travel * .34f + pulse * .08f)
            val fade = (1f - travel) * (if (visualState == VisualState.IDLE) .42f else .78f)
            wavePaint.color = tint(accent, (fade * 150f).toInt().coerceIn(0, 150))
            wavePaint.strokeWidth = 1.0f + pulse * 1.8f
            canvas.drawCircle(cx, cy, waveRadius, wavePaint)
            // Small moving signal markers give the rings the same technical HUD language.
            val angle = phase * (if (visualState == VisualState.THINKING) 1.7f else 1f) + i * 2.1f
            val markerRadius = waveRadius
            dot.color = tint(accentSoft, (fade * 220f).toInt().coerceIn(0, 220))
            canvas.drawCircle(
                cx + cos(angle.toDouble()).toFloat() * markerRadius,
                cy + sin(angle.toDouble()).toFloat() * markerRadius,
                1.4f + pulse * 1.5f,
                dot
            )
        }

        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, radius * 1.28f,
                intArrayOf(
                    tint(accent, (55 + level * 70).toInt()),
                    tint(accent, 18),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, .58f, 1f),
                Shader.TileMode.CLAMP
            )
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
                projected[lat][lon] =
                    (cx + x * radius * perspective).toFloat() to
                    (cy + y0 * radius * perspective).toFloat()
            }
        }

        for (lat in 0..latCount) for (lon in 0 until lonCount) {
            val p = points[lat][lon]!!
            val q = projected[lat][lon]!!
            val next = projected[lat][(lon + 1) % lonCount]!!
            val front = ((p.z + 1f) / 2f).coerceIn(0f, 1f)
            line.color = Color.argb(
                (45 + front * 145).toInt(), Color.red(accent),
                (Color.green(accent) * (.45f + front * .55f)).toInt(), (Color.blue(accent) * (.45f + front * .55f)).toInt()
            )
            line.strokeWidth = .65f + front * .65f + level * .5f
            canvas.drawLine(q.first, q.second, next.first, next.second, line)
            if (lat < latCount) {
                val down = projected[lat + 1][lon]!!
                canvas.drawLine(q.first, q.second, down.first, down.second, line)
                if (lon % 2 == 0) {
                    val diagonal = projected[lat + 1][(lon + 1) % lonCount]!!
                    line.color = tint(accent, (35 + front * 95).toInt())
                    canvas.drawLine(q.first, q.second, diagonal.first, diagonal.second, line)
                }
            }
            if (lat in 1 until latCount && lon % 2 == 0) {
                dot.color = tint(accentSoft, (80 + front * 175).toInt())
                val size = 1.2f + front * 1.7f + level * 1.3f
                canvas.drawCircle(q.first, q.second, size, dot)
            }
        }

        line.color = tint(accent, 115)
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

        dot.color = tint(accent, (55 + level * 80).toInt())
        canvas.drawCircle(cx, cy, 34f.coerceAtMost(radius * 1.08f) + level * 8f, dot)
        dot.color = Color.WHITE
        dot.setShadowLayer(18f + level * 16f, 0f, 0f, accent)
        canvas.drawCircle(cx, cy, 13f.coerceAtMost(radius * .43f) + level * 2f, dot)
        dot.clearShadowLayer()
    }
}
