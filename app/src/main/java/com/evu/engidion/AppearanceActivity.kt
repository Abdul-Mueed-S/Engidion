package com.evu.engidion

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors

/** A tiny picture of a screen: light, dark, or half and half. */
private class ModeThumb(context: android.content.Context, val kind: Int, val accent: Int) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var chosen = false

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val h = height.toFloat()
        val r = 10 * d
        val clip = Path().apply { addRoundRect(RectF(3 * d, 3 * d, w - 3 * d, h - 3 * d), r, r, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        fun screen(bg: Int, line: Int) {
            paint.style = Paint.Style.FILL
            paint.color = bg
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.color = line
            paint.strokeWidth = 2 * d
            canvas.drawLine(w * 0.2f, h * 0.30f, w * 0.62f, h * 0.30f, paint)
            canvas.drawLine(w * 0.2f, h * 0.45f, w * 0.45f, h * 0.45f, paint)
            paint.color = accent
            canvas.drawCircle(w * 0.78f, h * 0.72f, 4 * d, paint)
        }
        when (kind) {
            0 -> screen(Color.parseColor("#F6F4EE"), Color.parseColor("#8A8780"))
            1 -> screen(Color.parseColor("#1F1F1F"), Color.parseColor("#9A9893"))
            else -> {
                screen(Color.parseColor("#F6F4EE"), Color.parseColor("#8A8780"))
                canvas.save()
                canvas.clipPath(Path().apply { moveTo(w, 0f); lineTo(w, h); lineTo(0f, h); close() })
                screen(Color.parseColor("#1F1F1F"), Color.parseColor("#9A9893"))
                canvas.restore()
            }
        }
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (chosen) 3 * d else 1 * d
        paint.color = if (chosen) accent else Color.parseColor("#44888888")
        canvas.drawRoundRect(RectF(3 * d, 3 * d, w - 3 * d, h - 3 * d), r, r, paint)
    }
}

/** Colour mode, text and shape in one calm list. Every change grows from where you tapped. */
class AppearanceActivity : AppCompatActivity() {

    private var touchX = 0f
    private var touchY = 0f
    private lateinit var column: LinearLayout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun color(attr: Int, fallback: Int) = MaterialColors.getColor(this, attr, fallback)
    private val ink get() = color(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted get() = color(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val panel get() = color(com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
    private val accent get() = color(androidx.appcompat.R.attr.colorPrimary, Color.GREEN)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(column)
            padForSystemBars()
        })
        build()
        if (savedInstanceState == null) animateStagger(column)
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.action == android.view.MotionEvent.ACTION_DOWN) {
            touchX = event.rawX
            touchY = event.rawY
        }
        return super.dispatchTouchEvent(event)
    }

    private fun change(key: String, value: String?) {
        Reveal.capture(this, touchX, touchY)
        AppPrefs.set(this, key, value)
        recreate()
    }

    private fun card(vararg rows: View): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(panel) }
            clipToOutline = true
        }
        rows.forEachIndexed { i, row ->
            if (i > 0) box.addView(View(this).apply { setBackgroundColor(color(com.google.android.material.R.attr.colorSurface, Color.BLACK)) },
                LinearLayout.LayoutParams(-1, dp(2)))
            box.addView(row, LinearLayout.LayoutParams(-1, -2))
        }
        column.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        return box
    }

    private fun row(title: String, value: String?, trailing: View? = null, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(16), dp(16), dp(16))
            minimumHeight = dp(58)
            background = RippleDrawable(ColorStateList.valueOf((accent and 0x00FFFFFF) or 0x22000000), null, ColorDrawable0())
            isClickable = true
            isFocusable = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply { text = title; textSize = 17f; setTextColor(ink) })
                if (value != null) addView(TextView(context).apply { text = value; textSize = 14f; setTextColor(muted) })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (trailing != null) addView(trailing)
            setOnClickListener { onClick() }
        }

    private fun ColorDrawable0() = android.graphics.drawable.ColorDrawable(Color.WHITE)

    private fun build() {
        column.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(12))
        }
        header.addView(FrameLayout(this).apply {
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ink)
                scaleType = ImageView.ScaleType.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(panel) }
                setOnClickListener { finish() }
            }, FrameLayout.LayoutParams(dp(48), dp(48)))
        })
        header.addView(TextView(this).apply {
            text = "Appearance"
            textSize = 32f
            setTextColor(ink)
            setPadding(0, dp(18), 0, dp(6))
        })
        column.addView(header)

        // Colour mode with three little pictures
        val mode = AppPrefs.mode(this)
        val currentLight = AppPrefs.THEMES[AppPrefs.themeName(this)]?.light ?: false
        val selected = when {
            mode != "off" -> 2
            currentLight -> 0
            else -> 1
        }
        val thumbs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(0, 1, 2).forEach { kind ->
            thumbs.addView(ModeThumb(this, kind, accent).apply {
                this.chosen = kind == selected
                contentDescription = listOf("Light", "Dark", "Auto")[kind]
                setOnClickListener {
                    when (kind) {
                        0 -> { AppPrefs.set(this@AppearanceActivity, "theme", AppPrefs.autoChoice(this@AppearanceActivity, true)); change("auto", "off") }
                        1 -> { AppPrefs.set(this@AppearanceActivity, "theme", AppPrefs.autoChoice(this@AppearanceActivity, false)); change("auto", "off") }
                        else -> change("auto", if (mode == "off") "on" else mode)
                    }
                }
            }, LinearLayout.LayoutParams(dp(64), dp(48)).apply { marginStart = dp(2) })
        }
        val colourRow = row("Color mode", null, thumbs) {}
        colourRow.isClickable = false
        val modeRows = mutableListOf<View>(colourRow)
        if (mode != "off") {
            modeRows.add(row("Auto follows", if (mode == "schedule") "A schedule you set" else "Your phone's light / dark setting") {
                menuSheet("Auto follows", listOf<Pair<String, () -> Unit>>(
                    "Your phone's light / dark setting" to { change("auto", "on") },
                    "A schedule I set" to { change("auto", "schedule") }
                ))
            })
            if (mode == "schedule") {
                modeRows.add(row("Dark from", minutesLabel(AppPrefs.darkFrom(this))) { time("Dark from", "dark_from", AppPrefs.darkFrom(this)) })
                modeRows.add(row("Light from", minutesLabel(AppPrefs.lightFrom(this))) { time("Light from", "light_from", AppPrefs.lightFrom(this)) })
            }
        }
        card(*modeRows.toTypedArray())

        card(
            row("Theme and colours", AppPrefs.themeName(this)) { startActivity(Intent(this, ThemesActivity::class.java)) }
        )

        val compact = AppPrefs.get(this, "compact", "off") == "on"
        val switch = com.google.android.material.materialswitch.MaterialSwitch(this).apply { isChecked = compact; isClickable = false }
        card(
            row("Text size", AppPrefs.get(this, "text_size", "Normal")) { pick("Text size", AppPrefs.TEXT_SIZES.keys.toList(), "text_size") },
            row("Corner style", AppPrefs.get(this, "corners", "Soft")) { pick("Corner style", AppPrefs.CORNERS, "corners") },
            row("Compact cards", if (compact) "On" else "Off", switch) { change("compact", if (compact) "off" else "on") }
        )
    }

    private fun time(title: String, key: String, minutes: Int) {
        android.app.TimePickerDialog(this, { _, h, m -> change(key, "${h * 60 + m}") }, minutes / 60, minutes % 60, true)
            .apply { setTitle(title) }.show()
    }

    private fun pick(title: String, options: List<String>, key: String) {
        menuSheet(title, options.map { option -> option to { change(key, option) } },
            current = AppPrefs.get(this, key, ""), icon = { Icons.THEME })
    }
}