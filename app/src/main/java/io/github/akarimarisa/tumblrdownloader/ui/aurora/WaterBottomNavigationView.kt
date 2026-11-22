package io.github.akarimarisa.tumblrdownloader.ui.aurora

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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
import kotlin.math.sin

/**
 * Bottom navigation whose active indicator behaves like a leaping water
 * droplet (fluid pass, 2026-11-22): on a tab change the pill flies to the
 * target item along a parabolic arc, stretches along the flight, then
 * lands with two expanding splash rings before settling.
 *
 * Drawn in [onDraw] — after the nav background, before the item children —
 * so the pill sits between the bar and its icons. The Material active
 * indicator is made transparent in the theme so ours is the only one.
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
    // The view hard-clips onDraw to its bounds: the leap must keep the
    // pill fully inside (top edge = pillCy - arc - halfStretchedPill).
    private val arcHeight = dp(12f)

    private var fromCx = 0f
    private var toCx = 0f
    private var currentIndex = 0
    private var flightT = 1f       // 1 = landed/idle
    private var splashT = 1f       // 1 = splash finished/idle

    private var flight: ValueAnimator? = null
    private var splash: ValueAnimator? = null

    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val splashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        strokeCap = Paint.Cap.ROUND
    }
    private val clipPath = Path()

    init {
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        pillPaint.shader = LinearGradient(
            -pillW / 2f, 0f, pillW / 2f, 0f,
            context.getColor(R.color.aurora_gradient_start),
            context.getColor(R.color.aurora_gradient_end),
            Shader.TileMode.CLAMP
        )
        // Land the indicator without animation at the current item.
        fromCx = cxOf(currentIndex)
        toCx = fromCx
    }

    private fun cxOf(index: Int): Float {
        val count = if (menu.size() > 0) menu.size() else 3
        val itemW = width.toFloat() / count
        return itemW * (index + 0.5f)
    }

    private fun currentPillX(): Float = fromCx + (toCx - fromCx) * smooth(flightT)

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    /**
     * Leap to [index]. Safe to call from the item-selected listener —
     * repeat selections of the same index are ignored, and a mid-flight
     * retarget launches from the pill's live position.
     */
    fun leapTo(index: Int, animate: Boolean = true) {
        if (width == 0) {
            currentIndex = index
            return
        }
        val target = cxOf(index)
        val unchanged = index == currentIndex && flight == null
        if (!animate || unchanged || !isShown) {
            flight?.cancel(); flight = null
            splash?.cancel(); splash = null
            flightT = 1f
            splashT = 1f
            fromCx = target
            toCx = target
            currentIndex = index
            invalidate()
            return
        }
        fromCx = currentPillX()
        toCx = target
        currentIndex = index
        flight?.cancel()
        flightT = 0f
        splashT = 1f
        flight = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 380L
            interpolator = LinearInterpolator()
            addUpdateListener {
                flightT = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (flightT >= 1f) startSplash()
                }
            })
        }.also { it.start() }
    }

    private fun startSplash() {
        splash?.cancel()
        splashT = 0f
        splash = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 460L
            interpolator = LinearInterpolator()
            addUpdateListener {
                splashT = it.animatedValue as Float
                invalidate()
            }
        }.also { it.start() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return

        // --- splash rings (above the bar background, under the pill) ---
        if (splashT < 1f) {
            val end = context.getColor(R.color.aurora_gradient_end)
            for (k in 0..1) {
                val p = (splashT - k * 0.22f).coerceIn(0f, 1f)
                if (p <= 0f) continue
                val r = dp(8f) + p * dp(18f)   // max 26dp <= pillCy (no top clip)
                splashPaint.color = end
                splashPaint.alpha = ((1f - p) * (if (k == 0) 140 else 70)).toInt()
                canvas.drawCircle(toCx, pillCy, r, splashPaint)
            }
        }

        // --- the droplet pill (between background and item children) ---
        val t = flightT
        val x = fromCx + (toCx - fromCx) * smooth(t)
        val pi = Math.PI.toFloat()
        val arc = if (t < 1f) -sin(pi * t) * arcHeight else 0f
        val stretch = sin(pi * t)
        val sx = 1f + 0.38f * stretch
        val sy = 1f - 0.22f * stretch

        canvas.save()
        canvas.translate(x, pillCy + arc)
        canvas.scale(sx, sy)
        clipPath.reset()
        clipPath.addRoundRect(
            -pillW / 2f, -pillH / 2f, pillW / 2f, pillH / 2f,
            pillH / 2f, pillH / 2f, Path.Direction.CW
        )
        canvas.clipPath(clipPath)
        canvas.drawRect(-pillW / 2f, -pillH / 2f, pillW / 2f, pillH / 2f, pillPaint)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        flight?.cancel()
        splash?.cancel()
        flight = null
        splash = null
        super.onDetachedFromWindow()
    }
}
