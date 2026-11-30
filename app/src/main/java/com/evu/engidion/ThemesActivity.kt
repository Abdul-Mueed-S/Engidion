package com.evu.engidion

import android.graphics.Color
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class ThemesActivity : AppCompatActivity() {

    private val actions = mutableListOf<() -> Unit>()
    private val adapter = RowAdapter({ actions.getOrNull(it)?.invoke() }) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Appearance", adapter)
        build()
    }

    private fun build() {
        val rows = mutableListOf<Row>()
        actions.clear()
        fun add(title: String, value: String, badge: String, action: () -> Unit) {
            rows.add(Row(title, value, badge))
            actions.add(action)
        }

        val auto = AppPrefs.isAuto(this)
        add("Follow system light/dark", if (auto) "On" else "Off", "◐") {
            change("auto", if (auto) "off" else "on")
        }
        if (auto) {
            add("Light theme", AppPrefs.get(this, "light", "Snow"), "☀") {
                pick("Light theme", AppPrefs.LIGHT.keys.toList(), "light")
            }
            add("Dark theme", AppPrefs.get(this, "dark", "Slate"), "☾") {
                pick("Dark theme", AppPrefs.DARK.keys.toList(), "dark")
            }
        } else {
            add("Theme", AppPrefs.get(this, "theme", "Snow"), "◆") {
                pick("Theme", (AppPrefs.LIGHT.keys + AppPrefs.DARK.keys).toList(), "theme")
            }
        }
        AppPrefs.ROLES.forEach { role ->
            add(role.label, AppPrefs.get(this, "role_${role.key}", "Theme default"), "●") {
                pickColor(role)
            }
        }
        add("Corner style", AppPrefs.get(this, "corners", "Soft"), "▢") {
            pick("Corner style", AppPrefs.CORNERS, "corners")
        }
        add("Text size", AppPrefs.get(this, "text_size", "Normal"), "A") {
            pick("Text size", AppPrefs.TEXT_SIZES.keys.toList(), "text_size")
        }
        val compact = AppPrefs.get(this, "compact", "off") == "on"
        add("Compact rows", if (compact) "On" else "Off", "≡") {
            change("compact", if (compact) "off" else "on")
        }
        add("Reset customisations", "Your base theme stays", "↺") {
            AppPrefs.reset(this)
            recreate()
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