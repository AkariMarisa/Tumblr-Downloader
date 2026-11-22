package io.github.akarimarisa.tumblrdownloader.ui.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.animation.LinearInterpolator
import com.google.android.material.bottomnavigation.BottomNavigationView
import io.github.akarimarisa.tumblrdownloader.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Bottom navigation whose active indicator squeezes to its target like a
 * drop of liquid (fluid pass v2, 2026-11-22 — user feedback killed the
 * arc jump as "too hard").
 *
 * Two-edge elastic morph, following Google's own
 * `ElasticTabIndicatorInterpolator` and the Fluid Tab Bar pattern:
 * the pill's leading edge eases out (sine) while the trailing edge lags
 * (sine-in), so the pill stretches from its old slot toward the new one
 * and settles round on arrival; stretched, it thins by up to 14 % the way
 * a real drop does. No hop, no splash — the stretch IS the motion.
 *
 * Drawn in [onDraw] (after the bar background, before the item children)
 * so the pill sits between the bar and its icons; the Material active
 * indicator is transparent in the theme so ours is the only one.
 */
class WaterBottomNavigationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : BottomNavigationView(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Float = v * density

    private val pillW = dp(52f)
    private val pillH = dp(32f)
    private val pillCy = dp(28f)

    // Current drawn edges (absolute x).
    private var leftX = 0f
    private var rightX = 0f
    // Morph endpoints.
    private var fromLeft = 0f
    private var fromRight = 0f
    private var toLeft = 0f
    private var toRight = 0f

    private var currentIndex = 0
    private var morphT = 1f          // 1 = settled/idle
    private var morph: ValueAnimator? = null

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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

    private fun easeLead(t: Float): Float = sin(t * (PI.toFloat() / 2f))   // decelerating
    private fun easeTrail(t: Float): Float = 1f - cos(t * (PI.toFloat() / 2f)) // accelerating

    /**
     * Squeeze the pill to [index]. Safe from the item-selected listener —
     * repeat selections of the same index are ignored and a mid-morph
     * retarget continues from the pill's live edges.
     */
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
            morphT = 1f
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
        morphT = 0f
        morph = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 460L
            interpolator = LinearInterpolator()
            addUpdateListener {
                morphT = it.animatedValue as Float
                invalidate()
            }
        }.also { it.start() }
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        // Two-edge elastic morph: leading edge eases out, trailing lags.
        val t = morphT
        if (t < 1f) {
            val fromC = (fromLeft + fromRight) / 2f
            val toC = (toLeft + toRight) / 2f
            val movingRight = toC >= fromC
            val lead = easeLead(t)
            val trail = easeTrail(t)
            if (movingRight) {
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

        val w = rightX - leftX
        if (w <= 0f) return
        // Liquid conservation: stretched pills thin (max 14 %, 9 % per
        // unit of stretch — Fluid Tab Bar's rule).
        val squeeze = minOf(0.14f, maxOf(0f, (w / pillW - 1f) * 0.09f))
        val h = pillH * (1f - squeeze)

        // Gradient spans the pill's current bounds (rebuilt only while morphing).
        if (leftX != shaderLeft || rightX != shaderRight) {
            pillPaint.shader = LinearGradient(
                leftX, 0f, rightX, 0f,
                context.getColor(R.color.aurora_gradient_start),
                context.getColor(R.color.aurora_gradient_end),
                Shader.TileMode.CLAMP
            )
            shaderLeft = leftX
            shaderRight = rightX
        }
        canvas.drawRoundRect(
            leftX, pillCy - h / 2f, rightX, pillCy + h / 2f,
            h / 2f, h / 2f, pillPaint
        )
    }

    override fun onDetachedFromWindow() {
        morph?.cancel()
        morph = null
        super.onDetachedFromWindow()
    }
}
