package com.evu.engidion

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Builds a new PDF from pages of other PDFs, entirely on the phone.
 * Pages are redrawn as pictures, so text in the result cannot be selected.
 */
object PdfTools {
    private const val RENDER_WIDTH = 1240

    fun pageCount(file: File): Int =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { it.pageCount }
        }

    /** [parts] lists each source file with the zero-based pages to take, in order (null = all). */
    fun build(parts: List<Pair<File, List<Int>?>>, output: File) {
        val document = PdfDocument()
        var number = 1
        try {
            parts.forEach { (file, pages) ->
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        (pages ?: (0 until renderer.pageCount).toList()).forEach { index ->
                            renderer.openPage(index).use { page ->
                                val scale = RENDER_WIDTH.toFloat() / page.width
                                val bitmap = Bitmap.createBitmap(
                                    RENDER_WIDTH, (page.height * scale).toInt().coerceAtLeast(1),
                                    Bitmap.Config.ARGB_8888
                                )
                                bitmap.eraseColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                val info = PdfDocument.PageInfo.Builder(page.width, page.height, number++).create()
                                val target = document.startPage(info)
                                target.canvas.drawBitmap(
                                    bitmap, null, Rect(0, 0, page.width, page.height), Paint(Paint.FILTER_BITMAP_FLAG)
                                )
                                document.finishPage(target)
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
            output.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    /** Turns "1-3, 5, 2" into zero-based pages, or null when something is out of range. */
    fun parse(text: String, count: Int): List<Int>? {
        val pages = mutableListOf<Int>()
        for (part in text.split(",").map { it.trim() }.filter { it.isNotEmpty() }) {
            val bounds = part.split("-").map { it.trim().toIntOrNull() }
            when {
                bounds.size == 1 && bounds[0] != null -> pages.add(bounds[0]!!)
                bounds.size == 2 && bounds[0] != null && bounds[1] != null -> {
                    val (a, b) = bounds[0]!! to bounds[1]!!
                    pages.addAll(if (a <= b) (a..b).toList() else (a downTo b).toList())
                }
                else -> return null
            }
        }
        if (pages.isEmpty() || pages.any { it !in 1..count }) return null
        return pages.map { it - 1 }
    }
}