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
import kotlin.math.sin

/**
 * Bottom navigation whose active indicator squeezes to its target like a
 * drop of liquid dragged through a narrow gap (fluid pass v4, 2026-11-22).
 *
 * Shape language (from three feedback rounds):
 *  - rest: a WIDE 92x64 stadium (加宽, not a circle) covering icon+label
 *  - flight: two-edge elastic squeeze (ElasticTabIndicatorInterpolator):
 *    leading edge eases out, trailing lags, and the lobes go asymmetric —
 *    head swells, tail shrinks (a dragged droplet)
 *  - the bridge neck is pinched, and both sides are TWO cubics meeting
 *    at the valley with a horizontal tangent, joined to the lobes with
 *    horizontal tangents at their crowns: fully G1 smooth, no hard corners
 *  - landing: small decaying rebound wobble
 *  - duration 300ms (system-norm); ValueAnimator honours the system
 *    animator-duration scale automatically
 *
 * Drawn in [onDraw] (after the bar background, before the item children);
 * the Material active indicator is transparent in the theme.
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
    private val morphMs = 300L     // system-norm speed
    private val settleMs = 240L    // rebound wobble
    private val lobeSwing = 0.20f  // head-swell / tail-shrink while flying

    // Current drawn edges (absolute x).
    private var leftX = 0f
    private var rightX = 0f
    private var fromLeft = 0f
    private var fromRight = 0f
    private var toLeft = 0f
    private var toRight = 0f

    private var currentIndex = 0
    private var morphT = 1f         // 1 = morph finished
    private var settleT = 1f        // 1 = rebound finished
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
    }

    private fun cxOf(index: Int): Float {
        val count = if (menu.size() > 0) menu.size() else 3
        val itemW = width.toFloat() / count
        return itemW * (index + 0.5f)
    }

    private fun easeLead(t: Float): Float = sin(t * (PI.toFloat() / 2f))       // decelerating
    private fun easeTrail(t: Float): Float = 1f - cos(t * (PI.toFloat() / 2f)) // accelerating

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
            leftX = targetL
            rightX = targetR
            currentIndex = index
            invalidate()
            return
        }
        fromLeft = leftX
        fromRight = rightX
        toLeft = targetL
        toRight = targetR
        movingRight = toLeft >= fromLeft
        currentIndex = index
        morph?.cancel()
        settle?.cancel()
        morphT = 0f
        settleT = 1f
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

    /** Landing rebound: a small decaying wobble — 灵动的一点点弹. */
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

    private fun wobble(): Float {
        if (settleT >= 1f) return 1f
        // 1 -> +5.5% stretch -> -3% compress -> … -> 1, decaying.
        return 1f + 0.055f * (1f - settleT) * sin(settleT * 3f * PI.toFloat())
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        // Two-edge elastic squeeze: leading edge eases out, trailing lags.
        if (morphT < 1f) {
            val fromC = (fromLeft + fromRight) / 2f
            val toC = (toLeft + toRight) / 2f
            val lead = easeLead(morphT)
            val trail = easeTrail(morphT)
            if (toC >= fromC) {
                leftX = lerp(fromLeft, toLeft, trail)
                rightX = lerp(fromRight, toRight, lead)
            } else {
                leftX = lerp(fromLeft, toLeft, lead)
                rightX = lerp(fromRight, toRight, trail)
            }
            // Velocity surge (feedback 2026-11-22c): mid-flight the liquid
            // sloshes BEYOND its endpoints — leading edge overshoots
            // forward, trailing edge lags behind — so the width is driven
            // by motion, not locked to the two tab positions.
            val surge = sin(PI.toFloat() * morphT)
            val headExtra = 0.10f * pillW * surge
            val tailExtra = 0.07f * pillW * surge
            if (toC >= fromC) {
                rightX += headExtra
                leftX -= tailExtra
            } else {
                leftX -= headExtra
                rightX += tailExtra
            }
        } else {
            leftX = toLeft
            rightX = toRight
        }

        // Rebound: horizontal wobble about the pill centre.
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

        val ry = pillH / 2f                      // vertical cap radius (64dp pill)
        val baseRx = ry                          // rest: stadium caps = semicircles
        if (w <= pillW + 0.5f) {
            // Rest / near-rest: wide stadium.
            canvas.drawRoundRect(l, pillCy - ry, rEdge, pillCy + ry, ry, ry, pillPaint)
            return
        }

        // --- Liquid bridge ---
        // Head/tail asymmetry while flying: the side we travel toward
        // swells, the side we leave shrinks (a dragged droplet).
        val fly = sin(PI.toFloat() * morphT)      // 0 at rest, 1 mid-flight
        val (rxL, rxR) = if (movingRight) {
            baseRx * (1f - lobeSwing * fly) to baseRx * (1f + lobeSwing * fly)
        } else {
            baseRx * (1f + lobeSwing * fly) to baseRx * (1f - lobeSwing * fly)
        }

        val stretch = ((w - pillW) / pillW).coerceIn(0f, 1f)
        // Distance-adaptive neck + speed surge (feedback 2026-11-22b/c):
        // far jumps get a wider bridge (never a string between balls),
        // and while moving fast the neck plumps up (+0.16, capped 0.95).
        // Smoothstep keeps it continuous at rest.
        val ss = smoothstep(stretch.coerceIn(0f, 0.4f) / 0.4f)   // 0..1 over the first 40%
        val baseRatio = (1f - ss) + ss * (0.50f + 0.40f * minOf(stretch / 2f, 1f))
        val surge = if (morphT < 1f) sin(PI.toFloat() * morphT) else 0f
        val neckRatio = minOf(0.95f, baseRatio + 0.16f * surge)
        val neckHalf = ry * neckRatio
        val leftC = l + rxL
        val rightC = rEdge - rxR
        val midX = (leftC + rightC) / 2f
        val dl = midX - leftC
        val dr = rightC - midX

        bridgePath.reset()
        // Top side: crown of left lobe -> valley (horizontal tangents at
        // BOTH the crowns and the valley: G1 smooth, no kinks) -> crown
        // of right lobe.
        bridgePath.moveTo(leftC, pillCy - ry)
        bridgePath.cubicTo(
            leftC + dl * 0.50f, pillCy - ry,        // leaves the crown horizontally
            midX - dl * 0.30f, pillCy - neckHalf,    // arrives at the valley horizontally
            midX, pillCy - neckHalf
        )
        bridgePath.cubicTo(
            midX + dr * 0.30f, pillCy - neckHalf,
            rightC - dr * 0.50f, pillCy - ry,
            rightC, pillCy - ry
        )
        // Right lobe (asymmetric cap).
        bridgePath.arcTo(
            rightC - rxR, pillCy - ry, rightC + rxR, pillCy + ry,
            -90f, 180f, false
        )
        // Bottom side (mirror), back to the left lobe.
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
