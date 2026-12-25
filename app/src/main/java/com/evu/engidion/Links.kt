package com.evu.engidion

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase

/** "This belongs to that": files attached to tasks, marks and classes, and tags on files. */
fun Db.link(kind: String, ref: Long, item: Long, page: Int) {
    writableDatabase.insertWithOnConflict("links", null, ContentValues().apply {
        put("kind", kind); put("ref", ref); put("item_id", item); put("page", page)
    }, SQLiteDatabase.CONFLICT_REPLACE)
}

fun Db.unlink(kind: String, ref: Long, item: Long) {
    writableDatabase.delete("links", "kind=? AND ref=? AND item_id=?", arrayOf(kind, "$ref", "$item"))
}

/** Attached files that still exist, each with its page (0 means the whole file). */
fun Db.linked(kind: String, ref: Long): List<Pair<Found, Int>> {
    val pages = HashMap<Long, Int>()
    readableDatabase.rawQuery("SELECT item_id, page FROM links WHERE kind=? AND ref=?", arrayOf(kind, "$ref")).use {
        while (it.moveToNext()) pages[it.getLong(0)] = it.getInt(1)
    }
    return if (pages.isEmpty()) emptyList()
    else everyItem().filter { it.item.id in pages }.map { it to pages.getValue(it.item.id) }
}

/** Every (kind, ref, page) an item is attached to. */
fun Db.linksOf(item: Long): List<Triple<String, Long, Int>> =
    readableDatabase.rawQuery("SELECT kind, ref, page FROM links WHERE item_id=?", arrayOf("$item")).use {
        buildList { while (it.moveToNext()) add(Triple(it.getString(0), it.getLong(1), it.getInt(2))) }
    }

fun Db.tags(item: Long): List<String> =
    readableDatabase.rawQuery("SELECT tag FROM tags WHERE item_id=? ORDER BY tag", arrayOf("$item")).use {
        buildList { while (it.moveToNext()) add(it.getString(0)) }
    }

fun Db.allTags(): Map<Long, List<String>> =
    readableDatabase.rawQuery("SELECT item_id, tag FROM tags", null).use {
        buildList { while (it.moveToNext()) add(it.getLong(0) to it.getString(1)) }
    }.groupBy({ it.first }, { it.second })

fun Db.setTags(item: Long, tags: List<String>) {
    writableDatabase.delete("tags", "item_id=?", arrayOf("$item"))
    tags.map { it.trim().removePrefix("#").lowercase() }.filter { it.isNotEmpty() }.distinct().forEach { tag ->
        writableDatabase.insert("tags", null, ContentValues().apply { put("item_id", item); put("tag", tag) })
    }
}

/** Ids change on restore, so a backup names the other end of a link by what it is. */
object LinkKeys {
    private const val SEP = "\u001F"

    fun all(c: Context, kind: String): Map<Long, String> {
        val db = Db.get(c)
        val subjects = db.allSubjects().associateBy { it.id }
        return when (kind) {
            "task" -> TaskDb.get(c).everything().associate { it.id to "${it.title}$SEP${it.due}" }
            "slot" -> db.slots().mapNotNull { s ->
                subjects[s.subjectId]?.let { s.id to listOf(it.name, it.sem, s.day, s.start).joinToString(SEP) }
            }.toMap()
            "mark" -> subjects.values.flatMap { s ->
                db.assessments(s.id).map { it.id to listOf(s.name, s.sem, it.name).joinToString(SEP) }
            }.toMap()
            else -> emptyMap()
        }
    }
}