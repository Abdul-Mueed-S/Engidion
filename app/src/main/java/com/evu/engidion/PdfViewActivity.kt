package com.evu.engidion

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.concurrent.Executors

/** Shows a PDF starting at the page an attachment points to. */
class PdfViewActivity : AppCompatActivity() {

    // The renderer allows one open page at a time, so one thread does all the drawing
    private val worker = Executors.newSingleThreadExecutor()
    private var renderer: PdfRenderer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pdf = try {
            val file = File(intent.getStringExtra("path").orEmpty())
            PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
        } catch (e: Exception) {
            toast("Could not open that PDF")
            finish()
            return
        }
        renderer = pdf
        val width = resources.displayMetrics.widthPixels
        val count = pdf.pageCount
        val list = ListView(this)
        list.adapter = object : BaseAdapter() {
            override fun getCount() = count
            override fun getItem(position: Int) = position
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convert: View?, parent: ViewGroup): View {
                val view = convert as? ImageView ?: ImageView(this@PdfViewActivity).apply {
                    adjustViewBounds = true
                    minimumHeight = width
                }
                view.tag = position
                view.setImageDrawable(null)
                worker.execute {
                    val bitmap = try {
                        pdf.openPage(position).use { page ->
                            val height = (width * page.height / page.width).coerceAtLeast(1)
                            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE)
                                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    } catch (e: Exception) {
                        null
                    }
                    view.post { if (view.tag == position) view.setImageBitmap(bitmap) }
                }
                return view
            }
        }
        setContentView(list)
        list.padForSystemBars()
        list.setSelection((intent.getIntExtra("page", 1) - 1).coerceIn(0, (count - 1).coerceAtLeast(0)))
    }

    override fun onDestroy() {
        val closing = renderer
        worker.execute { closing?.close() }
        worker.shutdown()
        super.onDestroy()
    }
}