package com.evu.engidion

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import java.util.Calendar
import kotlin.concurrent.thread

/** Time in front of each app, worked out from Android's own usage log on this phone. */
object ScreenTime {
    @Suppress("DEPRECATION")
    fun allowed(c: Context): Boolean {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) ==
                AppOpsManager.MODE_ALLOWED
    }

    fun dayStart(daysAgo: Int): Long = Calendar.getInstance().apply {
        add(Calendar.DATE, -daysAgo)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Milliseconds per package between [from] and [to]. */
    @Suppress("DEPRECATION")
    fun usage(c: Context, from: Long, to: Long): Map<String, Long> {
        val manager = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val events = manager.queryEvents(from, to)
        val event = UsageEvents.Event()
        val total = HashMap<String, Long>()
        // One app is in front at a time, so a new one closes the one before
        var front: String? = null
        var since = 0L
        fun close(at: Long) {
            front?.let { total[it] = (total[it] ?: 0L) + (at - since) }
            front = null
        }
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    close(event.timeStamp)
                    front = event.packageName
                    since = event.timeStamp
                }
                UsageEvents.Event.MOVE_TO_BACKGROUND -> if (event.packageName == front) close(event.timeStamp)
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> close(event.timeStamp)
            }
        }
        close(minOf(to, System.currentTimeMillis()))
        return total.filter { c.packageManager.getLaunchIntentForPackage(it.key) != null }
    }

    fun text(ms: Long): String {
        val m = ms / 60_000L
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }
}

class ScreenTimeActivity : AppCompatActivity() {

    private val adapter = RowAdapter({
        if (!ScreenTime.allowed(this)) {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            catch (e: Exception) { toast("Open Settings and search Usage access") }
        }
    }, {})
    private lateinit var chart: BarChartView

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Screen time", adapter)
        chart = BarChartView(this).apply {
            title = "Last 7 days"
            format = { "${(it / 60).toInt()}h${(it % 60).toInt()}" }
            emptyText = "Screen time will show here"
        }
        addInsight(chart)
    }

    override fun onResume() {
        super.onResume()
        if (!ScreenTime.allowed(this)) {
            adapter.submit(listOf(Row("Allow usage access", "Tap, then turn on Engidion. The data stays on this phone", "", trailing = Trailing.CHEVRON)))
            return
        }
        val app = applicationContext
        thread {
            val days = (6 downTo 0).map { ago ->
                val from = ScreenTime.dayStart(ago)
                from to ScreenTime.usage(app, from, ScreenTime.dayStart(ago - 1))
            }
            runOnUiThread { show(days) }
        }
    }

    private fun show(days: List<Pair<Long, Map<String, Long>>>) {
        chart.bars = days.mapIndexed { i, (from, apps) ->
            BarChartView.Bar(
                android.text.format.DateFormat.format("EEE", from).toString(),
                (apps.values.sum() / 60_000L).toFloat(), hot = i == days.lastIndex
            )
        }
        val today = days.last().second
        val rows = today.entries.sortedByDescending { it.value }.filter { it.value >= 60_000L }
            .mapIndexed { i, (pkg, ms) ->
                Row(
                    MyApps.entry(this, pkg)?.label ?: pkg, ScreenTime.text(ms), "", trailing = Trailing.NONE,
                    grouped = true, section = if (i == 0) "Today  ·  ${ScreenTime.text(today.values.sum())}" else null
                )
            }
        adapter.submit(rows.ifEmpty { listOf(Row("Nothing yet today", "", "", trailing = Trailing.NONE)) })
    }
}