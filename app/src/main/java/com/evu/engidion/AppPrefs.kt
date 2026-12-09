package com.evu.engidion

import android.content.Context
import android.content.res.Configuration

class AppTheme(val style: Int, val hex: String, val light: Boolean)

class ColorChoice(val name: String, val hex: String, val style: Int)

class ColorRole(val key: String, val label: String, val choices: List<ColorChoice>)

object AppPrefs {
    val THEMES = linkedMapOf(
        "Clay" to AppTheme(R.style.App_Clay, "#CC8466", false),
        "Clay Light" to AppTheme(R.style.App_ClayLight, "#B5613F", true),
        "Default (Purple)" to AppTheme(R.style.App_Purple, "#B085F5", false),
        "Light" to AppTheme(R.style.App_Light, "#7C4DFF", true),
        "Light Ocean" to AppTheme(R.style.App_LightOcean, "#0288D1", true),
        "Light Forest" to AppTheme(R.style.App_LightForest, "#388E3C", true),
        "Light Sunset" to AppTheme(R.style.App_LightSunset, "#F57C00", true),
        "True Dark" to AppTheme(R.style.App_TrueDark, "#00E5FF", false),
        "Ocean" to AppTheme(R.style.App_Ocean, "#4FC3F7", false),
        "Forest" to AppTheme(R.style.App_Forest, "#81C784", false),
        "Sunset" to AppTheme(R.style.App_Sunset, "#FFB74D", false),
        "Monochrome" to AppTheme(R.style.App_Monochrome, "#B0B0B0", false)
    )
    val CORNERS = listOf("Sharp", "Soft", "Round")
    val TEXT_SIZES = linkedMapOf("Small" to 0.9f, "Normal" to 1f, "Large" to 1.15f, "Extra large" to 1.3f)

    private fun vivid(vararg styles: Int): List<ColorChoice> {
        val names = listOf("Blue", "Purple", "Teal", "Green", "Amber", "Red")
        val hex = listOf("#1E88E5", "#7C4DFF", "#00897B", "#81C784", "#FFB74D", "#E53935")
        return styles.mapIndexed { i, style -> ColorChoice(names[i], hex[i], style) }
    }

    // Later overlays win
    val ROLES = listOf(
        ColorRole("accent", "Accent (selection, highlights)", vivid(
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
        )),
        ColorRole("delete", "Delete & warnings", listOf(
            ColorChoice("Red", "#E53935", R.style.Ovr_Delete_Red),
            ColorChoice("Rose", "#E57373", R.style.Ovr_Delete_Rose),
            ColorChoice("Orange", "#FB8C00", R.style.Ovr_Delete_Orange),
            ColorChoice("Grey", "#9E9E9E", R.style.Ovr_Delete_Grey)
        )),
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
        ))
    )

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun version(c: Context) = prefs(c).getInt("theme_version", 0)

    fun get(c: Context, key: String, default: String) = prefs(c).getString(key, default) ?: default

    fun set(c: Context, key: String, value: String?) {
        prefs(c).edit()
            .putString(key, value)
            .putInt("theme_version", version(c) + 1)
            .apply()
    }

    /** "off" (one theme), "on" (follow the system) or "schedule" (dark between two times). */
    fun mode(c: Context) = get(c, "auto", "off")

    fun isAuto(c: Context) = mode(c) != "off"

    fun darkFrom(c: Context) = get(c, "dark_from", "1140").toIntOrNull() ?: 1140   // 19:00
    fun lightFrom(c: Context) = get(c, "light_from", "420").toIntOrNull() ?: 420   // 07:00

    /** True when the clock is inside the dark part of the schedule. */
    fun nightNow(c: Context): Boolean {
        val now = java.util.Calendar.getInstance()
        val minutes = now.get(java.util.Calendar.HOUR_OF_DAY) * 60 + now.get(java.util.Calendar.MINUTE)
        val from = darkFrom(c)
        val to = lightFrom(c)
        return if (from == to) false
        else if (from < to) minutes in from until to
        else minutes >= from || minutes < to
    }

    /** The theme chosen for light or dark mode when following the system. */
    fun autoChoice(c: Context, light: Boolean): String {
        val default = if (light) "Clay Light" else "Clay"
        val name = get(c, if (light) "light" else "dark", default)
        return if (name in THEMES) name else default
    }

    fun themeName(c: Context): String {
        if (mode(c) == "schedule") return autoChoice(c, !nightNow(c))
        if (isAuto(c)) {
            val night = c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            return autoChoice(c, !night)
        }
        val name = get(c, "theme", "Clay")
        return if (name in THEMES) name else "Clay"
    }

    fun reset(c: Context) {
        val keys = ROLES.map { "role_${it.key}" } + listOf("corners", "text_size", "compact")
        val editor = prefs(c).edit()
        keys.forEach { editor.remove(it) }
        editor.putInt("theme_version", version(c) + 1).apply()
    }
}