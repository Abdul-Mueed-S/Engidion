package com.evu.engidion

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** The running study session on a screen of its own. The screen stays on while it is open. */
class TimerActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (!StudyTimer.running(this)) {
            finish()
            return
        }
        setContentView(R.layout.activity_timer)
        findViewById<android.view.View>(R.id.root).padForSystemBars()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        findViewById<TextView>(R.id.timer_subject).text =
            Db.get(this).subject(StudyTimer.subject(this))?.name ?: "Studying"
        findViewById<Button>(R.id.timer_stop).setOnClickListener {
            toast("Saved ${StudyTimer.finish(this, true)} min")
            finish()
        }
        findViewById<Button>(R.id.timer_discard).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Discard this session?")
                .setMessage("The time will not be saved.")
                .setPositiveButton("Discard") { _, _ ->
                    StudyTimer.finish(this, false)
                    finish()
                }
                .setNegativeButton("Keep going", null)
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60)
        else "%02d:%02d".format(s / 60, s % 60)
    }

    private fun update() {
        if (!StudyTimer.running(this)) {
            finish()
            return
        }
        val elapsed = System.currentTimeMillis() - StudyTimer.start(this)
        val planned = StudyTimer.planned(this)
        val clockView = findViewById<TextView>(R.id.timer_clock)
        val state = findViewById<TextView>(R.id.timer_state)
        val bar = findViewById<ProgressBar>(R.id.timer_progress)
        if (planned > 0) {
            val left = planned * 60_000L - elapsed
            if (left <= 0) {
                toast("Session finished. Saved ${StudyTimer.finish(this, true)} min")
                finish()
                return
            }
            clockView.text = clock(left)
            state.text = "left of $planned min"
            bar.visibility = android.view.View.VISIBLE
            bar.progress = (elapsed * 1000 / (planned * 60_000L)).toInt()
        } else {
            clockView.text = clock(elapsed)
            state.text = "stopwatch"
            bar.visibility = android.view.View.GONE
        }
    }
}