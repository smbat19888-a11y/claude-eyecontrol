package com.eye.ctl

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView

/** Заставка: стрелка влетает с поворотом и мягко садится в центр, затем появляется надпись */
class SplashActivity : Activity() {
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val root = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        val size = (132 * d).toInt()
        val arrow = ImageView(this).apply { setImageResource(R.drawable.logo_arrow); scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(arrow, FrameLayout.LayoutParams(size, size, android.view.Gravity.CENTER).apply { bottomMargin = (40 * d).toInt() })
        val ww = (resources.displayMetrics.widthPixels * 0.62f).toInt()
        val word = ImageView(this).apply { setImageResource(R.drawable.logo_word); adjustViewBounds = true; alpha = 0f }
        root.addView(word, FrameLayout.LayoutParams(ww, -2, android.view.Gravity.CENTER).apply { topMargin = (130 * d).toInt() })
        setContentView(root)

        val w = resources.displayMetrics.widthPixels.toFloat(); val h = resources.displayMetrics.heightPixels.toFloat()
        arrow.alpha = 0f; arrow.scaleX = 0.25f; arrow.scaleY = 0.25f
        arrow.translationX = -w * 0.55f; arrow.translationY = h * 0.45f; arrow.rotation = -420f
        val fly = AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(arrow, View.TRANSLATION_X, 0f), ObjectAnimator.ofFloat(arrow, View.TRANSLATION_Y, 0f),
                ObjectAnimator.ofFloat(arrow, View.ROTATION, 0f),
                ObjectAnimator.ofFloat(arrow, View.SCALE_X, 1f), ObjectAnimator.ofFloat(arrow, View.SCALE_Y, 1f),
                ObjectAnimator.ofFloat(arrow, View.ALPHA, 1f))
            duration = 850; interpolator = OvershootInterpolator(0.9f)
        }
        val text = AnimatorSet().apply {
            playTogether(ObjectAnimator.ofFloat(word, View.ALPHA, 1f),
                ObjectAnimator.ofFloat(word, View.TRANSLATION_Y, 28 * d, 0f))
            duration = 450; interpolator = DecelerateInterpolator(); startDelay = 550
        }
        val out = ObjectAnimator.ofFloat(root, View.ALPHA, 1f, 0f).apply { duration = 220; startDelay = 1650 }
        AnimatorSet().apply {
            playTogether(fly, text, out)
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) = next() })
            start()
        }
        root.setOnClickListener { next() }
    }

    private fun next() {
        if (started) return
        started = true
        startActivity(Intent(this, MainActivity::class.java))
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        finish()
    }
}
