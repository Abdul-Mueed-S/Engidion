package com.evu.engidion

import android.content.ContentValues
import android.content.Context
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import kotlin.math.hypot

const val ALL_CHIP = "All"
const val NEW_CHIP = "+"

/** Remembers each list's sort choice and hand-made order. */
/** The order the user chose on the home screen. Every list of subjects in the app follows it. */
object HomeSort {
    val OPTIONS = listOf(
        "Name A–Z", "Name Z–A", "Date created (ascending)", "Date created (descending)",
        "Most items", Sorting.MANUAL
    )

    fun apply(c: Context, list: List<Subject>): List<Subject> = when (Sorting.choice(c, "subjects", OPTIONS)) {
        "Name A–Z" -> list.sortedBy { it.name.lowercase() }
        "Name Z–A" -> list.sortedByDescending { it.name.lowercase() }
        // Ids only ever increase, so they give the order of creation
        "Date created (ascending)" -> list.sortedBy { it.id }
        "Date created (descending)" -> list.sortedByDescending { it.id }
        "Most items" -> list.sortedByDescending { it.count }
        Sorting.MANUAL -> Sorting.manual(c, "order_subjects", list) { it.id }
        else -> list
    }
}

object Sorting {
    const val MANUAL = "My order"

    private fun prefs(c: Context) = c.getSharedPreferences("sorting", Context.MODE_PRIVATE)

    fun choice(c: Context, key: String, options: List<String>): String =
        prefs(c).getString(key, null)?.takeIf { it in options } ?: options.first()

    fun choose(c: Context, key: String, value: String) =
        prefs(c).edit().putString(key, value).apply()

    private fun saved(c: Context, key: String): List<Long> =
        prefs(c).getString(key, "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }

    /** Cards that were never dragged (new ones) come first. */
    fun <T> manual(c: Context, key: String, list: List<T>, id: (T) -> Long): List<T> {
        val position = saved(c, key).withIndex().associate { it.value to it.index }
        return list.sortedBy { position[id(it)] ?: -1 }
    }

    fun saveOrder(c: Context, key: String, ids: List<Long>) {
        val others = saved(c, key).filter { it !in ids }
        prefs(c).edit().putString(key, (others + ids).joinToString(",")).apply()
    }
}

fun AppCompatActivity.addSortButton(key: String, options: List<String>, onChange: () -> Unit) {
    findViewById<MaterialToolbar>(R.id.toolbar).menu.add("Sort").apply {
        setIcon(R.drawable.ic_sort)
        setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        setOnMenuItemClickListener {
            val activity = this@addSortButton
            activity.menuSheet(
                "Sort by",
                options.map { option ->
                    option to {
                        Sorting.choose(activity, key, option)
                        onChange()
                    }
                },
                current = Sorting.choice(activity, key, options),
                icon = { Icons.SORT }
            )
            true
        }
    }
}

/** Keeps track of the finger so a dragged card can be dropped on a chip. */
open class ListActivity : AppCompatActivity() {
    var fingerX = 0f
        private set
    var fingerY = 0f
        private set
    var onFingerMove: (() -> Unit)? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        fingerX = event.rawX
        fingerY = event.rawY
        if (event.actionMasked == MotionEvent.ACTION_MOVE) onFingerMove?.invoke()
        return super.dispatchTouchEvent(event)
    }
}

/**
 * Multi-select and drag for a list of cards.
 * Hold a card to select it; hold and move it to reorder or drop it on a chip.
 */
class CardController(
    private val activity: ListActivity,
    private val adapter: RowAdapter,
    private val redraw: () -> Unit,
    private val button: String?,
    private val onButton: () -> Unit = {},
    private val actions: (ids: Set<Long>) -> List<Pair<String, () -> Unit>>
) {
    /** Turn off for modes that list something other than the cards that can be reordered. */
    var dragEnabled: () -> Boolean = { true }

    val selected = linkedSetOf<Long>()
    val selecting get() = selected.isNotEmpty()

    private val list = activity.findViewById<RecyclerView>(R.id.list)
    private val fab = activity.findViewById<ExtendedFloatingActionButton>(R.id.fab)

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = done()
    }

    private val actionsFab = ExtendedFloatingActionButton(activity).apply {
        isAllCaps = false
        visibility = View.GONE
        text = "Actions"
        backgroundTintList = fab.backgroundTintList
        setTextColor(fab.textColors)
        shapeAppearanceModel = fab.shapeAppearanceModel
    }

    init {
        activity.onBackPressedDispatcher.addCallback(activity, back)
        fab.setOnClickListener { onButton() }
        // Next to the add button: appears once something is selected
        (fab.parent as? android.view.ViewGroup)?.addView(actionsFab, android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.START
        ).apply {
            val margin = (20 * activity.resources.displayMetrics.density).toInt()
            // Same height as the add button, so it clears a bottom bar
            val lift = (fab.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.bottomMargin ?: margin
            setMargins(margin, margin, margin, lift)
        })
        actionsFab.setOnClickListener { showActions() }
    }

    private var dialogOpen = false

    /**
     * Selects or unselects a card. The first card opens the actions dialog; after that the
     * Actions button opens it again, and so does holding a card.
     */
    fun toggle(id: Long, hold: Boolean = false) {
        if (selecting && hold) {
            showActions()
            return
        }
        val first = !selecting
        if (!selected.remove(id)) selected.add(id)
        redraw()
        if (first && selecting) list.post { showActions() }
    }

    /** Ends the selection and redraws the list. */
    fun done() {
        selected.clear()
        redraw()
    }

    /** Call after the list is redrawn. Hidden cards are never left selected. */
    fun sync() {
        selected.retainAll(adapter.ids().toSet())
        back.isEnabled = selecting
        // The add button stays an add button; what you can do with a selection opens in a dialog
        fab.visibility = if (button != null) View.VISIBLE else View.GONE
        if (button != null) fab.text = button
        actionsFab.visibility = if (selecting) View.VISIBLE else View.GONE
        actionsFab.text = "${selected.size} selected  ·  Actions"
        actionsFab.extend()
    }

    private fun showActions() {
        if (dialogOpen || !selecting) return
        dialogOpen = true
        val choices = actions(selected.toSet()) + listOf<Pair<String, () -> Unit>>(
            "§Selection" to {},
            "Select all" to {
                selected.addAll(adapter.ids())
                redraw()
            },
            "Cancel selection" to { done() }
        )
        // Closing the dialog keeps the selection; the Actions button brings it back
        activity.menuSheet("${selected.size} selected", choices, onClosed = { dialogOpen = false })
    }

    /**
     * @param allIds every card of this list, unfiltered, in the order currently shown
     * @param chips chips that accept a dropped card
     */
    fun enableDrag(
        sortKey: String,
        orderKey: String,
        allIds: () -> List<Long>,
        chips: () -> ChipGroup? = { null },
        onDrop: (ids: Set<Long>, chip: String) -> Unit = { _, _ -> }
    ) {
        adapter.draggable = true
        var hovered: View? = null
        var dropped: String? = null
        var startX = 0f
        var startY = 0f
        var travelled = 0f
        var moved = false
        var dragged = 0L

        fun chipUnderFinger(): View? {
            val group = chips() ?: return null
            val location = IntArray(2)
            return (0 until group.childCount).map { group.getChildAt(it) }.find {
                it.getLocationOnScreen(location)
                it.tag != ALL_CHIP &&
                        activity.fingerX >= location[0] && activity.fingerX <= location[0] + it.width &&
                        activity.fingerY >= location[1] && activity.fingerY <= location[1] + it.height
            }
        }

        fun highlight(chip: View?) {
            if (chip === hovered) return
            hovered?.scaleX = 1f
            hovered?.scaleY = 1f
            chip?.scaleX = 1.2f
            chip?.scaleY = 1.2f
            hovered = chip
        }

        val callback = object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun getDragDirs(
                recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder
            ): Int = if (!dragEnabled()) {
                0
            } else if (recyclerView.layoutManager is GridLayoutManager) {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN or
                        ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
            } else {
                ItemTouchHelper.UP or ItemTouchHelper.DOWN
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                if (hovered != null) return false
                adapter.move(viewHolder.bindingAdapterPosition, target.bindingAdapterPosition)
                moved = true
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun interpolateOutOfBoundsScroll(
                recyclerView: RecyclerView, viewSize: Int, viewSizeOutOfBounds: Int,
                totalSize: Int, msSinceStartScroll: Long
            ): Int = if (hovered != null) 0 else super.interpolateOutOfBoundsScroll(
                recyclerView, viewSize, viewSizeOutOfBounds, totalSize, msSinceStartScroll
            )

            override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                super.onSelectedChanged(viewHolder, actionState)
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                    dragged = adapter.ids().getOrNull(viewHolder.bindingAdapterPosition) ?: 0L
                    startX = activity.fingerX
                    startY = activity.fingerY
                    travelled = 0f
                    moved = false
                    dropped = null
                    viewHolder.itemView.alpha = 0.8f
                    activity.onFingerMove = {
                        travelled = maxOf(
                            travelled, hypot(activity.fingerX - startX, activity.fingerY - startY)
                        )
                        highlight(chipUnderFinger())
                    }
                } else if (actionState == ItemTouchHelper.ACTION_STATE_IDLE) {
                    activity.onFingerMove = null
                    dropped = hovered?.tag as? String
                    highlight(null)
                }
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.alpha = 1f
                val chip = dropped
                val id = dragged
                val reordered = moved
                val still = travelled < ViewConfiguration.get(activity).scaledTouchSlop
                val order = adapter.ids()
                dropped = null
                recyclerView.post {
                    when {
                        chip != null -> {
                            val ids = if (id in selected) selected.toSet() else setOf(id)
                            redraw()
                            onDrop(ids, chip)
                        }
                        reordered -> {
                            val visible = order.toSet()
                            val next = order.iterator()
                            val merged = allIds().map { if (it in visible) next.next() else it }
                            Sorting.saveOrder(activity, orderKey, merged)
                            Sorting.choose(activity, sortKey, Sorting.MANUAL)
                            redraw()
                        }
                        still -> toggle(id, hold = true)
                        else -> redraw()
                    }
                }
            }
        }
        ItemTouchHelper(callback).attachToRecyclerView(list)
    }
}

/** Lets the user choose one of their own categories, make a new one, or clear it. */
fun Context.pickCategory(existing: List<String>, onPick: (String) -> Unit) {
    val choices = existing.map { it to { onPick(it) } } + listOf<Pair<String, () -> Unit>>(
        "New category…" to { newCategory(onName = onPick) },
        "No category" to { onPick("") }
    )
    menuSheet("Move to category", choices, icon = {
        when {
            it < existing.size -> Icons.FOLDER
            it == existing.size -> Icons.PLUS
            else -> Icons.CLOSE
        }
    })
}

fun Context.newCategory(initial: String = "", onName: (String) -> Unit) {
    askText("Category name", "Your own name", initial, proper = true) {
        if (it == ALL_CHIP || it == NEW_CHIP) toast("That name is reserved") else onName(it)
    }
}

/** Long-press menu of a category chip. An empty new name removes the category. */
fun Context.editCategory(name: String, onChange: (String) -> Unit) {
    menuSheet(
        name,
        listOf(
            "Rename" to { newCategory(name, onChange) },
            "Remove category" to { onChange("") }
        )
    )
}

fun Db.setItemCategory(id: Long, category: String) {
    writableDatabase.update(
        "items", ContentValues().apply { put("unit", category) }, "id=?", arrayOf("$id")
    )
}