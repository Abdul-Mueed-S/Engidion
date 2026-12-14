package com.evu.engidion

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors

/** One line inside a dashboard card. [hot] lines are due within 24 hours (or late) and stand out. */
class DashLine(val text: String, val trailing: String = "", val hot: Boolean = false)

object Dash {
    const val DAY = 24L * 3600 * 1000
    const val HOT = 0xFFE5624B.toInt()

    /** True when [due] is already past or less than 24 hours away. */
    fun isHot(due: Long, now: Long = System.currentTimeMillis()) = due - now < DAY

    /** "Overdue", "In 3 h", "Tomorrow" or a date, for a due time. */
    fun label(due: Long, now: Long = System.currentTimeMillis()): String {
        val diff = due - now
        return when {
            diff < 0 -> "Overdue"
            diff < 60 * 60_000L -> "In ${maxOf(1, diff / 60_000)} min"
            diff < DAY -> "In ${diff / (60 * 60_000L)} h"
            diff < 2 * DAY -> "Tomorrow"
            else -> android.text.format.DateFormat.format("EEE, d MMM", due).toString()
        }
    }

    fun line(t: Task, now: Long = System.currentTimeMillis()) =
        DashLine(t.title, label(t.nextDue(), now), isHot(t.nextDue(), now))
}

/**
 * Lays out cards of a dashboard: one column on a phone, two when the screen is wide
 * (a tablet or a phone turned sideways).
 */
class DashBoard(private val activity: AppCompatActivity) {
    private val box: LinearLayout
    private val cards = mutableListOf<Pair<View, Boolean>>()
    private val dp = activity.resources.displayMetrics.density

    init {
        activity.setContentView(R.layout.activity_dashboard)
        activity.findViewById<View>(R.id.root).padForSystemBars(1100)
        box = activity.findViewById(R.id.dash)
    }

    private fun px(v: Int) = (v * dp).toInt()

    private fun color(attr: Int, fallback: Int) = MaterialColors.getColor(activity, attr, fallback)

    fun clear() {
        box.removeAllViews()
        cards.clear()
    }

    /**
     * A card with a title, a big figure and up to [max] lines.
     * A card with hot lines gets a warm outline. [wide] cards take the full width.
     */
    fun card(
        title: String, big: String, lines: List<DashLine>, empty: String,
        wide: Boolean = false, max: Int = 4, onClick: (() -> Unit)? = null
    ) {
        val ink = color(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val muted = color(com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val hotCount = lines.count { it.hot }

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_rounded)
            setPadding(px(16), px(14), px(16), px(14))
            if (onClick != null) setOnClickListener { onClick() }
        }
        val head = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(activity).apply {
            text = title
            textSize = 13f
            setTextColor(muted)
            typeface = Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (hotCount > 0) {
            head.addView(TextView(activity).apply {
                text = "$hotCount within 24 h"
                textSize = 11f
                setTextColor(Dash.HOT)
                setPadding(0, 0, px(10), 0)
            })
        }
        head.addView(TextView(activity).apply {
            text = big
            textSize = 26f
            setTextColor(ink)
            typeface = Typeface.create("serif", Typeface.NORMAL)
        })
        card.addView(head)

        if (lines.isEmpty()) {
            card.addView(TextView(activity).apply {
                text = empty
                textSize = 13f
                setTextColor(muted)
                setPadding(0, px(4), 0, 0)
            })
        } else {
            lines.take(max).forEach { line ->
                val row = LinearLayout(activity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(8), px(6), px(8), px(6))
                    if (line.hot) setBackgroundColor((Dash.HOT and 0x00FFFFFF) or 0x26000000)
                }
                row.addView(TextView(activity).apply {
                    text = line.text
                    textSize = 14f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(if (line.hot) Dash.HOT else ink)
                    if (line.hot) typeface = Typeface.DEFAULT_BOLD
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                if (line.trailing.isNotEmpty()) {
                    row.addView(TextView(activity).apply {
                        text = line.trailing
                        textSize = 12f
                        setTextColor(if (line.hot) Dash.HOT else muted)
                        setPadding(px(8), 0, 0, 0)
                    })
                }
                card.addView(row, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = px(4) })
            }
            if (lines.size > max) {
                card.addView(TextView(activity).apply {
                    text = "+ ${lines.size - max} more"
                    textSize = 12f
                    setTextColor(muted)
                    setPadding(px(8), px(6), 0, 0)
                })
            }
        }
        cards.add(card to wide)
    }

    /** Adds a card the caller built itself. */
    fun custom(view: View, wide: Boolean = false) {
        cards.add(view to wide)
    }

    /** Puts the cards on the screen; call after the last [card]. */
    fun show() {
        val columns = if (activity.resources.configuration.screenWidthDp >= 600) 2 else 1
        var row: LinearLayout? = null
        fun add(view: View, weight: Float) {
            (view.parent as? ViewGroup)?.removeView(view)
            val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight)
                .apply { setMargins(px(5), px(5), px(5), px(5)) }
            row!!.addView(view, params)
        }
        fun newRow() {
            row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            box.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        var used = 0
        cards.forEach { (view, wide) ->
            if (wide || columns == 1) {
                newRow()
                add(view, 1f)
                used = 0
                row = null
            } else {
                if (row == null || used == columns) {
                    newRow()
                    used = 0
                }
                add(view, 1f)
                used++
            }
        }
        // A lone card in the last row keeps half the width instead of stretching
        if (columns == 2 && used == 1) {
            row?.addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f).apply {
                setMargins(px(5), 0, px(5), 0)
            })
        }
    }
}