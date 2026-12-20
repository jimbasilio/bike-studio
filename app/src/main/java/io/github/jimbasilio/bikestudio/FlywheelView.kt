package io.github.jimbasilio.bikestudio

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure-vector futuristic artsy 700c wheel behind the Primary Hero card.
 *
 * Dual ultra-slim studio-lit hoops with 8 crossed tangent filament pairs that dissolve into
 * gossamer motion-blur rings above 180–420 deg/s (eliminating wagon-wheel strobe). Fires a
 * 6.35 s opening sprint on Home launch (1,380 deg/s peak, 1.05x zoom kick, two staggered outer
 * shockwave arcs, 4.7 s quadratic coast into the next studio palette), then repeats periodic
 * sprints. Zero per-frame allocations; halts completely when paused or detached.
 */
class FlywheelView(context: Context) : View(context) {
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    // Curated dual-tone studio palettes (lead outer hoop, trail inner hoop)
    private val palettes = arrayOf(
        intArrayOf(0x75E5E2, 0xDE87C9), // Cyan / Magenta
        intArrayOf(0xE8CC99, 0xDE87C9), // Warm Gold / Magenta
        intArrayOf(0x75E5E2, 0xE8CC99), // Cyan / Warm Gold
        intArrayOf(0x77AF42, 0x75E5E2), // Emerald / Cyan
        intArrayOf(0xF5C144, 0xFF66C4), // Studio Yellow / Neon Pink
        intArrayOf(0xDE87C9, 0xC9B6EA), // Magenta / Lavender
    )

    // Pre-allocated geometry & buffers (zero allocations in onDraw)
    private val arcRect = RectF()
    private val spokeLines = FloatArray(SPOKE_COUNT * 4)

    private var cx = 0f
    private var cy = 0f
    private var baseRadius = 0f
    private var glowRadius = 0f

    private var ambientGlows: Array<RadialGradient?> = arrayOfNulls(palettes.size)

    private var idleAngleDeg = 14f
    private var lastFrameMs = 0L
    private var burstStartMs = -1L
    private var burstStartAngleDeg = 14f
    private var burstStrength = 1.0f
    private var nextBurstMs = 0L
    private var settledIdx = 0
    private var activeIdx = 1
    private var hasPlayedOpening = false
    private var active = false

    private val idleTick = Runnable {
        if (active) invalidate()
    }

    fun setAnimating(running: Boolean) {
        if (active == running) return
        active = running
        removeCallbacks(idleTick)
        if (running) {
            lastFrameMs = 0L
            val now = SystemClock.uptimeMillis()
            if (!hasPlayedOpening) {
                hasPlayedOpening = true
                // Short 350 ms opening beat, then full 6.0 s sprint (6.35 s total opening choreography)
                nextBurstMs = now + OPENING_DELAY_MS
                burstStrength = 1.0f
            } else if (burstStartMs < 0L && nextBurstMs == 0L) {
                nextBurstMs = now + nextGapMs()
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

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return

        cx = w * 0.74f
        cy = h * 0.46f
        baseRadius = min(w, h) * 0.375f
        glowRadius = baseRadius * 1.48f

        val safeGlowR = glowRadius.coerceAtLeast(1f)
        for (i in palettes.indices) {
            val lead = palettes[i][0]
            val trail = palettes[i][1]
            ambientGlows[i] = RadialGradient(
                cx,
                cy,
                safeGlowR,
                intArrayOf((0x2C shl 24) or lead, (0x14 shl 24) or trail, 0x00000000),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
    }

    private fun nextGapMs(): Long {
        val mid = (Random.nextFloat() + Random.nextFloat()) * 0.5f
        return GAP_MIN_MS + ((GAP_MAX_MS - GAP_MIN_MS) * mid).roundToInt().toLong()
    }

    private fun pickNextPalette(exclude: Int): Int {
        var idx: Int
        do {
            idx = Random.nextInt(palettes.size)
        } while (idx == exclude)
        return idx
    }

    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun mixColor(a: Int, b: Int, t: Float): Int {
        val c = t.coerceIn(0f, 1f)
        val ar = (a shr 16) and 255
        val ag = (a shr 8) and 255
        val ab = a and 255
        val br = (b shr 16) and 255
        val bg = (b shr 8) and 255
        val bb = b and 255
        val r = (ar + (br - ar) * c).roundToInt()
        val g = (ag + (bg - ag) * c).roundToInt()
        val bl = (ab + (bb - ab) * c).roundToInt()
        return (r shl 16) or (g shl 8) or bl
    }

    private fun drawScaledArc(
        canvas: Canvas,
        radius: Float,
        startDeg: Float,
        sweepDeg: Float,
        width: Float,
        rgb: Int,
        alphaFrac: Float,
    ) {
        val a = (alphaFrac * 255f).roundToInt().coerceIn(0, 255)
        if (a <= 0) return
        strokePaint.color = rgb
        strokePaint.alpha = a
        strokePaint.strokeWidth = width
        if (sweepDeg >= 360f) {
            canvas.drawCircle(0f, 0f, radius, strokePaint)
        } else {
            arcRect.set(-radius, -radius, radius, radius)
            canvas.drawArc(arcRect, startDeg, sweepDeg, false, strokePaint)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (baseRadius <= 0f) return

        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrameMs == 0L) 0f else (now - lastFrameMs).coerceAtMost(64L) / 1000f
        lastFrameMs = now

        var inBurst = false
        var tSec = 0f
        var speedDegPerSec = IDLE_SPEED_DEG_S
        var currentAngleDeg = idleAngleDeg
        var paletteBlend = 0f

        if (active) {
            if (burstStartMs < 0L && nextBurstMs > 0L && now >= nextBurstMs) {
                burstStartMs = now
                burstStartAngleDeg = idleAngleDeg
                activeIdx = pickNextPalette(settledIdx)
            }
            if (burstStartMs >= 0L) {
                val elapsedSec = (now - burstStartMs) / 1000f
                if (elapsedSec >= BURST_DURATION_S) {
                    // End of 6.0 s choreography: settle seamlessly at final angle and new palette
                    idleAngleDeg = (burstStartAngleDeg + TOTAL_BURST_DEGREES) % 360f
                    currentAngleDeg = idleAngleDeg
                    settledIdx = activeIdx
                    burstStartMs = -1L
                    nextBurstMs = now + nextGapMs()
                    burstStrength = 0.80f + 0.20f * Random.nextFloat()
                } else {
                    inBurst = true
                    tSec = elapsedSec
                    val burstDeg: Float
                    if (tSec < 0.5f) {
                        val u = tSec / 0.5f
                        speedDegPerSec = PEAK_SPEED_DEG_S * smooth(u)
                        burstDeg = 690f * u * u * u * (1f - 0.5f * u)
                    } else if (tSec < 1.3f) {
                        speedDegPerSec = PEAK_SPEED_DEG_S
                        burstDeg = 345f + PEAK_SPEED_DEG_S * (tSec - 0.5f)
                    } else {
                        val left = ((BURST_DURATION_S - tSec) / 4.7f).coerceIn(0f, 1f)
                        speedDegPerSec = PEAK_SPEED_DEG_S * left * left
                        burstDeg = 1449f + 2162f * (1f - left * left * left)
                    }
                    currentAngleDeg = (burstStartAngleDeg + burstDeg) % 360f
                    // Smooth palette morph across the coast phase (1.0 s .. 3.4 s)
                    paletteBlend = smooth((tSec - 1.0f) / 2.4f)
                }
            } else {
                idleAngleDeg = (idleAngleDeg + dt * IDLE_SPEED_DEG_S) % 360f
                currentAngleDeg = idleAngleDeg
            }
        }

        val leadRgb = if (inBurst) {
            mixColor(palettes[settledIdx][0], palettes[activeIdx][0], paletteBlend)
        } else {
            palettes[settledIdx][0]
        }
        val trailRgb = if (inBurst) {
            mixColor(palettes[settledIdx][1], palettes[activeIdx][1], paletteBlend)
        } else {
            palettes[settledIdx][1]
        }

        val blur = smooth((speedDegPerSec - 180f) / 240f)
        val kick = if (inBurst) smooth(tSec / 0.5f) * (1f - smooth((tSec - 0.5f) / 0.7f)) else 0f
        val r = baseRadius * (1f + 0.05f * burstStrength * kick)
        val spinRad = Math.toRadians(currentAngleDeg.toDouble()).toFloat()

        // 1. Subtle studio radial glow behind wheel
        val glowIdx = if (inBurst && paletteBlend > 0.5f) activeIdx else settledIdx
        glowPaint.shader = ambientGlows[glowIdx]
        glowPaint.alpha = (165 + (90 * blur)).roundToInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, glowRadius, glowPaint)
        glowPaint.shader = null

        canvas.save()
        canvas.translate(cx, cy)

        // 2. Eight crossed tangent filament pairs (fade out cleanly as high-speed blur takes over)
        if (blur < 0.995f) {
            val spokeWidth = (r * 0.0055f).coerceAtLeast(1.1f)
            strokePaint.strokeWidth = spokeWidth
            val innerR = r * 0.09f
            val outerR = r * 0.974f
            for (side in -1..1 step 2) {
                val sideF = side.toFloat()
                var k = 0
                for (i in 0 until SPOKE_COUNT) {
                    val a = spinRad + i * TAU_F / SPOKE_COUNT
                    val b = a + sideF * 0.24f
                    val hub = b + sideF * HUB_TANGENT_OFFSET_RAD
                    spokeLines[k++] = innerR * cos(hub)
                    spokeLines[k++] = innerR * sin(hub)
                    spokeLines[k++] = outerR * cos(b)
                    spokeLines[k++] = outerR * sin(b)
                }
                strokePaint.color = if (side > 0) leadRgb else trailRgb
                val baseAlpha = if (side > 0) 0.42f else 0.22f
                strokePaint.alpha = (baseAlpha * (1f - blur) * 255f).roundToInt().coerceIn(0, 255)
                canvas.drawLines(spokeLines, strokePaint)
            }
        }

        // 3. Gossamer high-speed motion-blur rings & unequal chase arcs (anti-strobe velocity cue)
        if (blur > 0.005f) {
            drawScaledArc(canvas, r * 0.56f, 0f, 360f, (r * 0.005f).coerceAtLeast(1f), trailRgb, 0.11f * blur)
            drawScaledArc(canvas, r * 0.76f, 0f, 360f, (r * 0.006f).coerceAtLeast(1.1f), leadRgb, 0.14f * blur)
            drawScaledArc(canvas, r * 0.90f, 0f, 360f, (r * 0.007f).coerceAtLeast(1.2f), trailRgb, 0.18f * blur)
            drawScaledArc(canvas, r * 0.89f, currentAngleDeg, 47f, (r * 0.011f).coerceAtLeast(1.8f), leadRgb, 0.70f * blur)
            drawScaledArc(canvas, r * 0.82f, currentAngleDeg + 132f, 19f, (r * 0.007f).coerceAtLeast(1.4f), trailRgb, 0.56f * blur)
        }

        // 4. Sculptural dual-tone slim hoops + fixed crisp specular rim glint
        drawScaledArc(canvas, r, 0f, 360f, (r * 0.012f).coerceAtLeast(2.0f), leadRgb, 0.86f)
        drawScaledArc(canvas, r * 0.974f, 0f, 360f, (r * 0.007f).coerceAtLeast(1.3f), trailRgb, 0.74f)
        drawScaledArc(canvas, r, 211f, 39f, (r * 0.006f).coerceAtLeast(1.2f), WHITE_RGB, 0.44f)

        // 5. Two staggered outer shockwave arcs launching at peak RPM (t = 0.50 s and 0.68 s)
        if (inBurst) {
            for (i in 0 until 2) {
                val u = (tSec - 0.50f - i * 0.18f) / 0.55f
                if (u <= 0f || u >= 1f) continue
                val su = smooth(u)
                val alpha = burstStrength * 0.50f * smooth(u / 0.12f) * (1f - su)
                drawScaledArc(
                    canvas,
                    r * (1.015f + 0.070f * su),
                    205f - 147f * i,
                    62f - 20f * i,
                    (r * 0.007f).coerceAtLeast(1.4f),
                    if (i == 0) leadRgb else trailRgb,
                    alpha,
                )
            }
        }

        // 6. Jewel-like hub with spinning 62-degree white glint
        drawScaledArc(canvas, r * 0.095f, 0f, 360f, (r * 0.009f).coerceAtLeast(1.6f), leadRgb, 0.78f)
        fillPaint.color = trailRgb
        fillPaint.alpha = (0.45f * 255f).roundToInt()
        canvas.drawCircle(0f, 0f, r * 0.060f, fillPaint)
        drawScaledArc(canvas, r * 0.074f, currentAngleDeg, 62f, (r * 0.010f).coerceAtLeast(1.7f), WHITE_RGB, 0.84f)
        fillPaint.color = leadRgb
        fillPaint.alpha = (0.92f * 255f).roundToInt()
        canvas.drawCircle(0f, 0f, (r * 0.016f).coerceAtLeast(2.2f), fillPaint)

        canvas.restore()

        if (active) {
            if (inBurst) {
                postInvalidateOnAnimation()
            } else {
                removeCallbacks(idleTick)
                postDelayed(idleTick, IDLE_FRAME_MS)
            }
        }
    }

    companion object {
        private const val WHITE_RGB = 0xFFFFFF
        private const val SPOKE_COUNT = 8
        private const val TAU_F = (2.0 * Math.PI).toFloat()
        private val HUB_TANGENT_OFFSET_RAD = acos(0.09 / 0.974).toFloat()
        private const val IDLE_SPEED_DEG_S = 6f
        private const val PEAK_SPEED_DEG_S = 1380f
        private const val BURST_DURATION_S = 6.0f
        private const val TOTAL_BURST_DEGREES = 3611f
        private const val OPENING_DELAY_MS = 350L
        private const val IDLE_FRAME_MS = 50L
        private const val GAP_MIN_MS = 14_000L
        private const val GAP_MAX_MS = 28_000L
    }
}
