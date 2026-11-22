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
 * drop of liquid pushed through a narrow gap (fluid pass v3, 2026-11-22).
 *
 * Two-edge elastic squeeze (Google's ElasticTabIndicatorInterpolator +
 * Fluid Tab Bar lead/trail pattern): the leading edge eases out, the
 * trailing edge lags, and — the part the user asked for — the bridge
 * between them PINCHES into a thin neck in the middle while both end
 * lobes keep their full pill shape (the highlighted-tab background stays
 * intact). After landing the pill rebounds with a small decaying wobble.
 *
 * Duration is the system-norm 300 ms (AOSP transitions run
 * config_short/mediumAnimTime), and as a ValueAnimator it automatically
 * honours the system animator-duration scale.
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

    // Highlight covers icon + label (user suggestion 2026-11-22): a 56dp
    // round blob reads as a droplet, not an icon chip.
    private val pillW = dp(72f)
    private val pillH = dp(68f)
    private val pillCy = dp(38f)
    private val morphMs = 300L     // system-norm speed
    private val settleMs = 240L    // rebound wobble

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

        // rx/ry slightly different: a near-circle that still contains the
        // 4-character label at its lower edge (56dp circle clipped it).
        val rx = pillW / 2f
        val ry = pillH / 2f
        if (w <= pillW + 0.5f) {
            // Rest / near-rest: plain pill.
            canvas.drawRoundRect(l, pillCy - ry, rEdge, pillCy + ry, ry, ry, pillPaint)
        } else {
            // Liquid bridge: two full lobes + pinched neck.
            val leftC = l + rx
            val rightC = rEdge - rx
            val stretch = ((w - pillW) / pillW).coerceIn(0f, 1f)
            val neckHalf = ry * (1f - 0.66f * stretch)
            val dx = rightC - leftC
            bridgePath.reset()
            bridgePath.moveTo(leftC, pillCy - ry)
            bridgePath.cubicTo(
                leftC + dx * 0.38f, pillCy - neckHalf,
                rightC - dx * 0.38f, pillCy - neckHalf,
                rightC, pillCy - ry
            )
            bridgePath.arcTo(rightC - rx, pillCy - ry, rightC + rx, pillCy + ry, -90f, 180f, false)
            bridgePath.cubicTo(
                rightC - dx * 0.38f, pillCy + neckHalf,
                leftC + dx * 0.38f, pillCy + neckHalf,
                leftC, pillCy + ry
            )
            bridgePath.arcTo(leftC - rx, pillCy - ry, leftC + rx, pillCy + ry, 90f, 180f, false)
            bridgePath.close()
            canvas.drawPath(bridgePath, pillPaint)
        }
    }

    override fun onDetachedFromWindow() {
        morph?.cancel()
        settle?.cancel()
        morph = null
        settle = null
        super.onDetachedFromWindow()
    }
}
