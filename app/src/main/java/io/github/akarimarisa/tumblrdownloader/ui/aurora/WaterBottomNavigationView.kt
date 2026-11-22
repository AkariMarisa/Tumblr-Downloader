package io.github.akarimarisa.tumblrdownloader.ui.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.animation.LinearInterpolator
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.akarimarisa.tumblrdownloader.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Bottom navigation indicator that behaves like a living drop / slime
 * (fluid pass v7, 2026-11-22 — final shape iteration):
 *
 * 1. departure: the pill starts as one piece and the head eases out
 *    first (lead/trail sine easing from ElasticTabIndicatorInterpolator)
 * 2. filament: between ~0.05 and 0.3 the neck THINS to a slim strand
 *    (the liquid being pulled), then
 * 3. full band: by ~0.62 it swells into ONE wide strip — width boosted by
 *    tab distance and by speed (velocity surge; the body also sloshes
 *    beyond its endpoints mid-flight)
 * 4. impact: the head overshoots the target by ~14% of travel (momentum),
 *    then the settle phase reels the edges back (reaction) while the
 *    width squashes first and bulges — the rebound jelly feel.
 *
 * System-norm 300ms morph + 240ms settle; ValueAnimator honours the
 * system animator-duration scale. Drawn between the bar background and
 * the item children; the Material indicator is transparent in the theme.
 */
class WaterBottomNavigationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : BottomNavigationView(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val pillW = dp(92f)
    private val pillH = dp(64f)
    private val pillCy = dp(38f)
    private val morphMs = 300L
    private val settleMs = 260L
    private val lobeSwing = 0.20f
    private val overshootLead = 0.14f   // of travel
    private val overshootTrail = 0.05f

    // Drawn edges.
    private var leftX = 0f
    private var rightX = 0f
    // Morph: from = live edges at launch, to = OVERSHOT targets,
    // rest = exact target edges (settle reels to -> rest).
    private var fromLeft = 0f
    private var fromRight = 0f
    private var toLeft = 0f
    private var toRight = 0f
    private var restLeft = 0f
    private var restRight = 0f

    private var currentIndex = 0
    private var morphT = 1f
    private var settleT = 1f
    private var movingRight = true
    private var morph: ValueAnimator? = null
    private var settle: ValueAnimator? = null

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bridgePath = Path()
    private var shaderLeft = Float.NaN
    private var shaderRight = Float.NaN

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val c = cxOf(currentIndex)
        leftX = c - pillW / 2f
        rightX = c + pillW / 2f
        fromLeft = leftX
        fromRight = rightX
        toLeft = leftX
        toRight = rightX
        restLeft = leftX
        restRight = rightX
    }

    private fun cxOf(index: Int): Float {
        val count = if (menu.size() > 0) menu.size() else 3
        val itemW = width.toFloat() / count
        return itemW * (index + 0.5f)
    }

    private fun easeLead(t: Float): Float = sin(t * (PI.toFloat() / 2f))       // decelerating
    private fun easeTrail(t: Float): Float = 1f - cos(t * (PI.toFloat() / 2f)) // accelerating
    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)
    private fun easeOutCubic(t: Float): Float = 1f - (1f - t) * (1f - t) * (1f - t)
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** Squeeze the pill to [index]; safe from the item-selected listener. */
    fun leapTo(index: Int, animate: Boolean = true) {
        if (width == 0) {
            currentIndex = index
            return
        }
        val c = cxOf(index)
        val targetL = c - pillW / 2f
        val targetR = c + pillW / 2f
        val unchanged = index == currentIndex && morph == null
        if (!animate || unchanged || !isShown) {
            morph?.cancel(); morph = null
            settle?.cancel(); settle = null
            morphT = 1f
            settleT = 1f
            leftX = targetL; rightX = targetR
            toLeft = targetL; toRight = targetR
            restLeft = targetL; restRight = targetR
            currentIndex = index
            invalidate()
            return
        }
        fromLeft = leftX
        fromRight = rightX
        val fromC = (fromLeft + fromRight) / 2f
        movingRight = c >= fromC
        val travel = kotlin.math.abs(c - fromC)
        // Impact targets: momentum carries the head PAST the target; the
        // body follows a little. Settle reels both back (= reaction).
        restLeft = targetL
        restRight = targetR
        if (movingRight) {
            toLeft = targetL + travel * overshootTrail
            toRight = targetR + travel * overshootLead
        } else {
            toLeft = targetL - travel * overshootLead
            toRight = targetR - travel * overshootTrail
        }
        currentIndex = index
        morph?.cancel()
        settle?.cancel()
        morphT = 0f
        settleT = 0f
        morph = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = morphMs
            interpolator = LinearInterpolator()
            addUpdateListener {
                morphT = it.animatedValue as Float
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    startSettle()
                }
            })
        }.also { it.start() }
    }

    /** Impact settle: edges reel from the overshoot back to rest. */
    private fun startSettle() {
        settle?.cancel()
        settleT = 0f
        settle = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = settleMs
            interpolator = LinearInterpolator()
            addUpdateListener {
                settleT = it.animatedValue as Float
                invalidate()
            }
        }.also { it.start() }
    }

    /**
     * Width jelly: FIRST squashes (impact absorption), then bulges out
     * and decays to rest — 反作用冲击 + rebound.
     */
    private fun wobble(): Float {
        if (settleT >= 1f) return 1f
        return 1f - 0.055f * (1f - settleT) * sin(settleT * 3f * PI.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        // ---- edge position: morph (with surge) -> impact reel-in ----
        val phase = morphT
        val surge: Float
        if (phase < 1f) {
            val lead = easeLead(phase)
            val trail = easeTrail(phase)
            if (movingRight) {
                leftX = lerp(fromLeft, toLeft, trail)
                rightX = lerp(fromRight, toRight, lead)
            } else {
                leftX = lerp(fromLeft, toLeft, lead)
                rightX = lerp(fromRight, toRight, trail)
            }
            surge = sin(PI.toFloat() * phase)
            // Velocity slosh: beyond the endpoints mid-flight.
            val headExtra = 0.10f * pillW * surge
            val tailExtra = 0.07f * pillW * surge
            if (movingRight) {
                rightX += headExtra
                leftX -= tailExtra
            } else {
                leftX -= headExtra
                rightX += tailExtra
            }
        } else {
            val e = easeOutCubic(settleT.coerceIn(0f, 1f))
            leftX = lerp(toLeft, restLeft, e)
            rightX = lerp(toRight, restRight, e)
            surge = 0f
        }

        // Jelly width about the centre.
        val s = wobble()
        val cx = (leftX + rightX) / 2f
        val half = (rightX - leftX) / 2f * s
        val l = cx - half
        val rEdge = cx + half

        val w = rEdge - l
        if (w <= 0f) return
        if (l != shaderLeft || rEdge != shaderRight) {
            pillPaint.shader = LinearGradient(
                l, 0f, rEdge, 0f,
                context.getColor(R.color.aurora_gradient_start),
                context.getColor(R.color.aurora_gradient_end),
                Shader.TileMode.CLAMP
            )
            shaderLeft = l
            shaderRight = rEdge
        }

        val ry = pillH / 2f
        val baseRx = ry
        if (w <= pillW + 0.5f) {
            canvas.drawRoundRect(l, pillCy - ry, rEdge, pillCy + ry, ry, ry, pillPaint)
            return
        }

        // ---- staged neck (life-cycle of the pull) ----
        // fat: distance-adaptive + speed surge (the "one long band" phase)
        val stretch = ((w - pillW) / pillW).coerceIn(0f, 1f)
        val fat = minOf(0.95f, 0.50f + 0.40f * min(stretch / 2f, 1f) + 0.16f * surge)
        // dip: smooth thin strand around 0.3, gone again by ~0.62
        val dipIn = smoothstep(((phase - 0.05f) / 0.25f).coerceIn(0f, 1f))
        val dipOut = smoothstep(((phase - 0.30f) / 0.32f).coerceIn(0f, 1f))
        val dip = dipIn * (1f - dipOut)
        val strand = 0.45f
        val neckRatio = if (phase >= 1f) fat else fat + (strand - fat) * dip
        val neckHalf = ry * neckRatio

        // Head/tail asymmetry (dragged droplet).
        val fly = sin(PI.toFloat() * phase)
        val (rxL, rxR) = if (movingRight) {
            baseRx * (1f - lobeSwing * fly) to baseRx * (1f + lobeSwing * fly)
        } else {
            baseRx * (1f + lobeSwing * fly) to baseRx * (1f - lobeSwing * fly)
        }

        val leftC = l + rxL
        val rightC = rEdge - rxR
        val midX = (leftC + rightC) / 2f
        val dl = midX - leftC
        val dr = rightC - midX

        bridgePath.reset()
        bridgePath.moveTo(leftC, pillCy - ry)
        bridgePath.cubicTo(
            leftC + dl * 0.50f, pillCy - ry,
            midX - dl * 0.30f, pillCy - neckHalf,
            midX, pillCy - neckHalf
        )
        bridgePath.cubicTo(
            midX + dr * 0.30f, pillCy - neckHalf,
            rightC - dr * 0.50f, pillCy - ry,
            rightC, pillCy - ry
        )
        bridgePath.arcTo(
            rightC - rxR, pillCy - ry, rightC + rxR, pillCy + ry,
            -90f, 180f, false
        )
        bridgePath.cubicTo(
            rightC - dr * 0.50f, pillCy + ry,
            midX + dr * 0.30f, pillCy + neckHalf,
            midX, pillCy + neckHalf
        )
        bridgePath.cubicTo(
            midX - dl * 0.30f, pillCy + neckHalf,
            leftC + dl * 0.50f, pillCy + ry,
            leftC, pillCy + ry
        )
        bridgePath.arcTo(
            leftC - rxL, pillCy - ry, leftC + rxL, pillCy + ry,
            90f, 180f, false
        )
        bridgePath.close()
        canvas.drawPath(bridgePath, pillPaint)
    }

    override fun onDetachedFromWindow() {
        morph?.cancel()
        settle?.cancel()
        morph = null
        settle = null
        super.onDetachedFromWindow()
    }
}
