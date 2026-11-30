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
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(JSONObject().put("subjects", subjects).toString().toByteArray())
            zip.closeEntry()
        }
        return count
    }

    /**
     * Merges the backup into the app, or replaces everything when [replace] is true.
     * The database changes are one transaction, so a failure leaves your data as it was.
     */
    fun restore(context: Context, uri: Uri, replace: Boolean): Int {
        val temp = File(context.cacheDir, "restore").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            var data: String? = null
            val files = HashMap<String, File>()
            val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read")
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == "data.json") {
                        data = zip.readBytes().decodeToString()
                    } else {
                        // Entry names are never used as paths
                        val file = File(temp, "${files.size}")
                        file.outputStream().use { zip.copyTo(it) }
                        files[entry.name] = file
                    }
                }
            }
            val subjects = JSONObject(data ?: error("Not an Engidion backup"))
                .getJSONArray("subjects")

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
            return added
        } finally {
            temp.deleteRecursively()
        }
    }
}