package io.github.akarimarisa.tumblrdownloader.utils

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewAnimationUtils
import android.view.ViewTreeObserver
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import io.github.akarimarisa.tumblrdownloader.R
import kotlin.math.hypot
import kotlin.math.max

/**
 * Water motion for opening sub-pages (fluid pass v2, 2026-11-22).
 *
 * The old scale/translate enter read as "a stock Android transition";
 * what was wanted is a drop of water landing on a surface: the window
 * background goes transparent (so the previous screen remains visible
 * behind) and the content is uncovered by an expanding circular mask —
 * Material's circular reveal, radius starting at a small drop (24dp)
 * instead of zero.
 *
 * Pair with the no-op water_open_in window anim (it only keeps the
 * window transition alive until the reveal finishes).
 * Skipped on recreation (rotation) — content shows normally then.
 *
 * @param windowBackground opaque background restored once the reveal
 *   finishes (the status-bar strip must not stay transparent — it would
 *   punch a black hole above the content). Defaults to the aurora root;
 *   the media viewer passes black for its immersive dark shell.
 */
object WaterMotion {

    /** At most one collapse at a time (main thread only). */
    private var collapsing: Activity? = null

    /** In-flight open reveal — cancelled if a collapse starts first. */
    private var opening: Animator? = null

    /**
     * Back / finish = the reveal circle collapses back into a drop, then
     * the activity finishes — the mirror of [revealOnOpen] (water returns
     * to the surface). The classic AOSP back (previous screen slides in
     * from the left while this one slides out right with a fade) was the
     * alternative; chosen here for symmetry with the circular open.
     *
     * Return semantics for the caller's `finish()` override:
     *  - true  → animation started (or this is the post-animation re-entry
     *            that has now been cleared); caller finishes only when the
     *            second condition below applies.
     *  - false → finish immediately (no view, zero size, another collapse
     *            running, or the post-animation pass).
     */
    fun maybeCollapse(activity: Activity): Boolean {
        if (collapsing === activity) {
            // Second pass from onAnimationEnd -> really finish now.
            collapsing = null
            return false
        }
        if (collapsing != null) return false
        val content = activity.findViewById<View>(android.R.id.content) ?: return false
        if (!content.isAttachedToWindow || content.width == 0 || content.height == 0) return false

        collapsing = activity
        // Fast-back race (feedback 2026-11-22d): if back lands while the
        // 380ms open reveal is still running, its end callback would
        // restore the OPAQUE aurora_root window background over the
        // collapse → ~half a second of white outside the circle (and the
        // two reveals would fight over the same clip). Cancel the opener
        // first; `collapsing` is already set, so its end listener skips
        // the background restore.
        opening?.cancel()
        opening = null
        // Transparent window: sub-pages declare windowIsTranslucent (see
        // Theme...Aurora.Translucent), so the surface has alpha and the
        // PARENT page shows through outside the shrinking circle in real
        // time (feedback 2026-11-22c — an opaque window can only ever
        // render black behind a clip; a solid backdrop just hid the
        // parent the same way white did).
        activity.window.setBackgroundDrawableResource(android.R.color.transparent)
        val cx = content.width / 2
        val cy = content.height / 2
        val start = hypot(
            max(cx, content.width - cx).toFloat(),
            max(cy, content.height - cy).toFloat()
        )
        ViewAnimationUtils.createCircularReveal(content, cx, cy, start, 0f).apply {
            duration = 300L
            interpolator = AccelerateInterpolator(1.1f)
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    // The reveal clip resets when the animator ends (the
                    // page flashed back fully visible in testing) — hide
                    // content before finishing so only the root shows.
                    content.visibility = View.INVISIBLE
                    activity.finish()   // re-enters the override -> clears flag -> super.finish()
                }
            })
            start()
        }
        return true
    }

    fun revealOnOpen(
        activity: Activity,
        savedInstanceState: Bundle?,
        windowBackground: Int = R.drawable.aurora_window_strip
    ) {
        if (savedInstanceState != null) return
        val content = activity.findViewById<View>(android.R.id.content) ?: return
        // Content owns an opaque aurora background from now on: the reveal
        // clip covers it (inside the circle = page incl. background, after
        // the animation = no black holes below content), while the window
        // itself stays transparent so the previous screen shows outside
        // the circle during the reveal.
        content.setBackgroundColor(
            ContextCompat.getColor(activity, R.color.aurora_root)
        )
        activity.window.setBackgroundDrawableResource(android.R.color.transparent)
        content.viewTreeObserver.addOnGlobalLayoutListener(object :
            ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                content.viewTreeObserver.removeOnGlobalLayoutListener(this)
                if (content.width == 0 || content.height == 0 || !content.isAttachedToWindow) return
                // A fast back can land before the opener even starts —
                // don't run an open reveal over a collapse/finish.
                if (collapsing === activity || activity.isFinishing) return
                val cx = content.width / 2
                val cy = content.height / 2
                val drop = 24f * content.resources.displayMetrics.density
                val end = hypot(
                    max(cx, content.width - cx).toFloat(),
                    max(cy, content.height - cy).toFloat()
                )
                val reveal = ViewAnimationUtils.createCircularReveal(content, cx, cy, drop, end)
                reveal.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (opening === reveal) opening = null
                        // Cancelled by maybeCollapse (fast back): the
                        // collapse owns the window background now —
                        // restoring opaque aurora_root here would white
                        // out the area outside its circle.
                        if (collapsing === activity || activity.isFinishing) return
                        // The window was transparent so the previous
                        // screen could show outside the circle; restore
                        // an opaque background once revealed —
                        // otherwise the (non-edge-to-edge) status bar
                        // area stays black after the transition.
                        activity.window.setBackgroundDrawableResource(windowBackground)
                    }
                })
                reveal.apply {
                    duration = 380L
                    interpolator = DecelerateInterpolator(1.1f)
                }
                opening = reveal
                reveal.start()
            }
        })
    }
}
