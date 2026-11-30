package com.evu.engidion

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object Backup {

    /** Writes everything into one zip. Returns the number of items saved. */
    fun write(context: Context, uri: Uri): Int {
        val db = Db.get(context)
        var count = 0
        val output = context.contentResolver.openOutputStream(uri) ?: error("Cannot write")
        ZipOutputStream(output.buffered()).use { zip ->
            fun text(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
            val subjects = JSONArray()
            db.subjects().forEach { subject ->
                val items = JSONArray()
                db.items(subject.id).forEach { item ->
                    val json = JSONObject()
                        .put("title", item.title)
                        .put("type", item.type)
                        .put("mime", item.mime)
                        .put("unit", item.unit)
                        .put("fav", item.fav)
                    if (item.type == "link") {
                        items.put(json.put("value", item.value))
                        count++
                    } else {
                        val file = File(item.value)
                        if (file.exists()) {
                            val entry = "files/${item.id}"
                            zip.putNextEntry(ZipEntry(entry))
                            file.inputStream().use { it.copyTo(zip) }
                            zip.closeEntry()
                            items.put(json.put("entry", entry).put("fileName", file.name))
                            count++
                        }
                    }
                }
                subjects.put(
                    JSONObject()
                        .put("name", subject.name)
                        .put("category", subject.category)
                        .put("attended", subject.attended)
                        .put("held", subject.held)
                        .put("items", items)
                )
            }
            val tasks = JSONArray()
            TaskDb.get(context).all().forEach {
                tasks.put(
                    JSONObject()
                        .put("title", it.title)
                        .put("note", it.note)
                        .put("subject", it.subject)
                        .put("due", it.due)
                        .put("lead", it.lead)
                        .put("every", it.every)
                        .put("done", it.done)
                )
            }
            text("tasks.json", tasks.toString())
            text("data.json", JSONObject().put("subjects", subjects).toString())
        }
        return count
    }

    /**
     * Merges the backup into the app, or replaces everything when [replace] is true.
     * Subjects and items change in one transaction, so a failure leaves them as they were.
     */
    fun restore(context: Context, uri: Uri, replace: Boolean): Int {
        val temp = File(context.cacheDir, "restore").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            var data: String? = null
            var taskData: String? = null
            val files = HashMap<String, File>()
            val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read")
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when (entry.name) {
                        "data.json" -> data = zip.readBytes().decodeToString()
                        "tasks.json" -> taskData = zip.readBytes().decodeToString()
                        else -> {
                            // Entry names are never used as paths
                            val file = File(temp, "${files.size}")
                            file.outputStream().use { zip.copyTo(it) }
                            files[entry.name] = file
                        }
                    }
                }
            }
            val subjects = JSONObject(data ?: error("Not an Engidion backup"))
                .getJSONArray("subjects")
            val tasks = taskData?.let { JSONArray(it) }

            val db = Db.get(context)
            val oldSubjects = if (replace) db.subjects() else emptyList()
            val oldFiles = oldSubjects.flatMap { db.items(it.id) }
                .filter { it.type == "file" }
                .map { File(it.value) }

            val added = db.transaction {
                if (replace) {
                    db.writableDatabase.delete("items", null, null)
                    db.writableDatabase.delete("subjects", null, null)
                }
                var count = 0
                for (i in 0 until subjects.length()) {
                    val s = subjects.getJSONObject(i)
                    val name = s.getString("name")
                    val existing = if (replace) null else db.subjects().find { it.name == name }
                    val id = existing?.id ?: db.addSubject(name, s.getString("category"))
                    if (existing == null || existing.held == 0) {
                        db.setAttendance(id, s.optInt("attended"), s.optInt("held"))
                    }
                    val present = if (replace) emptySet() else db.items(id).map {
                        val detail = if (it.type == "link") it.value else "${File(it.value).length()}"
                        listOf(it.title, it.type, it.unit, detail)
                    }.toSet()
                    val items = s.getJSONArray("items")
                    for (j in 0 until items.length()) {
                        val o = items.getJSONObject(j)
                        val title = o.getString("title")
                        val type = o.getString("type")
                        val unit = o.optString("unit")
                        val source = if (type == "file") files[o.getString("entry")] else null
                        if (type == "file" && source == null) error("Backup is incomplete")
                        val detail = source?.length()?.toString() ?: o.getString("value")
                        if (listOf(title, type, unit, detail) in present) continue
                        val value = if (source != null) {
                            val target = Storage.newFile(context, o.getString("fileName"))
                            source.copyTo(target)
                            target.absolutePath
                        } else {
                            detail
                        }
                        db.addItem(id, title, type, value, o.getString("mime"), unit, o.optBoolean("fav"))
                        count++
                    }
                }
                count
            }

            // Old files go only after the new data is safely stored
            oldFiles.forEach {
                it.delete()
                it.parentFile?.delete()
            }
            oldSubjects.forEach { Shortcuts.remove(context, it.id) }
            if (tasks != null) restoreTasks(context, tasks, replace)
            return added
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun restoreTasks(context: Context, tasks: JSONArray, replace: Boolean) {
        val db = TaskDb.get(context)
        if (replace) {
            db.all().forEach {
                Reminders.cancel(context, it.id)
                db.delete(it.id)
            }
        }
        val present = db.all().map { it.title to it.due }.toSet()
        for (i in 0 until tasks.length()) {
            val o = tasks.getJSONObject(i)
            val task = Task(
                0L, o.getString("title"), o.optString("note"), o.optString("subject"),
                o.getLong("due"), o.optInt("lead"), o.optInt("every"), o.optBoolean("done")
            )
            if ((task.title to task.due) !in present) db.save(task)
        }
        Reminders.rescheduleAll(context)
        Widgets.refresh(context)
    }
}