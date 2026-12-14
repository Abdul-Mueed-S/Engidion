package com.evu.engidion

import android.app.Activity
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
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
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
 * Engidion as a home screen: your wallpaper, the clock, shortcuts into Engidion, a dock,
 * and an app drawer you reach by swiping up. It is offered to Android only while it is turned on in Settings.
 */
class LauncherActivity : AppCompatActivity() {

    private lateinit var homeLayer: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var grid: GridView
    private lateinit var search: EditText
    private var drawerOpen = false
    private var all: List<MyApps.Entry> = emptyList()
    private var shown: List<MyApps.Entry> = emptyList()
    private var versionAtStart = 0
    private lateinit var panels: HomePanels

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val ink = Color.WHITE
    private val muted = 0xCCFFFFFF.toInt()
    private val chip = 0x66000000

    private val detector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 == null) return false
                val dy = e2.y - e1.y
                val dx = e2.x - e1.x
                if (dy < -dp(80) && abs(dy) > abs(dx) && vy < -600) { openDrawer(); return true }
                return false
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        versionAtStart = AppPrefs.version(this)
        buildHome()
        buildDrawer()
        val root = FrameLayout(this).apply {
            addView(homeLayer, FrameLayout.LayoutParams(-1, -1))
            addView(drawer, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)
        root.padForSystemBars()
        drawer.visibility = View.GONE
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (drawerOpen) closeDrawer() }
        })
    }

    override fun onStart() {
        super.onStart()
        if (AppPrefs.version(this) != versionAtStart) { recreate(); return }
        refreshDock()
        loadApps()
        panels.refresh(false)
    }

    override fun onResume() {
        super.onResume()
        Morph.clear()
        if (::panels.isInitialized) panels.refresh(true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home again closes the drawer
        if (intent.hasCategory(Intent.CATEGORY_HOME) && drawerOpen) closeDrawer()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!drawerOpen) detector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    // ------------------------------------------------------------------ the home page

    private fun shadowed(view: TextView) = view.apply {
        setTextColor(ink)
        setShadowLayer(8f, 0f, 2f, 0xAA000000.toInt())
    }

    private fun buildHome() {
        homeLayer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(12))
            isClickable = true
            isLongClickable = true
            setOnLongClickListener { homeMenu(); true }
        }
        homeLayer.addView(shadowed(TextClock(this).apply {
            format12Hour = "h:mm"
            format24Hour = "HH:mm"
            textSize = 68f
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        }))
        homeLayer.addView(shadowed(TextClock(this).apply {
            format12Hour = "EEEE, d MMMM"
            format24Hour = "EEEE, d MMMM"
            textSize = 17f
        }))

        panels = HomePanels(this)
        homeLayer.addView(panels.view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val tiles = listOf(
            Triple(Icons.CLOCK, "Timetable", TimetableActivity::class.java),
            Triple(Icons.TASKS, "Tasks", TasksActivity::class.java),
            Triple(Icons.CALENDAR, "Calendar", CalendarActivity::class.java),
            Triple(Icons.CALC, "Calculators", CalculatorHubActivity::class.java)
        )
        val tileBox = LinearLayout(this)
        tiles.forEach { (icon, name, target) ->
            tileBox.addView(tile(icon, name) { startActivity(Intent(this@LauncherActivity, target)) },
                LinearLayout.LayoutParams(0, dp(72), 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
        }
        homeLayer.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        homeLayer.addView(tileBox, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        homeLayer.addView(shadowed(TextView(this).apply {
            text = "Swipe up for all apps"
            textSize = 12f
            gravity = Gravity.CENTER
            alpha = 0.85f
        }), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        dock = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(30).toFloat(); setColor(chip) }
        }
        homeLayer.addView(dock, LinearLayout.LayoutParams(-1, -2))
    }

    private fun tile(icon: String, name: String, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(chip) }
        isClickable = true
        addView(ImageView(context).apply { setImageDrawable(LineIcon(icon, ink)) }, LinearLayout.LayoutParams(dp(26), dp(26)))
        addView(shadowed(TextView(context).apply { text = name; textSize = 12f; gravity = Gravity.CENTER; setPadding(0, dp(6), 0, 0) }))
        setOnClickListener { action() }
    }

    private fun refreshDock() {
        dock.removeAllViews()
        fun add(icon: android.graphics.drawable.Drawable?, label: String, onClick: () -> Unit, onHold: (() -> Unit)? = null) {
            dock.addView(ImageView(this).apply {
                setImageDrawable(icon)
                contentDescription = label
                setPadding(dp(4), dp(4), dp(4), dp(4))
                setOnClickListener { onClick() }
                if (onHold != null) setOnLongClickListener { onHold(); true }
            }, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        add(packageManager.getApplicationIcon(packageName), "Engidion", { startActivity(Intent(this, MainActivity::class.java)) })
        MyApps.list(this).mapNotNull { MyApps.entry(this, it) }.take(3).forEach { e ->
            add(e.icon, e.label, { MyApps.open(this, e.pkg) }, {
                menuSheet(e.label, listOf<Pair<String, () -> Unit>>(
                    "Remove from dock" to { MyApps.remove(this, e.pkg); refreshDock() }
                ), icon = { Icons.DELETE })
            })
        }
        add(LineIcon(Icons.GRID, ink), "All apps", { openDrawer() })
    }

    private fun homeMenu() {
        menuSheet("Home screen", listOf<Pair<String, () -> Unit>>(
            "Change wallpaper" to {
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
                } catch (e: Exception) { toast("No wallpaper picker found") }
            },
            "Choose panels" to { choosePanels() },
            "Open Engidion" to { startActivity(Intent(this, MainActivity::class.java)) },
            "Home screen settings" to { startActivity(Intent(this, SettingsActivity::class.java)) },
            "Use my previous launcher" to { HomeScreen.openSettings(this) }
        ), icon = { listOf(Icons.CAMERA, Icons.GRID, Icons.HOME, Icons.SETTINGS, Icons.MOVE_IN)[it] })
    }

    // ------------------------------------------------------------------ choosing the panels

    private fun rebuildPanels() {
        val index = homeLayer.indexOfChild(panels.view)
        homeLayer.removeView(panels.view)
        panels = HomePanels(this)
        homeLayer.addView(panels.view, index, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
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
        } + listOf<Pair<String, () -> Unit>>("Change the order…" to { reorderPanels() })
        menuSheet("Panels on the home screen", items)
    }

    private fun reorderPanels() {
        val order = HomePanels.order(this)
        if (order.size < 2) { toast("Show at least two panels to change their order"); choosePanels(); return }
        menuSheet("Tap a panel to move it up", order.mapIndexed { i, id ->
            HomePanels.ALL.first { it.first == id }.second to {
                val moved = order.toMutableList()
                if (i == 0) { moved.removeAt(0); moved.add(id) } else { moved[i] = moved[i - 1]; moved[i - 1] = id }
                HomePanels.save(this, moved)
                rebuildPanels()
                reorderPanels()
            }
        })
    }

    // ------------------------------------------------------------------ the app drawer

    private fun buildDrawer() {
        val surface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurface, Color.BLACK)
        val onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val variant = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val field = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor((surface and 0x00FFFFFF) or 0xF2000000.toInt())
            setPadding(dp(14), dp(8), dp(14), 0)
            isClickable = true
        }
        drawer.addView(TextView(this).apply {
            text = "⌄"
            textSize = 26f
            gravity = Gravity.CENTER
            setTextColor(variant)
            setOnClickListener { closeDrawer() }
        }, LinearLayout.LayoutParams(-1, dp(40)))
        search = EditText(this).apply {
            hint = "Search apps"
            setSingleLine()
            setTextColor(onSurface)
            setHintTextColor(variant)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(field) }
            setPadding(dp(18), dp(12), dp(18), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { filter(s.toString()) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        drawer.addView(search, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, convert: View?, parent: ViewGroup): View {
                val e = shown[i]
                return LinearLayout(this@LauncherActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(2), dp(10), dp(2), dp(10))
                    addView(ImageView(context).apply { setImageDrawable(e.icon) }, LinearLayout.LayoutParams(dp(52), dp(52)))
                    addView(TextView(context).apply {
                        text = e.label
                        textSize = 12f
                        maxLines = 2
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER
                        setTextColor(onSurface)
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                }
            }
        }
        grid = GridView(this).apply {
            numColumns = 4
            this.adapter = adapter
            isVerticalScrollBarEnabled = false
            selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
            setOnItemClickListener { _, _, position, _ ->
                val e = shown[position]
                closeDrawer()
                MyApps.open(this@LauncherActivity, e.pkg)
            }
            setOnItemLongClickListener { _, _, position, _ -> appMenu(shown[position]); true }
        }
        drawer.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun appMenu(e: MyApps.Entry) {
        val inDock = e.pkg in MyApps.list(this)
        menuSheet(e.label, listOf<Pair<String, () -> Unit>>(
            (if (inDock) "Remove from dock" else "Add to dock") to {
                if (inDock) MyApps.remove(this, e.pkg) else MyApps.add(this, e.pkg)
                refreshDock()
            },
            "App info" to {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${e.pkg}")))
            }
        ), icon = { if (it == 0) Icons.PLUS else Icons.NOTE })
    }

    private fun loadApps() {
        kotlin.concurrent.thread {
            val list = MyApps.installed(this)
            runOnUiThread {
                all = list
                filter(if (::search.isInitialized) search.text.toString() else "")
            }
        }
    }

    private fun filter(query: String) {
        val q = query.trim().lowercase()
        shown = if (q.isEmpty()) all else all.filter { it.label.lowercase().contains(q) }
        (grid.adapter as? BaseAdapter)?.notifyDataSetChanged()
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        search.setText("")
        drawer.visibility = View.VISIBLE
        drawer.translationY = resources.displayMetrics.heightPixels * 0.35f
        drawer.alpha = 0f
        drawer.animate().translationY(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
        homeLayer.animate().alpha(0.4f).scaleX(0.96f).scaleY(0.96f).setDuration(260).start()
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(search.windowToken, 0)
        drawer.animate().translationY(resources.displayMetrics.heightPixels * 0.35f).alpha(0f).setDuration(200)
            .withEndAction { drawer.visibility = View.GONE }.start()
        homeLayer.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).start()
    }
}