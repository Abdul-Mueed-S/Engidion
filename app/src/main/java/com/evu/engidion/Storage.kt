package com.evu.engidion

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** A file copied into the app, not yet in the database. */
class Copied(val file: File, val name: String, val mime: String, val hash: String)

object Storage {

    /** How many files were skipped as duplicates since the last call to [takeSkipped]. */
    private val skipped = AtomicInteger()

    fun takeSkipped(): Int = skipped.getAndSet(0)

    fun newFile(context: Context, name: String): File {
        val safe = name.replace('/', '_').replace('\\', '_').takeLast(100)
            .let { if (it.isBlank() || it == "." || it == "..") "file" else it }
        val folder = File(context.filesDir, "docs/${UUID.randomUUID()}").apply { mkdirs() }
        return File(folder, safe)
    }

    fun hashOf(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Copies the content behind [uri] into the app. Returns null if it failed. */
    fun copyIn(context: Context, uri: Uri): Copied? {
        // Only accept content from other apps, never our own private files
        if (uri.scheme != "content" || uri.authority == "${context.packageName}.files") return null
        var target: File? = null
        return try {
            val resolver = context.contentResolver
            var name = uri.lastPathSegment ?: "file"
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) name = it.getString(0) ?: name
            }
            val type = resolver.getType(uri)
            if (!name.contains('.')) {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { name = "$name.$it" }
            }
            val file = newFile(context, name)
            target = file
            val input = resolver.openInputStream(uri) ?: error("Cannot read")
            input.use { source -> file.outputStream().use { source.copyTo(it) } }
            val mime = type
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                ?: "application/octet-stream"
            Copied(file, name, mime, hashOf(file))
        } catch (e: Exception) {
            target?.delete()
            target?.parentFile?.delete()
            null
        }
    }

    /**
     * Copies the content behind [uri] into the app. A file that is already in the subject is
     * not added again and is counted by [takeSkipped]. Returns false if it failed.
     */
    fun import(context: Context, subjectId: Long, uri: Uri, unit: String = ""): Boolean {
        val copied = copyIn(context, uri) ?: return false
        val db = Db.get(context)
        if (db.duplicate(subjectId, copied.hash) != null) {
            copied.file.delete()
            copied.file.parentFile?.delete()
            skipped.incrementAndGet()
            return true
        }
        val id = db.addItem(subjectId, copied.name, "file", copied.file.absolutePath, copied.mime, unit)
        db.setHash(id, copied.hash)
        Ocr.sweep(context)
        return true
    }

    /** Same fingerprint as [hashOf] gives for a text file holding [text]. */
    fun hashText(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Gives files saved before duplicate checks a fingerprint, in the background. */
    fun backfill(context: Context) {
        val app = context.applicationContext
        kotlin.concurrent.thread {
            val db = Db.get(app)
            db.unhashed().forEach { item ->
                val file = File(item.value)
                if (file.exists()) db.setHash(item.id, hashOf(file))
            }
        }
    }

    /** Adds a link. Returns false, and adds nothing, when the subject already has it. */
    fun addLink(context: Context, subjectId: Long, name: String, url: String, unit: String): Boolean {
        val db = Db.get(context)
        if (db.duplicateLink(subjectId, url) != null) return false
        db.addItem(subjectId, name, "link", url, "link", unit)
        return true
    }

    /** Saves a PDF produced by the document scanner. */
    fun saveScan(context: Context, subjectId: Long, uri: Uri, title: String, unit: String): Boolean =
        try {
            val file = newFile(context, "$title.pdf")
            val input = context.contentResolver.openInputStream(uri) ?: error("Cannot read")
            input.use { source -> file.outputStream().use { source.copyTo(it) } }
            val db = Db.get(context)
            val id = db.addItem(
                subjectId, title, "file", file.absolutePath, "application/pdf", unit
            )
            db.setHash(id, hashOf(file))
            Ocr.sweep(context)
            true
        } catch (e: Exception) {
            false
        }

    /** Saves a note. Returns false, and saves nothing, when the subject already has the same text. */
    fun saveNote(context: Context, subjectId: Long, title: String, text: String, unit: String = ""): Boolean {
        val db = Db.get(context)
        val hash = hashText(text)
        if (db.duplicate(subjectId, hash) != null) return false
        val file = newFile(context, "$title.txt")
        file.writeText(text)
        db.addItem(subjectId, title, "file", file.absolutePath, "text/plain", unit, hash = hash)
        return true
    }
}