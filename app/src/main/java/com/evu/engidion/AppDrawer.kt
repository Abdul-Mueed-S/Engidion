package com.evu.engidion

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.color.MaterialColors

/** Which group each app belongs to, plus what the user hid or moved. Stored in prefs "drawer". */
object DrawerData {
    val ORDER = listOf(
        "Social", "Utilities", "Education", "Productivity", "Games", "Travel", "Multimedia Tools",
        "Finance", "News & Reading", "Shopping", "Health & Fitness", "Business", "Others"
    )
    const val HIDDEN = "Hidden"

    private fun prefs(c: Context) = c.getSharedPreferences("drawer", Context.MODE_PRIVATE)
    fun hidden(c: Context): Set<String> = prefs(c).getStringSet("hidden", emptySet()).orEmpty().toSet()
    fun setHidden(c: Context, pkg: String, on: Boolean) {
        val now = hidden(c).toMutableSet()
        if (on) now.add(pkg) else now.remove(pkg)
        prefs(c).edit().putStringSet("hidden", now).apply()
    }
    fun moved(c: Context, pkg: String): String? = prefs(c).getString("cat_$pkg", null)
    fun move(c: Context, pkg: String, category: String?) {
        prefs(c).edit().apply { if (category == null) remove("cat_$pkg") else putString("cat_$pkg", category) }.apply()
    }
    fun listView(c: Context) = prefs(c).getBoolean("list", false)
    fun setListView(c: Context, on: Boolean) = prefs(c).edit().putBoolean("list", on).apply()

    private val words = listOf(
        "Social" to listOf("whatsapp", "instagram", "facebook", "telegram", "snapchat", "twitter", "linkedin", "discord", "reddit", "signal", "messag", "dialer", "contacts", "mms", "phone", "threads", "gmail", "mail", "outlook"),
        "Education" to listOf("duolingo", "coursera", "byju", "unacademy", "khan", "udemy", "nptel", "classroom", "vtop", "learn", "study", "school", "edu", "swayam"),
        "Productivity" to listOf("docs", "sheets", "slides", "drive", "notion", "keep", "office", "word", "excel", "powerpoint", "onedrive", "calendar", "tasks", "engidion", "claude", "openai", "chatgpt", "gemini", "github", "note", "pdf", "scanner"),
        "Games" to listOf("game", "supercell", "pubg", "bgmi", "roblox", "minecraft", "ludo", "chess", "puzzle"),
        "Travel" to listOf("maps", "uber", "ola", "rapido", "irctc", "makemytrip", "goibibo", "redbus", "airbnb", "booking", "ixigo", "navigation", "metro", "flight", "train"),
        "Multimedia Tools" to listOf("camera", "gallery", "photos", "music", "spotify", "youtube", "vlc", "video", "player", "netflix", "hotstar", "capcut", "recorder", "wavelet", "editor", "gaana", "jiosaavn"),
        "Finance" to listOf("paytm", "phonepe", "gpay", "paisa", "bank", "hdfc", "icici", "sbi", "axis", "upi", "bhim", "zerodha", "groww", "cred", "finance", "wallet", "pay"),
        "News & Reading" to listOf("news", "kindle", "reader", "pocket", "medium", "books", "inshorts", "flipboard", "wikipedia"),
        "Shopping" to listOf("amazon", "flipkart", "myntra", "meesho", "swiggy", "zomato", "blinkit", "zepto", "shop", "ajio", "nykaa", "bigbasket", "store"),
        "Health & Fitness" to listOf("fit", "health", "strava", "cult", "healthify", "headspace", "calm", "yoga", "step", "sleep"),
        "Business" to listOf("teams", "zoom", "slack", "meet", "business", "airtel", "jio", "vodafone", "myvi", "webex"),
        "Utilities" to listOf("settings", "calculator", "clock", "files", "filemanager", "documentsui", "flashlight", "weather", "compass", "torch", "launcher", "security", "cleaner", "battery", "vpn", "wifi", "bluetooth", "nothing")
    )

    fun categoryOf(c: Context, e: MyApps.Entry): String {
        if (e.pkg in hidden(c)) return HIDDEN
        moved(c, e.pkg)?.let { return it }
        val hay = (e.pkg + " " + e.label).lowercase()
        // The category the app declares comes first, the name only fills the gaps
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                when (c.packageManager.getApplicationInfo(e.pkg, 0).category) {
                    ApplicationInfo.CATEGORY_GAME -> return "Games"
                    ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_IMAGE -> return "Multimedia Tools"
                    ApplicationInfo.CATEGORY_SOCIAL -> return "Social"
                    ApplicationInfo.CATEGORY_NEWS -> return "News & Reading"
                    ApplicationInfo.CATEGORY_MAPS -> return "Travel"
                    ApplicationInfo.CATEGORY_PRODUCTIVITY -> return "Productivity"
                }
            }
        } catch (ex: Exception) { }
        for ((cat, keys) in words) if (keys.any { hay.contains(it) }) return cat
        return "Others"
    }
}

/**
 * The Nothing style app drawer: apps sorted into rounded group cards (each showing a 2 by 2 preview),
 * a search pill at the bottom, and a menu for hidden apps and the list view.
 */
class AppDrawer(private val activity: LauncherActivity, private val onLaunch: () -> Unit) {
    val view = FrameLayout(activity)
    private val body = FrameLayout(activity)
    private val scroll = ScrollView(activity)
    private val cards = LinearLayout(activity)
    private val search: EditText
    private var all: List<MyApps.Entry> = emptyList()
    private var openGroup: String? = null
    private var query = ""

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
    private val surface = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurface, Color.BLACK)
    private val onSurface = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val variant = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val card = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)

    init {
        view.setBackgroundColor((surface and 0x00FFFFFF) or 0xEE000000.toInt())
        view.isClickable = true
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(6), dp(28), dp(8)) }
        column.addView(View(activity).apply {
            background = GradientDrawable().apply { cornerRadius = dp(3).toFloat(); setColor(variant) }
            alpha = 0.5f
        }, LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(8) })

        cards.orientation = LinearLayout.VERTICAL
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(cards, ViewGroup.LayoutParams(-1, -2))
        body.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        column.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        // search pill
        val pill = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(card) }
            setPadding(dp(16), 0, dp(6), 0)
        }
        pill.addView(ImageView(activity).apply { setImageDrawable(LineIcon("O 11 11 6 M 15.500 15.500 L 20 20", onSurface)) }, LinearLayout.LayoutParams(dp(22), dp(22)))
        search = EditText(activity).apply {
            hint = "Search"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_GO
            background = null
            setTextColor(onSurface)
            setHintTextColor(variant)
            textSize = 15f
            setPadding(dp(14), 0, dp(8), 0)
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) { query = s.toString().trim(); if (query.isNotEmpty()) { openGroup = null; letter = null }; render(false) }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
            setOnEditorActionListener { _, _, _ ->
                if (!Commands.run(activity, query)) matches().firstOrNull()?.let { launch(it) }
                true
            }
        }
        pill.addView(search, LinearLayout.LayoutParams(0, -1, 1f))
        pill.addView(ImageView(activity).apply {
            setImageDrawable(LineIcon("F O 12 5.500 1.600 F O 12 12 1.600 F O 12 18.500 1.600", onSurface))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { optionsMenu() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        column.addView(pill, LinearLayout.LayoutParams(-1, dp(52)))
        view.addView(column, FrameLayout.LayoutParams(-1, -1))
    }

    fun setApps(list: List<MyApps.Entry>) { all = list; categories.clear(); render(false) }

    /** Called when the drawer opens or closes. Returns true when the press was used to step back. */
    fun reset() { letter = null; openGroup = null; query = ""; search.setText(""); render(false) }

    private var letter: Char? = null
    fun showLetter(c: Char) { openGroup = null; search.setText(""); letter = c; render(false) }

    fun back(): Boolean { if (openGroup != null) { openGroup = null; render(true); return true }; return false }
    fun windowToken() = search.windowToken
    fun atTop() = !scroll.canScrollVertically(-1)

    /** Looking these up for every app on every redraw made the drawer stutter. */
    private var categories = HashMap<String, String>()
    private fun category(e: MyApps.Entry) = categories.getOrPut(e.pkg) { DrawerData.categoryOf(activity, e) }

    private fun matches(): List<MyApps.Entry> {
        val q = query.lowercase()
        val hidden = DrawerData.hidden(activity)
        // Names that start with the letters typed come first, so Go opens the likely app
        return all.filter { it.pkg !in hidden && it.label.lowercase().contains(q) }
            .sortedBy { !it.label.lowercase().startsWith(q) }
    }

    private fun launch(e: MyApps.Entry) { onLaunch(); MyApps.open(activity, e.pkg) }

    private fun groups(): List<Pair<String, List<MyApps.Entry>>> {
        val map = all.groupBy { category(it) }
        return (DrawerData.ORDER + DrawerData.HIDDEN).mapNotNull { name ->
            val apps = map[name].orEmpty()
            if (apps.isEmpty() && name != DrawerData.HIDDEN) null else name to apps
        }
    }

    // ------------------------------------------------------------------ drawing

    private fun render(animate: Boolean) {
        cards.removeAllViews()
        when {
            query.isNotEmpty() -> appGrid(matches(), null)
            letter != null -> appGrid(all.filter {
                val first = it.label.firstOrNull()?.uppercaseChar() ?: '#'
                it.pkg !in DrawerData.hidden(activity) && (if (letter == '#') first !in 'A'..'Z' else first == letter)
            }, null)
            openGroup != null -> {
                val name = openGroup!!
                appGrid(groups().firstOrNull { it.first == name }?.second.orEmpty(), name)
            }
            DrawerData.listView(activity) -> appGrid(all.filter { it.pkg !in DrawerData.hidden(activity) }, null)
            else -> groupCards()
        }
        scroll.scrollTo(0, 0)
        if (animate) {
            for (i in 0 until cards.childCount) {
                cards.getChildAt(i).apply {
                    alpha = 0f
                    translationY = dp(24).toFloat()
                    animate().alpha(1f).translationY(0f).setStartDelay(i * 25L).setDuration(220).start()
                }
            }
        }
    }

    private fun icon(e: MyApps.Entry, size: Int) = ImageView(activity).apply { setImageDrawable(e.icon) }.also { it.minimumWidth = size }

    private fun groupCards() {
        val gs = groups()
        var i = 0
        while (i < gs.size) {
            val row = LinearLayout(activity)
            for (j in 0..1) {
                val g = gs.getOrNull(i + j)
                row.addView(if (g != null) groupCard(g.first, g.second) else View(activity),
                    LinearLayout.LayoutParams(0, dp(150), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            cards.addView(row, LinearLayout.LayoutParams(-1, -2))
            i += 2
        }
    }

    private fun groupCard(name: String, apps: List<MyApps.Entry>): View {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(card) }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            isClickable = true
            pressable()
            setOnClickListener {
                openGroup = name
                render(true)
            }
        }
        box.addView(TextView(activity).apply {
            text = name
            textSize = 14f
            setTextColor(onSurface)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val grid = GridLayout(activity).apply { columnCount = 2; rowCount = 2 }
        val show = apps.take(4)
        for (k in 0 until 4) {
            val cell = FrameLayout(activity)
            val e = show.getOrNull(k)
            if (e != null) {
                if (k == 3 && apps.size > 4) {
                    // The fourth slot shows a tiny preview of everything else
                    val mini = GridLayout(activity).apply { columnCount = 2; rowCount = 2 }
                    apps.drop(3).take(4).forEach { m ->
                        mini.addView(ImageView(activity).apply { setImageDrawable(m.icon) }, GridLayout.LayoutParams().apply { width = dp(17); height = dp(17); setMargins(dp(1), dp(1), dp(1), dp(1)) })
                    }
                    cell.addView(mini, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                } else cell.addView(ImageView(activity).apply { setImageDrawable(e.icon) }, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER))
            }
            grid.addView(cell, GridLayout.LayoutParams(GridLayout.spec(k / 2, 1f), GridLayout.spec(k % 2, 1f)).apply { width = 0; height = 0 })
        }
        box.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(6) })
        return box
    }

    private fun appGrid(apps: List<MyApps.Entry>, title: String?) {
        if (title != null) {
            val bar = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), 0, 0, 0) }
            bar.addView(TextView(activity).apply {
                text = "‹"
                textSize = 30f
                gravity = Gravity.CENTER
                setTextColor(onSurface)
                setOnClickListener { back() }
            }, LinearLayout.LayoutParams(dp(44), dp(48)))
            bar.addView(TextView(activity).apply { text = title; textSize = 18f; setTextColor(onSurface); typeface = Typeface.DEFAULT_BOLD })
            cards.addView(bar, LinearLayout.LayoutParams(-1, dp(52)))
        }
        if (apps.isEmpty()) {
            cards.addView(TextView(activity).apply {
                text = if (query.isNotEmpty()) "No apps found" else "Nothing here yet. Hold an app and choose Hide to put it here."
                setTextColor(variant)
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(60), dp(24), 0)
            })
            return
        }
        val columns = 4
        var i = 0
        while (i < apps.size) {
            val row = LinearLayout(activity)
            for (j in 0 until columns) {
                val e = apps.getOrNull(i + j)
                row.addView(if (e != null) appCell(e) else View(activity), LinearLayout.LayoutParams(0, -2, 1f))
            }
            cards.addView(row, LinearLayout.LayoutParams(-1, -2))
            i += columns
        }
    }

    private fun appCell(e: MyApps.Entry) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(2), dp(10), dp(2), dp(10))
        addView(ImageView(activity).apply { setImageDrawable(e.icon) }, LinearLayout.LayoutParams(dp(52), dp(52)))
        addView(TextView(activity).apply {
            text = e.label
            textSize = 12f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(onSurface)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        pressable()
        setOnClickListener { launch(e) }
        setOnLongClickListener { appMenu(e); true }
    }

    // ------------------------------------------------------------------ menus

    private fun appMenu(e: MyApps.Entry) {
        val inDock = e.pkg in MyApps.docked(activity)
        val isHidden = e.pkg in DrawerData.hidden(activity)
        activity.menuSheet(e.label, listOf<Pair<String, () -> Unit>>(
            (if (inDock) "Remove from home row" else "Add to home row") to {
                if (inDock) MyApps.remove(activity, e.pkg) else addToDock(e)
                activity.refreshDock()
            },
            "Move to group" to { moveMenu(e) },
            (if (isHidden) "Unhide" else "Hide") to { DrawerData.setHidden(activity, e.pkg, !isHidden); categories.clear(); render(false) },
            "App info" to { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${e.pkg}"))) },
            "Uninstall" to {
                try { activity.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.pkg}"))) }
                catch (ex: Exception) { activity.toast("Can't uninstall this app") }
            }
        ), icon = { listOf(Icons.HOME, Icons.FOLDER, Icons.SORT, Icons.NOTE, Icons.DELETE)[it] })
    }

    /** The row holds a few apps: when it is full, ask which one gives up its place. */
    private fun addToDock(e: MyApps.Entry) {
        val row = MyApps.docked(activity)
        if (row.size < MyApps.dockSize(activity)) {
            MyApps.add(activity, e.pkg)
            return
        }
        activity.menuSheet("Home row is full. Replace…", row.mapNotNull { MyApps.entry(activity, it) }.map { old ->
            old.label to {
                MyApps.replaceInDock(activity, e.pkg, old.pkg)
                activity.refreshDock()
            }
        })
    }

    private fun moveMenu(e: MyApps.Entry) {
        val items = DrawerData.ORDER.map { name -> name to { DrawerData.move(activity, e.pkg, name); categories.clear(); render(false) } } +
                listOf<Pair<String, () -> Unit>>("Automatic" to { DrawerData.move(activity, e.pkg, null); categories.clear(); render(false) })
        activity.menuSheet("Move ${e.label} to", items, current = DrawerData.moved(activity, e.pkg))
    }

    private fun optionsMenu() {
        val list = DrawerData.listView(activity)
        activity.menuSheet(null, listOf<Pair<String, () -> Unit>>(
            (if (list) "Show groups" else "Show as a list") to { DrawerData.setListView(activity, !list); openGroup = null; render(true) },
            "Hidden apps" to { openGroup = DrawerData.HIDDEN; query = ""; search.setText(""); render(true) },
            "Reset my groups" to {
                activity.confirm("Put every app back in its automatic group?") {
                    all.forEach { DrawerData.move(activity, it.pkg, null) }
                    categories.clear()
                    render(true)
                }
            }
        ), icon = { listOf(Icons.SORT, Icons.FOLDER, Icons.UNDO)[it] })
    }
}
/** A small dip while held, so every tap is felt. Clicks and long presses work as before. */
@android.annotation.SuppressLint("ClickableViewAccessibility")
fun View.pressable() = setOnTouchListener { v, event ->
    when (event.actionMasked) {
        android.view.MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
        android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
            v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
    }
    false
}