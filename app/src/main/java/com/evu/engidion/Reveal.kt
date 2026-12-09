package com.evu.engidion

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout

/**
 * The theme change animation: the new look grows out of the spot you tapped as a circle, while the old
 * look is wiped away. Call [capture] just before the screen is recreated; [play] runs on the new screen.
 */
object Reveal {
    private var snapshot: Bitmap? = null
    private var x = 0f
    private var y = 0f
    private var at = 0L

    /** Takes a picture of the screen as it is now. [x] and [y] are where the circle starts. */
    fun capture(activity: Activity, x: Float, y: Float) {
        val decor = activity.window.decorView
        if (decor.width == 0 || decor.height == 0) return
        runCatching {
            val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(bitmap))
            snapshot = bitmap
            this.x = x
            this.y = y
            at = System.currentTimeMillis()
        }
    }

    fun play(activity: Activity) {
        val bitmap = snapshot ?: return
        snapshot = null
        if (System.currentTimeMillis() - at > 4000) return
        val decor = activity.window.decorView as? ViewGroup ?: return
        val overlay = Overlay(activity, bitmap, x, y)
        decor.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        val reach = overlay.farthestCorner(decor.width, decor.height)
        val animator = ValueAnimator.ofFloat(0f, reach).apply {
            duration = 750
            interpolator = android.view.animation.PathInterpolator(0.22f, 0.7f, 0.2f, 1f)
            addUpdateListener { overlay.radius = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    decor.removeView(overlay)
                    bitmap.recycle()
                }
            })
        }
        // Waits until the new screen has drawn its first frame, so the circle never stutters
        decor.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                decor.postOnAnimation { animator.start() }
                return true
            }
        })
    }

    /** The old screen with a growing hole cut out of it, through which the new screen shows. */
    private class Overlay(context: Context, private val old: Bitmap, private val cx: Float, private val cy: Float) :
        View(context) {
        var radius = 0f
            set(value) {
                field = value
                invalidate()
            }
        // A soft edge: the old screen fades away over the last stretch of the circle
        private val clear = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
        }
        private val feather = 56f * context.resources.displayMetrics.density

        init {
            isClickable = true   // taps wait until the animation is over
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        fun farthestCorner(w: Int, h: Int): Float {
            fun d(px: Float, py: Float) = Math.hypot((cx - px).toDouble(), (cy - py).toDouble()).toFloat()
            return maxOf(d(0f, 0f), d(w.toFloat(), 0f), d(0f, h.toFloat()), d(w.toFloat(), h.toFloat()))
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawBitmap(old, 0f, 0f, null)
            val r = radius + feather * 0.5f
            if (r > 1f) {
                val inner = ((r - feather) / r).coerceIn(0f, 0.99f)
                clear.shader = android.graphics.RadialGradient(
                    cx, cy, r, intArrayOf(-0x1000000, -0x1000000, 0), floatArrayOf(0f, inner, 1f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, r, clear)
            }
        }
    }
}