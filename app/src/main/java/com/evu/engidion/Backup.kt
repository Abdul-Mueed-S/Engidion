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

    private val SORT_KEYS = listOf("subjects", "items", "tasks", "attendance")

    private fun sortPrefs(context: Context) =
        context.getSharedPreferences("sorting", Context.MODE_PRIVATE)

    /** Each id's place in the hand-made order. */
    private fun places(context: Context, key: String, ids: List<Long>): Map<Long, Int> =
        Sorting.manual(context, key, ids) { it }.withIndex().associate { it.value to it.index }

    /** Saves restored cards in the order they had when backed up. */
    private fun restoreOrder(context: Context, key: String, placed: List<Pair<Int, Long>>) {
        if (placed.isNotEmpty()) {
            Sorting.saveOrder(context, key, placed.sortedBy { it.first }.map { it.second })
        }
    }

    private fun itemsOf(db: Db, subject: Subject, pick: Selection?): List<Item> =
        if (pick?.files == false) emptyList() else db.items(subject.id)

    /** Writes every semester into one zip, or only what [pick] ticks. Returns the number of items saved. */
    fun write(context: Context, uri: Uri, pick: Selection? = null): Int {
        val keys = HashMap<String, Map<Long, String>>()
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
            // Written oldest first, so a restore keeps the order of creation
            val allSubjects = db.allSubjects().sortedBy { it.id }
                .filter { pick == null || it.id in pick.subjects }
            val subjectPlaces = places(context, "order_subjects", allSubjects.map { it.id })
            val itemPlaces = places(
                context, "order_items",
                allSubjects.flatMap { itemsOf(db, it, pick) }.map { it.id }.sorted()
            )
            allSubjects.forEach { subject ->
                val items = JSONArray()
                itemsOf(db, subject, pick).sortedBy { it.id }.forEach { item ->
                    val json = JSONObject()
                        .put("title", item.title)
                        .put("type", item.type)
                        .put("mime", item.mime)
                        .put("unit", item.unit)
                        .put("fav", item.fav)
                        .put("order", itemPlaces[item.id])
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
                            json.put("tags", JSONArray(db.tags(item.id)))
                            if (pick?.versions != false) json.put("pinned", "${item.id}" in Pins.ids(context))
                            if (pick?.versions != false) {
                                val links = JSONArray()
                                db.linksOf(item.id).forEach { (kind, ref, page) ->
                                    keys.getOrPut(kind) { LinkKeys.all(context, kind) }[ref]?.let { key ->
                                        links.put(JSONObject().put("kind", kind).put("key", key).put("page", page))
                                    }
                                }
                                json.put("links", links)
                            }
                            if (pick?.versions != false) {
                                val older = JSONArray()
                                db.versions(item.id).sortedBy { it.id }.forEach { v ->
                                    val old = File(v.path)
                                    if (old.exists()) {
                                        val name = "versions/${v.id}"
                                        zip.putNextEntry(ZipEntry(name))
                                        old.inputStream().use { it.copyTo(zip) }
                                        zip.closeEntry()
                                        older.put(
                                            JSONObject().put("entry", name).put("fileName", old.name)
                                                .put("mime", v.mime).put("time", v.time)
                                        )
                                    }
                                }
                                json.put("versions", older)
                            }
                        }
                    }
                }
                val log = JSONArray()
                val withAttendance = pick?.attendance != false
                (if (withAttendance) db.log(subject.id) else emptyList()).forEach {
                    log.put(JSONObject().put("time", it.time).put("present", it.present))
                }
                val slots = JSONArray()
                db.slots().filter { it.subjectId == subject.id }.forEach {
                    slots.put(
                        JSONObject().put("day", it.day).put("start", it.start).put("end", it.end)
                    )
                }
                val extra = JSONObject()
                if (pick?.marks != false) {
                    val assess = JSONArray()
                    db.assessments(subject.id).forEach {
                        assess.put(
                            JSONObject().put("name", it.name).put("score", it.score)
                                .put("max", it.max).put("weight", it.weight)
                        )
                    }
                    extra.put("assess", assess)
                    db.grade(subject.id)?.let { extra.put("credits", it.first).put("points", it.second) }
                    val (signed, survey) = db.termwork(subject.id)
                    extra.put("signed", signed).put("survey", survey)
                    extra.put("target", Marks.target(context, subject.id))
                    val study = JSONArray()
                    db.studyFor(subject.id).forEach {
                        study.put(JSONObject().put("start", it.start).put("minutes", it.minutes))
                    }
                    extra.put("study", study)
                }
                subjects.put(
                    JSONObject()
                        .put("marks", if (pick?.marks != false) extra else null)
                        .put("color", subject.color)
                        .put("icon", subject.icon)
                        .put("slots", slots)
                        .put("name", subject.name)
                        .put("category", subject.category)
                        .put("sem", subject.sem)
                        .put("attended", if (withAttendance) subject.attended else 0)
                        .put("held", if (withAttendance) subject.held else 0)
                        .put("order", subjectPlaces[subject.id])
                        .put("log", log)
                        .put("items", items)
                )
            }
            val tasks = JSONArray()
            val allTasks = TaskDb.get(context).everything().sortedBy { it.id }
                .filter { pick == null || it.id in pick.tasks }
            val taskPlaces = places(context, "order_tasks", allTasks.map { it.id })
            allTasks.forEach {
                tasks.put(
                    JSONObject()
                        .put("title", it.title)
                        .put("note", it.note)
                        .put("subject", it.subject)
                        .put("due", it.due)
                        .put("lead", it.lead)
                        .put("every", it.every)
                        .put("done", it.done)
                        .put("sem", it.sem)
                        .put("kind", it.kind)
                        .put("estimate", Estimate.of(context, it.id))
                        .put(
                            "steps",
                            JSONArray().also { arr ->
                                TaskDb.get(context).steps(it.id).forEach { st ->
                                    arr.put(JSONObject().put("text", st.text).put("done", st.done))
                                }
                            }
                        )
                        .put("order", taskPlaces[it.id])
                )
            }
            text("tasks.json", tasks.toString())
            val sorting = JSONObject()
            SORT_KEYS.forEach { sorting.put(it, sortPrefs(context).getString(it, null)) }
            text(
                "data.json",
                JSONObject().put("subjects", subjects).put("sorting", sorting)
                    .apply { if (pick?.versions != false) put("rules", Rules.raw(context)) }
                    .toString()
            )
        }
        return count
    }

    /**
     * Merges the backup into the app, or replaces everything when [replace] is true.
     * Both databases change inside transactions, so a failure leaves the data as it was.
     */
    fun restore(context: Context, uri: Uri, replace: Boolean, pick: Selection? = null): Int {
        val temp = File(context.cacheDir, "restore").apply {
            deleteRecursively()
            mkdirs()
        }
        // Files copied into the app by this restore, removed again if it fails
        val created = mutableListOf<File>()
        val toLink = mutableListOf<Pair<Long, JSONArray>>()
        var committed = false
        fun keep(source: File, name: String): String {
            val target = Storage.newFile(context, name)
            created.add(target)
            source.copyTo(target)
            return target.absolutePath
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
            val root = JSONObject(data ?: error("Not an Engidion backup"))
            val subjects = root.getJSONArray("subjects")
            val tasks = taskData?.let { JSONArray(it) }

            val db = Db.get(context)
            val oldSubjects = if (replace) db.allSubjects() else emptyList()
            val oldFiles = if (replace) db.allFilePaths().map { File(it) } else emptyList()
            val taskDb = TaskDb.get(context)
            val oldTasks = if (replace && tasks != null) {
                (taskDb.everything() + taskDb.trashed().map { it.first }).map { it.id }
            } else {
                emptyList()
            }

            val subjectOrder = mutableListOf<Pair<Int, Long>>()
            val itemOrder = mutableListOf<Pair<Int, Long>>()

            val added = db.transaction {
                if (replace) {
                    db.writableDatabase.delete("ocr", null, null)
                    db.writableDatabase.delete("links", null, null)
                    db.writableDatabase.delete("tags", null, null)
                    db.writableDatabase.delete("versions", null, null)
                    db.writableDatabase.delete("pending", null, null)
                    db.writableDatabase.delete("timetable", null, null)
                    db.writableDatabase.delete("items", null, null)
                    db.writableDatabase.delete("attendance_log", null, null)
                    db.writableDatabase.delete("assess", null, null)
                    db.writableDatabase.delete("grades", null, null)
                    db.writableDatabase.delete("termwork", null, null)
                    db.writableDatabase.delete("study", null, null)
                    db.writableDatabase.delete("subjects", null, null)
                }
                var count = 0
                for (i in 0 until subjects.length()) {
                    if (pick != null && i.toLong() !in pick.subjects) continue
                    val s = subjects.getJSONObject(i)
                    val name = s.getString("name")
                    val sem = s.optInt("sem", 1)
                    val existing = if (replace) null
                    else db.allSubjects().find { it.name == name && it.sem == sem }
                    val id = existing?.id ?: db.addSubject(name, s.getString("category"), sem)
                    // Subjects already here keep their current place
                    if (existing == null && s.has("order")) subjectOrder.add(s.getInt("order") to id)
                    if (existing == null) {
                        if (s.optInt("color") != 0) db.setColor(id, s.getInt("color"))
                        if (s.optString("icon").isNotEmpty()) db.setIcon(id, s.getString("icon"))
                        s.optJSONArray("slots")?.let { slots ->
                            for (k in 0 until slots.length()) {
                                val slot = slots.getJSONObject(k)
                                db.addSlot(id, slot.getInt("day"), slot.getInt("start"), slot.getInt("end"))
                            }
                        }
                    }
                    if ((existing == null || existing.held == 0) && pick?.attendance != false) {
                        db.setAttendance(id, s.optInt("attended"), s.optInt("held"))
                        val log = s.optJSONArray("log")
                        if (log != null && db.log(id).isEmpty()) {
                            for (k in 0 until log.length()) {
                                val mark = log.getJSONObject(k)
                                db.addLog(id, mark.getLong("time"), mark.getBoolean("present"))
                            }
                        }
                    }
                    val m = s.optJSONObject("marks")
                    if (m != null && pick?.marks != false) {
                        // What this phone already has for the subject is never overwritten
                        if (existing == null || db.assessments(id).isEmpty()) {
                            m.optJSONArray("assess")?.let { list ->
                                for (k in 0 until list.length()) {
                                    val a = list.getJSONObject(k)
                                    db.saveAssessment(
                                        Assessment(
                                            0L, id, a.getString("name"), a.getDouble("score"),
                                            a.getDouble("max"), a.getDouble("weight")
                                        )
                                    )
                                }
                            }
                        }
                        if (m.has("credits") && db.grade(id) == null) {
                            db.setGrade(id, m.getDouble("credits"), m.getDouble("points"))
                        }
                        if (existing == null || db.termwork(id) == (false to false)) {
                            db.setTermwork(id, m.optBoolean("signed"), m.optBoolean("survey"))
                        }
                        if (existing == null && m.has("target")) Marks.setTarget(context, id, m.getInt("target"))
                        if (existing == null || db.studyFor(id).isEmpty()) {
                            m.optJSONArray("study")?.let { list ->
                                for (k in 0 until list.length()) {
                                    val st = list.getJSONObject(k)
                                    db.addStudy(id, st.getLong("start"), st.getInt("minutes"))
                                }
                            }
                        }
                    }
                    val present = if (replace) emptySet() else db.items(id).map {
                        val detail = if (it.type == "link") it.value else "${File(it.value).length()}"
                        listOf(it.title, it.type, detail)
                    }.toSet()
                    val items = if (pick?.files == false) JSONArray() else s.getJSONArray("items")
                    for (j in 0 until items.length()) {
                        val o = items.getJSONObject(j)
                        val title = o.getString("title")
                        val type = o.getString("type")
                        val source = if (type == "file") files[o.getString("entry")] else null
                        if (type == "file" && source == null) error("Backup is incomplete")
                        val detail = source?.length()?.toString() ?: o.getString("value")
                        if (listOf(title, type, detail) in present) continue
                        val value = if (source != null) keep(source, o.getString("fileName")) else detail
                        val itemId = db.addItem(
                            id, title, type, value, o.getString("mime"),
                            o.optString("unit"), o.optBoolean("fav")
                        )
                        if (o.has("order")) {
                            itemOrder.add(o.getInt("order") to itemId)
                        }
                        if (o.optBoolean("pinned") && "$itemId" !in Pins.ids(context)) Pins.toggle(context, itemId)
                        o.optJSONArray("tags")?.let { t -> db.setTags(itemId, List(t.length()) { t.getString(it) }) }
                        o.optJSONArray("links")?.let { toLink.add(itemId to it) }
                        o.optJSONArray("versions")?.let { older ->
                            for (k in 0 until older.length()) {
                                val v = older.getJSONObject(k)
                                val old = files[v.getString("entry")] ?: error("Backup is incomplete")
                                db.addVersion(itemId, keep(old, v.getString("fileName")), v.getString("mime"), v.getLong("time"))
                            }
                        }
                        count++
                    }
                }
                // Inside the same transaction: a bad task list undoes the subjects too
                if (tasks != null) restoreTasks(context, tasks, replace, pick)
                // Tasks, classes and marks are in place now, so attachments can find them again
                val ids = HashMap<String, Map<String, Long>>()
                toLink.forEach { (item, links) ->
                    for (k in 0 until links.length()) {
                        val l = links.getJSONObject(k)
                        val kind = l.getString("kind")
                        val found = ids.getOrPut(kind) { LinkKeys.all(context, kind).entries.associate { it.value to it.key } }
                        found[l.getString("key")]?.let { db.link(kind, it, item, l.optInt("page")) }
                    }
                }
                count
            }
            committed = true

            // Old files go only after the new data is safely stored
            oldFiles.forEach {
                it.delete()
                it.parentFile?.delete()
            }
            oldSubjects.forEach { Shortcuts.remove(context, it.id) }

            restoreOrder(context, "order_subjects", subjectOrder)
            restoreOrder(context, "order_items", itemOrder)
            // Your own rules come back when everything is replaced, or when there are none here yet
            val rules = root.optString("rules")
            if (rules.isNotEmpty() && (replace || Rules.all(context).isEmpty())) {
                Rules.save(context, Rules.parse(rules))
            }
            val sorting = root.optJSONObject("sorting")
            if (sorting != null) {
                val editor = sortPrefs(context).edit()
                SORT_KEYS.filter { sorting.has(it) && (replace || !sortPrefs(context).contains(it)) }
                    .forEach { editor.putString(it, sorting.getString(it)) }
                editor.apply()
            }
            oldTasks.forEach { Reminders.cancel(context, it) }
            Reminders.rescheduleAll(context)
            Widgets.refresh(context)
            Ocr.sweep(context)
            return added
        } finally {
            if (!committed) created.forEach {
                it.delete()
                it.parentFile?.delete()
            }
            temp.deleteRecursively()
        }
    }

    private fun restoreTasks(context: Context, tasks: JSONArray, replace: Boolean, pick: Selection?) {
        val db = TaskDb.get(context)
        db.transaction {
            if (replace) db.clearAll()
            val present = db.everything().map { Triple(it.title, it.due, it.sem) }.toSet()
            val order = mutableListOf<Pair<Int, Long>>()
            for (i in 0 until tasks.length()) {
                if (pick != null && i.toLong() !in pick.tasks) continue
                val o = tasks.getJSONObject(i)
                val task = Task(
                    0L, o.getString("title"), o.optString("note"), o.optString("subject"),
                    o.getLong("due"), o.optInt("lead"), o.optInt("every"), o.optBoolean("done"),
                    o.optInt("sem", 1), o.optString("kind")
                )
                if (Triple(task.title, task.due, task.sem) !in present) {
                    val id = db.save(task)
                    if (o.optInt("estimate") > 0) Estimate.set(context, id, o.getInt("estimate"))
                    o.optJSONArray("steps")?.let { list ->
                        for (k in 0 until list.length()) {
                            val st = list.getJSONObject(k)
                            db.addStep(id, st.getString("text"))
                            if (st.optBoolean("done")) db.steps(id).lastOrNull()?.let { db.setStep(it.id, true) }
                        }
                    }
                    if (o.has("order")) order.add(o.getInt("order") to id)
                }
            }
            restoreOrder(context, "order_tasks", order)
        }
    }
}