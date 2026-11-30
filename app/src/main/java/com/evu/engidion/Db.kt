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
    val opened: Long, val attended: Int, val held: Int, val sem: Int
)

data class Item(
    val id: Long, val title: String, val type: String, val value: String,
    val mime: String, val unit: String, val fav: Boolean
)

/** One attendance entry. */
data class Mark(val id: Long, val time: Long, val present: Boolean)

class Db private constructor(private val context: Context) :
    SQLiteOpenHelper(context, "vault.db", null, 5) {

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
        onUpgrade(db, 1, 5)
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
        "SELECT s.id, s.name, s.category, COUNT(i.id), s.opened, s.attended, s.held, s.sem " +
                "FROM subjects s LEFT JOIN items i ON i.subject_id = s.id " +
                "GROUP BY s.id ORDER BY s.name COLLATE NOCASE"
    ) {
        Subject(
            it.getLong(0), it.getString(1), it.getString(2), it.getInt(3),
            it.getLong(4), it.getInt(5), it.getInt(6), it.getInt(7)
        )
    }

    fun subjects(): List<Subject> {
        val sem = Semester.current(context)
        return allSubjects().filter { it.sem == sem }
    }

    fun subject(id: Long): Subject? = allSubjects().find { it.id == id }

    private fun updateRow(table: String, id: Long, values: ContentValues) {
        writableDatabase.update(table, values, "id=?", arrayOf("$id"))
    }

    fun addSubject(name: String, category: String, sem: Int = Semester.current(context)): Long =
        writableDatabase.insert("subjects", null, ContentValues().apply {
            put("name", name)
            put("category", category)
            put("sem", sem)
        })

    fun updateSubject(id: Long, name: String, category: String) =
        updateRow("subjects", id, ContentValues().apply {
            put("name", name)
            put("category", category)
        })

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

    fun mark(subjectId: Long, present: Boolean) = transaction {
        addLog(subjectId, System.currentTimeMillis(), present)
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

    fun deleteSubject(id: Long) {
        items(id).forEach { deleteItem(it) }
        writableDatabase.delete("attendance_log", "subject_id=?", arrayOf("$id"))
        writableDatabase.delete("subjects", "id=?", arrayOf("$id"))
    }

    fun items(subjectId: Long): List<Item> = query(
        "$ITEM_COLUMNS WHERE subject_id=? ORDER BY fav DESC, id DESC", "$subjectId"
    ) { item(it) }

    fun favourites(): List<Item> = query(
        "$ITEM_COLUMNS WHERE fav=1 AND subject_id IN (SELECT id FROM subjects WHERE sem=?) " +
                "ORDER BY id DESC",
        "${Semester.current(context)}"
    ) { item(it) }

    fun addItem(
        subjectId: Long, title: String, type: String, value: String, mime: String,
        unit: String = "", fav: Boolean = false
    ) {
        writableDatabase.insert("items", null, ContentValues().apply {
            put("subject_id", subjectId)
            put("title", title)
            put("type", type)
            put("value", value)
            put("mime", mime)
            put("unit", unit)
            put("fav", if (fav) 1 else 0)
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
        writableDatabase.delete("items", "id=?", arrayOf("${item.id}"))
    }
}