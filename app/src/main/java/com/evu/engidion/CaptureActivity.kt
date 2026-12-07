package com.evu.engidion

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File

/** Opened by the home screen widget: pick a subject, then scan, photograph or write. */
class CaptureActivity : AppCompatActivity() {

    private val db by lazy { Db.get(this) }
    private var subjectId = 0L
    private var photoPath: String? = null
    private var unit = ""
    private val mode get() = intent.getStringExtra("mode") ?: "note"

    private val takePhoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            val file = photoPath?.let { File(it) }
            if (file != null && saved) {
                db.addItem(subjectId, file.name, "file", file.absolutePath, "image/jpeg", unit)
                Ocr.sweep(this)
                done("Photo saved")
            } else {
                file?.delete()
                file?.parentFile?.delete()
                finish()
            }
        }

    private val scanner =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val pdf = if (result.resultCode == Activity.RESULT_OK)
                GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf else null
            if (pdf != null && Storage.saveScan(this, subjectId, pdf.uri, "Scan ${System.currentTimeMillis()}", unit)) {
                Ocr.sweep(this)
                done("Scan saved")
            } else {
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            subjectId = savedInstanceState.getLong("subject")
            photoPath = savedInstanceState.getString("photo")
            unit = savedInstanceState.getString("unit").orEmpty()
            return
        }
        val subjects = db.subjects().sortedByDescending { it.opened }
        if (subjects.isEmpty()) {
            toast("Add a subject first")
            finish()
            return
        }
        val what = mapOf("scan" to "Scan", "photo" to "Photo", "note" to "Note", "link" to "Link")
        menuSheet(
            "${what[mode] ?: "Note"} to",
            subjects.map { s -> s.name to { chooseCategory(s.id) } },
            icon = { Icons.FOLDER },
            onCancel = { finish() }
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("subject", subjectId)
        outState.putString("photo", photoPath)
        outState.putString("unit", unit)
    }

    /** Second step, like sharing into Engidion: a category of the subject, a new one, or none. */
    private fun chooseCategory(id: Long) {
        val subject = db.subject(id) ?: return finish()
        val existing = db.items(id).map { it.unit }.filter { it.isNotEmpty() }.distinct().sorted()
        val items = listOf<Pair<String, () -> Unit>>("No category" to { start(id, "") }) +
                existing.map { name -> name to { start(id, name) } } +
                listOf<Pair<String, () -> Unit>>(
                    "New category…" to {
                        askText("New category", "Category name") {
                            if (it == ALL_CHIP || it == NEW_CHIP) {
                                toast("That name is reserved")
                                chooseCategory(id)
                            } else {
                                start(id, it)
                            }
                        }
                    }
                )
        menuSheet(
            "Save to ${subject.name}", items,
            icon = { if (it == 0) Icons.FILE else if (it == items.lastIndex) Icons.PLUS else Icons.FOLDER },
            onCancel = { finish() }
        )
    }

    private fun done(message: String) {
        toast(message)
        finish()
    }

    private fun start(id: Long, category: String) {
        subjectId = id
        unit = category
        when (mode) {
            "scan" -> {
                val options = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()
                GmsDocumentScanning.getClient(options).getStartScanIntent(this)
                    .addOnSuccessListener { scanner.launch(IntentSenderRequest.Builder(it).build()) }
                    .addOnFailureListener {
                        toast("Scanner unavailable")
                        finish()
                    }
            }
            "photo" -> {
                val file = Storage.newFile(this, "photo_${System.currentTimeMillis()}.jpg")
                photoPath = file.absolutePath
                try {
                    takePhoto.launch(FileProvider.getUriForFile(this, "$packageName.files", file))
                } catch (e: ActivityNotFoundException) {
                    done("No camera app found")
                }
            }
            "link" -> formDialog(
                "Add link", listOf(Field("Paste URL"), Field("Name (optional)")),
                draft = "link:$id", onClose = { if (!isFinishing && !saving) finish() }
            ) { values ->
                saving = true
                val url = if (values[0].contains("://")) values[0] else "https://${values[0]}"
                db.addItem(id, values[1].ifEmpty { url }, "link", url, "link", category)
                done("Link saved")
            }
            else -> formDialog(
                "Quick note", listOf(Field("Title"), Field("Note", multiline = true)),
                draft = "note:$id", onClose = { if (!isFinishing && !saving) finish() }
            ) { values ->
                saving = true
                Storage.saveNote(this, id, values[0], values[1], category)
                Ocr.sweep(this)
                done("Note saved")
            }
        }
    }

    private var saving = false
}

/** Four buttons on the home screen: scan, photo, note and link. */
class CaptureWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.widget_capture)
        listOf(
            R.id.cap_scan to "scan", R.id.cap_photo to "photo",
            R.id.cap_note to "note", R.id.cap_link to "link"
        ).forEachIndexed { i, (view, mode) ->
            val intent = Intent(context, CaptureActivity::class.java)
                .putExtra("mode", mode)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            views.setOnClickPendingIntent(
                view,
                PendingIntent.getActivity(
                    context, 900 + i, intent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            )
        }
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}