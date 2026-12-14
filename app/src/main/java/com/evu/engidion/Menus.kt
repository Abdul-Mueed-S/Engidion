package com.evu.engidion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors

/**
 * Line icons drawn on a 24 x 24 grid.
 * M x y = move, L x y = line, Z = close, O x y r = circle.
 */
object Icons {
    const val EDIT = "M 5 19 L 5 15.5 L 15.5 5 L 19 8.500 L 8.500 19 Z M 13.500 7 L 17 10.500"
    const val DELETE = "M 5 7 L 19 7 M 9.500 7 L 9.500 4.500 L 14.500 4.500 L 14.500 7 M 6.500 7 L 7.500 19.500 L 16.500 19.500 L 17.500 7"
    const val SHARE = "M 12 15 L 12 4 M 8 8 L 12 4 L 16 8 M 5 13 L 5 20 L 19 20 L 19 13"
    const val FOLDER = "M 3.500 6 L 9.500 6 L 11.500 8.500 L 20.500 8.500 L 20.500 18.500 L 3.500 18.500 Z"
    const val CAP = "M 12 5 L 22 9.500 L 12 14 L 2 9.500 Z M 6.500 11.500 L 6.500 16.500 L 12 19 L 17.500 16.500 L 17.500 11.500"
    const val HOME = "M 4 11 L 12 4.500 L 20 11 M 6 9.500 L 6 19.500 L 18 19.500 L 18 9.500"
    const val IMP = "M 7 4 L 17 4 L 17 20 L 12 16 L 7 20 Z"
    const val UNMARK = "M 7 4 L 17 4 L 17 20 L 12 16 L 7 20 Z M 4 4 L 20 20"
    const val DONE = "O 12 12 8.500 M 8 12 L 11 15 L 16 9.500"
    const val NOT_DONE = "O 12 12 8.500"
    const val ABSENT = "O 12 12 8.500 M 9 9 L 15 15 M 15 9 L 9 15"
    const val CHECK = "M 5 12.500 L 10 17.500 L 19 7"
    const val CLOSE = "M 6 6 L 18 18 M 18 6 L 6 18"
    const val PLUS = "M 12 5 L 12 19 M 5 12 L 19 12"
    const val UNDO = "M 9 5 L 4.500 9.500 L 9 14 M 4.500 9.500 L 15 9.500 L 19 13 L 19 16 L 15 19 L 10 19"
    const val SELECT_ALL = "M 4 4 L 20 4 L 20 20 L 4 20 Z M 8 12 L 11 15 L 16 9"
    const val SCAN = "M 4 8 L 4 4 L 8 4 M 16 4 L 20 4 L 20 8 M 20 16 L 20 20 L 16 20 M 8 20 L 4 20 L 4 16 M 7 12 L 17 12"
    const val FILE = "M 6 3.500 L 14 3.500 L 18 7.500 L 18 20.500 L 6 20.500 Z M 14 3.500 L 14 7.500 L 18 7.500"
    const val CAMERA = "M 3.500 8 L 8 8 L 9.500 5.500 L 14.500 5.500 L 16 8 L 20.500 8 L 20.500 19 L 3.500 19 Z O 12 13.200 3.200"
    const val LINK = "M 10 8 L 7 8 L 4 12 L 7 16 L 10 16 M 14 8 L 17 8 L 20 12 L 17 16 L 14 16 M 9 12 L 15 12"
    const val NOTE = "M 5 4 L 19 4 L 19 20 L 5 20 Z M 8 9 L 16 9 M 8 12.500 L 16 12.500 M 8 16 L 13 16"
    const val SORT = "M 5 7 L 19 7 M 7 12 L 17 12 M 10 17 L 14 17"
    const val TASKS = "M 4 7 L 5.500 8.500 L 8.500 5.500 M 4 16 L 5.500 17.500 L 8.500 14.500 M 11.500 7.500 L 20 7.500 M 11.500 16.500 L 20 16.500"
    const val ATTENDANCE = "M 4.500 5.500 L 19.500 5.500 L 19.500 20 L 4.500 20 Z M 4.500 10 L 19.500 10 M 8.500 3.500 L 8.500 7 M 15.500 3.500 L 15.500 7 M 8.500 15 L 11 17 L 15.500 13"
    const val MOVE_IN = "M 12 4 L 12 15 M 8 11 L 12 15 L 16 11 M 5 15 L 5 20 L 19 20 L 19 15"
    const val SETTINGS = "M 4 7 L 12 7 M 18 7 L 20 7 O 15 7 2.500 M 4 17 L 6 17 M 12 17 L 20 17 O 9 17 2.500"
    const val CALC = "M 6 3.500 L 18 3.500 L 18 20.500 L 6 20.500 Z M 8.500 6 L 15.500 6 L 15.500 9 L 8.500 9 Z M 9 12.500 L 9.300 12.500 M 12 12.500 L 12.300 12.500 M 15 12.500 L 15.300 12.500 M 9 15.500 L 9.300 15.500 M 12 15.500 L 12.300 15.500 M 15 15.500 L 15.300 15.500 M 9 18 L 9.300 18 M 12 18 L 12.300 18 M 15 18 L 15.300 18"
    const val SPARK = "M 12 3.500 L 13.800 10.200 L 20.500 12 L 13.800 13.800 L 12 20.500 L 10.200 13.800 L 3.500 12 L 10.200 10.200 Z"
    const val DOWN = "M 7 10 L 12 15 L 17 10"
    const val UP = "M 7 14 L 12 9 L 17 14"
    const val DOT = "F O 12 12 8"
    const val THEME = "O 12 12 8.500 M 12 3.500 L 12 20.500"
    const val BOOK = "M 5 4.500 L 18 4.500 L 18 19.500 L 5 19.500 Z M 8.500 4.500 L 8.500 19.500 M 11 9 L 15 9"
    const val FLASK = "M 9.500 4 L 14.500 4 M 10.500 4 L 10.500 10 L 5.500 19 L 18.500 19 L 13.500 10 L 13.500 4"
    const val BOLT = "M 13 3.500 L 6 13.500 L 11.500 13.500 L 10.500 20.500 L 18 10 L 12.500 10 Z"
    const val CHIP = "M 7 7 L 17 7 L 17 17 L 7 17 Z M 10 3.500 L 10 7 M 14 3.500 L 14 7 M 10 17 L 10 20.500 M 14 17 L 14 20.500 M 3.500 10 L 7 10 M 3.500 14 L 7 14 M 17 10 L 20.500 10 M 17 14 L 20.500 14"
    const val CODE = "M 8.500 7 L 3.500 12 L 8.500 17 M 15.500 7 L 20.500 12 L 15.500 17 M 13.500 5 L 10.500 19"
    const val SIGMA = "M 17.500 5 L 6.500 5 L 12 12 L 6.500 19 L 17.500 19"
    const val GLOBE = "O 12 12 8.500 M 3.500 12 L 20.500 12 M 12 3.500 L 8 12 L 12 20.500 M 12 3.500 L 16 12 L 12 20.500"
    const val WAVE = "M 3 12 L 6 12 L 8 6 L 11 18 L 14 6 L 16 12 L 21 12"
    const val CLOCK = "O 12 12 8.500 M 12 7.500 L 12 12 L 15.500 14"
    const val SEARCH = "O 10.500 10.500 6 M 15 15 L 20 20"
    const val TODAY = "M 4.500 5.500 L 19.500 5.500 L 19.500 20 L 4.500 20 Z M 4.500 10 L 19.500 10 M 8.500 3.500 L 8.500 7 M 15.500 3.500 L 15.500 7 O 12 15 1.500"
    const val GRID = "M 4.500 4.500 L 10.500 4.500 L 10.500 10.500 L 4.500 10.500 Z M 13.500 4.500 L 19.500 4.500 L 19.500 10.500 L 13.500 10.500 Z M 4.500 13.500 L 10.500 13.500 L 10.500 19.500 L 4.500 19.500 Z M 13.500 13.500 L 19.500 13.500 L 19.500 19.500 L 13.500 19.500 Z"
    const val LIST = "M 8 7 L 20 7 M 8 12 L 20 12 M 8 17 L 20 17 M 4 7 L 4.500 7 M 4 12 L 4.500 12 M 4 17 L 4.500 17"
    const val COPY = "M 8.500 8.500 L 19.500 8.500 L 19.500 19.500 L 8.500 19.500 Z M 5 15.500 L 5 4.500 L 15.500 4.500"
    const val TIMER = "O 12 13 7.500 M 12 13 L 12 9 M 9.500 3.500 L 14.500 3.500"
    const val CALENDAR = "M 4.500 5.500 L 19.500 5.500 L 19.500 20 L 4.500 20 Z M 4.500 10 L 19.500 10 M 8.500 3.500 L 8.500 7 M 15.500 3.500 L 15.500 7 M 8 14 L 8.500 14 M 12 14 L 12.500 14 M 16 14 L 16.500 14"
    const val PALETTE = "O 12 12 8.500 O 8.500 11 1 O 12 8 1 O 15.500 11 1"

    /** Icons a subject can wear instead of its initials. */
    val SUBJECT = linkedMapOf(
        "Book" to BOOK, "Flask" to FLASK, "Bolt" to BOLT, "Chip" to CHIP, "Code" to CODE,
        "Sigma" to SIGMA, "Globe" to GLOBE, "Wave" to WAVE, "Folder" to FOLDER,
        "Cap" to CAP, "Note" to NOTE, "Clock" to CLOCK
    )

    /** The icon for a menu option, picked from its wording. */
    fun of(label: String): String = when {
        label.startsWith("Delete") || label.startsWith("Empty") -> DELETE
        label.startsWith("Merge") || label.startsWith("Pick pages") -> COPY
        label.startsWith("Replace") -> UNDO
        label.startsWith("Version") -> CLOCK
        label.startsWith("Restore") -> UNDO
        label.startsWith("Colour") -> PALETTE
        label.startsWith("Search") -> SEARCH
        label.startsWith("Today") -> TODAY
        label.startsWith("Timetable") || label.startsWith("Add class") -> CLOCK
        label.startsWith("Layout") -> GRID
        label.startsWith("Copy") -> COPY
        label.startsWith("Remove from") -> UNMARK
        label.startsWith("Remove") -> CLOSE
        label.startsWith("Edit") || label == "Rename" -> EDIT
        label.startsWith("Share") -> SHARE
        label.startsWith("Mark as IMP") -> IMP
        label.startsWith("Mark not") -> NOT_DONE
        label.contains("absent", true) -> ABSENT
        label.startsWith("Mark") -> DONE
        label.startsWith("Move to semester") -> CAP
        label.startsWith("Move") -> FOLDER
        label.startsWith("Add to home") -> HOME
        label.startsWith("Select") -> SELECT_ALL
        label.startsWith("Cancel") -> CLOSE
        label.startsWith("Undo") -> UNDO
        label.startsWith("Scan") -> SCAN
        label == "Files" -> FILE
        label.startsWith("Take photo") -> CAMERA
        label.startsWith("Link") -> LINK
        else -> NOTE
    }
}

class LineIcon(raw: String, color: Int) : Drawable() {

    private val filled = raw.startsWith("F ")
    private val data = raw.removePrefix("F ")

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = if (filled) Paint.Style.FILL else Paint.Style.STROKE
        strokeWidth = 1.7f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }

    private val path = Path().apply {
        val parts = data.split(" ")
        var i = 0
        fun next() = parts[i++].toFloat()
        while (i < parts.size) {
            when (parts[i++]) {
                "M" -> moveTo(next(), next())
                "L" -> lineTo(next(), next())
                "O" -> addCircle(next(), next(), next(), Path.Direction.CW)
                "Z" -> close()
            }
        }
    }

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

private fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

private fun Context.onSurface() =
    MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.GRAY)

private fun Context.muted() = MaterialColors.getColor(
    this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY
)

/** One flat row with an icon, used by the bottom menus and the sidebar. */
fun Context.iconRow(
    icon: String,
    label: String,
    selected: Boolean = false,
    end: String? = null,
    tint: Int? = null,
    iconTint: Int? = null,
    indent: Int = 0,
    onClick: () -> Unit
): View {
    val color = tint ?: onSurface()
    fun image(data: String, size: Int) = ImageView(this).apply {
        setImageDrawable(LineIcon(data, iconTint ?: color))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(50)
        setPadding(dp(14 + indent), dp(8), dp(14), dp(8))
        isClickable = true
        isFocusable = true
        if (selected) {
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(
                    MaterialColors.getColor(
                        this@iconRow,
                        com.google.android.material.R.attr.colorSurfaceContainerHighest,
                        Color.TRANSPARENT
                    )
                )
            }
        }
        val ripple = android.util.TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        foreground = getDrawable(ripple.resourceId)
        setOnClickListener { onClick() }
    }
    row.addView(image(icon, 22))
    row.addView(TextView(this).apply {
        text = label
        textSize = 16f
        setTextColor(color)
        setPadding(dp(16), 0, dp(8), 0)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
    if (end != null) row.addView(image(end, 20))
    return row
}

fun Context.sectionLabel(text: String, open: Boolean? = null, onToggle: (() -> Unit)? = null): TextView = TextView(this).apply {
    this.text = if (open == null) text else if (open) "$text   ▾" else "$text   ▸"
    textSize = 13f
    setTextColor(muted())
    setPadding(dp(14), dp(18), dp(14), dp(6))
    if (onToggle != null) {
        isClickable = true
        isFocusable = true
        setOnClickListener { onToggle() }
    }
}

/**
 * A menu that slides up from the bottom.
 *
 * @param current the option that gets a tick
 * @param icon overrides the icon chosen from the wording, for the user's own names
 */
fun Context.menuSheet(
    title: String?,
    items: List<Pair<String, () -> Unit>>,
    current: String? = null,
    icon: ((index: Int) -> String)? = null,
    iconTint: ((index: Int) -> Int?)? = null,
    onCancel: () -> Unit = {},
    onClosed: () -> Unit = {}
) {
    val dialog = BottomSheetDialog(this)
    val error = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError, Color.RED)
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), 0, dp(10), dp(12))
    }

    // Small handle at the top of the sheet
    column.addView(View(this).apply {
        background = GradientDrawable().apply {
            cornerRadius = dp(2).toFloat()
            setColor(muted())
        }
        alpha = 0.5f
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(10)
            bottomMargin = dp(8)
        }
    })
    if (title != null) {
        column.addView(TextView(this).apply {
            text = title
            textSize = 20f
            typeface = android.graphics.Typeface.SERIF
            maxLines = 2
            setTextColor(onSurface())
            setPadding(dp(14), dp(6), dp(14), dp(10))
        })
    }
    items.forEachIndexed { index, (label, action) ->
        // A label starting with § is a small heading, not a choice
        if (label.startsWith("§")) {
            column.addView(sectionLabel(label.drop(1)))
            return@forEachIndexed
        }
        val data = icon?.invoke(index) ?: Icons.of(label)
        val danger = icon == null && (label.startsWith("Delete") || label == "Remove category")
        column.addView(
            iconRow(
                data, label,
                end = if (label == current) Icons.CHECK else null,
                tint = if (danger) error else null,
                iconTint = iconTint?.invoke(index)
            ) {
                dialog.dismiss()
                action()
            }
        )
    }

    dialog.setContentView(NestedScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(column) })
    dialog.setOnCancelListener { onCancel() }
    dialog.setOnDismissListener { onClosed() }
    dialog.setOnShowListener {
        val sheet = column.parent.parent as View
        sheet.background = GradientDrawable().apply {
            val r = dp(22).toFloat()
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(
                MaterialColors.getColor(
                    this@menuSheet,
                    com.google.android.material.R.attr.colorSurfaceContainer,
                    Color.DKGRAY
                )
            )
        }
    }
    dialog.behavior.skipCollapsed = true
    dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    dialog.show()
}