package com.evu.engidion

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.widget.EditText
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import kotlin.concurrent.thread

class SubjectActivity : AppCompatActivity() {

    companion object {
        const val IMPORTANT = -1L
        private const val ALL_UNITS = "All units"
        private val UNITS = (1..5).map { "Unit $it" }
    }

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::open, ::options)
    private var shown: List<Item> = emptyList()
    private var subjectId = 0L
    private var filter = "All"
    private var unitFilter = ALL_UNITS
    private var photoPath: String? = null
    private lateinit var search: EditText

    /** New items go into whichever unit is selected. */
    private val currentUnit get() = if (unitFilter == ALL_UNITS) "" else unitFilter

    private val pickFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) import(uris)
        }

    private val takePhoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            val file = photoPath?.let { File(it) } ?: return@registerForActivityResult
            if (saved) {
                db.addItem(subjectId, file.name, "file", file.absolutePath, "image/jpeg", currentUnit)
                refresh()
            } else {
                file.delete()
                file.parentFile?.delete()
            }
            photoPath = null
        }

    private val scanner =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@registerForActivityResult
            val pdf = GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf
                ?: return@registerForActivityResult
            val title = "Scan ${System.currentTimeMillis()}"
            if (Storage.saveScan(this, subjectId, pdf.uri, title, currentUnit)) {
                refresh()
                toast("Saved. Long-press to rename.")
            } else {
                toast("Could not save the scan")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_list)
        subjectId = intent.getLongExtra("id", 0L)
        photoPath = savedInstanceState?.getString("photo")
        unitFilter = savedInstanceState?.getString("unit") ?: ALL_UNITS
        val subject = db.subject(subjectId)
        if (subject == null && subjectId != IMPORTANT) {
            finish()
            return
        }
        if (subject != null) db.touchSubject(subjectId)

        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = subject?.name ?: "★ Important"
            this.subtitle = subject?.category ?: "From all subjects"
        }
        findViewById<RecyclerView>(R.id.list).adapter = adapter
        search = findViewById(R.id.search)
        search.hint = "Search"
        search.onTextChanged { refresh() }
        findViewById<View>(R.id.unit_scroll).visibility =
            if (subject == null) View.GONE else View.VISIBLE
        findViewById<ExtendedFloatingActionButton>(R.id.fab).apply {
            text = "Add"
            visibility = if (subject == null) View.GONE else View.VISIBLE
            setOnClickListener { showAddMenu() }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::search.isInitialized) refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("photo", photoPath)
        outState.putString("unit", unitFilter)
    }

    private fun allItems() =
        if (subjectId == IMPORTANT) db.favourites() else db.items(subjectId)

    private fun units(items: List<Item>) =
        (UNITS + items.map { it.unit }.filter { it.isNotEmpty() }).distinct()

    private fun matchesType(item: Item) = when (filter) {
        "IMP" -> item.fav
        "Links" -> item.type == "link"
        "Images" -> item.mime.startsWith("image/")
        "PDFs" -> item.mime == "application/pdf"
        "Other" -> item.type != "link" && !item.mime.startsWith("image/") &&
                item.mime != "application/pdf"
        else -> true
    }

    private fun refresh() {
        val items = allItems()
        findViewById<ChipGroup>(R.id.unit_chips)
            .show(listOf(ALL_UNITS) + units(items), unitFilter) {
                unitFilter = it
                refresh()
            }
        findViewById<ChipGroup>(R.id.chips)
            .show(listOf("All", "IMP", "Images", "PDFs", "Links", "Other"), filter) {
                filter = it
                refresh()
            }
        val query = search.text.toString().trim()
        shown = items.filter {
            matchesType(it) &&
                    (unitFilter == ALL_UNITS || it.unit == unitFilter) &&
                    it.title.contains(query, ignoreCase = true)
        }
        adapter.submit(shown.map { row(it) })
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun row(item: Item): Row {
        val title = if (item.fav) "★ ${item.title}" else item.title
        val unit = if (item.unit.isEmpty()) "" else "${item.unit}  ·  "
        if (item.type == "link") return Row(title, unit + item.value, "LINK")
        val file = File(item.value)
        val size = Formatter.formatShortFileSize(this, file.length())
        val date = DateUtils.getRelativeTimeSpanString(file.lastModified())
        val badge = file.extension.take(4).uppercase().ifEmpty { "FILE" }
        return Row(title, "$unit$size  ·  $date", badge, item.value, item.mime)
    }

    private fun showAddMenu() {
        val choices = arrayOf("Scan document", "Files", "Take photo", "Link or form", "Quick note")
        MaterialAlertDialogBuilder(this)
            .setTitle("Add")
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> scan()
                    1 -> pickFiles.launch(arrayOf("*/*"))
                    2 -> capturePhoto()
                    3 -> addLink()
                    4 -> addNote()
                }
            }
            .show()
    }

    private fun scan() {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
            .getStartScanIntent(this)
            .addOnSuccessListener { sender ->
                scanner.launch(IntentSenderRequest.Builder(sender).build())
            }
            .addOnFailureListener { toast("Scanner unavailable: ${it.message}") }
    }

    private fun uriFor(file: File): Uri =
        FileProvider.getUriForFile(this, "$packageName.files", file)

    private fun capturePhoto() {
        val file = Storage.newFile(this, "photo_${System.currentTimeMillis()}.jpg")
        photoPath = file.absolutePath
        try {
            takePhoto.launch(uriFor(file))
        } catch (e: ActivityNotFoundException) {
            toast("No camera app found")
        }
    }

    private fun import(uris: List<Uri>) {
        toast("Importing...")
        val app = applicationContext
        val id = subjectId
        val unit = currentUnit
        thread {
            val failed = uris.count { !Storage.import(app, id, it, unit) }
            runOnUiThread {
                refresh()
                if (failed > 0) toast("$failed file(s) could not be imported")
            }
        }
    }

    private fun addLink() {
        askText("Add link", "Paste URL") { raw ->
            val url = if (raw.contains("://")) raw else "https://$raw"
            askText("Name this link", "e.g. Assignment form", url) { title ->
                db.addItem(subjectId, title, "link", url, "link", currentUnit)
                refresh()
            }
        }
    }

    private fun addNote() {
        askText("Quick note", "Title") { title ->
            askText(title, "Note") { text ->
                Storage.saveNote(this, subjectId, title, text, currentUnit)
                refresh()
            }
        }
    }

    private fun open(position: Int) {
        val item = shown.getOrNull(position) ?: return
        val intent = if (item.type == "link") {
            Intent(Intent.ACTION_VIEW, Uri.parse(item.value))
        } else {
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uriFor(File(item.value)), item.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast("No app installed to open this")
        }
    }

    private fun share(item: Item) {
        val intent = Intent(Intent.ACTION_SEND)
        if (item.type == "link") {
            intent.setType("text/plain").putExtra(Intent.EXTRA_TEXT, item.value)
        } else {
            val uri = uriFor(File(item.value))
            intent.setType(item.mime).putExtra(Intent.EXTRA_STREAM, uri)
            intent.clipData = ClipData.newRawUri(item.title, uri)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share"))
    }

    private fun options(position: Int) {
        val item = shown.getOrNull(position) ?: return
        val imp = if (item.fav) "Remove from IMP" else "Mark as IMP"
        MaterialAlertDialogBuilder(this)
            .setTitle(item.title)
            .setItems(arrayOf(imp, "Move to unit", "Share", "Rename", "Delete")) { _, which ->
                when (which) {
                    0 -> {
                        db.setFav(item.id, !item.fav)
                        refresh()
                    }
                    1 -> moveToUnit(item)
                    2 -> share(item)
                    3 -> askText("Rename", "Name", item.title) {
                        db.renameItem(item.id, it)
                        refresh()
                    }
                    4 -> confirm("Delete \"${item.title}\"?") {
                        db.deleteItem(item)
                        refresh()
                    }
                }
            }
            .show()
    }

    private fun moveToUnit(item: Item) {
        val choices = listOf("No unit") + units(allItems()) + "Custom..."
        MaterialAlertDialogBuilder(this)
            .setTitle("Move to")
            .setItems(choices.toTypedArray()) { _, which ->
                if (which == choices.lastIndex) {
                    askText("Unit name", "e.g. Unit 6 or Lab") {
                        db.setUnit(item.id, it)
                        refresh()
                    }
                } else {
                    db.setUnit(item.id, if (which == 0) "" else choices[which])
                    refresh()
                }
            }
            .show()
    }
}