package com.evu.engidion

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A saved filter over the files of every subject, shown in the sidebar. */
data class Collection(
    val id: Long, val name: String, val type: String, val scope: String,
    val days: Int, val text: String
) {
    fun matches(found: Found, currentSem: Int, tags: List<String> = emptyList()): Boolean {
        val item = found.item
        val typeOk = when (type) {
            "PDFs" -> item.mime == "application/pdf"
            "Images" -> item.mime.startsWith("image/")
            "Links" -> item.type == "link"
            "Notes" -> item.mime.startsWith("text/")
            "IMP" -> item.fav
            else -> true
        }
        val semOk = scope == "All semesters" || found.sem == currentSem
        val dateOk = days == 0 ||
                (found.added > 0 && found.added >= System.currentTimeMillis() - days * 24L * 3600 * 1000)
        val textOk = text.isEmpty() || item.title.contains(text, ignoreCase = true) ||
                tags.any { it.equals(text.removePrefix("#"), ignoreCase = true) }
        return typeOk && semOk && dateOk && textOk
    }
}

object Collections {
    val TYPES = listOf("All files", "PDFs", "Images", "Links", "Notes", "IMP")
    val SCOPES = listOf("All semesters", "Current semester")
    val AGES = listOf("Any time" to 0, "Last 7 days" to 7, "Last 30 days" to 30)

    private fun prefs(c: Context) = c.getSharedPreferences("collections", Context.MODE_PRIVATE)

    fun all(c: Context): List<Collection> {
        val array = JSONArray(prefs(c).getString("list", "[]"))
        return (0 until array.length()).map {
            val o = array.getJSONObject(it)
            Collection(
                o.getLong("id"), o.getString("name"), o.getString("type"), o.getString("scope"),
                o.getInt("days"), o.optString("text")
            )
        }
    }

    private fun write(c: Context, list: List<Collection>) {
        val array = JSONArray()
        list.forEach {
            array.put(
                JSONObject().put("id", it.id).put("name", it.name).put("type", it.type)
                    .put("scope", it.scope).put("days", it.days).put("text", it.text)
            )
        }
        prefs(c).edit().putString("list", array.toString()).apply()
    }

    fun save(c: Context, item: Collection) {
        val list = all(c).toMutableList()
        val index = list.indexOfFirst { it.id == item.id }
        if (index >= 0) list[index] = item else list.add(item.copy(id = System.currentTimeMillis()))
        write(c, list)
    }

    fun delete(c: Context, id: Long) = write(c, all(c).filter { it.id != id })
}

/** Opens a file or link, or the subject it is in when nothing can show it. */
fun Context.viewFound(found: Found) {
    val item = found.item
    val intent = if (item.type == "link") {
        Intent(Intent.ACTION_VIEW, Uri.parse(item.value))
    } else {
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(
                FileProvider.getUriForFile(this, "$packageName.files", File(item.value)), item.mime
            )
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        startActivity(Intent(this, SubjectActivity::class.java).putExtra("id", found.subjectId))
    }
}

class CollectionsActivity : ListActivity() {

    private val adapter = RowAdapter(::open, ::options)
    private var shown: List<Collection> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Collections", adapter)
        findViewById<ExtendedFloatingActionButton>(R.id.fab).apply {
            visibility = android.view.View.VISIBLE
            text = "New collection"
            setIconResource(R.drawable.ic_plus)
            setOnClickListener { edit(null) }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun describe(c: Collection) = listOf(
        c.type, c.scope, ageLabel(c.days), c.text.takeIf { it.isNotEmpty() }?.let { "\"$it\"" }
    ).filterNotNull().filter { it != "Any time" }.joinToString("  ·  ")

    private fun ageLabel(days: Int) = Collections.AGES.first { it.second == days }.first

    private fun refresh() {
        shown = Collections.all(this)
        adapter.submit(
            if (shown.isEmpty()) {
                listOf(Row("No collections yet", "Save a filter such as \"PDFs added this week\"", "", trailing = Trailing.NONE))
            } else {
                shown.map { Row(it.name, describe(it), it.name.take(2).uppercase(), grouped = true) }
            }
        )
    }

    private fun open(position: Int) {
        val c = shown.getOrNull(position) ?: return
        startActivity(Intent(this, CollectionActivity::class.java).putExtra("id", c.id))
    }

    private fun options(position: Int) {
        val c = shown.getOrNull(position) ?: return
        menuSheet(
            c.name,
            listOf(
                "Edit" to { edit(c) },
                "Delete" to {
                    Collections.delete(this, c.id)
                    refresh()
                    undoBar("Collection deleted") {
                        Collections.save(this, c)
                        refresh()
                    }
                }
            )
        )
    }

    /** Name and text first, then type, semesters and age. */
    private fun edit(old: Collection?) {
        formDialog(
            if (old == null) "New collection" else "Edit collection",
            listOf(Field("Name", old?.name ?: "", proper = true), Field("Name contains, or a #tag (optional)", old?.text ?: ""))
        ) { values ->
            menuSheet("Which files", Collections.TYPES.map { t ->
                t to {
                    menuSheet("Which semesters", Collections.SCOPES.map { s ->
                        s to {
                            menuSheet("Added", Collections.AGES.map { (label, days) ->
                                label to {
                                    Collections.save(
                                        this,
                                        Collection(old?.id ?: 0L, values[0], t, s, days, values[1])
                                    )
                                    refresh()
                                }
                            }, icon = { Icons.CLOCK })
                        }
                    }, icon = { Icons.CAP })
                }
            }, icon = { Icons.FILE })
        }
    }
}

class CollectionActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::tap, ::tap)
    private var hits: List<Found> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val collection = Collections.all(this).find { it.id == intent.getLongExtra("id", 0L) }
        if (collection == null) {
            finish()
            return
        }
        setupList(collection.name, adapter)
        val sem = Semester.current(this)
        val tags = Db.get(this).allTags()
        hits = Db.get(this).everyItem().filter { collection.matches(it, sem, tags[it.item.id].orEmpty()) }
        findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).subtitle =
            "${hits.size} file(s)"
        adapter.submit(
            if (hits.isEmpty()) {
                listOf(Row("Nothing matches", "Files that fit this collection appear here", "", trailing = Trailing.NONE))
            } else {
                hits.map {
                    val item = it.item
                    Row(
                        item.title, "${it.subject}  ·  Sem ${it.sem}",
                        if (item.type == "link") "LINK" else File(item.value).extension.take(4).uppercase(),
                        if (item.type == "file") item.value else null, item.mime,
                        grouped = true, important = item.fav
                    )
                }
            }
        )
    }

    private fun tap(position: Int) {
        hits.getOrNull(position)?.let { viewFound(it) }
    }
}