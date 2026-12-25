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

    private var replacing: Item? = null

    private val pickReplacement =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val item = replacing
            replacing = null
            if (uri == null || item == null) return@registerForActivityResult
            toast("Replacing…")
            val app = applicationContext
            thread {
                val copied = Storage.copyIn(app, uri)
                runOnUiThread {
                    if (copied == null) {
                        toast("Could not read that file")
                    } else {
                        db.replaceFile(item, copied.file.absolutePath, copied.mime, copied.hash)
                        Ocr.sweep(this)
                        refresh()
                        toast("Replaced. The old file is under Version history")
                    }
                }
            }
        }

    private val takePhoto =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
            val file = photoPath?.let { File(it) } ?: return@registerForActivityResult
            if (saved) {
                db.addItem(subjectId, file.name, "file", file.absolutePath, "image/jpeg", addTo)
                Ocr.sweep(this)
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
                toast("Saved. Tap ⋯ to rename.")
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
            else listOf(
                "Sem ${subject.sem}", subject.category,
                TaskDb.get(this@SubjectActivity).forSubject(subject)
                    .count { it.kind == "Submission" && !it.done }
                    .let { if (it > 0) "$it submission(s) pending" else "" }
            ).filter { it.isNotEmpty() }.joinToString("  ·  ")
            if (subject != null) {
                overview = Overview.box(this@SubjectActivity)
                menu.add("Page blocks").setOnMenuItemClickListener {
                    Overview.choose(this@SubjectActivity) { showOverview() }
                    true
                }
                menu.add("Exam mode").setOnMenuItemClickListener {
                    startActivity(
                        android.content.Intent(this@SubjectActivity, ExamActivity::class.java)
                            .putExtra("id", subjectId)
                    )
                    true
                }
                menu.add("Scratchpad").setOnMenuItemClickListener {
                    startActivity(
                        android.content.Intent(this@SubjectActivity, NotesActivity::class.java)
                            .putExtra("id", subjectId)
                    )
                    true
                }
            }
        }
        findViewById<RecyclerView>(R.id.list).adapter = adapter
        search = findViewById(R.id.search)
        search.hint = "Search"
        search.onTextChanged { refresh() }
        search.commands()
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
            adapter.onHold = { position -> shown.getOrNull(position)?.let { cards.toggle(it.id, hold = true) } }
        }
        addSortButton("items", sorts, ::refresh)
    }

    override fun onResume() {
        super.onResume()
        hitsFor = ""   // text may have been read since
        if (::search.isInitialized) refresh()
        showOverview()
    }

    private var overview: android.widget.LinearLayout? = null

    private fun showOverview() {
        val box = overview ?: return
        db.subject(subjectId)?.let { Overview.fill(this, box, it) }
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

    private var hitsFor = ""
    private var hits: Set<Long> = emptySet()

    private fun refresh() {
        findViewById<ChipGroup>(R.id.chips)
            .show(listOf(ALL_CHIP, "IMP", "Images", "PDFs", "Links", "Other"), filter) {
                filter = it
                refresh()
            }
        val query = search.text.toString().trim()
        // Words inside scans and photos count as matches too
        // Searching scanned text is the slow part, so it runs in the background and redraws when ready
        if (query.length >= 2 && query != hitsFor) {
            val wanted = query
            hitsFor = wanted
            hits = emptySet()
            kotlin.concurrent.thread {
                val found = db.textHits(wanted)
                runOnUiThread {
                    if (hitsFor == wanted && !isDestroyed) {
                        hits = found
                        refresh()
                    }
                }
            }
        }
        val inside: Set<Long> = if (query.length >= 2) hits else emptySet()
        fun visible(item: Item) =
            matchesType(item) && (item.title.contains(query, ignoreCase = true) || item.id in inside)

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
        val pdfs = items.filter { it.mime == "application/pdf" }
        if (pdfs.size >= 2) {
            actions.add("Merge PDFs" to {
                askText("Merged PDF", "Name", "Merged", proper = true) { name ->
                    buildPdf(pdfs.map { File(it.value) to null }, name)
                    cards.done()
                }
            })
        }
        actions.add("Delete" to { trash(items) })
        return actions
    }

    private fun trash(items: List<Item>) {
        items.forEach { db.trashItem(it.id) }
        cards.done()
        undoBar("Deleted ${items.size} item(s)") {
            items.forEach { db.restoreItem(it.id) }
            refresh()
        }
    }

    private fun buildPdf(parts: List<Pair<File, List<Int>?>>, name: String) {
        toast("Building PDF…")
        val app = applicationContext
        val id = subjectId
        val unit = addTo
        thread {
            val out = Storage.newFile(app, "$name.pdf")
            val hash = try {
                PdfTools.build(parts, out)
                Storage.hashOf(out)
            } catch (e: Throwable) {
                out.delete()
                out.parentFile?.delete()
                null
            }
            runOnUiThread {
                if (hash == null) {
                    toast("Could not build the PDF")
                } else {
                    val newId = db.addItem(id, "$name.pdf", "file", out.absolutePath, "application/pdf", unit)
                    db.setHash(newId, hash)
                    Ocr.sweep(this)
                    refresh()
                    toast("PDF saved")
                }
            }
        }
    }

    private fun pickPages(item: Item) {
        val file = File(item.value)
        val count = try {
            PdfTools.pageCount(file)
        } catch (e: Exception) {
            toast("This PDF cannot be read")
            return
        }
        formDialog("Pick pages ($count in this PDF)", listOf(Field("e.g. 1-3, 5, 2"))) { values ->
            val pages = PdfTools.parse(values[0], count)
            if (pages == null) toast("Use page numbers from 1 to $count, like 1-3, 5")
            else buildPdf(listOf(file to pages), "${item.title.removeSuffix(".pdf")} (pages)")
        }
    }

    private fun history(item: Item) {
        val versions = db.versions(item.id)
        if (versions.isEmpty()) {
            toast("No older versions yet")
            return
        }
        menuSheet(
            "Versions of ${item.title}",
            versions.map { v -> "Older version, ${formatWhen(v.time)}" to { versionOptions(item, v) } },
            icon = { Icons.CLOCK }
        )
    }

    private fun versionOptions(item: Item, version: Version) {
        menuSheet(
            "Older version",
            listOf(
                "Open" to {
                    val intent = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uriFor(File(version.path)), version.mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try {
                        startActivity(intent)
                    } catch (e: ActivityNotFoundException) {
                        toast("No app installed to open this")
                    }
                },
                "Make current" to {
                    db.restoreVersion(item, version)
                    Ocr.sweep(this)
                    refresh()
                },
                "Delete version" to {
                    db.deleteVersion(version)
                    refresh()
                }
            ),
            icon = { listOf(Icons.FILE, Icons.UNDO, Icons.DELETE)[it] }
        )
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
        menuSheet(
            "Add",
            listOf(
                "Scan document" to { scan() },
                "Files" to { pickFiles.launch(arrayOf("*/*")) },
                "Take photo" to { capturePhoto() },
                "Link or form" to { addLink() },
                "Quick note" to { addNote() }
            )
        )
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
            val duplicates = Storage.takeSkipped()
            runOnUiThread {
                refresh()
                if (failed > 0) toast("$failed file(s) could not be imported")
                else if (duplicates > 0) {
                    toast("$duplicates item(s) already here, so they were not added again")
                }
            }
        }
    }

    private fun addLink() {
        formDialog(
            "Add link", listOf(Field("Paste URL"), Field("Name (optional)", proper = true)),
            draft = "link:$subjectId"
        ) { values ->
            val url = if (values[0].contains("://")) values[0] else "https://${values[0]}"
            if (!Storage.addLink(this, subjectId, values[1].ifEmpty { url }, url, addTo)) {
                toast("This link is already in the subject")
            }
            refresh()
        }
    }

    private fun addNote() {
        formDialog(
            "Quick note", listOf(Field("Title", proper = true), Field("Note", multiline = true)),
            draft = "note:$subjectId"
        ) { values ->
            if (!Storage.saveNote(this, subjectId, values[0], values[1], addTo)) {
                toast("This note is already in the subject")
            }
            Ocr.sweep(this)
            refresh()
        }
    }

    private fun open(position: Int) {
        val item = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(item.id)
            return
        }
        if (subjectId != 0L) Recent.set(this, subjectId, item.id)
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

    /** A new text for a note, keeping the old one under Version history. */
    private fun replaceNote(item: Item, keepText: Boolean) {
        val old = runCatching { java.io.File(item.value).readText() }.getOrNull().orEmpty()
        val text = if (keepText) old else ""
        val file = Storage.newFile(applicationContext, "${item.title}.txt")
        file.writeText(text)
        db.replaceFile(item, file.absolutePath, "text/plain", Storage.hashText(text))
        db.forgetText(item.id)
        Ocr.sweep(applicationContext)
        refresh()
        toast(if (keepText) "Copy made. Open the note to edit it" else "Blank note ready. The old one is under Version history")
    }

    private fun sendTo(item: Item) {
        val subject = db.subject(subjectId)
        val tasks = TaskDb.get(this)
        menuSheet("Send to", listOf<Pair<String, () -> Unit>>(
            "A new task, due tomorrow" to {
                askText("New task", "What to do", item.title) { title ->
                    val due = System.currentTimeMillis() + 24L * 3600 * 1000
                    val id = tasks.save(Task(0L, title, "", subject?.name.orEmpty(), due, 0, 0, false, subject?.sem ?: 0))
                    db.link("task", id, item.id, 0)
                    tasks.get(id)?.let { Reminders.schedule(this, it) }
                    Widgets.refresh(this)
                    toast("Task added with this file")
                }
            },
            "An existing task" to {
                menuSheet("Which task", tasks.all().filter { !it.done }.map { t ->
                    t.title to { db.link("task", t.id, item.id, 0); toast("Attached") }
                })
            },
            "The scratchpad" to { toScratchpad(item) },
            (if ("${item.id}" in Pins.ids(this)) "Remove from home screen" else "The home screen") to {
                Pins.toggle(this, item.id)
                toast("Done")
            }
        ))
    }

    private fun toScratchpad(item: Item) {
        val pad = db.items(subjectId).firstOrNull { it.title == NotesActivity.TITLE && it.mime == "text/plain" }
        val line = "See: ${item.title}" + if (item.type == "link") "  ${item.value}" else ""
        if (pad == null) {
            Storage.saveNote(this, subjectId, NotesActivity.TITLE, line)
        } else {
            val file = File(pad.value)
            file.appendText("\n$line")
            db.setHash(pad.id, Storage.hashOf(file))
            db.forgetText(pad.id)
        }
        Ocr.sweep(this)
        refresh()
        toast("Added to the scratchpad")
    }

    private fun options(position: Int) {
        val item = shown.getOrNull(position) ?: return
        if (cards.selecting) {
            cards.toggle(item.id)
            return
        }
        val imp = if (item.fav) "Remove from IMP" else "Mark as IMP"
        val extra = mutableListOf<Pair<String, () -> Unit>>()
        if (item.type == "file") {
            if (item.title == NotesActivity.TITLE && item.mime == "text/plain") {
                extra.add("Replace note…" to {
                    menuSheet("Replace note", listOf<Pair<String, () -> Unit>>(
                        "Edit a copy of this one" to { replaceNote(item, true) },
                        "Start a completely new one" to { replaceNote(item, false) }
                    ))
                })
            } else {
                extra.add("Replace with new version" to {
                    replacing = item
                    pickReplacement.launch(arrayOf("*/*"))
                })
            }
            extra.add("Version history" to { history(item) })
        }
        if (item.mime == "application/pdf") extra.add("Pick pages…" to { pickPages(item) })
        menuSheet(
            item.title,
            listOf<Pair<String, () -> Unit>>(
                imp to {
                    db.setFav(item.id, !item.fav)
                    refresh()
                },
                "Share" to { share(item) },
                "Send to…" to { sendTo(item) },
                "Tags…" to {
                    askText("Tags, separated by commas", "formula, viva", db.tags(item.id).joinToString(", ")) {
                        db.setTags(item.id, it.split(","))
                        refresh()
                    }
                }
            ) + extra + listOf<Pair<String, () -> Unit>>(
                "Rename" to {
                    askText("Rename", "Name", item.title, proper = true) {
                        db.renameItem(item.id, it)
                        refresh()
                    }
                },
                "Delete" to { trash(listOf(item)) }
            )
        )
    }
}