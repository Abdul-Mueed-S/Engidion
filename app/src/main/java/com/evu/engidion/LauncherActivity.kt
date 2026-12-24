package com.evu.engidion

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.widget.ScrollView
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import kotlin.math.abs

/** Turning Engidion's home screen on and off, and asking Android to make it the home app. */
object HomeScreen {
    private fun component(c: Context) = ComponentName(c, LauncherActivity::class.java)

    /** The home screen is only offered to Android while this is on. */
    fun enabled(c: Context) =
        c.packageManager.getComponentEnabledSetting(component(c)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun setEnabled(c: Context, on: Boolean) {
        c.packageManager.setComponentEnabledSetting(
            component(c),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    /** True when pressing Home opens Engidion. */
    fun isDefault(c: Context): Boolean {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val found = c.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        return found?.activityInfo?.packageName == c.packageName
    }

    /** Android's own question: "Use Engidion as your home app?" */
    @Suppress("DEPRECATION")
    fun request(activity: Activity) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val roles = activity.getSystemService(android.app.role.RoleManager::class.java)
                if (roles != null && roles.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)) {
                    if (!roles.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                        activity.startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), 71)
                    }
                    return
                }
            }
            activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (e: Exception) {
            openChooser(activity)
        }
    }

    /** Android's "Default home app" screen, where the old launcher can be picked again. */
    fun openSettings(c: Context) {
        try {
            c.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try {
                c.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: Exception) {
                c.toast("Open Settings, Apps, Default apps, Home app")
            }
        }
    }

    private fun openChooser(c: Context) {
        c.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Engidion as a home screen, in the style of Nothing OS: your wallpaper, a clock, a few panels,
 * a quiet row of favourite apps, and a grouped app drawer you reach by swiping up.
 * Hold an empty spot for Home settings, Widgets, Arrange and Customisation.
 */
class LauncherActivity : AppCompatActivity() {

    private lateinit var homeLayer: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var drawer: AppDrawer
    private lateinit var clock: LinearLayout
    private var drawerOpen = false
    private var versionAtStart = 0
    private lateinit var panels: HomePanels
    private lateinit var widgetBox: LinearLayout
    private val widgetHost by lazy { AppWidgetHost(this, 1024) }
    private val widgetManager by lazy { AppWidgetManager.getInstance(this) }
    private var pendingWidget = -1
    private lateinit var widgetScroll: ScrollView
    private lateinit var hint: TextView
    private var startedAtTop = true
    private var startedOnScrollingWidgets = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val ink = Color.WHITE
    private fun prefs() = getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private fun flag(key: String, def: Boolean) = prefs().getBoolean(key, def)

    private val detector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dy = e2.y - e1.y
                val dx = e2.x - e1.x
                if (abs(dy) < dp(80) || abs(dy) < abs(dx) || abs(vy) < 600) return false
                if (!drawerOpen && dy < 0 && !startedOnScrollingWidgets) { openDrawer(); return true }
                if (drawerOpen && dy > 0 && startedAtTop) { closeDrawer(true); return true }
                return false
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        versionAtStart = AppPrefs.version(this)
        drawer = AppDrawer(this) { closeDrawer(false) }
        buildHome()
        val root = FrameLayout(this).apply {
            addView(homeLayer, FrameLayout.LayoutParams(-1, -1))
            addView(drawer.view, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)
        root.padForSystemBars()
        drawer.view.visibility = View.GONE
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (drawerOpen && !drawer.back()) closeDrawer(true) }
        })
    }

    override fun onStart() {
        super.onStart()
        if (AppPrefs.version(this) != versionAtStart) { recreate(); return }
        refreshDock()
        kotlin.concurrent.thread {
            val list = MyApps.installed(this)
            runOnUiThread { drawer.setApps(list) }
        }
        panels.refresh(false)
        try { widgetHost.startListening() } catch (e: Exception) { }
    }

    override fun onStop() {
        super.onStop()
        try { widgetHost.stopListening() } catch (e: Exception) { }
    }

    override fun onResume() {
        super.onResume()
        Morph.clear()
        if (::panels.isInitialized) panels.refresh(true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) { if (drawerOpen) closeDrawer(true) }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            startedAtTop = drawer.atTop()
            val area = android.graphics.Rect()
            startedOnScrollingWidgets = widgetScroll.getGlobalVisibleRect(area) &&
                    area.contains(ev.rawX.toInt(), ev.rawY.toInt()) && widgetScroll.canScrollVertically(1)
        }
        val flung = detector.onTouchEvent(ev)
        if (flung && ev.actionMasked == MotionEvent.ACTION_UP) {
            // A swipe must not also count as a tap on whatever was under the finger
            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    // ------------------------------------------------------------------ the home page

    private val lockDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (flag("lock", false) && !drawerOpen) {
                    if (!LockService.lock()) toast("Turn on Engidion double-tap to lock in Accessibility settings")
                }
                return false
            }
        })
    }

    private fun shadowed(view: TextView) = view.apply {
        setTextColor(ink)
        setShadowLayer(8f, 0f, 2f, 0xAA000000.toInt())
    }

    private fun buildHome() {
        homeLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(28), dp(22), dp(14))
            isClickable = true
            isLongClickable = true
            setOnLongClickListener { homeMenu(); true }
            setOnTouchListener { _, ev -> lockDetector.onTouchEvent(ev); false }
        }
        clock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clock.addView(shadowed(TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 72f
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
            setOnClickListener {
                try { startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }
                catch (e: Exception) { toast("No clock app found") }
            }
            setOnLongClickListener { homeMenu(); true }
        }))
        clock.addView(shadowed(TextClock(this).apply {
            format12Hour = "EEE, d MMM"
            format24Hour = "EEE, d MMM"
            textSize = 16f
            alpha = 0.9f
            setPadding(0, dp(4), dp(24), dp(4))
            setOnClickListener { startActivity(Intent(this@LauncherActivity, CalendarActivity::class.java)) }
            setOnLongClickListener { homeMenu(); true }
        }))
        homeLayer.addView(clock)
        clock.visibility = if (flag("clock", true)) View.VISIBLE else View.GONE

        panels = HomePanels(this)
        homeLayer.addView(panels.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        widgetBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        widgetScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(widgetBox, ViewGroup.LayoutParams(-1, -2)) }
        homeLayer.addView(widgetScroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        loadWidgets()

        hint = shadowed(TextView(this).apply {
            text = "Swipe up for apps  ·  Hold an empty spot for settings"
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
            visibility = if (flag("hint_done", false)) View.GONE else View.VISIBLE
        })
        homeLayer.addView(hint, LinearLayout.LayoutParams(-1, -2))

        dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(0x33000000) }
        }
        homeLayer.addView(dock, LinearLayout.LayoutParams(-1, -2))
    }

    /** The row of favourite apps. No background, only the icons, as on Nothing OS. */
    fun refreshDock() {
        dock.removeAllViews()
        dock.visibility = if (flag("dock", true)) View.VISIBLE else View.GONE
        fun add(icon: android.graphics.drawable.Drawable?, label: String, onClick: () -> Unit, onHold: (() -> Unit)? = null) {
            dock.addView(ImageView(this).apply {
                setImageDrawable(icon)
                contentDescription = label
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnClickListener { onClick() }
                pressable()
                if (onHold != null) setOnLongClickListener { onHold(); true }
            }, LinearLayout.LayoutParams(0, dp(60), 1f))
        }
        add(packageManager.getApplicationIcon(packageName), "Engidion", { startActivity(Intent(this, MainActivity::class.java)) })
        MyApps.list(this).mapNotNull { MyApps.entry(this, it) }.take(MyApps.DOCK).forEach { e ->
            add(e.icon, e.label, { MyApps.open(this, e.pkg) }, {
                menuSheet(e.label, listOf<Pair<String, () -> Unit>>(
                    "Remove from home row" to { MyApps.remove(this, e.pkg); refreshDock() }
                ), icon = { Icons.DELETE })
            })
        }
        add(LineIcon(Icons.GRID, ink), "All apps", { openDrawer() })
    }

    // ------------------------------------------------------------------ hold the home screen

    private fun homeMenu() {
        menuSheet(null, listOf<Pair<String, () -> Unit>>(
            "Home settings" to { homeSettings() },
            "Widgets" to { widgetsMenu() },
            "Arrange" to { arrangeMenu() },
            "Customisation" to { customisation() }
        ), icon = { listOf(Icons.SETTINGS, Icons.GRID, Icons.SORT, Icons.THEME)[it] })
    }

    private fun homeSettings() {
        val rows = listOf<Triple<String, Boolean?, () -> Unit>>(
            Triple("Show the clock", flag("clock", true), {
                flip("clock", true); clock.visibility = if (flag("clock", true)) View.VISIBLE else View.GONE
            }),
            Triple("Show the favourites row", flag("dock", true), { flip("dock", true); refreshDock() }),
            Triple("On for class and study time", FocusHome.auto(this), { FocusHome.setAuto(this, !FocusHome.auto(this)) }),
            Triple("Double-tap to lock", flag("lock", false), { flip("lock", false); lockSetting() }),
            Triple("Show apps as a list", DrawerData.listView(this), { DrawerData.setListView(this, !DrawerData.listView(this)) }),
            Triple("Add control panel tile", null, { addTile() }),
            Triple("Use my previous launcher", null, { HomeScreen.openSettings(this) }),
            Triple("Engidion settings", null, { startActivity(Intent(this, SettingsActivity::class.java)) })
        )
        menuSheet("Home settings", rows.map { (name, on, action) ->
            name to {
                action()
                // Switches keep the sheet open so several can be changed
                if (on != null && name != "Double-tap to lock") homeSettings()
            }
        }, icon = {
            when (rows[it].second) { true -> Icons.DONE; false -> Icons.NOT_DONE; null -> Icons.SETTINGS }
        })
    }

    private fun flip(key: String, def: Boolean) = prefs().edit().putBoolean(key, !flag(key, def)).apply()

    private fun addTile() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                getSystemService(android.app.StatusBarManager::class.java).requestAddTileService(
                    ComponentName(this, LauncherTileService::class.java), "Engidion home",
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_stat), mainExecutor
                ) { }
                return
            } catch (e: Exception) { }
        }
        toast("Swipe down twice, tap the pencil, and drag Engidion home into your tiles")
    }

    private fun lockSetting() {
        if (!flag("lock", false)) return
        if (!LockService.supported()) { toast("Double-tap to lock needs Android 9 or newer"); prefs().edit().putBoolean("lock", false).apply(); return }
        if (!LockService.ready()) {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Allow double-tap to lock?")
                .setMessage(getString(R.string.lock_service_description) +
                        "\n\nNo data is collected or shared. Next, turn on Engidion in Accessibility settings.")
                .setPositiveButton("I agree") { _, _ ->
                    try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { }
                }
                .setNegativeButton("No thanks") { _, _ -> prefs().edit().putBoolean("lock", false).apply() }
                .setOnCancelListener { prefs().edit().putBoolean("lock", false).apply() }
                .show()
        }
    }

    private fun customisation() {
        menuSheet("Customisation", listOf<Pair<String, () -> Unit>>(
            "Change wallpaper" to {
                try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) }
                catch (e: Exception) { toast("No wallpaper picker found") }
            },
            "Open Engidion" to { startActivity(Intent(this, MainActivity::class.java)) }
        ), icon = { listOf(Icons.CAMERA, Icons.HOME)[it] })
    }

    // ------------------------------------------------------------------ widgets from other apps

    private fun savedWidgets(): List<Int> = prefs().getString("widgets", "").orEmpty().split(",").mapNotNull { it.toIntOrNull() }
    private fun saveWidgets(ids: List<Int>) = prefs().edit().putString("widgets", ids.joinToString(",")).apply()

    private fun loadWidgets() {
        widgetBox.removeAllViews()
        savedWidgets().forEach { addWidgetView(it) }
    }

    private fun addWidgetView(id: Int) {
        val info = widgetManager.getAppWidgetInfo(id)
        if (info == null) { saveWidgets(savedWidgets() - id); return }
        val view: AppWidgetHostView = widgetHost.createView(applicationContext, id, info)
        view.setAppWidget(id, info)
        val height = maxOf(dp(72), info.minHeight)
        val w = resources.displayMetrics.widthPixels
        widgetBox.addView(view, LinearLayout.LayoutParams(-1, height).apply { bottomMargin = dp(8) })
        view.post {
            val wDp = (view.width.coerceAtLeast(w - dp(44)) / resources.displayMetrics.density).toInt()
            val hDp = (height / resources.displayMetrics.density).toInt()
            view.updateAppWidgetSize(null, wDp, hDp, wDp, hDp)
        }
    }

    private fun widgetsMenu() {
        menuSheet("Widgets", listOf<Pair<String, () -> Unit>>(
            "Add a widget" to { pickWidget() },
            "Remove a widget" to { removeWidget() },
            "Engidion panels" to { choosePanels() }
        ), icon = { listOf(Icons.PLUS, Icons.DELETE, Icons.GRID)[it] })
    }

    private fun pickWidget() {
        val pm = packageManager
        val providers = widgetManager.installedProviders.sortedBy { it.loadLabel(pm).lowercase() }
        if (providers.isEmpty()) { toast("No widgets found"); return }
        menuSheet("Add a widget", providers.map { p ->
            val app = try { pm.getApplicationLabel(pm.getApplicationInfo(p.provider.packageName, 0)).toString() } catch (e: Exception) { p.provider.packageName }
            "${p.loadLabel(pm)}  ·  $app" to { startWidget(p) }
        })
    }

    private fun startWidget(p: AppWidgetProviderInfo) {
        val id = widgetHost.allocateAppWidgetId()
        pendingWidget = id
        if (widgetManager.bindAppWidgetIdIfAllowed(id, p.provider)) {
            configureWidget(id, p)
        } else {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, p.provider), 61
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun configureWidget(id: Int, p: AppWidgetProviderInfo) {
        if (p.configure != null) {
            try { widgetHost.startAppWidgetConfigureActivityForResult(this, id, 0, 62, null); return } catch (e: Exception) { }
        }
        finishWidget(id)
    }

    private fun finishWidget(id: Int) {
        saveWidgets(savedWidgets() + id)
        addWidgetView(id)
        pendingWidget = -1
    }

    private fun cancelWidget() {
        if (pendingWidget >= 0) widgetHost.deleteAppWidgetId(pendingWidget)
        pendingWidget = -1
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidget) ?: pendingWidget
        when (requestCode) {
            61 -> if (resultCode == Activity.RESULT_OK && id >= 0) {
                val info = widgetManager.getAppWidgetInfo(id)
                if (info != null) configureWidget(id, info) else cancelWidget()
            } else cancelWidget()
            62 -> if (resultCode == Activity.RESULT_OK && id >= 0) finishWidget(id) else cancelWidget()
        }
    }

    private fun removeWidget() {
        val ids = savedWidgets()
        if (ids.isEmpty()) { toast("No widgets added yet"); return }
        val pm = packageManager
        menuSheet("Remove a widget", ids.map { id ->
            (widgetManager.getAppWidgetInfo(id)?.loadLabel(pm)?.toString() ?: "Widget") to {
                widgetHost.deleteAppWidgetId(id)
                saveWidgets(savedWidgets() - id)
                loadWidgets()
            }
        })
    }

    private fun arrangeMenu() {
        menuSheet("Arrange", listOf<Pair<String, () -> Unit>>(
            "Move a panel" to { reorderPanels() },
            "Move a widget up" to { reorderWidgets() }
        ), icon = { listOf(Icons.SORT, Icons.UP)[it] })
    }

    private fun reorderWidgets() {
        val ids = savedWidgets()
        if (ids.size < 2) { toast("Add at least two widgets to arrange them"); return }
        val pm = packageManager
        menuSheet("Tap a widget to move it up", ids.mapIndexed { i, id ->
            (widgetManager.getAppWidgetInfo(id)?.loadLabel(pm)?.toString() ?: "Widget") to {
                val moved = ids.toMutableList()
                if (i == 0) { moved.removeAt(0); moved.add(id) } else { moved[i] = moved[i - 1]; moved[i - 1] = id }
                saveWidgets(moved)
                loadWidgets()
                reorderWidgets()
            }
        })
    }

    // ------------------------------------------------------------------ choosing the panels

    private fun rebuildPanels() {
        val index = homeLayer.indexOfChild(panels.view)
        homeLayer.removeView(panels.view)
        panels = HomePanels(this)
        homeLayer.addView(panels.view, index, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        panels.refresh(true)
    }

    private fun choosePanels() {
        val order = HomePanels.order(this)
        val hidden = HomePanels.ALL.map { it.first }.filter { it !in order }
        fun name(id: String) = HomePanels.ALL.first { it.first == id }.second
        val items = (order + hidden).map { id ->
            ((if (id in order) "✓  " else "     ") + name(id)) to {
                HomePanels.save(this, if (id in order) order - id else order + id)
                rebuildPanels()
                choosePanels()
            }
        }
        menuSheet("Widgets on the home screen", items)
    }

    private fun reorderPanels() {
        val order = HomePanels.order(this)
        if (order.size < 2) { toast("Show at least two widgets to arrange them"); choosePanels(); return }
        menuSheet("Tap a widget to move it up", order.mapIndexed { i, id ->
            HomePanels.ALL.first { it.first == id }.second to {
                val moved = order.toMutableList()
                if (i == 0) { moved.removeAt(0); moved.add(id) } else { moved[i] = moved[i - 1]; moved[i - 1] = id }
                HomePanels.save(this, moved)
                rebuildPanels()
                reorderPanels()
            }
        })
    }

    // ------------------------------------------------------------------ opening and closing the drawer

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        prefs().edit().putBoolean("hint_done", true).apply()
        hint.visibility = View.GONE
        drawer.reset()
        val v = drawer.view
        v.visibility = View.VISIBLE
        v.translationY = resources.displayMetrics.heightPixels * 0.5f
        v.alpha = 0f
        v.animate().translationY(0f).alpha(1f).setDuration(300).setInterpolator(DecelerateInterpolator(1.6f)).start()
        homeLayer.animate().alpha(0.35f).scaleX(0.94f).scaleY(0.94f).setDuration(300).start()
    }

    private fun closeDrawer(animated: Boolean) {
        if (!drawerOpen) return
        drawerOpen = false
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(drawer.windowToken(), 0)
        val v = drawer.view
        if (!animated) {
            v.visibility = View.GONE
            homeLayer.animate().cancel()
            homeLayer.alpha = 1f; homeLayer.scaleX = 1f; homeLayer.scaleY = 1f
            return
        }
        v.animate().translationY(resources.displayMetrics.heightPixels * 0.5f).alpha(0f).setDuration(220)
            .withEndAction { v.visibility = View.GONE }.start()
        homeLayer.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
    }
}