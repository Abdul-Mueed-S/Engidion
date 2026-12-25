package com.evu.engidion

import android.content.Context
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Collections as JavaCollections

/** A list you put in order by dragging. [onSave] gets the keys in their new order. */
fun <T> Context.reorderDialog(title: String, items: List<Pair<T, String>>, onSave: (List<T>) -> Unit) {
    val rows = items.toMutableList()
    val d = resources.displayMetrics.density
    val adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view = TextView(parent.context).apply {
                textSize = 16f
                setPadding((24 * d).toInt(), (14 * d).toInt(), (24 * d).toInt(), (14 * d).toInt())
                layoutParams = RecyclerView.LayoutParams(-1, -2)
            }
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun getItemCount() = rows.size
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            (holder.itemView as TextView).text = "≡   ${rows[position].second}"
        }
    }
    val list = RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(context)
        this.adapter = adapter
    }
    ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
        override fun onMove(view: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
            val a = from.bindingAdapterPosition
            val b = to.bindingAdapterPosition
            JavaCollections.swap(rows, a, b)
            adapter.notifyItemMoved(a, b)
            return true
        }

        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit
    }).attachToRecyclerView(list)
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(list)
        .setPositiveButton("Save") { _, _ -> onSave(rows.map { it.first }) }
        .setNegativeButton("Cancel", null)
        .show()
}