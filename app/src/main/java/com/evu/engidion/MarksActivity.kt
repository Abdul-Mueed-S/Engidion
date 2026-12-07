package com.evu.engidion

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton

object Marks {
    fun target(c: android.content.Context, subjectId: Long) =
        c.getSharedPreferences("marks", android.content.Context.MODE_PRIVATE).getInt("target_$subjectId", 50)

    fun setTarget(c: android.content.Context, subjectId: Long, value: Int) =
        c.getSharedPreferences("marks", android.content.Context.MODE_PRIVATE)
            .edit().putInt("target_$subjectId", value).apply()

    fun num(v: Double) = if (v == Math.floor(v)) "${v.toInt()}" else "%.1f".format(v)

    /** Points of the final mark already earned, and how much of it has been weighed. */
    fun earned(list: List<Assessment>) = list.filter { it.max > 0 }.sumOf { it.score / it.max * it.weight }
    fun weighed(list: List<Assessment>) = list.sumOf { it.weight }

    fun summary(list: List<Assessment>, target: Int): String {
        if (list.isEmpty()) return "No marks yet"
        val e = earned(list)
        val w = weighed(list)
        val now = if (w > 0) e / w * 100 else 0.0
        val head = "Now ${num(Math.round(now * 10) / 10.0)}%  ·  ${num(Math.round(e * 10) / 10.0)} of ${num(w)} weighed"
        val left = 100 - w
        if (left <= 0.0001) return "$head\nFinal: ${num(Math.round(e * 10) / 10.0)}%"
        val need = (target - e) / left * 100
        return when {
            need <= 0 -> "$head\nTarget $target% already reached"
            need > 100 -> "$head\nTarget $target% needs ${num(Math.round(need).toDouble())}% in the rest. Out of reach"
            else -> "$head\nNeed ${num(Math.round(need * 10) / 10.0)}% in the remaining ${num(left)}% to reach $target%"
        }
    }
}

class MarksActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::open, ::open)
    private var shown: List<Subject> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Marks and grades", adapter)
        findViewById<MaterialToolbar>(R.id.toolbar).menu.add("CGPA").setOnMenuItemClickListener {
            showCgpa()
            true
        }
    }

    override fun onResume() {
        super.onResume()
        val db = Db.get(this)
        shown = db.subjects()
        adapter.submit(
            if (shown.isEmpty()) {
                listOf(Row("No subjects", "Add a subject first", "", trailing = Trailing.NONE))
            } else {
                shown.map {
                    val list = db.assessments(it.id)
                    val e = Marks.earned(list)
                    val w = Marks.weighed(list)
                    Row(
                        it.name,
                        if (list.isEmpty()) "No marks yet" else
                            "${Marks.num(Math.round(e * 10) / 10.0)} of ${Marks.num(w)} weighed  ·  ${list.size} entr${if (list.size == 1) "y" else "ies"}",
                        it.name.take(2).uppercase(), grouped = true, trailing = Trailing.CHEVRON,
                        color = it.color.takeIf { c -> c != 0 }, icon = Icons.SUBJECT[it.icon]
                    )
                }
            }
        )
    }

    private fun open(position: Int) {
        val s = shown.getOrNull(position) ?: return
        startActivity(android.content.Intent(this, SubjectMarksActivity::class.java).putExtra("id", s.id))
    }

    /** Semester GPA and the overall CGPA from the credits and grade points entered. */
    private fun showCgpa() {
        val db = Db.get(this)
        val graded = db.allSubjects().mapNotNull { s -> db.grade(s.id)?.let { s to it } }
        if (graded.isEmpty()) {
            toast("Enter credits and grade points inside a subject first")
            return
        }
        fun gpa(list: List<Pair<Subject, Pair<Double, Double>>>): String {
            val credits = list.sumOf { it.second.first }
            return if (credits <= 0) "–" else "%.2f".format(list.sumOf { it.second.first * it.second.second } / credits)
        }
        val text = (1..Semester.COUNT).filter { sem -> graded.any { it.first.sem == sem } }
            .joinToString("\n") { sem ->
                val mine = graded.filter { it.first.sem == sem }
                "Sem $sem   ${gpa(mine)}   (${Marks.num(mine.sumOf { it.second.first })} credits)"
            } + "\n\nCGPA   ${gpa(graded)}"
        MaterialAlertDialogBuilder(this).setTitle("Grade point average").setMessage(text)
            .setPositiveButton("Close", null).show()
    }
}

class SubjectMarksActivity : ListActivity() {

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::options, ::options)
    private var subject: Subject? = null
    private var list: List<Assessment> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        subject = db.subject(intent.getLongExtra("id", 0L))
        val s = subject ?: run {
            finish()
            return
        }
        setupList(s.name, adapter)
        findViewById<ExtendedFloatingActionButton>(R.id.fab).apply {
            visibility = android.view.View.VISIBLE
            text = "Add marks"
            setIconResource(R.drawable.ic_plus)
            setOnClickListener { edit(null) }
        }
        val menu = findViewById<MaterialToolbar>(R.id.toolbar).menu
        menu.add("Target %").setOnMenuItemClickListener {
            askText("Target % of final marks", "1 to 100", "${Marks.target(this, s.id)}") { text ->
                val v = text.toIntOrNull()
                if (v != null && v in 1..100) {
                    Marks.setTarget(this, s.id, v)
                    refresh()
                } else toast("Enter a number from 1 to 100")
            }
            true
        }
        menu.add("Credits and grade").setOnMenuItemClickListener {
            val old = db.grade(s.id)
            formDialog(
                "Credits and grade point",
                listOf(Field("Credits", old?.first?.let { Marks.num(it) } ?: ""), Field("Grade point (0 to 10)", old?.second?.let { Marks.num(it) } ?: ""))
            ) { v ->
                val credits = v[0].toDoubleOrNull()
                val points = v[1].toDoubleOrNull()
                if (credits != null && points != null && credits > 0 && points in 0.0..10.0) {
                    db.setGrade(s.id, credits, points)
                    toast("Saved. See CGPA on the marks list")
                } else toast("Enter credits and a grade point from 0 to 10")
            }
            true
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val s = subject ?: return
        list = db.assessments(s.id)
        val rows = mutableListOf(
            Row(Marks.summary(list, Marks.target(this, s.id)), "", "", trailing = Trailing.NONE, important = true)
        )
        list.forEachIndexed { i, a ->
            val pct = if (a.max > 0) Math.round(a.score / a.max * 1000) / 10.0 else 0.0
            rows.add(
                Row(
                    a.name, "${Marks.num(a.score)} / ${Marks.num(a.max)}  ·  ${Marks.num(pct)}%  ·  weight ${Marks.num(a.weight)}%",
                    "${Marks.num(Math.round(pct).toDouble())}", grouped = true,
                    section = if (i == 0) "Marks" else null
                )
            )
        }
        adapter.submit(rows)
    }

    private fun edit(old: Assessment?) {
        val s = subject ?: return
        formDialog(
            if (old == null) "Add marks" else "Edit marks",
            listOf(
                Field("Name, e.g. Quiz 1", old?.name ?: ""),
                Field("Score", old?.score?.let { Marks.num(it) } ?: ""),
                Field("Out of", old?.max?.let { Marks.num(it) } ?: "10"),
                Field("Weight, % of final marks", old?.weight?.let { Marks.num(it) } ?: "")
            )
        ) { v ->
            val score = v[1].toDoubleOrNull()
            val max = v[2].toDoubleOrNull()
            val weight = v[3].toDoubleOrNull()
            if (score == null || max == null || weight == null || max <= 0 || score < 0 || weight <= 0) {
                toast("Enter the score, the maximum and the weight as numbers")
            } else {
                db.saveAssessment(Assessment(old?.id ?: 0L, s.id, v[0], score, max, weight))
                refresh()
            }
        }
    }

    private fun options(position: Int) {
        val a = list.getOrNull(position - 1) ?: return
        menuSheet(
            a.name,
            listOf(
                "Edit" to { edit(a) },
                "Delete" to {
                    db.deleteAssessment(a.id)
                    refresh()
                    undoBar("Marks deleted") {
                        db.saveAssessment(a.copyNew())
                        refresh()
                    }
                }
            )
        )
    }

    private fun Assessment.copyNew() = Assessment(0L, subjectId, name, score, max, weight)
}