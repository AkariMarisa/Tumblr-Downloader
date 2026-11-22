package io.github.akarimarisa.tumblrdownloader.ui.aurora

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import io.github.akarimarisa.tumblrdownloader.R
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Aurora Glass screen background — a slow lava lamp (feedback round
 * 2026-11-20b): four blobs (violet, pink, blue, magenta) roam the whole
 * screen on quasi-periodic elliptical paths while gently breathing
 * (±10 % radius), driven by one 42 s ValueAnimator.
 *
 * Only shader matrices change per frame — zero allocation — and the loop
 * runs exclusively while the window is visible.
 */
class AuroraBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    /** One roaming blob: fixed shader, animated matrix. */
    private class Blob(
        val inner: Int,
        val outer: Int,
        /** base center as a fraction of width/height */
        val baseX: Float,
        val baseY: Float,
        /** drift amplitude as a fraction of width/height */
        val ax: Float,
        val ay: Float,
        /** motion phase offset + per-axis speed (different ⇒ open path) */
        val phase: Float,
        val sx: Float,
        val sy: Float
    ) {
        var shader: RadialGradient? = null
        val matrix = Matrix()
        var cx = 0f
        var cy = 0f
    }

    private val rootColor = context.getColor(R.color.aurora_root)
    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    // Palette v3 / direction D1 (2026-11-22): Dashboard Blue -> Cornflower
    // gradient with slate-blue, a dodger glint and magenta-violet in the
    // lava (v2 Midnight->Dodger read as Steam; v1 pink/violet as
    // Instagram).
    private val blobs = listOf(
        Blob(
            context.getColor(R.color.aurora_blob_cornflower_inner),
            context.getColor(R.color.aurora_blob_cornflower_outer),
            0.70f, 0.24f, 0.26f, 0.22f, 0.0f, 1.00f, 1.31f
        ),
        Blob(
            context.getColor(R.color.aurora_blob_dodger_inner),
            context.getColor(R.color.aurora_blob_dodger_outer),
            0.26f, 0.76f, 0.28f, 0.24f, 1.6f, 0.83f, 1.00f
        ),
        Blob(
            context.getColor(R.color.aurora_blob_slate_inner),
            context.getColor(R.color.aurora_blob_slate_outer),
            0.60f, 0.66f, 0.30f, 0.26f, 3.1f, 1.17f, 0.90f
        ),
        Blob(
            context.getColor(R.color.aurora_blob_magenta_inner),
            context.getColor(R.color.aurora_blob_magenta_outer),
            0.38f, 0.34f, 0.27f, 0.25f, 4.6f, 0.95f, 1.20f
        )
    )
    private var radius = 0f

    private var morph: ValueAnimator? = null

    private val isDark: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        isClickable = false
        isFocusable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders()
    }

    private fun rebuildShaders() {
        if (width == 0 || height == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        // Mockup proportion: r = 0.73 × width (×1.05 in dark).
        radius = w * (if (isDark) 0.7665f else 0.73f)
        for (b in blobs) {
            b.cx = w * b.baseX
            b.cy = h * b.baseY
            b.shader = RadialGradient(
                b.cx, b.cy, radius,
                intArrayOf(b.inner, b.outer, Color.TRANSPARENT),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            b.shader?.setLocalMatrix(b.matrix)
        }
    }

    private fun applyPhase(p: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (b in blobs) {
            val dx = sin(p * b.sx + b.phase) * b.ax * w
            val dy = cos(p * b.sy + b.phase) * b.ay * h
            val breathe = 1f + 0.10f * sin(p * 0.7f * b.sx + b.phase * 1.7f)
            b.matrix.reset()
            b.matrix.setScale(breathe, breathe, b.cx, b.cy)
            b.matrix.postTranslate(dx, dy)
            b.shader?.setLocalMatrix(b.matrix)
        }
        invalidate()
    }

    private fun startMorph() {
        if (morph != null) return
        morph = ValueAnimator.ofFloat(0f, (2.0 * Math.PI).toFloat()).apply {
            duration = 42_000L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { applyPhase(it.animatedValue as Float) }
        }.also { it.start() }
    }

    private fun stopMorph() {
        morph?.cancel()
        morph = null
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startMorph() else stopMorph()
    }

    override fun onDetachedFromWindow() {
        stopMorph()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(rootColor)
        val w = width.toFloat()
        val h = height.toFloat()
        for (b in blobs) {
            val s = b.shader ?: continue
            blobPaint.shader = s
            canvas.drawRect(0f, 0f, w, h, blobPaint)
        }
    }
}
