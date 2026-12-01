package com.evu.engidion

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

enum class Trailing { MORE, CHEVRON, CHECK, TEXT, SWITCH, NONE }

data class Row(
    val title: String,
    val subtitle: String,
    val badge: String,
    val path: String? = null,
    val mime: String = "",
    val trailing: Trailing = Trailing.MORE,
    val checked: Boolean = false,
    val dot: Int? = null,
    val grouped: Boolean = false,
    val section: String? = null,
    val label: String = "",
    val id: Long = 0L,
    val important: Boolean = false,
    val selected: Boolean = false
)

class RowAdapter(
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit
) : RecyclerView.Adapter<RowAdapter.Holder>() {

    private var rows = mutableListOf<Row>()

    /** When true, holding a card is handled by drag and drop instead. */
    var draggable = false

    /** What holding a card does, when it differs from the ⋯ button. */
    var onHold: ((Int) -> Unit)? = null

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val section: TextView = view.findViewById(R.id.section)
        val card: View = view.findViewById(R.id.card)
        val leading: View = view.findViewById(R.id.leading)
        val badge: TextView = view.findViewById(R.id.badge)
        val thumb: ImageView = view.findViewById(R.id.thumb)
        val dot: View = view.findViewById(R.id.dot)
        val title: TextView = view.findViewById(R.id.title)
        val subtitle: TextView = view.findViewById(R.id.subtitle)
        val trailing: TextView = view.findViewById(R.id.trailing)
        val toggle: MaterialSwitch = view.findViewById(R.id.toggle)
        val divider: View = view.findViewById(R.id.divider)
    }

    fun submit(newRows: List<Row>) {
        rows = newRows.toMutableList()
        notifyDataSetChanged()
    }

    fun ids(): List<Long> = rows.map { it.id }

    fun move(from: Int, to: Int) {
        if (from !in rows.indices || to !in rows.indices) return
        rows.add(to, rows.removeAt(from))
        notifyItemMoved(from, to)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false)
    )

    override fun getItemCount() = rows.size

    private fun View.showIf(show: Boolean) {
        visibility = if (show) View.VISIBLE else View.GONE
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.section.showIf(row.section != null)
        holder.section.text = row.section

        val next = rows.getOrNull(position + 1)
        val first = row.section != null || rows.getOrNull(position - 1)?.grouped != true
        val last = next == null || next.section != null || !next.grouped
        val corners = when {
            !row.grouped || (first && last) -> R.drawable.bg_rounded
            first -> R.drawable.bg_group_top
            last -> R.drawable.bg_group_bottom
            else -> R.drawable.bg_group_middle
        }
        holder.card.background = outlined(holder.card, corners, row)
        val gap = if (row.grouped) 0 else (5 * holder.card.resources.displayMetrics.density).toInt()
        (holder.card.layoutParams as ViewGroup.MarginLayoutParams).apply {
            topMargin = gap
            bottomMargin = gap
        }
        holder.divider.showIf(row.grouped && !last)

        holder.leading.showIf(row.badge.isNotEmpty())
        holder.badge.text = row.badge
        Thumbs.load(holder.thumb, row.path, row.mime)
        holder.dot.showIf(row.dot != null)
        row.dot?.let { color ->
            holder.dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke(1, Color.GRAY)
            }
        }

        holder.title.text = row.title
        holder.subtitle.showIf(row.subtitle.isNotEmpty())
        holder.subtitle.text = row.subtitle

        holder.toggle.showIf(row.trailing == Trailing.SWITCH)
        holder.toggle.isChecked = row.checked
        holder.trailing.showIf(row.trailing != Trailing.SWITCH && row.trailing != Trailing.NONE)
        holder.trailing.text = when (row.trailing) {
            Trailing.MORE -> if (row.selected) "✓" else "⋯"
            Trailing.CHEVRON -> "›"
            Trailing.CHECK -> "✓"
            Trailing.TEXT -> row.label
            else -> ""
        }
        holder.trailing.textSize = if (row.trailing == Trailing.TEXT) 14f else 22f
        if (row.trailing == Trailing.MORE) {
            holder.trailing.setOnClickListener { onLongClick(holder.bindingAdapterPosition) }
        } else {
            holder.trailing.setOnClickListener(null)
            holder.trailing.isClickable = false
        }

        holder.card.setOnClickListener { onClick(holder.bindingAdapterPosition) }
        if (draggable) {
            // Consumed so that releasing a held card does not also count as a tap
            holder.card.setOnLongClickListener { true }
        } else {
            holder.card.setOnLongClickListener {
                (onHold ?: onLongClick)(holder.bindingAdapterPosition)
                true
            }
        }
    }

    /** Important cards get a darker accent border, selected cards a bright one and a tint. */
    private fun outlined(card: View, shape: Int, row: Row): Drawable {
        val background = card.context.getDrawable(shape)!!.mutate()
        if (background !is GradientDrawable || !(row.important || row.selected)) return background
        val density = card.resources.displayMetrics.density
        val accent = MaterialColors.getColor(card, androidx.appcompat.R.attr.colorPrimary)
        if (row.selected) {
            val surface = MaterialColors.getColor(
                card, com.google.android.material.R.attr.colorSurfaceContainer
            )
            background.setColor(ColorUtils.blendARGB(surface, accent, 0.22f))
            background.setStroke((3 * density).toInt(), accent)
        } else {
            background.setStroke(
                (2 * density).toInt(), ColorUtils.blendARGB(accent, Color.BLACK, 0.25f)
            )
        }
        return background
    }
}

fun ChipGroup.show(
    labels: List<String>,
    selected: String,
    onHold: ((String) -> Unit)? = null,
    onPick: (String) -> Unit
) {
    removeAllViews()
    labels.forEach { label ->
        val chip = LayoutInflater.from(context).inflate(R.layout.chip_filter, this, false) as Chip
        chip.text = label
        chip.isChecked = label == selected
        chip.tag = label
        chip.setOnClickListener { onPick(label) }
        if (onHold != null && label != ALL_CHIP && label != NEW_CHIP) {
            chip.setOnLongClickListener {
                onHold(label)
                true
            }
        }
        addView(chip)
    }
}

private fun Context.padded(vararg views: View) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val pad = (20 * resources.displayMetrics.density).toInt()
    setPadding(pad, 0, pad, 0)
    views.forEach { addView(it) }
}

fun Context.askText(title: String, hint: String, initial: String = "", onOk: (String) -> Unit) {
    val input = EditText(this).apply {
        this.hint = hint
        setText(initial)
        setSingleLine()
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(padded(input))
        .setPositiveButton("Save") { _, _ ->
            val text = input.text.toString().trim()
            if (text.isNotEmpty()) onOk(text)
        }
        .setNegativeButton("Cancel", null)
        .show()
}

fun Context.subjectDialog(
    subject: Subject?,
    onCancel: () -> Unit = {},
    onSave: (name: String, category: String) -> Unit
) {
    val name = EditText(this).apply {
        hint = "Subject name"
        setText(subject?.name ?: "")
        setSingleLine()
    }
    // Only categories the user has made
    val categories = Db.get(this).allSubjects().map { it.category }
        .filter { it.isNotEmpty() }.distinct().sorted()
    val category = AutoCompleteTextView(this).apply {
        hint = "Category (optional)"
        inputType = InputType.TYPE_CLASS_TEXT
        threshold = 0
        setText(subject?.category ?: "")
        setAdapter(ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, categories))
        setOnClickListener { showDropDown() }
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(if (subject == null) "New subject" else "Edit subject")
        .setView(padded(name, category))
        .setPositiveButton("Save") { _, _ ->
            val text = name.text.toString().trim()
            if (text.isEmpty()) onCancel()
            else onSave(
                text,
                category.text.toString().trim().takeIf { it != ALL_CHIP && it != NEW_CHIP }.orEmpty()
            )
        }
        .setNegativeButton("Cancel") { _, _ -> onCancel() }
        .setOnCancelListener { onCancel() }
        .show()
}

fun Context.confirm(message: String, onYes: () -> Unit) {
    val dialog = MaterialAlertDialogBuilder(this)
        .setMessage(message)
        .setPositiveButton("Delete") { _, _ -> onYes() }
        .setNegativeButton("Cancel", null)
        .show()
    val error = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorError, Color.RED)
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
        backgroundTintList = ColorStateList.valueOf(error)
        setTextColor(if (ColorUtils.calculateLuminance(error) > 0.4) Color.BLACK else Color.WHITE)
    }
}

fun Context.toast(message: String) =
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

fun EditText.onTextChanged(action: () -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = action()
    })
}

fun View.padForSystemBars() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
        )
        view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
}