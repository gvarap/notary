package app.vara.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.vara.R
import app.vara.core.model.Reminder
import app.vara.core.text.TextTools
import app.vara.ui.MainActivity

object Notifications {
    const val CH_REMINDERS = "reminders"
    const val CH_BACKUP = "backup"
    private const val BACKUP_ID = 1

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_BACKUP, "Backup warnings", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun allowed(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED ||
            android.os.Build.VERSION.SDK_INT < 33

    fun reminder(context: Context, r: Reminder) {
        if (!allowed(context)) return
        val open = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_TOPIC)
            .putExtra(MainActivity.EXTRA_TOPIC, r.topicId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, r.noteId.toInt(), open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text = TextTools.preview(r.text).ifEmpty { "Attachment" }
        val n = NotificationCompat.Builder(context, CH_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${r.channelName} › ${r.topicName}")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
        try {
            NotificationManagerCompat.from(context).notify("note", r.noteId.toInt(), n)
        } catch (_: SecurityException) {
        }
    }

    fun backupStale(context: Context) {
        if (!allowed(context)) return
        val open = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_BACKUP)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CH_BACKUP)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Notary hasn't backed up for over 3 days")
            .setContentText("Your notes are only on this phone until it backs up. Tap to back up now.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(BACKUP_ID, n)
        } catch (_: SecurityException) {
        }
    }
}
