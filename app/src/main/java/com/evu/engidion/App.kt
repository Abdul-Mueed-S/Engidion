package com.evu.engidion

import android.app.Activity
import android.app.Application
import android.content.res.Resources
import android.os.Bundle
import android.view.MenuItem
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.widget.EditText
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

/** Applies the chosen theme and the shared header style to every screen. */
class App : Application() {

    private val versions = HashMap<Activity, Int>()
    private val looks = HashMap<Activity, String>()
    private val decorated = HashSet<Activity>()

    override fun onCreate() {
        super.onCreate()
        // Things deleted more than 30 days ago go for good
        kotlin.concurrent.thread {
            val cutoff = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
            Db.get(this).purgeTrash(cutoff)
            TaskDb.get(this).purgeTrash(cutoff)
        }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                if (activity is ShareActivity || activity is CaptureActivity || activity is LinkActivity || activity.javaClass.`package`?.name != packageName) return
                apply(activity)
                versions[activity] = AppPrefs.version(activity)
                looks[activity] = AppPrefs.themeName(activity)
            }

            override fun onActivityResumed(activity: Activity) {
                val version = versions[activity] ?: return
                // The dark / light schedule may have switched while the screen was away
                if (version != AppPrefs.version(activity) ||
                    (AppPrefs.mode(activity) == "schedule" && looks[activity] != AppPrefs.themeName(activity))
                ) {
                    activity.recreate()
                    return
                }
                if (activity is LauncherActivity) return
                if (decorated.add(activity)) decorate(activity)
                Reveal.play(activity)
            }

            override fun onActivityDestroyed(activity: Activity) {
                versions.remove(activity)
                looks.remove(activity)
                decorated.remove(activity)
            }

            override fun onActivityStarted(activity: Activity) {
                if (activity is ShareActivity || activity is CaptureActivity || activity is LinkActivity || activity.javaClass.`package`?.name != packageName) return
                shortcuts(activity)
            }
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        })
    }

    /**
     * Hardware keyboard: Ctrl+N adds, Ctrl+F searches, Esc goes back. Does nothing without a keyboard.
     */
    private fun shortcuts(activity: Activity) {
        val window = activity.window
        if (window.callback is KeyShortcuts) return
        window.callback = KeyShortcuts(activity, window.callback)
    }

    private class KeyShortcuts(
        private val activity: Activity,
        private val base: Window.Callback
    ) : Window.Callback by base {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    (activity as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed()
                    return true
                }
                if (event.isCtrlPressed) {
                    when (event.keyCode) {
                        KeyEvent.KEYCODE_N -> activity.findViewById<View>(R.id.fab)
                            ?.takeIf { it.isShown }?.let { it.performClick(); return true }
                        KeyEvent.KEYCODE_F -> activity.findViewById<EditText>(R.id.search)
                            ?.takeIf { it.isShown }?.let { it.requestFocus(); return true }
                    }
                }
            }
            return base.dispatchKeyEvent(event)
        }
    }

    private fun decorate(activity: Activity) {
        val toolbar = activity.findViewById<MaterialToolbar>(R.id.toolbar) ?: return

        // The status bar blends into the screen background
        val background = MaterialColors.getColor(activity, android.R.attr.colorBackground, 0)
        val light = ColorUtils.calculateLuminance(background) > 0.5
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }

        // Plus sign on the add button, hidden while it shows a selection
        if (activity is MainActivity || activity is SubjectActivity || activity is TasksActivity) {
            val fab = activity.findViewById<ExtendedFloatingActionButton>(R.id.fab)
            fun updateIcon() {
                if (fab.text.contains("selected")) {
                    fab.icon = null
                    fab.extend()
                } else fab.setIconResource(R.drawable.ic_plus)
            }
            updateIcon()
            // The button folds into a plain plus while you scroll down and opens again going up
            activity.findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.list)
                ?.addOnScrollListener(object : androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
                    override fun onScrolled(rv: androidx.recyclerview.widget.RecyclerView, dx: Int, dy: Int) {
                        if (fab.icon == null) return
                        if (dy > 6) fab.shrink() else if (dy < -6) fab.extend()
                    }
                })
            fab.doAfterTextChanged { updateIcon() }
        }

        if (activity !is MainActivity) {
            toolbar.setNavigationIcon(R.drawable.ic_back)
            toolbar.setNavigationOnClickListener { activity.finishAfterTransition() }
        }

        // Search sits behind an icon
        if (activity is MainActivity || activity is SubjectActivity) {
            val search = activity.findViewById<EditText>(R.id.search)
            if (search.text.isEmpty()) search.visibility = View.GONE
            toolbar.menu.add("Search").apply {
                setIcon(R.drawable.ic_search)
                setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
                setOnMenuItemClickListener {
                    if (search.visibility == View.VISIBLE) {
                        search.text.clear()
                        search.visibility = View.GONE
                    } else {
                        search.visibility = View.VISIBLE
                        search.requestFocus()
                    }
                    true
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun apply(activity: Activity) {
        activity.setTheme(AppPrefs.THEMES.getValue(AppPrefs.themeName(activity)).style)

        val theme = activity.theme
        when (AppPrefs.get(activity, "corners", "Soft")) {
            "Sharp" -> theme.applyStyle(R.style.Ovr_Sharp, true)
            "Round" -> theme.applyStyle(R.style.Ovr_Round, true)
        }
        if (AppPrefs.get(activity, "compact", "off") == "on") theme.applyStyle(R.style.Ovr_Compact, true)
        AppPrefs.ROLES.forEach { role ->
            val chosen = AppPrefs.get(activity, "role_${role.key}", "")
            role.choices.find { it.name == chosen }?.let { theme.applyStyle(it.style, true) }
        }

        if (activity is LauncherActivity) {
            // The home screen keeps the wallpaper showing through instead of a solid background
            theme.applyStyle(R.style.Ovr_Home, true)
        } else {
            // The window's own background was fixed before this theme was chosen, so it is set again here
            val background = android.util.TypedValue()
            if (theme.resolveAttribute(android.R.attr.colorBackground, background, true)) {
                activity.window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(background.data))
            }
            activity.window.setWindowAnimations(R.style.Anim_Engidion_Screen)
        }

        val scale = AppPrefs.TEXT_SIZES[AppPrefs.get(activity, "text_size", "Normal")] ?: 1f
        val resources = activity.resources
        val config = resources.configuration
        config.fontScale = Resources.getSystem().configuration.fontScale * scale
        resources.updateConfiguration(config, resources.displayMetrics)
    }
}