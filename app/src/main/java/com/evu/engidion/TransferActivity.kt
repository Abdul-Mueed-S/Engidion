package com.evu.engidion

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Export and import with a preview, so the user picks exactly what moves. */
class TransferActivity : AppCompatActivity() {

    private val adapter = RowAdapter(::tapped) {}
    private var pending: Selection? = null

    private val create =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
            val selection = pending
            pending = null
            if (uri != null && selection != null) write(uri, selection)
        }

    private val pick =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) startImport(uri, "from this file")
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupList("Export & import", adapter)
        adapter.submit(
            listOf(
                Row(
                    "Export", "Choose subjects, tasks and what to include", "",
                    trailing = Trailing.CHEVRON, grouped = true, section = "Share your data"
                ),
                Row(
                    "Import", "Preview a file and choose what to bring in", "",
                    trailing = Trailing.CHEVRON, grouped = true
                )
            )
        )
    }

    private fun tapped(position: Int) {
        if (position == 0) export()
        else pick.launch(
            arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
        )
    }

    private fun export() {
        val groups = Transfer.exportGroups(this)
        if (groups.isEmpty()) {
            toast("Nothing to export yet")
            return
        }
        selectDialog("Export", groups, "Export") { selection, _ ->
            pending = selection
            val stamp = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
            create.launch("engidion_export_$stamp.zip")
        }
    }

    private fun write(uri: android.net.Uri, selection: Selection) {
        toast("Exporting...")
        val app = applicationContext
        thread {
            val count = try {
                Backup.write(app, uri, selection)
            } catch (e: Exception) {
                -1
            }
            runOnUiThread { toast(if (count >= 0) "Exported $count item(s)" else "Export failed") }
        }
    }
}