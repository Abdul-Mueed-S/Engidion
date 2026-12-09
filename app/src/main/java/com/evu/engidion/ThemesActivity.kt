package com.evu.engidion

import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

class ThemesActivity : AppCompatActivity() {

    private val actions = mutableListOf<() -> Unit>()
    private val adapter = RowAdapter({ actions.getOrNull(it)?.invoke() }) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Themes", adapter)
        findViewById<ExtendedFloatingActionButton>(R.id.fab).apply {
            visibility = View.VISIBLE
            text = "Reset customisations"
            setOnClickListener {
                AppPrefs.reset(this@ThemesActivity)
                recreate()
            }
        }
        build()
    }

    private fun roleColor(key: String): Int {
        val attr = when (key) {
            "accent" -> androidx.appcompat.R.attr.colorPrimary
            "button" -> R.attr.appButtonColor
            "badge" -> R.attr.appBadgeColor
            "delete" -> androidx.appcompat.R.attr.colorError
            "background" -> android.R.attr.colorBackground
            "surface" -> com.google.android.material.R.attr.colorSurfaceContainer
            else -> com.google.android.material.R.attr.colorOnSurface
        }
        return MaterialColors.getColor(this, attr, Color.GRAY)
    }

    private fun build() {
        val rows = mutableListOf<Row>()
        actions.clear()
        fun add(row: Row, action: () -> Unit) {
            rows.add(row)
            actions.add(action)
        }

        val auto = AppPrefs.isAuto(this)
        AppPrefs.THEMES.forEach { (name, theme) ->
            val selected = if (auto) name == AppPrefs.autoChoice(this, theme.light)
            else name == AppPrefs.themeName(this)
            val trailing = if (selected) Trailing.CHECK else Trailing.NONE
            add(Row(name, "", "", trailing = trailing, dot = Color.parseColor(theme.hex))) {
                val key = if (!auto) "theme" else if (theme.light) "light" else "dark"
                change(key, name)
            }
        }

        val mode = AppPrefs.mode(this)
        add(Row("Light / dark mode", if (auto) "Tap one light and one dark theme above"
        else "The theme you tap above is always used", "", trailing = Trailing.TEXT, grouped = true,
            section = "Light / dark",
            label = when (mode) { "on" -> "System"; "schedule" -> "Schedule"; else -> "Off" })) {
            menuSheet("Light / dark mode", listOf<Pair<String, () -> Unit>>(
                "Off (always the theme I tapped)" to { change("auto", "off") },
                "Match the system" to { change("auto", "on") },
                "Dark at night (set the times)" to { change("auto", "schedule") }
            ))
        }
        if (mode == "schedule") {
            add(Row("Dark from", "The dark theme starts at this time", "", trailing = Trailing.TEXT, grouped = true,
                label = minutesLabel(AppPrefs.darkFrom(this)))) { pickTime("Dark from", "dark_from", AppPrefs.darkFrom(this)) }
            add(Row("Light from", "The light theme starts at this time", "", trailing = Trailing.TEXT, grouped = true,
                label = minutesLabel(AppPrefs.lightFrom(this)))) { pickTime("Light from", "light_from", AppPrefs.lightFrom(this)) }
        }

        AppPrefs.ROLES.forEachIndexed { index, role ->
            val chosen = AppPrefs.get(this, "role_${role.key}", "Theme default")
            add(Row(role.label, chosen, "", trailing = Trailing.CHEVRON, dot = roleColor(role.key),
                grouped = true, section = if (index == 0) "Customise colours" else null)) {
                pickColor(role)
            }
        }

        fun setting(title: String, value: String, section: String? = null) = Row(
            title, "", "", trailing = Trailing.TEXT, grouped = true, section = section, label = value
        )
        add(setting("Corner style", AppPrefs.get(this, "corners", "Soft"), "Shape & text")) {
            pick("Corner style", AppPrefs.CORNERS, "corners")
        }
        add(setting("Text size", AppPrefs.get(this, "text_size", "Normal"))) {
            pick("Text size", AppPrefs.TEXT_SIZES.keys.toList(), "text_size")
        }
        val compact = AppPrefs.get(this, "compact", "off") == "on"
        add(Row("Compact cards", "", "", trailing = Trailing.SWITCH, checked = compact, grouped = true)) {
            change("compact", if (compact) "off" else "on")
        }
        adapter.submit(rows)
    }

    private var touchX = 0f
    private var touchY = 0f

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.action == android.view.MotionEvent.ACTION_DOWN) {
            touchX = event.rawX
            touchY = event.rawY
        }
        return super.dispatchTouchEvent(event)
    }

    private fun change(key: String, value: String?) {
        // The new look grows out of the spot you tapped
        Reveal.capture(this, touchX, touchY)
        AppPrefs.set(this, key, value)
        recreate()
    }

    private fun pickTime(title: String, key: String, minutes: Int) {
        android.app.TimePickerDialog(this, { _, hour, minute ->
            change(key, "${hour * 60 + minute}")
        }, minutes / 60, minutes % 60, true).apply { setTitle(title) }.show()
    }

    private fun pick(title: String, options: List<String>, key: String) {
        menuSheet(
            title,
            options.map { option -> option to { change(key, option) } },
            current = AppPrefs.get(this, key, ""),
            icon = { Icons.THEME }
        )
    }

    private fun pickColor(role: ColorRole) {
        val items = listOf<Pair<String, () -> Unit>>("Theme default" to { change("role_${role.key}", null) }) +
                role.choices.map { it.name to { change("role_${role.key}", it.name) } }
        menuSheet(
            role.label,
            items,
            current = AppPrefs.get(this, "role_${role.key}", "").ifEmpty { "Theme default" },
            icon = { if (it == 0) Icons.NOT_DONE else Icons.DOT },
            iconTint = { if (it == 0) null else Color.parseColor(role.choices[it - 1].hex) }
        )
    }
}