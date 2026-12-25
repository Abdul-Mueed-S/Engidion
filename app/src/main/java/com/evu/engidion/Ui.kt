package com.evu.engidion

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.app.Activity
import com.google.android.material.snackbar.Snackbar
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
    val selected: Boolean = false,
    val color: Int? = null,
    val icon: String? = null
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

    /** Square tiles for a grid, or slim one-line rows. */
    var tile = false
    var compact = false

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
        val inner: View = (card as ViewGroup).getChildAt(0)
        val badgeText = badge.textColors
        val padding = intArrayOf(
            inner.paddingLeft, inner.paddingTop, inner.paddingRight, inner.paddingBottom
        )
    }

    private var recycler: RecyclerView? = null

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        recycler = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        recycler = null
    }

    /**
     * Cards morph into their new places when the order, search or filter changes. A list that was
     * empty rises into view, one card after another.
     */
    fun submit(newRows: List<Row>) {
        val old = rows
        val fresh = newRows.toMutableList()
        rows = fresh
        val ids = fresh.map { it.id }
        val canDiff = old.isNotEmpty() && fresh.isNotEmpty() && ids.all { it != 0L } &&
                ids.toSet().size == ids.size && old.map { it.id }.let { o -> o.all { it != 0L } && o.toSet().size == o.size }
        if (canDiff) {
            androidx.recyclerview.widget.DiffUtil.calculateDiff(object : androidx.recyclerview.widget.DiffUtil.Callback() {
                override fun getOldListSize() = old.size
                override fun getNewListSize() = fresh.size
                override fun areItemsTheSame(o: Int, n: Int) = old[o].id == fresh[n].id
                override fun areContentsTheSame(o: Int, n: Int) = old[o] == fresh[n]
            }).dispatchUpdatesTo(this)
            // Rounded corners depend on the neighbours, so every card checks itself again
            notifyItemRangeChanged(0, fresh.size, "refresh")
        } else {
            notifyDataSetChanged()
            if (old.isEmpty() && fresh.isNotEmpty()) {
                recycler?.let {
                    it.layoutAnimation = android.view.animation.LayoutAnimationController(
                        android.view.animation.AnimationUtils.loadAnimation(it.context, R.anim.item_rise), 0.07f
                    )
                    it.scheduleLayoutAnimation()
                }
            }
        }
    }

    fun ids(): List<Long> = rows.map { it.id }

    fun move(from: Int, to: Int) {
        if (from !in rows.indices || to !in rows.indices) return
        rows.add(to, rows.removeAt(from))
        notifyItemMoved(from, to)
    }

    override fun getItemViewType(position: Int) = if (tile) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = Holder(
        LayoutInflater.from(parent.context)
            .inflate(if (viewType == 1) R.layout.item_tile else R.layout.item_row, parent, false)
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
        val density = holder.card.resources.displayMetrics.density
        val slim = compact && !tile
        val gap = if (row.grouped) 0 else ((if (slim) 2 else 5) * density).toInt()
        (holder.card.layoutParams as ViewGroup.MarginLayoutParams).apply {
            topMargin = gap
            bottomMargin = gap
        }
        holder.divider.showIf(row.grouped && !last)

        if (!tile) {
            val p = holder.padding
            val shrink = if (slim) (p[1] * 0.45f).toInt() else 0
            holder.inner.setPadding(p[0], p[1] - shrink, p[2], p[3] - shrink)
            holder.inner.minimumHeight = ((if (slim) 40 else 56) * density).toInt()
            holder.leading.layoutParams = holder.leading.layoutParams.apply {
                width = ((if (slim) 32 else 44) * density).toInt()
                height = width
            }
        }
        holder.leading.showIf(row.badge.isNotEmpty() || row.icon != null)
        holder.badge.text = if (row.icon != null) "" else row.badge
        holder.badge.setBackgroundResource(R.drawable.bg_badge)
        val tint = row.color
        if (tint != null) {
            (holder.badge.background.mutate() as? GradientDrawable)?.setColor(tint)
            holder.badge.setTextColor(
                if (ColorUtils.calculateLuminance(tint) > 0.55) Color.BLACK else Color.WHITE
            )
        } else {
            holder.badge.setTextColor(holder.badgeText)
        }
        Thumbs.load(holder.thumb, row.path, row.mime)
        val inset = (holder.leading.layoutParams.width * 0.22f).toInt()
        if (row.icon != null && row.path == null) {
            holder.thumb.setPadding(inset, inset, inset, inset)
            holder.thumb.setImageDrawable(LineIcon(row.icon, holder.badge.currentTextColor))
        } else {
            holder.thumb.setPadding(0, 0, 0, 0)
        }
        holder.dot.showIf(row.dot != null)
        row.dot?.let { color ->
            holder.dot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke(1, Color.GRAY)
            }
        }

        holder.title.text = row.title
        holder.subtitle.showIf(row.subtitle.isNotEmpty() && !slim)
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
        // The card sinks a little under your finger and springs back
        holder.card.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN ->
                    v.animate().scaleX(0.975f).scaleY(0.975f).setDuration(110).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(220)
                        .setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
            }
            false
        }
        // Keyboard: Tab to a row, Enter to open. Mouse: right click does what a long press does
        holder.card.isFocusable = true
        holder.card.setOnContextClickListener {
            if (!draggable) (onHold ?: onLongClick)(holder.bindingAdapterPosition)
            true
        }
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

/** Unfinished input, kept until the user saves it or throws it away. */
object Drafts {
    private const val SEP = "\u001F"

    private fun prefs(c: Context) = c.getSharedPreferences("drafts", Context.MODE_PRIVATE)

    fun get(c: Context, key: String): List<String>? =
        prefs(c).getString(key, null)?.split(SEP)

    /** Nothing is kept when none of [content] has any text. */
    fun put(c: Context, key: String, values: List<String>, content: List<String> = values) {
        if (content.all { it.isBlank() }) clear(c, key)
        else prefs(c).edit().putString(key, values.joinToString(SEP)).apply()
    }

    fun clear(c: Context, key: String) = prefs(c).edit().remove(key).apply()
}

class Field(
    val hint: String,
    val initial: String = "",
    val multiline: Boolean = false,
    val required: Boolean = false,
    val number: Boolean = false,
    val help: String? = null,
    /** Saved with a capital at the start of each word. For names and titles, not for text or links. */
    val proper: Boolean = false
)

private val ROMAN = setOf("ii", "iii", "iv", "vi", "vii", "viii", "ix")
private val SMALL_WORDS = setOf("a", "an", "and", "as", "at", "but", "by", "for", "in", "of", "on", "or", "the", "to", "vs", "with")

/**
 * Proper case for names and titles: every word starts with a capital, small words such as "of" stay
 * small, roman numerals (ii, iv) become capitals, and words you typed with capitals (BEEE, iOS) stay as they are.
 */
fun String.properCase(): String = Regex("\\p{L}[\\p{L}\\p{N}']*").replace(trim()) { m ->
    val word = m.value
    if (word.lowercase() in ROMAN && word == word.lowercase()) {
        word.uppercase()
    } else if (m.range.first > 0 && word.lowercase() in SMALL_WORDS && word.drop(1) == word.drop(1).lowercase()) {
        word.lowercase()
    } else {
        word.replaceFirstChar { it.uppercase() }
    }
}

private fun Context.editField(field: Field, text: String) = EditText(this).apply {
    hint = field.hint
    noCommands()
    setText(text)
    if (field.multiline) {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        minLines = 4
        gravity = Gravity.TOP or Gravity.START
    } else {
        setSingleLine()
        if (field.number) inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    }
}

/** A field with its explanation under it, when it has one. */
private fun Context.fieldView(field: Field, input: EditText): View {
    val help = field.help ?: return input
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(input)
        addView(TextView(context).apply {
            text = help
            textSize = 12f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, 0, 0, (8 * resources.displayMetrics.density).toInt())
        })
    }
}

/**
 * A form of text fields. The first field is required.
 * With a [draft] key, what was typed is kept when the dialog is closed without saving.
 */
fun Context.formDialog(
    title: String,
    fields: List<Field>,
    draft: String? = null,
    onClose: () -> Unit = {},
    validate: (List<String>) -> Pair<Int, String>? = { null },
    onOk: (List<String>) -> Unit
) {
    val saved = draft?.let { Drafts.get(this, it) }?.takeIf { it.size == fields.size }
    val inputs = fields.mapIndexed { i, field -> editField(field, saved?.get(i) ?: field.initial) }
    var finished = false
    val builder = MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(padded(*fields.mapIndexed { i, f -> fieldView(f, inputs[i]) }.toTypedArray()))
        })
        .setPositiveButton("Save", null)
        .setNegativeButton("Cancel", null)
        .setOnDismissListener {
            if (!finished && draft != null) {
                val values = inputs.map { it.text.toString() }
                Drafts.put(this, draft, values)
                if (values.any { it.isNotBlank() }) toast("Draft kept")
            }
            onClose()
        }
    if (draft != null) {
        builder.setNeutralButton("Discard") { _, _ ->
            finished = true
            Drafts.clear(this, draft)
        }
    }
    val dialog = builder.show()
    // Enter on a keyboard saves, from any single-line field
    inputs.forEachIndexed { i, input ->
        if (!fields[i].multiline) {
            input.setOnKeyListener { _, code, event ->
                if (code == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_UP) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
                }
                code == KeyEvent.KEYCODE_ENTER
            }
        }
    }
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val values = inputs.mapIndexed { i, input ->
            val text = input.text.toString().trim()
            if (fields[i].proper) text.properCase() else text
        }
        var bad = false
        // Every required field is flagged at once and the dialog stays open with the input kept
        inputs.forEachIndexed { i, input ->
            if ((i == 0 || fields[i].required) && values[i].isEmpty()) {
                input.error = "This field is required"
                bad = true
            }
        }
        if (!bad) {
            validate(values)?.let { (index, message) ->
                inputs[index].error = message
                bad = true
            }
        }
        if (!bad) {
            finished = true
            if (draft != null) Drafts.clear(this, draft)
            dialog.dismiss()
            onOk(values)
        }
    }
    if (saved != null && saved.any { it.isNotBlank() }) toast("Draft restored")
}

fun Context.askText(
    title: String,
    hint: String,
    initial: String = "",
    draft: String? = null,
    proper: Boolean = false,
    onOk: (String) -> Unit
) = formDialog(title, listOf(Field(hint, initial, proper = proper)), draft) { onOk(it.first()) }

fun Context.subjectDialog(
    subject: Subject?,
    onCancel: () -> Unit = {},
    onSave: (name: String, category: String) -> Unit
) {
    val draft = if (subject == null) Drafts.get(this, "subject") else null
    val name = EditText(this).apply {
        hint = "Subject name"
        noCommands()
        setText(draft?.getOrNull(0) ?: subject?.name ?: "")
        setSingleLine()
    }
    // Only categories the user has made
    val categories = Db.get(this).allSubjects().map { it.category }
        .filter { it.isNotEmpty() }.distinct().sorted()
    val category = AutoCompleteTextView(this).apply {
        hint = "Category (optional)"
        noCommands()
        inputType = InputType.TYPE_CLASS_TEXT
        threshold = 0
        setText(draft?.getOrNull(1) ?: subject?.category ?: "")
        setAdapter(ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, categories))
        setOnClickListener { showDropDown() }
    }
    var finished = false
    val builder = MaterialAlertDialogBuilder(this)
        .setTitle(if (subject == null) "New subject" else "Edit subject")
        .setView(padded(name, category))
        .setPositiveButton("Save") { _, _ ->
            val text = name.text.toString().trim()
            if (text.isEmpty()) {
                onCancel()
            } else {
                finished = true
                if (subject == null) Drafts.clear(this, "subject")
                onSave(
                    text.properCase(),
                    category.text.toString().trim()
                        .takeIf { it != ALL_CHIP && it != NEW_CHIP }.orEmpty().properCase()
                )
            }
        }
        .setNegativeButton("Cancel") { _, _ -> onCancel() }
        .setOnCancelListener { onCancel() }
        .setOnDismissListener {
            if (!finished && subject == null) {
                val values = listOf(name.text.toString(), category.text.toString())
                Drafts.put(this, "subject", values, listOf(values[0]))
                if (values[0].isNotBlank()) toast("Draft kept")
            }
        }
    if (subject == null) {
        builder.setNeutralButton("Discard") { _, _ ->
            finished = true
            Drafts.clear(this, "subject")
            onCancel()
        }
    }
    builder.show()
    if (draft != null && draft[0].isNotBlank()) toast("Draft restored")
}

/** A bar at the bottom that lets the user take a delete back. */
fun Activity.undoBar(message: String, onUndo: () -> Unit) {
    val root = findViewById<View>(android.R.id.content)
    val bar = Snackbar.make(root, message, Snackbar.LENGTH_LONG).setAction("Undo") { onUndo() }
    val bottom = ViewCompat.getRootWindowInsets(root)
        ?.getInsets(WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
    (bar.view.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin = bottom
    bar.show()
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

/**
 * Keeps content clear of the system bars. On a wide screen (landscape, tablet) the content is
 * centred and no wider than [maxDp], so lines of text stay readable.
 */
fun View.padForSystemBars(maxDp: Int = 640) {
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
        )
        val metrics = view.resources.displayMetrics
        val max = maxDp * metrics.density
        val extra = if (metrics.widthPixels > max) ((metrics.widthPixels - max) / 2).toInt() else 0
        view.setPadding(maxOf(bars.left, extra), bars.top, maxOf(bars.right, extra), bars.bottom)
        insets
    }
}

/** Opens the Claude app, or claude.ai in the browser when it is not installed. */
fun Context.openClaude() {
    val app = packageManager.getLaunchIntentForPackage("com.anthropic.claude")
    val intent = app ?: Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://claude.ai/new"))
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }.onFailure { toast("Could not open Claude") }
}