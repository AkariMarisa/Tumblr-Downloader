package io.github.akarimarisa.tumblrdownloader.ui.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import io.github.akarimarisa.tumblrdownloader.R
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Horizontal progress bar: neutral track + brand-gradient fill, stadium
 * shaped (radius = height/2), default height 8dp.
 *
 * `app:auroraProgress` is 0f..1f. Not referenced by any layout until Phase 1.
 */
class GradientProgressView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gradientStart = ContextCompat.getColor(context, R.color.aurora_gradient_start)
    private val gradientEnd = ContextCompat.getColor(context, R.color.aurora_gradient_end)

    private var fillShader: Shader? = null
    private var lastShaderWidth = -1f

    /** 0f..1f; values outside are clamped. Animated — the bar eases to
     *  each new target instead of jumping (fluid pass 2026-11-22). */
    var progress: Float = 0f
        set(value) {
            val target = value.coerceIn(0f, 1f)
            if (field == target) return
            field = target
            animateShown(target)
        }

    /** The value actually drawn; eases toward [progress]. */
    private var shown = 0f
    private var progressAnim: ValueAnimator? = null

    private fun animateShown(target: Float) {
        progressAnim?.cancel()
        if (!isAttachedToWindow || windowVisibility != VISIBLE ||
            abs(target - shown) < 0.004f
        ) {
            shown = target
            invalidate()
            return
        }
        val start = shown
        progressAnim = ValueAnimator.ofFloat(start, target).apply {
            duration = 280L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                shown = it.animatedValue as Float
                invalidate()
            }
        }.also { it.start() }
    }

    /**
     * Indeterminate sweep for the blog-card scanning phase (API-compatible
     * with the system ProgressBar the job card used: a gradient segment
     * glides across the track; one cached full-width shader, no per-frame
     * allocation).
     */
    var isIndeterminate: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            updateSweep()
            invalidate()
        }

    private var sweepAnimator: ValueAnimator? = null
    private var sweepPhase = 0f
    private var sweepShader: Shader? = null

    init {
        trackPaint.color = ContextCompat.getColor(context, R.color.aurora_track)
        attrs?.let {
            val a = context.obtainStyledAttributes(it, R.styleable.GradientProgressView, defStyleAttr, 0)
            progress = a.getFloat(R.styleable.GradientProgressView_auroraProgress, 0f)
            trackPaint.color = a.getColor(
                R.styleable.GradientProgressView_auroraTrackColor,
                trackPaint.color
            )
            a.recycle()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val defaultH = (8 * resources.displayMetrics.density).roundToInt()
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            MeasureSpec.AT_MOST -> min(defaultH, MeasureSpec.getSize(heightMeasureSpec))
            else -> defaultH
        }
        setMeasuredDimension(w, h)
    }

    private fun updateSweep() {
        val shouldRun = isIndeterminate && isAttachedToWindow && windowVisibility == VISIBLE
        if (shouldRun) {
            if (sweepAnimator == null) {
                sweepAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1500L
                    repeatCount = ValueAnimator.INFINITE
                    addUpdateListener {
                        sweepPhase = it.animatedValue as Float
                        invalidate()
                    }
                }.also { it.start() }
            }
        } else {
            sweepAnimator?.cancel()
            sweepAnimator = null
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateSweep()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateSweep()
    }

    override fun onDetachedFromWindow() {
        sweepAnimator?.cancel()
        sweepAnimator = null
        progressAnim?.cancel()
        progressAnim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f
        canvas.drawRoundRect(0f, 0f, w, h, r, r, trackPaint)

        if (isIndeterminate) {
            val shader = sweepShader ?: LinearGradient(
                0f, 0f, w, 0f, gradientStart, gradientEnd, Shader.TileMode.CLAMP
            ).also { sweepShader = it }
            fillPaint.shader = shader
            val seg = w * 0.45f
            val x = -seg + (w + seg) * sweepPhase
            canvas.drawRoundRect(x, 0f, x + seg, h, r, r, fillPaint)
            return
        }

        val fillWidth = w * shown
        if (fillWidth <= 0f) return
        if (fillShader == null || abs(fillWidth - lastShaderWidth) > 0.5f) {
            fillShader = LinearGradient(
                0f, 0f, fillWidth, 0f,
                gradientStart, gradientEnd,
                Shader.TileMode.CLAMP
            )
            fillPaint.shader = fillShader
            lastShaderWidth = fillWidth
        }
        canvas.drawRoundRect(0f, 0f, fillWidth, h, r, r, fillPaint)
    }
}
