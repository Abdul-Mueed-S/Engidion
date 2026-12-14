package com.evu.engidion

import android.content.Context

/**
 * Entries the user hid from the side menu, Settings or the Apps drawer.
 * Nothing is deleted: a hidden entry still works and comes back from Settings > Hidden items.
 * Ids look like "menu:Study timer", "settings:Trash" or "apps:Calculators".
 */
object Hidden {
    private fun prefs(c: Context) = c.getSharedPreferences("hidden", Context.MODE_PRIVATE)

    fun all(c: Context): List<String> =
        prefs(c).getString("ids", "").orEmpty().split("\n").filter { it.isNotBlank() }

    private fun save(c: Context, ids: List<String>) = prefs(c).edit().putString("ids", ids.joinToString("\n")).apply()

    fun isHidden(c: Context, id: String) = id in all(c)
    fun hide(c: Context, id: String) { if (id !in all(c)) save(c, all(c) + id) }
    fun show(c: Context, id: String) = save(c, all(c) - id)
    fun showAll(c: Context) = save(c, emptyList())

    /** "menu:Study timer" becomes "Study timer  ·  side menu". */
    fun describe(id: String): String {
        val where = when (id.substringBefore(":")) { "menu" -> "Side menu"; "settings" -> "Settings"; else -> "Apps" }
        return id.substringAfter(":") + "  ·  " + where
    }
}