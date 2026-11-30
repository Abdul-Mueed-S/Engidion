package com.evu.engidion

import android.content.Context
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder

data class Row(
    val title: String,
    val subtitle: String,
    val badge: String,
    val path: String? = null,
    val mime: String = ""
)

class RowAdapter(
    private val onClick: (Int) -> Unit,
    private val onLongClick: (Int) -> Unit
) : RecyclerView.Adapter<RowAdapter.Holder>() {

    private var rows: List<Row> = emptyList()

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.title)
        val subtitle: TextView = view.findViewById(R.id.subtitle)
        val badge: TextView = view.findViewById(R.id.badge)
        val thumb: ImageView = view.findViewById(R.id.thumb)
    }

    fun submit(newRows: List<Row>) {
        rows = newRows
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false)
    )

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.title.text = row.title
        holder.subtitle.text = row.subtitle
        holder.badge.text = row.badge
        Thumbs.load(holder.thumb, row.path, row.mime)
        holder.itemView.setOnClickListener { onClick(holder.bindingAdapterPosition) }
        holder.itemView.setOnLongClickListener {
            onLongClick(holder.bindingAdapterPosition)
            true
        }
    }
}

fun ChipGroup.show(labels: List<String>, selected: String, onPick: (String) -> Unit) {
    removeAllViews()
    labels.forEach { label ->
        val chip = LayoutInflater.from(context).inflate(R.layout.chip_filter, this, false) as Chip
        chip.text = label
        chip.isChecked = label == selected
        chip.setOnClickListener { onPick(label) }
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
    val categories = (listOf("Core", "Lab", "Elective", "General") +
            Db.get(this).subjects().map { it.category }).distinct()
    val category = AutoCompleteTextView(this).apply {
        hint = "Category (pick or type)"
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
            else onSave(text, category.text.toString().trim().ifEmpty { "General" })
        }
        .setNegativeButton("Cancel") { _, _ -> onCancel() }
        .setOnCancelListener { onCancel() }
        .show()
}

fun Context.confirm(message: String, onYes: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setMessage(message)
        .setPositiveButton("Delete") { _, _ -> onYes() }
        .setNegativeButton("Cancel", null)
        .show()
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