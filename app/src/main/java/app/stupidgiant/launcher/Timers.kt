package app.stupidgiant.launcher

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The launcher's own timers, so starting one never opens the clock app. The phone's alarm service
 * wakes us at the end; the ringing is a notification that repeats the alarm sound until it's stopped
 * (its button, a tap on Home, or a volume key).
 */
object Timers {
    const val RUN = "timers"
    const val RING = "timers_ring"
    private const val GIVE_UP = 5 * 60_000L

    data class T(val id: Int, val end: Long, val name: String) {
        fun left(now: Long) = ((end - now + 999) / 1000).coerceAtLeast(0)
        fun ringing(now: Long) = now >= end
    }

    val list = mutableStateOf<List<T>>(emptyList())
    private var loaded = false

    /** 9:41, 1:09:41 */
    fun clock(sec: Long) = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)

    @Synchronized fun load(c: Context) {
        if (loaded) return
        loaded = true
        val now = System.currentTimeMillis()
        list.value = runCatching {
            val a = JSONArray(get(c, "timers").ifEmpty { "[]" })
            List(a.length()) { a.getJSONObject(it).let { o -> T(o.getInt("id"), o.getLong("end"), o.optString("name")) } }
        }.getOrDefault(emptyList()).filter { it.end > now - GIVE_UP }
    }

    @Synchronized private fun keep(c: Context, l: List<T>) {
        list.value = l.sortedBy { it.end }
        save(c, "timers", JSONArray(l.map { JSONObject().put("id", it.id).put("end", it.end).put("name", it.name) }).toString())
    }

    private fun am(c: Context) = c.getSystemService(AlarmManager::class.java)
    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)
    private fun pi(c: Context, t: T, act: String) = PendingIntent.getBroadcast(
        c, 1000 + t.id, Intent(c, TimerReceiver::class.java).setAction(act).putExtra("id", t.id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    private fun home(c: Context) = PendingIntent.getActivity(
        c, 12, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Without notifications or exact alarms ours couldn't ring on time, so the clock app has to do it. */
    fun able(c: Context) = nm(c).areNotificationsEnabled() && am(c).canScheduleExactAlarms()

    fun start(c: Context, sec: Int, name: String) {
        load(c)
        val id = (0..99).first { n -> list.value.none { it.id == n } }
        val t = T(id, System.currentTimeMillis() + sec * 1000L, name)
        keep(c, list.value + t)
        arm(c, t)
    }

    private fun arm(c: Context, t: T) {
        am(c).setAlarmClock(AlarmManager.AlarmClockInfo(t.end, home(c)), pi(c, t, "ring"))
        nm(c).createNotificationChannel(NotificationChannel(RUN, "Timers · running", NotificationManager.IMPORTANCE_LOW))
        val at = Instant.ofEpochMilli(t.end).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        nm(c).notify(
            600 + t.id,
            Notification.Builder(c, RUN).setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title(t)).setContentText("Rings at $at")
                .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(true).setWhen(t.end)
                .setUsesChronometer(true).setChronometerCountDown(true).setContentIntent(home(c))
                .addAction(button("STOP", pi(c, t, "stop"))).addAction(button("+1 MIN", pi(c, t, "plus")))
                .build(),
        )
    }

    private fun title(t: T) = if (t.name.isEmpty()) "TIMER · 計時" else "${t.name.uppercase()} · 計時"
    private fun button(label: String, p: PendingIntent) = Notification.Action.Builder(null, label, p).build()

    fun stop(c: Context, id: Int) {
        load(c)
        val t = list.value.firstOrNull { it.id == id } ?: T(id, 0, "")
        am(c).cancel(pi(c, t, "ring"))
        nm(c).cancel(600 + id); nm(c).cancel(700 + id)
        keep(c, list.value.filter { it.id != id })
    }

    /** One more minute; a timer that's ringing goes quiet and starts again from one. */
    fun plus(c: Context, id: Int) {
        load(c)
        val t = list.value.firstOrNull { it.id == id } ?: return
        nm(c).cancel(700 + id)
        val more = t.copy(end = maxOf(t.end, System.currentTimeMillis()) + 60_000L)
        keep(c, list.value.map { if (it.id == id) more else it })
        arm(c, more)
    }

    fun ring(c: Context, id: Int) {
        load(c)
        val t = list.value.firstOrNull { it.id == id } ?: return
        // +1 came in at the last moment
        if (t.end > System.currentTimeMillis() + 2_000L) return
        nm(c).cancel(600 + id)
        val ch = NotificationChannel(RING, "Timers · time's up", NotificationManager.IMPORTANCE_HIGH)
        ch.setSound(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
        )
        ch.enableVibration(true)
        ch.vibrationPattern = longArrayOf(0, 500, 300, 500, 900)
        nm(c).createNotificationChannel(ch)
        val n = Notification.Builder(c, RING).setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(if (t.name.isEmpty()) "TIME'S UP · 時間" else "${t.name.uppercase()} · TIME'S UP")
            .setContentText("A volume key stops it too.")
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi(c, t, "stop")).setDeleteIntent(pi(c, t, "stop"))
            .addAction(button("STOP", pi(c, t, "stop"))).addAction(button("+1 MIN", pi(c, t, "plus")))
            .setTimeoutAfter(GIVE_UP).build()
        n.flags = n.flags or Notification.FLAG_INSISTENT
        nm(c).notify(700 + id, n)
    }

    /** After a restart or an update the phone has forgotten our alarms. */
    fun restore(c: Context) {
        load(c)
        val now = System.currentTimeMillis()
        val alive = list.value.filter { it.end > now - GIVE_UP }
        if (alive.size != list.value.size) keep(c, alive)
        if (!able(c)) return
        alive.forEach { t -> if (t.end > now) arm(c, t) else if (nm(c).activeNotifications.none { it.id == 700 + t.id }) ring(c, t.id) }
    }

    private var eating = 0

    /** A volume key while one rings: that means "quiet", not "volume". */
    fun key(c: Context, e: android.view.KeyEvent): Boolean {
        val k = e.keyCode
        if (k != android.view.KeyEvent.KEYCODE_VOLUME_UP && k != android.view.KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (eating == k) { if (e.action == android.view.KeyEvent.ACTION_UP) eating = 0; return true }
        if (e.action != android.view.KeyEvent.ACTION_DOWN) return false
        val now = System.currentTimeMillis()
        val loud = list.value.filter { it.ringing(now) && it.end > now - GIVE_UP }
        if (loud.isEmpty()) return false
        loud.forEach { stop(c, it.id) }
        eating = k
        return true
    }

    /** Leaves out the ones nobody stopped: their sound has given up by now. */
    fun live(now: Long) = list.value.filter { it.end > now - GIVE_UP }
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra("id", -1)
        when (i.action) { "ring" -> Timers.ring(c, id); "stop" -> Timers.stop(c, id); "plus" -> Timers.plus(c, id) }
    }
}

/** The time in ms, once a second, but only while a timer is on and this is on screen. */
@Composable
internal fun rememberTimerNow(): Long {
    val c = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val on = Timers.list.value.isNotEmpty()
    val now by produceState(System.currentTimeMillis(), owner, on) {
        Timers.load(c)
        value = System.currentTimeMillis()
        if (on) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { value = System.currentTimeMillis(); delay(1000 - System.currentTimeMillis() % 1000) }
        }
    }
    return now
}
