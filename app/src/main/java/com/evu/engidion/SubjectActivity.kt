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
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import java.io.File
import kotlin.concurrent.thread

class SubjectActivity : ListActivity() {

    companion object {
        const val IMPORTANT = -1L
    }

    private val db by lazy { Db.get(this) }
    private val adapter = RowAdapter(::open, ::options)
    private var shown: List<Item> = emptyList()
    private var subjectId = 0L
    private var filter = "All"
    private var photoPath: String? = null
    private lateinit var search: EditText
    private lateinit var cards: CardController
    private var category = ALL_CHIP
    private var semester = ALL_CHIP

    private val sorts = listOf(
        "IMP first", "Date created (ascending)", "Date created (descending)",
        "Name A–Z", "Name Z–A", "Type", "Largest", Sorting.MANUAL
    )

    /** New items go into the category being viewed. */
    private val addTo get() = if (category == ALL_CHIP) "" else category

    private val pickFiles =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) import(uris)
        }

    private val takePhoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            val file = photoPath?.let { File(it) } ?: return@registerForActivityResult
            if (saved) {
                db.addItem(subjectId, file.name, "file", file.absolutePath, "image/jpeg", addTo)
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
            if (Storage.saveScan(this, subjectId, pdf.uri, title, addTo)) {
                refresh()
                toast("Saved. Tap ⋮ to rename.")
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
        category = savedInstanceState?.getString("category") ?: ALL_CHIP
        val subject = db.subject(subjectId)
        if (subject == null && subjectId != IMPORTANT) {
            finish()
            return
        }
        if (subject != null) db.touchSubject(subjectId)

        findViewById<View>(R.id.root).padForSystemBars()
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            title = subject?.name ?: "Important"
            this.subtitle = if (subject == null) "All semesters"
            else listOf("Sem ${subject.sem}", subject.category)
                .filter { it.isNotEmpty() }.joinToString("  ·  ")
        }
        findViewById<RecyclerView>(R.id.list).adapter = adapter
        search = findViewById(R.id.search)
        search.hint = "Search"
        search.onTextChanged { refresh() }
        val button = if (subject == null) null else "Add"
        cards = CardController(this, adapter, ::refresh, button, ::showAddMenu, ::actions)
        if (subject != null) {
            cards.enableDrag(
                "items", "order_items",
                allIds = { sorted(db.items(subjectId)).map { it.id } },
                chips = { findViewById(R.id.unit_chips) },
                onDrop = { ids, chip ->
                    if (chip == NEW_CHIP) newCategory { setCategory(ids, it) }
                    else setCategory(ids, chip)
                }
            )
        }
        if (subject == null) {
            adapter.onHold = { position -> shown.getOrNull(position)?.let { cards.toggle(it.id) } }
        }
        addSortButton("items", sorts, ::refresh)
    }

    override fun onResume() {
        super.onResume()
        if (::search.isInitialized) refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("photo", photoPath)
        outState.putString("category", category)
    }

    private fun matchesType(item: Item) = when (filter) {
        "IMP" -> item.fav
        "Links" -> item.type == "link"
        "Images" -> item.mime.startsWith("image/")
        "PDFs" -> item.mime == "application/pdf"
        "Other" -> item.type != "link" && !item.mime.startsWith("image/") &&
                item.mime != "application/pdf"
        else -> true
    }

    private fun sorted(list: List<Item>) = when (Sorting.choice(this, "items", sorts)) {
        "Date created (ascending)" -> list.sortedBy { it.id }
        "Date created (descending)" -> list.sortedByDescending { it.id }
        "Name A–Z" -> list.sortedBy { it.title.lowercase() }
        "Name Z–A" -> list.sortedByDescending { it.title.lowercase() }
        "Type" -> list.sortedBy { it.mime }
        "Largest" -> list.sortedByDescending {
            if (it.type == "file") File(it.value).length() else 0L
        }
        Sorting.MANUAL -> Sorting.manual(this, "order_items", list) { it.id }
        else -> list.sortedByDescending { it.fav }
    }

    private fun categories() = db.items(subjectId).map { it.unit }
        .filter { it.isNotEmpty() }.distinct().sorted()

    private fun refresh() {
        findViewById<ChipGroup>(R.id.chips)
            .show(listOf(ALL_CHIP, "IMP", "Images", "PDFs", "Links", "Other"), filter) {
                filter = it
                refresh()
            }
        val query = search.text.toString().trim()
        fun visible(item: Item) =
            matchesType(item) && item.title.contains(query, ignoreCase = true)

        val rows = if (subjectId == IMPORTANT) importantRows(::visible) else subjectRows(::visible)
        adapter.submit(rows)
        cards.sync()
        findViewById<View>(R.id.empty).visibility =
            if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun subjectRows(visible: (Item) -> Boolean): List<Row> {
        val items = sorted(db.items(subjectId))
        val categories = categories()
        if (category != ALL_CHIP && category !in categories) category = ALL_CHIP

        findViewById<View>(R.id.unit_scroll).visibility =
            if (items.isEmpty()) View.GONE else View.VISIBLE
        findViewById<ChipGroup>(R.id.unit_chips).show(
            listOf(ALL_CHIP) + categories + NEW_CHIP, category,
            onHold = { old -> editCategory(old) { renameCategory(old, it) } }
        ) {
            if (it != NEW_CHIP) {
                category = it
                refresh()
            } else if (cards.selecting) {
                val ids = cards.selected.toSet()
                newCategory { name -> setCategory(ids, name) }
            } else {
                toast("Drag a file onto + to make a category")
                refresh()
            }
        }
        shown = items.filter { (category == ALL_CHIP || it.unit == category) && visible(it) }
        return shown.map { row(it) }
    }

    /** Important items of every semester, grouped by semester and then subject. */
    private fun importantRows(visible: (Item) -> Boolean): List<Row> {
        val groups = db.allSubjects()
            .sortedBy { it.sem }
            .map { subject -> subject to sorted(db.items(subject.id).filter { it.fav }) }
            .filter { it.second.isNotEmpty() }

        val semesters = groups.map { "Sem ${it.first.sem}" }.distinct()
        if (semester !in semesters) semester = ALL_CHIP
        findViewById<View>(R.id.unit_scroll).visibility =
            if (semesters.isEmpty()) View.GONE else View.VISIBLE
        findViewById<ChipGroup>(R.id.unit_chips).show(listOf(ALL_CHIP) + semesters, semester) {
            semester = it
            refresh()
        }

        val items = mutableListOf<Item>()
        val rows = mutableListOf<Row>()
        groups.filter { semester == ALL_CHIP || semester == "Sem ${it.first.sem}" }
            .forEach { (subject, favourites) ->
                favourites.filter(visible).forEachIndexed { index, item ->
                    val header = if (index == 0) "Sem ${subject.sem}  ·  ${subject.name}" else null
                    items.add(item)
                    rows.add(row(item).copy(section = header))
                }
            }
        shown = items
        return rows
    }

    private fun row(item: Item): Row {
        val base = if (item.type == "link") {
            Row(item.title, item.value, "LINK")
        } else {
            val file = File(item.value)
            val size = Formatter.formatShortFileSize(this, file.length())
            val date = DateUtils.getRelativeTimeSpanString(file.lastModified())
            val badge = file.extension.take(4).uppercase().ifEmpty { "FILE" }
            Row(item.title, "$size  ·  $date", badge, item.value, item.mime)
        }
        return base.copy(id = item.id, important = item.fav, selected = item.id in cards.selected)
    }

    private fun setCategory(ids: Set<Long>, name: String) {
        ids.forEach { db.setItemCategory(it, name) }
        cards.done()
    }

    private fun renameCategory(old: String, new: String) {
        if (category == old) category = new.ifEmpty { ALL_CHIP }
        setCategory(db.items(subjectId).filter { it.unit == old }.map { it.id }.toSet(), new)
    }

    private fun actions(ids: Set<Long>): List<Pair<String, () -> Unit>> {
        val items = shown.filter { it.id in ids }
        fun setImportant(value: Boolean) {
            items.forEach { db.setFav(it.id, value) }
            cards.done()
        }
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (subjectId != IMPORTANT) {
            actions.add("Move to category" to {
                pickCategory(categories()) { setCategory(ids, it) }
            })
            actions.add("Mark as IMP" to { setImportant(true) })
        }
        actions.add("Remove from IMP" to { setImportant(false) })
        actions.add("Share" to { shareAll(items) })
        actions.add("Delete" to {
            confirm("Delete ${items.size} item(s)?") {
                items.forEach { db.deleteItem(it) }
                cards.done()
            }
        })
        return actions
    }

    private fun shareAll(items: List<Item>) {
        if (items.size == 1) {
            share(items.first())
            return
        }
        val links = items.filter { it.type == "link" }.joinToString("\n") { it.value }
        val uris = ArrayList(items.filter { it.type == "file" }.map { uriFor(File(it.value)) })
        val intent = Intent()
        if (uris.isEmpty()) {
            intent.setAction(Intent.ACTION_SEND).setType("text/plain")
        } else {
            intent.setAction(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            val clip = ClipData.newRawUri("files", uris.first())
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            intent.clipData = clip
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (links.isNotEmpty()) intent.putExtra(Intent.EXTRA_TEXT, links)
        startActivity(Intent.createChooser(intent, "Share"))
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
        val unit = addTo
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
                db.addItem(subjectId, title, "link", url, "link", addTo)
                refresh()
            }
        }
    }

    private fun addNote() {
        askText("Quick note", "Title") { title ->
            askText(title, "Note") { text ->
                Storage.saveNote(this, subjectId, title, text, addTo)
                refresh()
            }
        }
    }

    private fun open(position: Int) {
        val item = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(item.id)
            return
        }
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
        if (cards.selecting) {
            cards.toggle(item.id)
            return
        }
        val imp = if (item.fav) "Remove from IMP" else "Mark as IMP"
        MaterialAlertDialogBuilder(this)
            .setTitle(item.title)
            .setItems(arrayOf(imp, "Share", "Rename", "Delete")) { _, which ->
                when (which) {
                    0 -> {
                        db.setFav(item.id, !item.fav)
                        refresh()
                    }
                    1 -> share(item)
                    2 -> askText("Rename", "Name", item.title) {
                        db.renameItem(item.id, it)
                        refresh()
                    }
                    3 -> confirm("Delete \"${item.title}\"?") {
                        db.deleteItem(item)
                        refresh()
                    }
                }
            }
            .show()
    }
}