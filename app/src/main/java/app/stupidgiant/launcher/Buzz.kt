package app.stupidgiant.launcher

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The 9:00 buzz. A normal phone notification, so Gadgetbridge passes it to the band.
 * It says how many tasks wait for the morning sort, and calls out anything moved 3+ days.
 */
object Buzz {
    const val CHANNEL = "today"
    const val OPEN_TODAY = "app.stupidgiant.launcher.TODAY"

    private fun pi(c: Context) = PendingIntent.getBroadcast(
        c, 9, Intent(c, BuzzReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Next Config.BUZZ_AT (today if it's still ahead, else tomorrow). */
    fun schedule(c: Context) {
        HabitBuzz.schedule(c)
        runCatching { Timers.restore(c) }
        val now = LocalDateTime.now()
        var at = now.toLocalDate().atTime(Config.BUZZ_AT)
        if (!at.isAfter(now)) at = at.plusDays(1)
        val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val am = c.getSystemService(AlarmManager::class.java)
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi(c))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi(c))
    }

    fun enabled(c: Context) = c.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    fun post(c: Context) {
        val root = Vault.root(c) ?: return
        val today = LocalDate.now()
        val (now, old) = Tasks.load(root, today)
        val accepted = Triage.accepted(c, today)
        val open = now.filter { !it.done }
        val toSort = open.count { it.text !in accepted } + old.size
        val stuck = (open + old).filter { it.moved >= Config.NUDGE_AFTER }.maxByOrNull { it.moved }

        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Today · morning sort", NotificationManager.IMPORTANCE_HIGH))
        val open2 = PendingIntent.getActivity(
            c, 10, Intent(c, MainActivity::class.java).setAction(OPEN_TODAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (toSort == 0) "TODAY · nothing to sort" else "TODAY · $toSort to sort"
        val body = when {
            stuck != null -> "Bro, please: ${Tasks.clean(stuck.text)} (moved ${stuck.moved} days)"
            toSort == 0 -> "Write today's list in the daily note."
            else -> "Today or later? Pick for each."
        }
        val n = android.app.Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(android.app.Notification.BigTextStyle().bigText(body))
            .setContentIntent(open2)
            .setAutoCancel(true)
            .build()
        nm.notify(9, n)
    }
}

class BuzzReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> Buzz.schedule(c)
            else -> {
                val p = goAsync()
                Thread {
                    try { Buzz.post(c) } catch (_: Exception) {} finally {
                        Buzz.schedule(c)
                        p.finish()
                    }
                }.start()
            }
        }
    }
}

