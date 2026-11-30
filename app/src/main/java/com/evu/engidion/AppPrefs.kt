package com.evu.engidion

import android.content.Context
import android.content.res.Configuration

class ColorChoice(val name: String, val hex: String, val style: Int)

class ColorRole(val key: String, val label: String, val choices: List<ColorChoice>)

object AppPrefs {
    val LIGHT = linkedMapOf("Snow" to R.style.App_Snow, "Sand" to R.style.App_Sand, "Mint" to R.style.App_Mint)
    val DARK = linkedMapOf("Slate" to R.style.App_Slate, "Black" to R.style.App_Black, "Forest" to R.style.App_Forest)
    val CORNERS = listOf("Sharp", "Soft", "Round")
    val TEXT_SIZES = linkedMapOf("Small" to 0.9f, "Normal" to 1f, "Large" to 1.15f, "Extra large" to 1.3f)

    private fun vivid(vararg styles: Int): List<ColorChoice> {
        val names = listOf("Blue", "Purple", "Teal", "Green", "Amber", "Red")
        val hex = listOf("#1E88E5", "#7C4DFF", "#00897B", "#81C784", "#FFB74D", "#E53935")
        return styles.mapIndexed { i, style -> ColorChoice(names[i], hex[i], style) }
    }

    // Order matters: later overlays win
    val ROLES = listOf(
        ColorRole("background", "Screen background", listOf(
            ColorChoice("Black", "#000000", R.style.Ovr_Background_Black),
            ColorChoice("Navy", "#0F1A22", R.style.Ovr_Background_Navy),
            ColorChoice("Forest", "#132016", R.style.Ovr_Background_Forest),
            ColorChoice("Cream", "#FBEFE3", R.style.Ovr_Background_Cream),
            ColorChoice("White", "#FFFFFF", R.style.Ovr_Background_White)
        )),
        ColorRole("surface", "Cards & dialogs", listOf(
            ColorChoice("Graphite", "#2A2A2A", R.style.Ovr_Surface_Graphite),
            ColorChoice("Slate", "#1E2A38", R.style.Ovr_Surface_Slate),
            ColorChoice("Moss", "#1B2A1E", R.style.Ovr_Surface_Moss),
            ColorChoice("Sand", "#F5E1CC", R.style.Ovr_Surface_Sand),
            ColorChoice("Snow", "#FFFFFF", R.style.Ovr_Surface_Snow)
        )),
        ColorRole("text", "Text", listOf(
            ColorChoice("White", "#FFFFFF", R.style.Ovr_Text_White),
            ColorChoice("Ice", "#D0E6F5", R.style.Ovr_Text_Ice),
            ColorChoice("Warm", "#F5E9DD", R.style.Ovr_Text_Warm),
            ColorChoice("Black", "#000000", R.style.Ovr_Text_Black),
            ColorChoice("Navy", "#1A2B33", R.style.Ovr_Text_Navy)
        )),
        ColorRole("accent", "Accent", vivid(
            R.style.Ovr_Accent_Blue, R.style.Ovr_Accent_Purple, R.style.Ovr_Accent_Teal,
            R.style.Ovr_Accent_Green, R.style.Ovr_Accent_Amber, R.style.Ovr_Accent_Red
        )),
        ColorRole("button", "Buttons", vivid(
            R.style.Ovr_Button_Blue, R.style.Ovr_Button_Purple, R.style.Ovr_Button_Teal,
            R.style.Ovr_Button_Green, R.style.Ovr_Button_Amber, R.style.Ovr_Button_Red
        )),
        ColorRole("badge", "Badges", vivid(
            R.style.Ovr_Badge_Blue, R.style.Ovr_Badge_Purple, R.style.Ovr_Badge_Teal,
            R.style.Ovr_Badge_Green, R.style.Ovr_Badge_Amber, R.style.Ovr_Badge_Red
        ))
    )

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun version(c: Context) = prefs(c).getInt("theme_version", 0)

    fun get(c: Context, key: String, default: String) = prefs(c).getString(key, default) ?: default

    /** Saves an appearance setting and tells open screens to redraw. */
    fun set(c: Context, key: String, value: String?) {
        prefs(c).edit()
            .putString(key, value)
            .putInt("theme_version", version(c) + 1)
            .apply()
    }

    fun isAuto(c: Context) = get(c, "auto", "on") == "on"

    fun themeName(c: Context): String {
        if (!isAuto(c)) return get(c, "theme", "Snow")
        val night = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        return if (night) get(c, "dark", "Slate") else get(c, "light", "Snow")
    }

    fun reset(c: Context) {
        val keys = ROLES.map { "role_${it.key}" } + listOf("corners", "text_size", "compact")
        val editor = prefs(c).edit()
        keys.forEach { editor.remove(it) }
        editor.putInt("theme_version", version(c) + 1).apply()
    }
}