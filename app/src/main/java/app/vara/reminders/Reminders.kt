package app.vara.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.vara.VaraApp
import app.vara.core.store.VaraStore
import app.vara.notify.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * One alarm is armed for the soonest reminder. When it fires, every reminder that is due
 * is shown, cleared from its note, and the next alarm is armed. Missed reminders (phone off)
 * are shown on the next start or boot.
 */
class ReminderScheduler(private val context: Context, private val store: VaraStore) {
    private val am = context.getSystemService(AlarmManager::class.java)

    private fun pending(): PendingIntent = PendingIntent.getBroadcast(
        context, 1, Intent(context, ReminderReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun canExact(): Boolean = am.canScheduleExactAlarms()

    /** Shows due reminders and arms the alarm for the next one. Call off the main thread. */
    fun rescheduleAll() {
        fireDue()
        val next = store.upcomingReminders(System.currentTimeMillis()).firstOrNull()
        am.cancel(pending())
        if (next != null) {
            if (am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.remindAt, pending())
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.remindAt, pending())
            }
        }
    }

    private fun fireDue() {
        val now = System.currentTimeMillis()
        val due = store.upcomingReminders(0).filter { it.remindAt <= now + 30_000 }
        for (r in due) {
            Notifications.reminder(context, r)
            store.setReminder(r.noteId, null)
        }
    }

    companion object {
        const val ACTION_FIRE = "app.vara.REMINDER"
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                (context.applicationContext as VaraApp).graph.reminders.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }
}

/** Re-arms reminders after a reboot, an app update, or a time zone change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                (context.applicationContext as VaraApp).graph.reminders.rescheduleAll()
            } finally {
                pending.finish()
            }
        }
    }
}

