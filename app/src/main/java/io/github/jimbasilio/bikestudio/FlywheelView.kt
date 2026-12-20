package io.github.jimbasilio.bikestudio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.View
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Classic slim 700c road wheel behind the Hero card with live studio lighting.
 * Coasts gently at 5 deg/s wearing a subtle tint of its last burst accent, kicks forward
 * (1.045x scale) on periodic sprint bursts with dual-tone comet streaks and outer shockwave
 * arcs, and halts all rendering when paused or detached. Zero per-frame allocations.
 */
class FlywheelView(context: Context) : View(context) {
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimTintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val streakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    // Curated studio dual-tone pairs (lead accent, secondary trail accent)
    private val palettes = arrayOf(
        intArrayOf(0xf5c144, 0xff66c4), // Gold -> Magenta
        intArrayOf(0x45d1f5, 0xff66c4), // Cyan -> Magenta
        intArrayOf(0x77af42, 0x45d1f5), // Emerald -> Cyan
        intArrayOf(0xe97724, 0xf5c144), // Orange -> Gold
        intArrayOf(0xff66c4, 0xc9b6ea), // Magenta -> Lavender
        intArrayOf(0x45d1f5, 0xf5c144), // Cyan -> Gold
    )

    private val wheelBitmap: Bitmap? = try {
        BitmapFactory.decodeResource(context.resources, R.drawable.wheel_700c)
    } catch (_: Exception) {
        null
    }

    private val wheelDst = RectF()
    private val rimRect = RectF()
    private val pulseRectA = RectF()
    private val pulseRectB = RectF()

    private var cx = 0f
    private var cy = 0f
    private var outerRadius = 0f
    private var rimRadius = 0f
    private var glowRadius = 0f

    private var baseAmbientGlow: RadialGradient? = null
    private var accentGlows: Array<RadialGradient?> = arrayOfNulls(palettes.size)
    private var hubFlares: Array<RadialGradient?> = arrayOfNulls(palettes.size)
    private var streakShaders: Array<SweepGradient?> = arrayOfNulls(palettes.size)

    private var angle = 14f
    private var lastFrame = 0L
    private var burstStart = -1L
    private var burstMs = 3600L
    private var burstPower = 0.90f
    private var nextBurst = 0L
    private var settledPaletteIdx = 0
    private var activePaletteIdx = 1
    private var active = false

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
                nextBurst = SystemClock.uptimeMillis() + 3200L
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
        cy = h * 0.48f
        outerRadius = h * 0.365f
        // Extracted 700c sprite fills 94% of square => outer tire radius == 0.47 * drawSize
        val halfDraw = outerRadius / 0.94f
        wheelDst.set(cx - halfDraw, cy - halfDraw, cx + halfDraw, cy + halfDraw)

        // Slim alloy rim sits just inside the skinny road tire (~92% of outer radius)
        rimRadius = outerRadius * 0.925f
        rimRect.set(cx - rimRadius, cy - rimRadius, cx + rimRadius, cy + rimRadius)
        glowRadius = outerRadius * 1.48f

        rimTintPaint.strokeWidth = StudioTheme.dp(context, 3).toFloat()
        streakPaint.strokeWidth = StudioTheme.dp(context, 5).toFloat()
        tipPaint.strokeWidth = StudioTheme.dp(context, 5).toFloat()
        pulsePaint.strokeWidth = StudioTheme.dp(context, 2).toFloat()

        baseAmbientGlow = RadialGradient(
            cx,
            cy,
            glowRadius.coerceAtLeast(1f),
            intArrayOf(0x30c9b6ea, 0x12c9b6ea, 0x00c9b6ea),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )

        val hubRadius = (outerRadius * 0.30f).coerceAtLeast(1f)
        for (i in palettes.indices) {
            val lead = palettes[i][0]
            val trail = palettes[i][1]
            accentGlows[i] = RadialGradient(
                cx,
                cy,
                glowRadius.coerceAtLeast(1f),
                intArrayOf((0x44 shl 24) or lead, (0x1c shl 24) or trail, 0x00000000),
                floatArrayOf(0f, 0.58f, 1f),
                Shader.TileMode.CLAMP,
            )
            hubFlares[i] = RadialGradient(
                cx,
                cy,
                hubRadius,
                intArrayOf((0x68 shl 24) or WARM_IVORY, (0x30 shl 24) or lead, 0x00000000),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
            // Local wheel-space SweepGradient aligned to the primary 110-degree arc (190°..300°)
            // and mirrored secondary 95-degree arc (15°..110°).
            streakShaders[i] = SweepGradient(
                cx,
                cy,
                intArrayOf(
                    0x00000000,
                    (0x00 shl 24) or trail,
                    (0xb0 shl 24) or trail,
                    (0xe8 shl 24) or lead,
                    (0xff shl 24) or WARM_IVORY,
                    0x00000000,
                    (0x00 shl 24) or lead,
                    (0xc4 shl 24) or lead,
                    (0xf0 shl 24) or trail,
                    (0xff shl 24) or WARM_IVORY,
                    0x00000000,
                ),
                floatArrayOf(
                    0.00f,
                    15f / 360f,
                    55f / 360f,
                    95f / 360f,
                    110f / 360f,
                    118f / 360f,
                    190f / 360f,
                    245f / 360f,
                    286f / 360f,
                    300f / 360f,
                    1.00f,
                ),
            )
        }
    }

    private fun nextGap(): Long {
        val mid = (Random.nextFloat() + Random.nextFloat()) / 2f
        return GAP_MIN_MS + ((GAP_MAX_MS - GAP_MIN_MS) * mid).roundToInt().toLong()
    }

    private fun pickNextPalette(exclude: Int): Int {
        var idx: Int
        do {
            idx = Random.nextInt(palettes.size)
        } while (idx == exclude)
        return idx
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        val clamped = t.coerceIn(0f, 1f)
        val r = (((a shr 16) and 255) + (((b shr 16) and 255) - ((a shr 16) and 255)) * clamped).roundToInt()
        val g = (((a shr 8) and 255) + (((b shr 8) and 255) - ((a shr 8) and 255)) * clamped).roundToInt()
        val bl = ((a and 255) + ((b and 255) - (a and 255)) * clamped).roundToInt()
        return (r shl 16) or (g shl 8) or bl
    }

    override fun onDraw(canvas: Canvas) {
        if (outerRadius <= 0f) return

        val now = SystemClock.uptimeMillis()
        var burst = 0f
        var scaleKick = 0f
        var pulseProgress = 0f
        var handoff = 0f

        if (active) {
            if (burstStart < 0L && now >= nextBurst) {
                burstStart = now
                activePaletteIdx = pickNextPalette(settledPaletteIdx)
            }
            if (burstStart >= 0L) {
                val t = (now - burstStart) / burstMs.toFloat()
                if (t >= 1f) {
                    settledPaletteIdx = activePaletteIdx
                    burstStart = -1L
                    nextBurst = now + nextGap()
                    burstPower = 0.72f + 0.28f * Random.nextFloat()
                    burstMs = (3200 + 1100 * burstPower).roundToInt().toLong()
                } else {
                    // 0..0.18 ramp up, 0.18..0.29 peak hold, 0.29..1.00 long coast
                    val env = when {
                        t < 0.18f -> (t / 0.18f).pow(0.75f)
                        t < 0.29f -> 1f
                        else -> (1f - (t - 0.29f) / 0.71f).pow(2.15f)
                    }
                    burst = env * burstPower
                    // Forward zoom kick peaks during acceleration then eases back cleanly
                    scaleKick = when {
                        t < 0.18f -> (t / 0.18f) * burstPower
                        t < 0.34f -> (1f - (t - 0.18f) / 0.16f) * burstPower
                        else -> 0f
                    }
                    // Outward shockwave arcs launch near peak RPM (0.16..0.68)
                    if (t in 0.16f..0.68f) {
                        pulseProgress = (t - 0.16f) / 0.52f
                    }
                    handoff = (t / 0.28f).coerceIn(0f, 1f)
                }
            }
        }

        val dt = if (lastFrame == 0L) 0f else (now - lastFrame).coerceAtMost(64L) / 1000f
        lastFrame = now
        angle = (angle + dt * (5f + 620f * burst)) % 360f

        val settledColor = palettes[settledPaletteIdx][0]
        val incomingColor = palettes[activePaletteIdx][0]
        val currentAccent = if (burstStart >= 0L) mix(settledColor, incomingColor, handoff) else settledColor
        val rimTintColor = mix(IDLE_LAVENDER, currentAccent, 0.32f + 0.35f * burst)

        // 1. Fixed ambient studio glow behind wheel (zero-alloc)
        glowPaint.shader = baseAmbientGlow
        glowPaint.alpha = 255
        canvas.drawCircle(cx, cy, glowRadius, glowPaint)

        val accentShaderIdx = if (burstStart >= 0L) activePaletteIdx else settledPaletteIdx
        glowPaint.shader = accentGlows[accentShaderIdx]
        glowPaint.alpha = (54 + 195 * burst).roundToInt().coerceIn(0, 255)
        canvas.drawCircle(cx, cy, glowRadius, glowPaint)
        glowPaint.shader = null

        // 2. Dual staggered outer shockwave arcs in unscaled coordinates during peak burst
        if (pulseProgress > 0f) {
            val fadeA = sin(Math.PI * pulseProgress).toFloat().coerceIn(0f, 1f)
            val radA = outerRadius * (1.03f + 0.12f * pulseProgress)
            pulseRectA.set(cx - radA, cy - radA, cx + radA, cy + radA)
            pulsePaint.color = currentAccent
            pulsePaint.alpha = (125 * fadeA * burstPower).roundToInt().coerceIn(0, 255)
            canvas.drawArc(pulseRectA, angle + 195f, 95f, false, pulsePaint)
            canvas.drawArc(pulseRectA, angle + 15f, 80f, false, pulsePaint)

            val p2 = ((pulseProgress - 0.18f) / 0.82f).coerceIn(0f, 1f)
            if (p2 > 0f) {
                val fadeB = sin(Math.PI * p2).toFloat().coerceIn(0f, 1f)
                val radB = outerRadius * (1.06f + 0.14f * p2)
                pulseRectB.set(cx - radB, cy - radB, cx + radB, cy + radB)
                pulsePaint.color = palettes[accentShaderIdx][1]
                pulsePaint.alpha = (90 * fadeB * burstPower).roundToInt().coerceIn(0, 255)
                canvas.drawArc(pulseRectB, angle + 210f, 70f, false, pulsePaint)
                canvas.drawArc(pulseRectB, angle + 35f, 65f, false, pulsePaint)
            }
        }

        // 3. Scaled & rotated slim 700c wheel + rim highlights
        val scale = 1f + 0.045f * scaleKick
        canvas.save()
        canvas.scale(scale, scale, cx, cy)
        canvas.rotate(angle, cx, cy)

        val bmp = wheelBitmap
        if (bmp != null && !bmp.isRecycled) {
            canvas.drawBitmap(bmp, null, wheelDst, bitmapPaint)
        } else {
            // Minimal safe fallback if resource decode ever fails
            rimTintPaint.color = (0x80 shl 24) or IDLE_LAVENDER
            canvas.drawCircle(cx, cy, rimRadius, rimTintPaint)
        }

        // Gentle persistent rim color accent (32% tint at idle, intensifies on burst)
        rimTintPaint.color = rimTintColor
        rimTintPaint.alpha = (88 + 95 * burst).roundToInt().coerceIn(0, 255)
        canvas.drawArc(rimRect, 200f, 92f, false, rimTintPaint)
        rimTintPaint.alpha = (54 + 70 * burst).roundToInt().coerceIn(0, 255)
        canvas.drawArc(rimRect, 22f, 72f, false, rimTintPaint)

        // Luminous multi-color comet streaks + warm ivory tips during burst
        if (burst > 0.03f) {
            streakPaint.shader = streakShaders[accentShaderIdx]
            streakPaint.alpha = (240 * burst).roundToInt().coerceIn(0, 255)
            canvas.drawArc(rimRect, 190f, 110f, false, streakPaint)
            canvas.drawArc(rimRect, 15f, 95f, false, streakPaint)
            streakPaint.shader = null

            tipPaint.color = WARM_IVORY
            tipPaint.alpha = (245 * burst).roundToInt().coerceIn(0, 255)
            canvas.drawArc(rimRect, 296f, 5f, false, tipPaint)
            tipPaint.alpha = (190 * burst).roundToInt().coerceIn(0, 255)
            canvas.drawArc(rimRect, 106f, 4f, false, tipPaint)
        }

        canvas.restore()

        // 4. Subtle warm hub flare at peak sprint
        if (burst > 0.05f) {
            glowPaint.shader = hubFlares[accentShaderIdx]
            glowPaint.alpha = (185 * burst).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(cx, cy, outerRadius * 0.30f, glowPaint)
            glowPaint.shader = null
        }

        if (active) {
            if (burst > 0f) {
                postInvalidateOnAnimation()
            } else {
                removeCallbacks(idleTick)
                postDelayed(idleTick, IDLE_FRAME_MS)
            }
        }
    }

    companion object {
        private const val IDLE_LAVENDER = 0xc9b6ea
        private const val WARM_IVORY = 0xfff0d4
        private const val IDLE_FRAME_MS = 50L
        private const val GAP_MIN_MS = 10_000L
        private const val GAP_MAX_MS = 30_000L
    }
}
