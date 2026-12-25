package com.evu.engidion

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Process
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import java.util.Calendar
import kotlin.math.abs

/** Letters down the right edge. Slide a thumb to jump to apps starting with that letter. */
class AlphabetBar(context: Context, private val onLetter: (Char) -> Unit) : View(context) {
    private val letters = "#ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 11 * d
        setShadowLayer(3 * d, 0f, d, Color.BLACK)
    }
    private var last = -1

    override fun onDraw(canvas: Canvas) {
        val step = height.toFloat() / letters.length
        letters.forEachIndexed { i, c -> canvas.drawText("$c", width / 2f, step * i + step * 0.75f, paint) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_MOVE) {
            val i = (event.y / height * letters.length).toInt().coerceIn(0, letters.length - 1)
            if (i != last || event.actionMasked == MotionEvent.ACTION_DOWN) {
                last = i
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onLetter(letters[i])
            }
        }
        return true
    }
}

/** Up to four widgets in one space. Swipe sideways for the next one. */
class SwipeStack(context: Context) : FrameLayout(context) {
    private var index = 0
    private var x0 = 0f
    private var y0 = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    fun show(to: Int) {
        if (childCount == 0) return
        index = (to + childCount) % childCount
        for (i in 0 until childCount) getChildAt(i).visibility = if (i == index) VISIBLE else INVISIBLE
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) { x0 = ev.x; y0 = ev.y }
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && abs(ev.x - x0) > slop * 2 && abs(ev.x - x0) > abs(ev.y - y0)) {
            parent.requestDisallowInterceptTouchEvent(true)
            return true
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { x0 = event.x; y0 = event.y }
        if (event.actionMasked == MotionEvent.ACTION_UP && abs(event.x - x0) > slop * 3) show(index + if (event.x < x0) 1 else -1)
        return true
    }
}

/** What a favourite shows when swiped right. */
object Popups {
    fun app(activity: LauncherActivity, e: MyApps.Entry) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        NotifyService.items(activity).filter { it.sbn.packageName == e.pkg }.take(3).forEach {
            items.add("${it.title}  ·  ${it.text.take(40)}" to { NotifyService.open(activity, it) })
        }
        // Android shares an app's shortcuts only with the default home app
        if (Build.VERSION.SDK_INT >= 25) {
            try {
                val launcher = activity.getSystemService(LauncherApps::class.java)
                if (launcher.hasShortcutHostPermission()) {
                    val query = LauncherApps.ShortcutQuery().setPackage(e.pkg).setQueryFlags(
                        LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    )
                    launcher.getShortcuts(query, Process.myUserHandle()).orEmpty().take(4).forEach { s ->
                        items.add((s.shortLabel?.toString() ?: "Shortcut") to {
                            launcher.startShortcut(s, null, null)
                        })
                    }
                }
            } catch (ex: Exception) { }
        }
        if (activity.popupWidget(e.pkg) >= 0) items.add("Show widget" to { activity.showPopupWidget(e.pkg) })
        else items.add("Add a widget here…" to { activity.choosePopupWidget(e.pkg) })
        items.add("Remove from favourites" to { MyApps.remove(activity, e.pkg); activity.refreshDock() })
        activity.menuSheet(e.label, items)
    }

    fun subjects(activity: LauncherActivity) {
        val list = Db.get(activity).subjects()
        if (list.isEmpty()) return activity.toast("Add a subject first")
        activity.menuSheet("Subjects", list.map { s -> s.name to { subject(activity, s) } }, icon = { Icons.FOLDER })
    }

    private fun subject(activity: LauncherActivity, s: Subject) {
        val db = Db.get(activity)
        val items = mutableListOf<Pair<String, () -> Unit>>()
        fun open(target: Class<*>) = activity.startActivity(Intent(activity, target).putExtra("id", s.id))
        fun capture(mode: String) = activity.startActivity(
            Intent(activity, CaptureActivity::class.java).putExtra("mode", mode).putExtra("subject", s.id)
        )
        val now = System.currentTimeMillis()
        val next = db.slots().filter { it.subjectId == s.id }.map { ClassAlerts.nextAt(it, it.start, now) }.minOrNull()
        if (next != null) {
            val day = Calendar.getInstance().apply { timeInMillis = next }
            items.add("Next class  ·  ${android.text.format.DateFormat.format("EEE h:mm a", day)}" to { open(TimetableActivity::class.java) })
        }
        items.add("Attendance  ·  ${Attendance.percent(s)}" to { open(AttendanceActivity::class.java) })
        db.items(s.id).filter { it.fav }.take(5).forEach { item ->
            items.add("IMP  ·  ${item.title}" to { activity.viewFound(Found(item, s.id, s.name, s.sem, 0L)) })
        }
        items.add("Scan" to { capture("scan") })
        items.add("Photo" to { capture("photo") })
        items.add("Exam mode" to { open(ExamActivity::class.java) })
        items.add("Open subject" to { open(SubjectActivity::class.java) })
        activity.menuSheet(s.name, items)
    }
}