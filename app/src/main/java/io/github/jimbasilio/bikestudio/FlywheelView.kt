package io.github.jimbasilio.bikestudio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Animated glowing 24-spoke flywheel behind the Ride hero card.
 * Coasts gently when idle, periodically spins up in smooth bursts, and halts all rendering
 * whenever the launcher is paused or detached so tablet GPU stays cool during video playback.
 */
class FlywheelView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = RectF()
    private val accents = intArrayOf(
        0x77af42,
        0xe97724,
        0xf5c144,
        0xff66c4,
        0x9a6ce0,
        0x45d1f5,
    )

    private var angle = 0f
    private var lastFrame = 0L
    private var burstStart = -1L
    private var burstMs = 4200L
    private var burstPower = 0.85f
    private var nextBurst = 0L
    private var accent = accents[0]
    private var active = false

    private var idleGlow: RadialGradient? = null
    private var idleGlowW = 0
    private var idleGlowH = 0

    private val idleTick = Runnable {
        if (active) invalidate()
    }

    fun setAnimating(running: Boolean) {
        if (active == running) return
        active = running
        removeCallbacks(idleTick)
        if (running) {
            lastFrame = 0L
            if (nextBurst == 0L) {
                nextBurst = SystemClock.uptimeMillis() + 3500L
            }
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        setAnimating(true)
    }

    override fun onDetachedFromWindow() {
        setAnimating(false)
        super.onDetachedFromWindow()
    }

    private fun burstLevel(now: Long): Float {
        if (burstStart < 0L && now >= nextBurst) {
            burstStart = now
        }
        if (burstStart < 0L) return 0f
        val t = (now - burstStart) / burstMs.toFloat()
        if (t >= 1f) {
            burstStart = -1L
            nextBurst = now + nextGap()
            burstPower = 0.55f + 0.45f * Random.nextFloat()
            burstMs = (3000 + 2200 * burstPower).roundToInt().toLong()
            var next: Int
            do {
                next = accents[Random.nextInt(accents.size)]
            } while (next == accent)
            accent = next
            return 0f
        }
        val level = if (t < 0.18f) t / 0.18f else (1f - (t - 0.18f) / 0.82f).pow(2.2f)
        return level * burstPower
    }

    private fun nextGap(): Long {
        val mid = (Random.nextFloat() + Random.nextFloat()) / 2f
        return GAP_MIN_MS + ((GAP_MAX_MS - GAP_MIN_MS) * mid).roundToInt().toLong()
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val r = (((a shr 16) and 255) + (((b shr 16) and 255) - ((a shr 16) and 255)) * t).roundToInt()
        val g = (((a shr 8) and 255) + (((b shr 8) and 255) - ((a shr 8) and 255)) * t).roundToInt()
        val bl = ((a and 255) + ((b and 255) - (a and 255)) * t).roundToInt()
        return (r shl 16) or (g shl 8) or bl
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val burst = if (active) burstLevel(now) else 0f
        val c = mix(IDLE_COLOR, accent, (burst * 1.25f).coerceAtMost(1f))
        val dt = if (lastFrame == 0L) 0f else (now - lastFrame).coerceAtMost(64L) / 1000f
        lastFrame = now
        angle = (angle + dt * (5f + 620f * burst)) % 360f

        val x = width * 0.77f
        val y = height * 0.36f
        val radius = height * 0.28f

        paint.style = Paint.Style.FILL
        val glowRadius = radius * (1.55f + 0.12f * burst)
        if (burst == 0f) {
            if (idleGlow == null || idleGlowW != width || idleGlowH != height) {
                idleGlowW = width
                idleGlowH = height
                idleGlow = RadialGradient(
                    x, y, glowRadius.coerceAtLeast(1f),
                    (0x50 shl 24) or IDLE_COLOR, IDLE_COLOR, Shader.TileMode.CLAMP,
                )
            }
            paint.shader = idleGlow
        } else {
            val glow = (0x50 + 0x50 * burst).roundToInt()
            paint.shader = RadialGradient(
                x, y, glowRadius.coerceAtLeast(1f),
                (glow shl 24) or c, c, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(x, y, glowRadius, paint)
        paint.shader = null

        paint.style = Paint.Style.STROKE
        paint.color = 0x55000000 or c
        paint.strokeWidth = StudioTheme.dp(context, 1).toFloat()
        for (i in 0 until 5) {
            canvas.drawCircle(x, y, radius * (0.7f + i * 0.097f), paint)
        }

        canvas.save()
        canvas.rotate(angle, x, y)
        rim.set(x - radius, y - radius, x + radius, y + radius)
        paint.strokeCap = Paint.Cap.ROUND
        if (burst > 0.05f) {
            paint.strokeWidth = StudioTheme.dp(context, 4).toFloat()
            for (k in 1..4) {
                paint.color = (((0x40 * burst / k).roundToInt()) shl 24) or c
                canvas.drawArc(rim, 205f - k * 9f * burst * 2f, 89f, false, paint)
                canvas.drawArc(rim, 26f - k * 9f * burst * 2f, 45f, false, paint)
            }
        }
        paint.strokeWidth = StudioTheme.dp(context, 4).toFloat()
        paint.color = (0xd0 shl 24) or c
        canvas.drawArc(rim, 205f, 89f, false, paint)
        canvas.drawArc(rim, 26f, 45f, false, paint)

        paint.strokeWidth = StudioTheme.dp(context, 1).toFloat()
        paint.color = 0x48000000 or mix(c, 0xffffff, 0.5f)
        for (i in 0 until 24) {
            val a = Math.PI * i / 12.0
            val dx = cos(a).toFloat()
            val dy = sin(a).toFloat()
            canvas.drawLine(
                x + dx * radius * 0.31f, y + dy * radius * 0.31f,
                x + dx * radius * 0.67f, y + dy * radius * 0.67f,
                paint,
            )
        }
        canvas.restore()

        paint.color = (0x90 shl 24) or c
        canvas.drawCircle(x, y, radius * 0.24f, paint)

        if (active) {
            if (burst > 0f) {
                postInvalidateOnAnimation()
            } else {
                removeCallbacks(idleTick)
                postDelayed(idleTick, 120L)
            }
        }
    }

    companion object {
        private const val IDLE_COLOR = 0xc9b6ea
        private const val GAP_MIN_MS = 10_000L
        private const val GAP_MAX_MS = 32_000L
    }
}
