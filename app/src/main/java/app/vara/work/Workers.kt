package app.vara.work

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.vara.graph
import app.vara.core.model.Attachment
import app.vara.core.store.VaraStore
import app.vara.notify.Notifications
import java.util.concurrent.TimeUnit


/** Backs up to the chosen folder. Runs a while after changes, and once a day. */
class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        val s = g.settings.current()
        if (!s.autoBackup || s.backupFolder == null) return Result.success()
        return try {
            g.backup.backupToFolder()
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

/** Reads text inside newly attached photos and PDFs so search can find it. */
class ExtractWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        repeat(50) {
            val batch = g.store.pendingExtraction(10)
            if (batch.isEmpty()) return Result.success()
            for (a in batch) {
                val f = a.file?.let(g.files::file)
                val text = if (f == null || !f.isFile) null else runCatching { g.extractor.extract(a, f) }.getOrNull()
                g.store.setExtractedText(a.id, text, if (text != null) Attachment.EXTRACT_DONE else Attachment.EXTRACT_NONE)
            }
        }
        return Result.success()
    }
}

/** Daily housekeeping: empties old trash, removes unused files, re-arms reminders, checks backup health. */
class MaintenanceWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val g = applicationContext.graph
        val cutoff = System.currentTimeMillis() - VaraStore.TRASH_DAYS * 24L * 60 * 60 * 1000
        g.store.purgeDeleted(cutoff)
        g.files.deleteOrphans(g.store.referencedFiles() + g.drafts.files())
        g.reminders.rescheduleAll()
        val s = g.settings.current()
        if (s.backupStale(System.currentTimeMillis())) Notifications.backupStale(applicationContext)
        return Result.success()
    }
}

object Jobs {
    fun scheduleDaily(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork(
            "maintenance",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MaintenanceWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build(),
        )
        wm.enqueueUniquePeriodicWork(
            "backup-daily",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BackupWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiresStorageNotLow(true).build())
                .build(),
        )
    }

    /** Backs up about 10 minutes after the first unsaved change. */
    fun backupSoon(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "backup-soon",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<BackupWorker>().setInitialDelay(10, TimeUnit.MINUTES).build(),
        )
    }

    fun backupNowInBackground(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "backup-now", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<BackupWorker>().build(),
        )
    }

    fun extractText(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "extract", ExistingWorkPolicy.APPEND_OR_REPLACE, OneTimeWorkRequestBuilder<ExtractWorker>().build(),
        )
    }
}
