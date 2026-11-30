package com.evu.engidion

import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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

        val summary = if (auto) "Tap one light and one dark theme above"
        else "The theme you tap above is always used"
        add(Row("Match system light / dark", summary, "", trailing = Trailing.SWITCH,
            checked = auto, grouped = true, section = "System")) {
            change("auto", if (auto) "off" else "on")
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

    private fun change(key: String, value: String?) {
        AppPrefs.set(this, key, value)
        recreate()
    }

    private fun pick(title: String, options: List<String>, key: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setItems(options.toTypedArray()) { _, which -> change(key, options[which]) }
            .show()
    }

    private fun pickColor(role: ColorRole) {
        val labels: List<CharSequence> = listOf<CharSequence>("Theme default") + role.choices.map {
            SpannableString("⬤  ${it.name}").apply {
                setSpan(
                    ForegroundColorSpan(Color.parseColor(it.hex)),
                    0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(role.label)
            .setItems(labels.toTypedArray()) { _, which ->
                change("role_${role.key}", if (which == 0) null else role.choices[which - 1].name)
            }
            .show()
    }
}