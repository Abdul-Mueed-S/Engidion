package com.evu.engidion

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

private fun Context.px(value: Int) = (value * resources.displayMetrics.density).toInt()

/** The colours a subject can be given. */
object Look {
    val COLORS = intArrayOf(
        0xFFC96442.toInt(), 0xFFC79A2E.toInt(), 0xFF7A8B3C.toInt(), 0xFF3F8F6B.toInt(),
        0xFF2F8F9D.toInt(), 0xFF4A78C2.toInt(), 0xFF6A5ACD.toInt(), 0xFF9A58B5.toInt(),
        0xFFC65B8A.toInt(), 0xFF7C7C7C.toInt()
    )
}

/** How the home screen draws its cards. Kept per device. */
object HomeLayout {
    val MODES = listOf("List", "Grid", "Compact")

    private fun prefs(c: Context) = c.getSharedPreferences("layout", Context.MODE_PRIVATE)

    fun mode(c: Context): String =
        prefs(c).getString("mode", "List")?.takeIf { it in MODES } ?: "List"

    fun setMode(c: Context, mode: String) = prefs(c).edit().putString("mode", mode).apply()

    fun flag(c: Context, key: String, default: Boolean) = prefs(c).getBoolean(key, default)

    fun setFlag(c: Context, key: String, value: Boolean) =
        prefs(c).edit().putBoolean(key, value).apply()
}

/** Lets the user choose a colour and an icon for one or more subjects. */
fun Context.pickLook(subjects: List<Subject>, onDone: () -> Unit) {
    val first = subjects.first()
    var color = first.color
    var icon = first.icon
    val muted = MaterialColors.getColor(
        this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY
    )
    val ink = MaterialColors.getColor(
        this, com.google.android.material.R.attr.colorOnSurface, Color.GRAY
    )
    val soft = MaterialColors.getColor(
        this, com.google.android.material.R.attr.colorSurfaceContainerHighest, Color.LTGRAY
    )

    fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setTextColor(muted)
        setPadding(0, px(10), 0, px(4))
    }

    fun grid(): GridLayout = GridLayout(this).apply { columnCount = 5 }

    fun cell(view: View) = view.apply {
        layoutParams = GridLayout.LayoutParams().apply {
            width = px(44)
            height = px(44)
            setMargins(px(4), px(4), px(4), px(4))
        }
    }

    val repaint = mutableListOf<() -> Unit>()

    val colours = grid()
    (listOf(0) + Look.COLORS.toList()).forEach { value ->
        val view = ImageView(this)
        view.setPadding(px(11), px(11), px(11), px(11))
        if (value == 0) view.setImageDrawable(LineIcon(Icons.CLOSE, muted))
        repaint.add {
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (value == 0) Color.TRANSPARENT else value)
                setStroke(
                    px(if (color == value) 3 else 1),
                    if (color == value) ink else muted
                )
            }
        }
        view.setOnClickListener {
            color = value
            repaint.forEach { it() }
        }
        colours.addView(cell(view))
    }

    val icons = grid()
    (listOf("" to "") + Icons.SUBJECT.toList()).forEach { (name, path) ->
        val view: View = if (name.isEmpty()) {
            TextView(this).apply {
                text = "Aa"
                gravity = Gravity.CENTER
                setTextColor(ink)
            }
        } else {
            ImageView(this).apply {
                setPadding(px(10), px(10), px(10), px(10))
                setImageDrawable(LineIcon(path, ink))
            }
        }
        repaint.add {
            view.background = GradientDrawable().apply {
                cornerRadius = px(12).toFloat()
                setColor(if (icon == name) soft else Color.TRANSPARENT)
            }
        }
        view.setOnClickListener {
            icon = name
            repaint.forEach { it() }
        }
        icons.addView(cell(view))
    }
    repaint.forEach { it() }

    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(20), 0, px(20), 0)
        addView(label("Colour"))
        addView(colours)
        addView(label("Icon (empty shows initials)"))
        addView(icons)
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(if (subjects.size == 1) first.name else "${subjects.size} subjects")
        .setView(android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(column) })
        .setPositiveButton("Save") { _, _ ->
            val db = Db.get(this)
            subjects.forEach {
                db.setColor(it.id, color)
                db.setIcon(it.id, icon)
            }
            onDone()
        }
        .setNegativeButton("Cancel", null)
        .show()
}