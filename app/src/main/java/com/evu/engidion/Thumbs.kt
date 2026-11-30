package com.evu.engidion

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.util.concurrent.Executors

object Thumbs {
    private const val SIZE = 200
    private val worker = Executors.newSingleThreadExecutor()
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(view: ImageView, path: String?, mime: String) {
        view.tag = path
        view.setImageDrawable(null)
        if (path == null) return
        cache.get(path)?.let { view.setImageBitmap(it); return }
        worker.execute {
            val bitmap = try {
                create(path, mime)
            } catch (e: Throwable) {
                null
            } ?: return@execute
            cache.put(path, bitmap)
            view.post { if (view.tag == path) view.setImageBitmap(bitmap) }
        }
    }

    private fun create(path: String, mime: String): Bitmap? = when {
        mime.startsWith("image/") -> image(path)
        mime == "application/pdf" -> pdf(path)
        mime.startsWith("video/") -> video(path)
        else -> null
    }

    private fun image(path: String): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        var sample = 1
        while (maxOf(options.outWidth, options.outHeight) / (sample * 2) >= SIZE) sample *= 2
        options.inSampleSize = sample
        options.inJustDecodeBounds = false
        val bitmap = BitmapFactory.decodeFile(path, options) ?: return null
        val degrees = when (
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun pdf(path: String): Bitmap =
        ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { renderer ->
                renderer.openPage(0).use { page ->
                    val height = (SIZE * page.height / page.width).coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(SIZE, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap
                }
            }
        }

    private fun video(path: String): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            retriever.frameAtTime?.let {
                Bitmap.createScaledBitmap(it, SIZE, (SIZE * it.height / it.width).coerceAtLeast(1), true)
            }
        } finally {
            retriever.release()
        }
    }
}