package com.evu.engidion

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The apps the user chose to open from Engidion. */
object MyApps {
    private fun prefs(c: Context) = c.getSharedPreferences("myapps", Context.MODE_PRIVATE)

    fun list(c: Context): List<String> =
        prefs(c).getString("list", "").orEmpty().split("\n").filter { it.isNotBlank() }

    private fun save(c: Context, packages: List<String>) =
        prefs(c).edit().putString("list", packages.joinToString("\n")).apply()

    fun add(c: Context, pkg: String) { if (pkg !in list(c)) save(c, list(c) + pkg) }
    /** Apps in the home row: the first [DOCK] of the list that are still installed. */
    fun vertical(c: Context) = c.getSharedPreferences("launcher", Context.MODE_PRIVATE).getBoolean("vertical", true)
    /** Seven fit in the list, three in the icon row. */
    fun dockSize(c: Context) = if (vertical(c)) 7 else 3
    fun docked(c: Context): List<String> =
        list(c).filter { c.packageManager.getLaunchIntentForPackage(it) != null }.take(dockSize(c))

    /** Puts [pkg] where [old] is in the row. [old] stays in the Apps screen. */
    fun replaceInDock(c: Context, pkg: String, old: String) {
        val rest = (list(c) - pkg).toMutableList()
        val at = rest.indexOf(old).coerceAtLeast(0)
        rest.add(at, pkg)
        if (rest.remove(old)) rest.add(old)
        save(c, rest)
    }

    /** Saves a dragged order. Apps not in [order] (uninstalled) are kept at the end. */
    fun reorder(c: Context, order: List<String>) = save(c, order + (list(c) - order.toSet()))

    fun remove(c: Context, pkg: String) = save(c, list(c) - pkg)

    class Entry(val pkg: String, val label: String, val icon: Drawable?)

    /** Every app that has a launcher icon. */
    fun installed(c: Context): List<Entry> {
        val pm = c.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(query, 0)
            .map { Entry(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
            .filter { it.pkg != c.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
    }

    fun entry(c: Context, pkg: String): Entry? = try {
        val pm = c.packageManager
        Entry(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(), pm.getApplicationIcon(pkg))
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    fun open(c: Context, pkg: String) {
        val launch = c.packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) c.toast("That app is no longer installed")
        else c.startActivity(launch)
    }
}

/** The app drawer: a grid of apps. Calculators come first; hold an app to remove it. */
class MyAppsActivity : AppCompatActivity() {

    private lateinit var grid: LinearLayout
    private var shownOnce = false

    private val ink get() = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
    private val muted get() = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
    private val panel get() = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY)
    private val accent get() = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary, Color.GREEN)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_back)
                setColorFilter(ink)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(TextView(context).apply {
                text = "Apps"
                textSize = 22f
                typeface = android.graphics.Typeface.SERIF
                setTextColor(ink)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(12), dp(8), dp(96)) }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(bar, LinearLayout.LayoutParams(-1, dp(56)))
            addView(android.widget.ScrollView(context).apply {
                isVerticalScrollBarEnabled = false
                addView(grid)
            }, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val add = com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton(this).apply {
            text = "Add app"
            icon = LineIcon(Icons.PLUS, MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimaryContainer, Color.BLACK))
            setOnClickListener { pick() }
        }
        val root = android.widget.FrameLayout(this).apply {
            setPadding(dp(8), 0, dp(8), 0)
            addView(column, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(add, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.BOTTOM).apply {
                setMargins(0, 0, dp(12), dp(16))
            })
        }
        setContentView(root)
        root.padForSystemBars()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::grid.isInitialized) refresh()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun appIcon(icon: Drawable?) = ImageView(this).apply {
        setImageDrawable(icon)
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(16) }
    }

    private class Tile(val label: String, val icon: Drawable?, val open: () -> Unit, val remove: (() -> Unit)?, val hideOnly: Boolean = false)

    private fun tileView(t: Tile): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(10), dp(4), dp(10))
        isClickable = true
        addView(ImageView(context).apply { setImageDrawable(t.icon) }, LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(TextView(context).apply {
            text = t.label
            textSize = 12f
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setTextColor(ink)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        setOnClickListener { t.open() }
        setOnLongClickListener {
            val remove = t.remove
            if (remove == null) {
                context.toast("${t.label} stays here")
            } else {
                menuSheet(t.label, listOf<Pair<String, () -> Unit>>(
                    "Open" to { t.open() },
                    (if (t.hideOnly) "Hide" else "Remove") to {
                        MaterialAlertDialogBuilder(this@MyAppsActivity)
                            .setTitle((if (t.hideOnly) "Hide " else "Remove ") + "${t.label}?")
                            .setMessage(if (t.hideOnly) "You can bring it back in Settings, Hidden items." else "It stays on your phone. It only leaves this drawer.")
                            .setPositiveButton(if (t.hideOnly) "Hide" else "Remove") { _, _ -> remove(); refresh() }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                ), icon = { if (it == 0) Icons.MOVE_IN else Icons.DELETE })
            }
            true
        }
    }

    private fun refresh() {
        grid.removeAllViews()
        val suite = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(panel) }
        val calcIcon = android.graphics.drawable.LayerDrawable(arrayOf(suite, LineIcon(Icons.CALC, accent))).also {
            it.setLayerInset(1, dp(14), dp(14), dp(14), dp(14))
        }
        val tiles = mutableListOf<Tile>()
        if (!Hidden.isHidden(this, "apps:Calculators")) {
            tiles.add(Tile("Calculators", calcIcon, { startActivity(Intent(this, CalculatorHubActivity::class.java)) },
                { Hidden.hide(this, "apps:Calculators") }, hideOnly = true))
        }
        MyApps.list(this).mapNotNull { MyApps.entry(this, it) }.forEach { e ->
            tiles.add(Tile(e.label, e.icon, { MyApps.open(this, e.pkg) }, { MyApps.remove(this, e.pkg) }))
        }
        if (tiles.isEmpty()) grid.addView(TextView(this).apply {
            text = "Nothing here. Tap Add app to put an app in your drawer."
            setTextColor(muted)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(60), dp(24), 0)
        })
        tiles.chunked(4).forEach { rowTiles ->
            grid.addView(LinearLayout(this).apply {
                rowTiles.forEach { addView(tileView(it), LinearLayout.LayoutParams(0, -2, 1f)) }
                repeat(4 - rowTiles.size) { addView(View(context), LinearLayout.LayoutParams(0, 1, 1f)) }
            })
        }
        if (!shownOnce) {
            shownOnce = true
            animateStagger(grid)
        }
    }

    /** A searchable list of the apps on the phone. */
    private fun pick() {
        val all = MyApps.installed(this)
        val chosen = MyApps.list(this).toSet()
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val muted = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        var shown = all
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(i: Int) = shown[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, convert: View?, parent: ViewGroup): View {
                val e = shown[i]
                return LinearLayout(this@MyAppsActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    addView(appIcon(e.icon))
                    addView(TextView(context).apply { text = e.label; textSize = 16f; setTextColor(if (e.pkg in chosen) muted else ink) },
                        LinearLayout.LayoutParams(0, -2, 1f))
                    if (e.pkg in chosen) addView(TextView(context).apply { text = "Added"; textSize = 12f; setTextColor(muted) })
                }
            }
        }
        val list = ListView(this).apply {
            this.adapter = adapter
            divider = null
            isVerticalScrollBarEnabled = false
        }
        val search = EditText(this).apply {
            hint = "Search apps"
            setSingleLine()
            noCommands()
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHigh, Color.DKGRAY))
            }
            setPadding(dp(16), dp(10), dp(16), dp(10))
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) {
                    val q = s.toString().trim().lowercase()
                    shown = if (q.isEmpty()) all else all.filter { it.label.lowercase().contains(q) }
                    adapter.notifyDataSetChanged()
                }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), 0)
            addView(search, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
            addView(list, LinearLayout.LayoutParams(-1, dp(380)))
        }
        val dialog = MaterialAlertDialogBuilder(this).setTitle("Add an app").setView(box)
            .setNegativeButton("Close", null).show()
        list.setOnItemClickListener { _, _, position, _ ->
            val e = shown[position]
            MyApps.add(this, e.pkg)
            toast("${e.label} added")
            dialog.dismiss()
            refresh()
        }
    }
}