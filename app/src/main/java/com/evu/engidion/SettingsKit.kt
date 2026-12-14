package com.evu.engidion

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors

/** Each child rises and fades in, one after another. */
fun animateStagger(container: ViewGroup, rise: Int = 22) {
    val d = container.resources.displayMetrics.density
    for (i in 0 until container.childCount) {
        val child = container.getChildAt(i)
        child.alpha = 0f
        child.translationY = rise * d
        child.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(320)
            .setInterpolator(DecelerateInterpolator()).start()
    }
}

/** Builds a settings-style page: a big title, then grouped cards of rows. */
class SettingsPage(private val activity: AppCompatActivity, private val title: String) {
    private val d = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private fun color(attr: Int, fallback: Int) = MaterialColors.getColor(activity, attr, fallback)
    private val ink get() = color(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted get() = color(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val panel get() = color(com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
    private val accent get() = color(androidx.appcompat.R.attr.colorPrimary, Color.GREEN)
    private val gap get() = color(com.google.android.material.R.attr.colorSurface, Color.BLACK)

    val column = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), 0, dp(16), dp(28))
    }
    private var pending = mutableListOf<View>()

    fun show() {
        activity.setContentView(ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
            addView(column)
            padForSystemBars()
        })
    }

    fun begin() {
        column.removeAllViews()
        column.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(10))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ink)
                scaleType = ImageView.ScaleType.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(panel) }
                setOnClickListener { activity.finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(TextView(context).apply {
                text = title; textSize = 32f; setTextColor(ink)
                setPadding(0, dp(16), 0, dp(4))
            })
        })
    }

    fun section(name: String) {
        column.addView(TextView(activity).apply {
            text = name.uppercase(); textSize = 12f; setTextColor(muted)
            typeface = android.graphics.Typeface.DEFAULT_BOLD; letterSpacing = 0.05f
            setPadding(dp(8), dp(14), 0, dp(8))
        })
    }

    fun row(title: String, detail: String?, trailing: View?, leading: View? = null, onClick: () -> Unit): View = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(15), dp(16), dp(15))
        minimumHeight = dp(58)
        background = RippleDrawable(ColorStateList.valueOf((accent and 0x00FFFFFF) or 0x22000000), null, ColorDrawable(Color.WHITE))
        isClickable = true
        isFocusable = true
        if (leading != null) addView(leading)
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = title; textSize = 17f; setTextColor(ink) })
            if (!detail.isNullOrEmpty()) addView(TextView(context).apply { text = detail; textSize = 13.5f; setTextColor(muted) })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) addView(trailing)
        setOnClickListener { onClick() }
    }

    fun chevron(): View = ImageView(activity).apply {
        setImageDrawable(LineIcon(Icons.DOWN, muted)); rotation = -90f
        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
    }

    fun switch(on: Boolean): View = com.google.android.material.materialswitch.MaterialSwitch(activity).apply {
        isChecked = on; isClickable = false
    }

    /** Rows of one group in a single rounded card. */
    fun card(vararg rows: View) {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(panel) }
            clipToOutline = true
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) box.addView(View(activity).apply { setBackgroundColor(gap) }, LinearLayout.LayoutParams(-1, dp(2)))
            box.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        column.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
    }
}