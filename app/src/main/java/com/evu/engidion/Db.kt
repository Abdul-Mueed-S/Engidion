package com.evu.engidion

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/** The semester currently on screen. */
object Semester {
    const val COUNT = 8

    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun current(c: Context) = prefs(c).getInt("semester", 1)

    fun set(c: Context, value: Int) = prefs(c).edit().putInt("semester", value).apply()
}

data class Subject(
    val id: Long, val name: String, val category: String, val count: Int,
    val opened: Long, val attended: Int, val held: Int, val sem: Int,
    val color: Int = 0, val icon: String = ""
)

data class Item(
    val id: Long, val title: String, val type: String, val value: String,
    val mime: String, val unit: String, val fav: Boolean
)

/** One weekly class in the timetable. [day] follows Calendar.DAY_OF_WEEK, times are minutes. */
data class Slot(val id: Long, val subjectId: Long, val day: Int, val start: Int, val end: Int)

/** One deleted subject or file waiting in the trash. */
class TrashRow(val kind: Char, val id: Long, val title: String, val place: String, val time: Long)

/** A class whose attendance has not been registered yet. */
class Pending(val id: Long, val subjectId: Long, val subject: String, val time: Long)

/** One study session. */
class Study(val subjectId: Long, val start: Long, val minutes: Int)

/** One graded part of a subject, e.g. a quiz or the end semester exam. */
class Assessment(
    val id: Long, val subjectId: Long, val name: String,
    val score: Double, val max: Double, val weight: Double
)

/** An older copy of a file that was replaced by a newer one. */
class Version(val id: Long, val itemId: Long, val path: String, val mime: String, val time: Long)

/** A file with the subject it is in and when it was added (0 when unknown). */
class Found(val item: Item, val subjectId: Long, val subject: String, val sem: Int, val added: Long)

/** A search hit inside a file or note. */
class FileHit(val item: Item, val subjectId: Long, val subject: String, val sem: Int, val text: String?)

/** One attendance entry. */
data class Mark(val id: Long, val time: Long, val present: Boolean)

class Db private constructor(private val context: Context) :
    SQLiteOpenHelper(context, "vault.db", null, 10) {

    companion object {
        private const val ITEM_COLUMNS = "SELECT id, title, type, value, mime, unit, fav FROM items"

        @Volatile private var instance: Db? = null
        fun get(context: Context): Db = instance ?: synchronized(this) {
            instance ?: Db(context.applicationContext).also { instance = it }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE subjects(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL)")
        db.execSQL(
            "CREATE TABLE items(id INTEGER PRIMARY KEY AUTOINCREMENT, subject_id INTEGER NOT NULL, " +
                    "title TEXT NOT NULL, type TEXT NOT NULL, value TEXT NOT NULL, mime TEXT NOT NULL)"
        )
        onUpgrade(db, 1, 10)
    }

    // Each step runs once, in order, inside one transaction
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE subjects ADD COLUMN category TEXT NOT NULL DEFAULT 'General'")
            db.execSQL("ALTER TABLE subjects ADD COLUMN opened INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE subjects ADD COLUMN attended INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE subjects ADD COLUMN held INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE items ADD COLUMN unit TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE items ADD COLUMN fav INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE subjects ADD COLUMN sem INTEGER NOT NULL DEFAULT 1")
        }
        if (oldVersion < 5) {
            db.execSQL(
                "CREATE TABLE attendance_log(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "subject_id INTEGER NOT NULL, time INTEGER NOT NULL, present INTEGER NOT NULL)"
            )
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE subjects ADD COLUMN trashed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE subjects ADD COLUMN color INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE subjects ADD COLUMN icon TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE items ADD COLUMN trashed INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE timetable(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "subject_id INTEGER NOT NULL, day INTEGER NOT NULL, " +
                        "start INTEGER NOT NULL, \"end\" INTEGER NOT NULL)"
            )
            db.execSQL("CREATE TABLE ocr(item_id INTEGER PRIMARY KEY, text TEXT NOT NULL)")
        }
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE items ADD COLUMN hash TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE items ADD COLUMN added INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE pending(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "subject_id INTEGER NOT NULL, time INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE study(id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "subject_id INTEGER NOT NULL, start INTEGER NOT NULL, minutes INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE assess(id INTEGER PRIMARY KEY AUTOINCREMENT, subject_id INTEGER NOT NULL, " +
                        "name TEXT NOT NULL, score REAL NOT NULL, max REAL NOT NULL, weight REAL NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE grades(subject_id INTEGER PRIMARY KEY, credits REAL NOT NULL, points REAL NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE versions(id INTEGER PRIMARY KEY AUTOINCREMENT, item_id INTEGER NOT NULL, " +
                        "path TEXT NOT NULL, mime TEXT NOT NULL, time INTEGER NOT NULL)"
            )
        }
        if (oldVersion < 8) {
            db.execSQL(
                "CREATE TABLE termwork(subject_id INTEGER PRIMARY KEY, signed INTEGER NOT NULL DEFAULT 0, " +
                        "survey INTEGER NOT NULL DEFAULT 0)"
            )
        }
        if (oldVersion < 9) {
            // Lookups by subject or item stay quick as the library grows
            db.execSQL("CREATE INDEX idx_items_subject ON items(subject_id, trashed)")
            db.execSQL("CREATE INDEX idx_log_subject ON attendance_log(subject_id, time)")
            db.execSQL("CREATE INDEX idx_versions_item ON versions(item_id)")
            db.execSQL("CREATE INDEX idx_assess_subject ON assess(subject_id)")
            db.execSQL("CREATE INDEX idx_study_subject ON study(subject_id)")
        }
        if (oldVersion < 10) {
            db.execSQL("CREATE TABLE links(kind TEXT NOT NULL, ref INTEGER NOT NULL, item_id INTEGER NOT NULL, page INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(kind, ref, item_id))")
            db.execSQL("CREATE TABLE tags(item_id INTEGER NOT NULL, tag TEXT NOT NULL, PRIMARY KEY(item_id, tag))")
        }
    }

    private fun <T> query(sql: String, vararg args: String, map: (Cursor) -> T): List<T> =
        readableDatabase.rawQuery(sql, args).use { c ->
            buildList { while (c.moveToNext()) add(map(c)) }
        }

    private fun item(c: Cursor) = Item(
        c.getLong(0), c.getString(1), c.getString(2), c.getString(3),
        c.getString(4), c.getString(5), c.getInt(6) == 1
    )

    fun <T> transaction(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    fun allSubjects(): List<Subject> = query(
        "SELECT s.id, s.name, s.category, COUNT(i.id), s.opened, s.attended, s.held, s.sem, " +
                "s.color, s.icon " +
                "FROM subjects s LEFT JOIN items i ON i.subject_id = s.id AND i.trashed = 0 " +
                "WHERE s.trashed = 0 GROUP BY s.id ORDER BY s.name COLLATE NOCASE"
    ) { subjectOf(it) }

    private fun subjectOf(it: Cursor) = Subject(
        it.getLong(0), it.getString(1), it.getString(2), it.getInt(3),
        it.getLong(4), it.getInt(5), it.getInt(6), it.getInt(7),
        it.getInt(8), it.getString(9)
    )

    fun subjects(): List<Subject> {
        val sem = Semester.current(context)
        return HomeSort.apply(context, allSubjects().filter { it.sem == sem })
    }

    fun subject(id: Long): Subject? = query(
        "SELECT s.id, s.name, s.category, COUNT(i.id), s.opened, s.attended, s.held, s.sem, " +
                "s.color, s.icon " +
                "FROM subjects s LEFT JOIN items i ON i.subject_id = s.id AND i.trashed = 0 " +
                "WHERE s.trashed = 0 AND s.id = ? GROUP BY s.id",
        "$id"
    ) { subjectOf(it) }.firstOrNull()

    private fun updateRow(table: String, id: Long, values: ContentValues) {
        writableDatabase.update(table, values, "id=?", arrayOf("$id"))
    }

    fun addSubject(name: String, category: String, sem: Int = Semester.current(context)): Long =
        writableDatabase.insert("subjects", null, ContentValues().apply {
            put("name", name)
            put("category", category)
            put("sem", sem)
        })

    fun updateSubject(id: Long, name: String, category: String) {
        val old = subject(id)
        updateRow("subjects", id, ContentValues().apply {
            put("name", name)
            put("category", category)
        })
        // Tasks point at their subject by name, so they follow a rename.
        // Left alone when another subject of the semester shares the old name.
        if (old != null && old.name != name &&
            allSubjects().none { it.id != id && it.sem == old.sem && it.name == old.name }
        ) {
            TaskDb.get(context).renameSubject(id, old.name, name, old.sem)
        }
    }

    fun moveSubject(id: Long, sem: Int) =
        updateRow("subjects", id, ContentValues().apply { put("sem", sem) })

    fun moveSemester(from: Int, to: Int): Int = writableDatabase.update(
        "subjects", ContentValues().apply { put("sem", to) }, "sem=?", arrayOf("$from")
    )

    fun touchSubject(id: Long) = updateRow("subjects", id, ContentValues().apply {
        put("opened", System.currentTimeMillis())
    })

    fun setAttendance(id: Long, attended: Int, held: Int) =
        updateRow("subjects", id, ContentValues().apply {
            put("attended", attended)
            put("held", held)
        })

    fun log(subjectId: Long): List<Mark> = query(
        "SELECT id, time, present FROM attendance_log WHERE subject_id=? ORDER BY time DESC, id DESC",
        "$subjectId"
    ) { Mark(it.getLong(0), it.getLong(1), it.getInt(2) == 1) }

    fun addLog(subjectId: Long, time: Long, present: Boolean) {
        writableDatabase.insert("attendance_log", null, ContentValues().apply {
            put("subject_id", subjectId)
            put("time", time)
            put("present", if (present) 1 else 0)
        })
    }

    fun mark(subjectId: Long, present: Boolean) = markAt(subjectId, present, System.currentTimeMillis())

    /** Registers attendance for a class that took place at [time]. */
    fun markAt(subjectId: Long, present: Boolean, time: Long) = transaction {
        addLog(subjectId, time, present)
        writableDatabase.execSQL(
            "UPDATE subjects SET held = held + 1, attended = attended + ? WHERE id = ?",
            arrayOf<Any>(if (present) 1 else 0, subjectId)
        )
    }

    fun undoMark(subjectId: Long, mark: Mark) = transaction {
        val removed = writableDatabase.delete("attendance_log", "id=?", arrayOf("${mark.id}"))
        if (removed > 0) {
            writableDatabase.execSQL(
                "UPDATE subjects SET held = MAX(held - 1, 0), attended = MAX(attended - ?, 0) " +
                        "WHERE id = ?",
                arrayOf<Any>(if (mark.present) 1 else 0, subjectId)
            )
        }
    }

    /** Removes the dated entries of a subject but keeps its attended and held counts. */
    fun clearLog(subjectId: Long) {
        writableDatabase.delete("attendance_log", "subject_id=?", arrayOf("$subjectId"))
    }

    /** Sets the counts to zero and removes every dated entry. */
    fun resetAttendance(subjectId: Long) = transaction {
        clearLog(subjectId)
        setAttendance(subjectId, 0, 0)
    }

    /** Forgets the subject for good. Use [trashSubject] for a delete the user can undo. */
    fun deleteSubject(id: Long) {
        query("$ITEM_COLUMNS WHERE subject_id=?", "$id") { item(it) }.forEach { deleteItem(it) }
        writableDatabase.delete("attendance_log", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("timetable", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("pending", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("study", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("assess", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("grades", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("termwork", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("subjects", "id=?", arrayOf("$id"))
    }

    fun items(subjectId: Long): List<Item> = query(
        "$ITEM_COLUMNS WHERE subject_id=? AND trashed=0 ORDER BY fav DESC, id DESC", "$subjectId"
    ) { item(it) }

    fun favourites(): List<Item> = query(
        "$ITEM_COLUMNS WHERE fav=1 AND trashed=0 AND subject_id IN " +
                "(SELECT id FROM subjects WHERE sem=? AND trashed=0) " +
                "ORDER BY id DESC",
        "${Semester.current(context)}"
    ) { item(it) }

    fun addItem(
        subjectId: Long, title: String, type: String, value: String, mime: String,
        unit: String = "", fav: Boolean = false, hash: String = ""
    ): Long {
        return writableDatabase.insert("items", null, ContentValues().apply {
            put("subject_id", subjectId)
            put("title", title)
            put("type", type)
            put("value", value)
            put("mime", mime)
            put("unit", unit)
            put("fav", if (fav) 1 else 0)
            put("added", System.currentTimeMillis())
            if (hash.isNotEmpty()) put("hash", hash)
        })
    }

    fun renameItem(id: Long, title: String) =
        updateRow("items", id, ContentValues().apply { put("title", title) })

    fun setFav(id: Long, fav: Boolean) =
        updateRow("items", id, ContentValues().apply { put("fav", if (fav) 1 else 0) })

    fun deleteItem(item: Item) {
        if (item.type == "file") {
            val file = File(item.value)
            file.delete()
            file.parentFile?.delete()
        }
        versions(item.id).forEach { deleteVersion(it) }
        writableDatabase.delete("ocr", "item_id=?", arrayOf("${item.id}"))
        writableDatabase.delete("items", "id=?", arrayOf("${item.id}"))
    }

    // ---- Duplicates and older versions of files -----------------------------------

    fun setHash(id: Long, hash: String) =
        updateRow("items", id, ContentValues().apply { put("hash", hash) })

    /** A file of this subject with the same content, if there is one. */
    fun duplicate(subjectId: Long, hash: String): Item? = query(
        "$ITEM_COLUMNS WHERE subject_id=? AND trashed=0 AND hash=? LIMIT 1", "$subjectId", hash
    ) { item(it) }.firstOrNull()

    /** A link of this subject that points to the same address, if there is one. */
    fun duplicateLink(subjectId: Long, url: String): Item? {
        fun key(u: String) = u.trim().trimEnd('/').lowercase()
        return items(subjectId).firstOrNull { it.type == "link" && key(it.value) == key(url) }
    }

    /** Files saved before duplicate checks existed, which have no fingerprint yet. */
    fun unhashed(): List<Item> = query("$ITEM_COLUMNS WHERE type='file' AND trashed=0 AND hash=''") { item(it) }

    /** Points a link at its newer address. */
    fun setLinkValue(id: Long, url: String) =
        updateRow("items", id, ContentValues().apply { put("value", url) })

    fun versions(itemId: Long): List<Version> = query(
        "SELECT id, item_id, path, mime, time FROM versions WHERE item_id=? ORDER BY id DESC", "$itemId"
    ) { Version(it.getLong(0), it.getLong(1), it.getString(2), it.getString(3), it.getLong(4)) }

    /** Keeps the current file as an older version and points the item at the new file. */
    fun replaceFile(item: Item, newPath: String, newMime: String, hash: String) = transaction {
        writableDatabase.insert("versions", null, ContentValues().apply {
            put("item_id", item.id)
            put("path", item.value)
            put("mime", item.mime)
            put("time", System.currentTimeMillis())
        })
        updateRow("items", item.id, ContentValues().apply {
            put("value", newPath)
            put("mime", newMime)
            put("hash", hash)
        })
        writableDatabase.delete("ocr", "item_id=?", arrayOf("${item.id}"))
    }

    /** Makes an older version the current file; the current one becomes a version. */
    fun restoreVersion(item: Item, version: Version) = transaction {
        writableDatabase.delete("versions", "id=?", arrayOf("${version.id}"))
        replaceFile(item, version.path, version.mime, "")
    }

    fun addVersion(itemId: Long, path: String, mime: String, time: Long) {
        writableDatabase.insert("versions", null, ContentValues().apply {
            put("item_id", itemId)
            put("path", path)
            put("mime", mime)
            put("time", time)
        })
    }

    /** Every file the app holds, including older versions and what is in the trash. */
    fun allFilePaths(): List<String> = query(
        "SELECT value FROM items WHERE type='file' UNION SELECT path FROM versions"
    ) { it.getString(0) }

    fun deleteVersion(version: Version) {
        File(version.path).let {
            it.delete()
            it.parentFile?.delete()
        }
        writableDatabase.delete("versions", "id=?", arrayOf("${version.id}"))
    }

    /** Every file of every semester, for collections. */
    fun everyItem(): List<Found> = query(
        "SELECT i.id, i.title, i.type, i.value, i.mime, i.unit, i.fav, s.id, s.name, s.sem, i.added " +
                "FROM items i JOIN subjects s ON s.id = i.subject_id " +
                "WHERE i.trashed = 0 AND s.trashed = 0 ORDER BY s.sem, s.name COLLATE NOCASE, i.id DESC"
    ) {
        Found(
            Item(
                it.getLong(0), it.getString(1), it.getString(2), it.getString(3),
                it.getString(4), it.getString(5), it.getInt(6) == 1
            ),
            it.getLong(7), it.getString(8), it.getInt(9), it.getLong(10)
        )
    }

    // ---- Classes whose attendance is still open -----------------------------------

    fun addPending(subjectId: Long, time: Long) {
        // The same class is never listed twice
        if (query("SELECT id FROM pending WHERE subject_id=? AND time=?", "$subjectId", "$time") { 1 }.isNotEmpty()) return
        writableDatabase.insert("pending", null, ContentValues().apply {
            put("subject_id", subjectId)
            put("time", time)
        })
    }

    fun pending(): List<Pending> = query(
        "SELECT p.id, p.subject_id, s.name, p.time FROM pending p " +
                "JOIN subjects s ON s.id = p.subject_id WHERE s.trashed = 0 ORDER BY p.time DESC"
    ) { Pending(it.getLong(0), it.getLong(1), it.getString(2), it.getLong(3)) }

    fun deletePendingFor(subjectId: Long, time: Long) {
        writableDatabase.delete("pending", "subject_id=? AND time=?", arrayOf("$subjectId", "$time"))
    }

    fun deletePending(id: Long) {
        writableDatabase.delete("pending", "id=?", arrayOf("$id"))
    }

    fun updateSlot(id: Long, subjectId: Long, day: Int, start: Int, end: Int) =
        updateRow("timetable", id, ContentValues().apply {
            put("subject_id", subjectId)
            put("day", day)
            put("start", start)
            put("end", end)
        })

    // ---- Study time ---------------------------------------------------------------

    fun addStudy(subjectId: Long, start: Long, minutes: Int) {
        writableDatabase.insert("study", null, ContentValues().apply {
            put("subject_id", subjectId)
            put("start", start)
            put("minutes", minutes)
        })
    }

    /** Every study session of one subject. */
    fun studyFor(subjectId: Long): List<Study> = query(
        "SELECT subject_id, start, minutes FROM study WHERE subject_id=? ORDER BY start", "$subjectId"
    ) { Study(it.getLong(0), it.getLong(1), it.getInt(2)) }

    fun studySince(since: Long): List<Study> = query(
        "SELECT st.subject_id, st.start, st.minutes FROM study st " +
                "JOIN subjects s ON s.id = st.subject_id WHERE s.trashed = 0 AND st.start >= ?",
        "$since"
    ) { Study(it.getLong(0), it.getLong(1), it.getInt(2)) }

    // ---- Marks and grades ---------------------------------------------------------

    fun assessments(subjectId: Long): List<Assessment> = query(
        "SELECT id, subject_id, name, score, max, weight FROM assess WHERE subject_id=? ORDER BY id",
        "$subjectId"
    ) {
        Assessment(
            it.getLong(0), it.getLong(1), it.getString(2),
            it.getDouble(3), it.getDouble(4), it.getDouble(5)
        )
    }

    fun saveAssessment(a: Assessment): Long {
        val values = ContentValues().apply {
            put("subject_id", a.subjectId)
            put("name", a.name)
            put("score", a.score)
            put("max", a.max)
            put("weight", a.weight)
        }
        if (a.id == 0L) return writableDatabase.insert("assess", null, values)
        updateRow("assess", a.id, values)
        return a.id
    }

    fun deleteAssessment(id: Long) {
        writableDatabase.delete("assess", "id=?", arrayOf("$id"))
    }

    /** Credits and grade points of a subject, or null when not entered. */
    fun grade(subjectId: Long): Pair<Double, Double>? = query(
        "SELECT credits, points FROM grades WHERE subject_id=?", "$subjectId"
    ) { it.getDouble(0) to it.getDouble(1) }.firstOrNull()

    fun setGrade(subjectId: Long, credits: Double, points: Double) {
        writableDatabase.insertWithOnConflict(
            "grades", null,
            ContentValues().apply {
                put("subject_id", subjectId)
                put("credits", credits)
                put("points", points)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    // ---- Term work and exit survey ------------------------------------------------

    /** Whether the term-work sheet is signed and the exit survey is filled, for one subject. */
    fun termwork(subjectId: Long): Pair<Boolean, Boolean> = query(
        "SELECT signed, survey FROM termwork WHERE subject_id=?", "$subjectId"
    ) { (it.getInt(0) == 1) to (it.getInt(1) == 1) }.firstOrNull() ?: (false to false)

    fun setTermwork(subjectId: Long, signed: Boolean, survey: Boolean) {
        writableDatabase.insertWithOnConflict(
            "termwork", null,
            ContentValues().apply {
                put("subject_id", subjectId)
                put("signed", if (signed) 1 else 0)
                put("survey", if (survey) 1 else 0)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    // ---- Subject look -------------------------------------------------------------

    fun setColor(id: Long, color: Int) =
        updateRow("subjects", id, ContentValues().apply { put("color", color) })

    fun setIcon(id: Long, icon: String) =
        updateRow("subjects", id, ContentValues().apply { put("icon", icon) })

    // ---- Trash --------------------------------------------------------------------

    private fun stamp(table: String, id: Long, time: Long) =
        updateRow(table, id, ContentValues().apply { put("trashed", time) })

    fun trashSubject(id: Long) = stamp("subjects", id, System.currentTimeMillis())
    fun restoreSubject(id: Long) = stamp("subjects", id, 0L)
    fun trashItem(id: Long) = stamp("items", id, System.currentTimeMillis())
    fun restoreItem(id: Long) = stamp("items", id, 0L)

    /** Deleted subjects, and deleted files of subjects that are still here. */
    fun trash(): List<TrashRow> {
        val subjects = query(
            "SELECT id, name, sem, trashed FROM subjects WHERE trashed > 0"
        ) { TrashRow('s', it.getLong(0), it.getString(1), "Sem ${it.getInt(2)}", it.getLong(3)) }
        val items = query(
            "SELECT i.id, i.title, s.name, s.sem, i.trashed FROM items i " +
                    "JOIN subjects s ON s.id = i.subject_id " +
                    "WHERE i.trashed > 0 AND s.trashed = 0"
        ) {
            TrashRow('i', it.getLong(0), it.getString(1), "${it.getString(2)} · Sem ${it.getInt(3)}", it.getLong(4))
        }
        return (subjects + items).sortedByDescending { it.time }
    }

    fun deleteForever(row: TrashRow) {
        if (row.kind == 's') {
            deleteSubject(row.id)
        } else {
            query("$ITEM_COLUMNS WHERE id=?", "${row.id}") { item(it) }.forEach { deleteItem(it) }
        }
    }

    fun emptyTrash() = trash().forEach { deleteForever(it) }

    /** Removes what has been in the trash since before [cutoff]. */
    fun purgeTrash(cutoff: Long) = trash().filter { it.time < cutoff }.forEach { deleteForever(it) }

    // ---- Timetable ----------------------------------------------------------------

    fun slots(): List<Slot> = query(
        "SELECT t.id, t.subject_id, t.day, t.start, t.\"end\" FROM timetable t " +
                "JOIN subjects s ON s.id = t.subject_id WHERE s.trashed = 0"
    ) { Slot(it.getLong(0), it.getLong(1), it.getInt(2), it.getInt(3), it.getInt(4)) }

    fun slot(id: Long): Slot? = slots().find { it.id == id }

    fun addSlot(subjectId: Long, day: Int, start: Int, end: Int): Long =
        writableDatabase.insert("timetable", null, ContentValues().apply {
            put("subject_id", subjectId)
            put("day", day)
            put("start", start)
            put("end", end)
        })

    fun deleteSlot(id: Long) {
        writableDatabase.delete("timetable", "id=?", arrayOf("$id"))
    }

    // ---- Text found inside scans and photos ---------------------------------------

    fun setText(itemId: Long, text: String) {
        writableDatabase.insertWithOnConflict(
            "ocr", null,
            ContentValues().apply {
                put("item_id", itemId)
                put("text", text)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    /** Forgets the indexed text of one item, so it is read again at the next sweep. */
    fun forgetText(itemId: Long) {
        writableDatabase.delete("ocr", "item_id=?", arrayOf("$itemId"))
    }

    fun clearText() {
        writableDatabase.delete("ocr", null, null)
    }

    /** Photos and PDFs that have not been read yet. */
    fun unread(): List<Item> = query(
        "$ITEM_COLUMNS WHERE trashed=0 AND (mime LIKE 'image/%' OR mime LIKE 'text/%' OR mime='application/pdf') " +
                "AND id NOT IN (SELECT item_id FROM ocr)"
    ) { item(it) }

    /** Ids of files whose scanned text contains [text]. */
    fun textHits(text: String): Set<Long> {
        val like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        return query("SELECT item_id FROM ocr WHERE text LIKE ? ESCAPE '\\'", like) { it.getLong(0) }.toSet()
    }

    /** Files and notes whose name or scanned text contains [text]. */
    fun searchFiles(text: String): List<FileHit> {
        val like = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        return query(
            "SELECT i.id, i.title, i.type, i.value, i.mime, i.unit, i.fav, " +
                    "s.id, s.name, s.sem, o.text FROM items i " +
                    "JOIN subjects s ON s.id = i.subject_id LEFT JOIN ocr o ON o.item_id = i.id " +
                    "WHERE i.trashed = 0 AND s.trashed = 0 AND " +
                    "(i.title LIKE ? ESCAPE '\\' OR o.text LIKE ? ESCAPE '\\') " +
                    "ORDER BY s.sem, s.name COLLATE NOCASE LIMIT 80",
            like, like
        ) {
            FileHit(
                Item(
                    it.getLong(0), it.getString(1), it.getString(2), it.getString(3),
                    it.getString(4), it.getString(5), it.getInt(6) == 1
                ),
                it.getLong(7), it.getString(8), it.getInt(9), it.getString(10)
            )
        }
    }
}