package com.indianrailway.simulator2d

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.TextView

/**
 * Reusable AAA UI motion & feedback helper:
 * - Springy 3D button press animations
 * - Staggered screen card entrance animations
 * - Animated coin/score count-ups & reward popups
 * - Smooth Activity transitions
 */
object UiEffects {

    /**
     * Triggers press scale visual on a view from inside a custom OnTouchListener
     * without overwriting the caller's touch listener.
     */
    @JvmStatic
    fun handlePressScale(view: View, event: MotionEvent) {
        if (!view.isEnabled) return
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(70L).start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setInterpolator(OvershootInterpolator(1.6f))
                    .setDuration(140L)
                    .start()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @JvmStatic
    fun applyPressAnimation(vararg views: View?) {
        for (v in views) {
            if (v == null) continue
            v.setOnTouchListener { view, event ->
                handlePressScale(view, event)
                false
            }
        }
    }

    @JvmStatic
    fun animateEntrance(vararg views: View?) {
        views.forEachIndexed { i, v ->
            if (v == null) return@forEachIndexed
            v.alpha = 0f
            v.translationY = 22f
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(i * 55L)
                .setDuration(320L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
    }

    @JvmStatic
    fun animateCountUp(tv: TextView?, from: Int, to: Int, prefix: String, suffix: String) {
        if (tv == null) return
        ValueAnimator.ofInt(from, to).apply {
            duration = 850L
            interpolator = DecelerateInterpolator()
            addUpdateListener { a -> tv.text = "$prefix${a.animatedValue}$suffix" }
            start()
        }
    }

    @JvmStatic
    fun animateRewardPop(anchor: View?, root: ViewGroup?, text: String) {
        if (anchor == null || root == null) return
        val popup = TextView(root.context).apply {
            this.text = text
            setTextColor(Color.parseColor("#FFD54F"))
            textSize = 16f
            setShadowLayer(8f, 0f, 2f, Color.BLACK)
            setTypeface(typeface, Typeface.BOLD)
        }

        val loc = IntArray(2)
        val rootLoc = IntArray(2)
        anchor.getLocationInWindow(loc)
        root.getLocationInWindow(rootLoc)
        popup.x = (loc[0] - rootLoc[0]) + anchor.width * 0.25f
        popup.y = (loc[1] - rootLoc[1]) - 12f

        root.addView(
            popup,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        popup.animate()
            .translationYBy(-90f)
            .alpha(0f)
            .scaleX(1.25f)
            .scaleY(1.25f)
            .setDuration(950L)
            .setInterpolator(DecelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    root.removeView(popup)
                }
            })
            .start()
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun applyTransition(activity: Activity?) {
        activity?.overridePendingTransition(R.anim.screen_in, R.anim.screen_out)
    }
}

// Button press scale feedback, card entrance, and transition animation helpers
