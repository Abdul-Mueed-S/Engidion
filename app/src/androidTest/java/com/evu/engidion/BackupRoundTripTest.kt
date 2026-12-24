package com.evu.engidion

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * RUN ON AN EMULATOR ONLY. It replaces all app data, and Gradle may uninstall the app afterwards.
 */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripTest {

    @Test fun versionsAndTaskRenameSurvive() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Db.get(context)
        val id = db.addSubject("Round trip", "", 1)
        Storage.saveNote(context, id, "Note", "first")
        val newer = Storage.newFile(context, "Note.txt").apply { writeText("second") }
        db.replaceFile(db.items(id).first(), newer.absolutePath, "text/plain", Storage.hashText("second"))
        TaskDb.get(context).save(Task(0, "Lab", "", "Round trip", 1L, 0, 0, false, 1))
        db.updateSubject(id, "Renamed", "")

        val file = File(context.cacheDir, "round.zip")
        Backup.write(context, Uri.fromFile(file))
        Backup.restore(context, Uri.fromFile(file), true)

        val subject = db.allSubjects().single { it.name == "Renamed" }
        val item = db.items(subject.id).single()
        assertEquals("second", File(item.value).readText())
        assertEquals("first", File(db.versions(item.id).single().path).readText())
        assertEquals("Renamed", TaskDb.get(context).everything().single { it.title == "Lab" }.subject)
    }
}