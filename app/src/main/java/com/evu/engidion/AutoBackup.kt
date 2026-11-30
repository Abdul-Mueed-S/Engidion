package com.evu.engidion

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object BackupPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("backup_prefs", Context.MODE_PRIVATE)

    fun folder(c: Context): Uri? = prefs(c).getString("folder", null)?.let { Uri.parse(it) }
    fun setFolder(c: Context, uri: Uri) = prefs(c).edit().putString("folder", uri.toString()).apply()

    fun enabled(c: Context) = prefs(c).getBoolean("enabled", false)
    fun setEnabled(c: Context, value: Boolean) = prefs(c).edit().putBoolean("enabled", value).apply()

    fun hours(c: Context) = prefs(c).getLong("hours", 24L)
    fun setHours(c: Context, value: Long) = prefs(c).edit().putLong("hours", value).apply()

    /** 0 means keep everything. */
    fun keep(c: Context) = prefs(c).getInt("keep", 10)
    fun setKeep(c: Context, value: Int) = prefs(c).edit().putInt("keep", value).apply()

    fun lastTime(c: Context) = prefs(c).getLong("last_time", 0L)
    fun lastOk(c: Context) = prefs(c).getBoolean("last_ok", false)
    fun record(c: Context, ok: Boolean) = prefs(c).edit()
        .putLong("last_time", System.currentTimeMillis())
        .putBoolean("last_ok", ok)
        .apply()
}

class BackupEntry(val file: DocumentFile, val time: Date)

object BackupFiles {
    private const val PATTERN = "yyyy-MM-dd_HHmmss"
    private val NAME = Regex("""^engidion_backup_(\d{4}-\d{2}-\d{2}_\d{6})\.zip$""")

    fun newName() = "engidion_backup_${SimpleDateFormat(PATTERN, Locale.US).format(Date())}.zip"

    // Only files with the app's own naming pattern are listed, and so ever pruned
    fun list(folder: DocumentFile): List<BackupEntry> =
        folder.listFiles().mapNotNull { file ->
            val match = NAME.matchEntire(file.name ?: "") ?: return@mapNotNull null
            val time = SimpleDateFormat(PATTERN, Locale.US).parse(match.groupValues[1])
                ?: return@mapNotNull null
            BackupEntry(file, time)
        }.sortedByDescending { it.time }

    fun prune(folder: DocumentFile, keep: Int) {
        if (keep <= 0) return
        list(folder).drop(keep).forEach {
            try {
                it.file.delete()
            } catch (e: Exception) {
                // Some providers refuse deletes; never fail the backup over it
            }
        }
    }
}

object BackupRunner {

    @Synchronized
    fun run(context: Context): Boolean {
        var created: DocumentFile? = null
        val ok = try {
            val uri = BackupPrefs.folder(context) ?: error("No folder")
            val folder = DocumentFile.fromTreeUri(context, uri) ?: error("No folder")
            val file = folder.createFile("application/zip", BackupFiles.newName())
                ?: error("Cannot create file")
            created = file
            Backup.write(context, file.uri)
            BackupFiles.prune(folder, BackupPrefs.keep(context))
            true
        } catch (e: Exception) {
            // Don't leave a half-written backup behind
            try {
                created?.delete()
            } catch (ignored: Exception) {
            }
            false
        }
        BackupPrefs.record(context, ok)
        return ok
    }

    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        if (!BackupPrefs.enabled(context)) {
            manager.cancelUniqueWork("auto_backup")
            return
        }
        val request = PeriodicWorkRequest.Builder(
            AutoBackupWorker::class.java, BackupPrefs.hours(context), TimeUnit.HOURS
        ).build()
        manager.enqueueUniquePeriodicWork("auto_backup", ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

class AutoBackupWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        if (!BackupPrefs.enabled(applicationContext)) return Result.success()
        return if (BackupRunner.run(applicationContext)) Result.success() else Result.retry()
    }
}