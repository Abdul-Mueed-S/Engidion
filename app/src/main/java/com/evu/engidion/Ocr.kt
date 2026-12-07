package com.evu.engidion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Reads the text of photos, scans and notes in the background, so that the
 * search can find words inside them. Nothing leaves the phone.
 */
object Ocr {
    private const val MAX_PAGES = 8
    private const val MAX_CHARS = 20_000

    private val running = AtomicBoolean(false)

    /** Reads every file that has not been read yet. Safe to call whenever something is added. */
    fun sweep(context: Context) {
        if (!running.compareAndSet(false, true)) return
        val app = context.applicationContext
        thread {
            try {
                val db = Db.get(app)
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                while (true) {
                    val next = db.unread()
                    if (next.isEmpty()) break
                    next.forEach { item ->
                        val text = try {
                            read(app, recognizer, item)
                        } catch (e: Throwable) {
                            ""
                        }
                        // An empty result is stored too, so the file is not read again
                        db.setText(item.id, text.take(MAX_CHARS))
                    }
                }
                recognizer.close()
            } finally {
                running.set(false)
            }
        }
    }

    private fun read(
        context: Context,
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        item: Item
    ): String {
        val file = File(item.value)
        if (!file.exists()) return ""
        return when {
            item.mime.startsWith("text/") -> file.readText().take(MAX_CHARS)
            item.mime.startsWith("image/") -> {
                val image = InputImage.fromFilePath(context, Uri.fromFile(file))
                Tasks.await(recognizer.process(image)).text
            }
            item.mime == "application/pdf" -> pdf(recognizer, file)
            else -> ""
        }
    }

    private fun pdf(recognizer: com.google.mlkit.vision.text.TextRecognizer, file: File): String {
        val out = StringBuilder()
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                for (i in 0 until minOf(renderer.pageCount, MAX_PAGES)) {
                    renderer.openPage(i).use { page ->
                        val width = 1600
                        val height = (width * page.height / page.width).coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        out.append(Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0))).text)
                            .append('\n')
                        bitmap.recycle()
                    }
                }
            }
        }
        return out.toString()
    }
}