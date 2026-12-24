package app.stupidgiant.launcher

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.size
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.sin

/* ---- the tiles ---- */

/** Only the habits you can do right now, drawn. Water runs the full width, the rest go in pairs. */
@Composable
fun HabitBoard(now: LocalDateTime, values: Map<String, String>, runs: Map<String, Habits.Run> = emptyMap(), onSet: (Habits.H, String) -> Unit) {
    val live = Habits.LIST.filter { it.live(now.toLocalTime()) }
    // finished for the day: the big moment, once the launcher is really in front
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    for ((group, run) in runs) androidx.compose.runtime.key(group) {
        androidx.compose.runtime.LaunchedEffect(owner, run.whole, run.day) {
            if (run.whole) {
                owner.lifecycle.currentStateFlow.first { it.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
                HabitParty.offer(ctx, group, run.day, run.days)
            }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.u())) {
        if (live.isEmpty()) Txt("NOTHING TO DO RIGHT NOW · おやすみ", FPixel, 14, ink())
        live.filter { it.count }.forEach { h ->
            val n = values[h.key]?.toIntOrNull() ?: 0
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f)) {
                    HabitArt(h, runs[h.group], "$n/${h.goal}", n / h.goal.toFloat(), 118, { onSet(h, "${n + 1}") }, { if (n > 0) onSet(h, "${n - 1}") })
                }
            }
        }
        live.filter { !it.count }.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.u())) {
                pair.forEach { h ->
                    val on = Habits.done(h, values[h.key])
                    Box(Modifier.weight(1f)) {
                        HabitArt(h, runs[h.group], if (on) "DONE" else "TAP", if (on) 1f else 0f, 132, { onSet(h, if (on) "" else "true") }, {})
                    }
                }
            }
        }
        val next = Habits.LIST.filter { !it.live(now.toLocalTime()) }.minByOrNull { h ->
            val m = java.time.Duration.between(now.toLocalTime(), h.from).toMinutes(); if (m < 0) m + 1440 else m
        }
        if (next != null) Txt("NEXT · ${next.label} ${next.from}", FMono, 8, ink(), 0.1f)
    }
}

@Composable
private fun HabitArt(h: Habits.H, run: Habits.Run?, value: String, level: Float, tall: Int, onTap: () -> Unit, onHold: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val tapped by rememberUpdatedState(onTap)
    val held by rememberUpdatedState(onHold)
    val fill by animateFloatAsState(level.coerceIn(0f, 1f), spring(dampingRatio = 0.6f, stiffness = 160f), label = "habit")
    Box(
        Modifier.fillMaxWidth().height(tall.u()).clipToBounds().background(C.Ink).border(2.u(), if (level >= 1f) h.color else ink())
            .pointerInput(h.key) {
                detectTapGestures(
                    onTap = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); tapped() },
                    onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); held() },
                )
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            when (h.art) {
                Habits.Art.WATER -> water(fill, h.goal, h.color)
                Habits.Art.TOOTH -> tooth(fill, h.color)
                Habits.Art.SKIN -> skin(fill, h.color)
                Habits.Art.RED -> redLight(fill, h.color)
            }
        }
        Abs(l = 9, t = 7) { Txt(h.label, FAnton, if (h.count) 26 else 20, C.Paper, 0f, 1.1f) }
        Abs(r = if (h.count) 34 else 9, t = 8) { Txt(h.jp, FPixel, 14, if (h.count && fill > 0.85f) C.Paper else h.color) }
        Abs(l = 9, b = 6) { Txt(value, FPixel, if (h.count) 34 else 20, if (h.count) C.Paper else if (level >= 1f) h.color else C.Grey) }
        // the streak: lit once today is in it
        if (run != null) Abs(l = 9, t = if (h.count) 42 else 34) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                val c = if (run.whole) C.Orange else if (run.days > 0) C.Paper else C.Dim
                Flame(17, c)
                Box(Modifier.size(5.u()))
                Txt("${run.days}", FAnton, 18, c, 0f, 1f)
                Box(Modifier.size(4.u()))
                Txt("日", FPixel, 11, c)
            }
        }
        // the night half of a pair remembers how the morning went
        if (run != null && h.key.endsWith("PM")) Abs(l = 9, b = 36) {
            Txt(if (run.morning) "AM ● DONE" else "AM ○ MISSED", FMono, 7, if (run.morning) h.color else C.Grey, 0.06f)
        }
        if (h.count) Abs(r = 34, b = 8) { Txt("TAP +1 · HOLD −1", FMono, 7, C.Paper, 0.08f) }
    }
}

/** The tile is the glass: it fills up, with a notch for every glass left. */
private fun DrawScope.water(fill: Float, goal: Int, color: Color) {
    if (fill > 0.001f) {
        val y = size.height * (1f - fill)
        val p = Path().apply {
            moveTo(0f, size.height); lineTo(0f, y)
            var x = 0f
            while (x <= size.width) { lineTo(x, y + sin(x / size.width * 6 * PI).toFloat() * size.height * 0.035f); x += 6f }
            lineTo(size.width, y); lineTo(size.width, size.height); close()
        }
        drawPath(p, color.copy(alpha = 0.75f))
    }
    for (i in 1 until goal) {
        val y = size.height * i / goal
        drawLine(Color.White.copy(alpha = 0.35f), Offset(size.width * 0.94f, y), Offset(size.width, y), size.width * 0.006f)
    }
}

/** A molar: an outline until it's brushed, then solid with a shine. */
private fun DrawScope.tooth(fill: Float, color: Color) {
    val s = size.height * 0.5f
    val x = size.width * 0.62f - s / 2
    val y = size.height * 0.34f
    val p = Path().apply {
        moveTo(x + s * 0.5f, y + s * 0.12f)
        cubicTo(x + s * 0.7f, y - s * 0.06f, x + s * 1.02f, y, x + s, y + s * 0.38f)
        cubicTo(x + s * 0.98f, y + s * 0.62f, x + s * 0.88f, y + s * 0.7f, x + s * 0.82f, y + s)
        cubicTo(x + s * 0.76f, y + s * 1.1f, x + s * 0.64f, y + s * 1.05f, x + s * 0.62f, y + s * 0.8f)
        cubicTo(x + s * 0.6f, y + s * 0.6f, x + s * 0.4f, y + s * 0.6f, x + s * 0.38f, y + s * 0.8f)
        cubicTo(x + s * 0.36f, y + s * 1.05f, x + s * 0.24f, y + s * 1.1f, x + s * 0.18f, y + s)
        cubicTo(x + s * 0.12f, y + s * 0.7f, x + s * 0.02f, y + s * 0.62f, x, y + s * 0.38f)
        cubicTo(x - s * 0.02f, y, x + s * 0.3f, y - s * 0.06f, x + s * 0.5f, y + s * 0.12f)
        close()
    }
    drawPath(p, color.copy(alpha = fill))
    drawPath(p, color, style = Stroke(s * 0.045f))
    if (fill > 0.05f) star(Offset(x + s * 1.2f, y + s * 0.1f), s * 0.17f * fill, color)
}

/** A drop of cream. */
private fun DrawScope.skin(fill: Float, color: Color) {
    val r = size.height * 0.2f
    val c = Offset(size.width * 0.64f, size.height * 0.68f)
    val p = Path().apply {
        moveTo(c.x, c.y - r * 2f)
        cubicTo(c.x + r * 0.3f, c.y - r * 1.2f, c.x + r, c.y - r * 0.7f, c.x + r, c.y)
        cubicTo(c.x + r, c.y + r * 1.33f, c.x - r, c.y + r * 1.33f, c.x - r, c.y)
        cubicTo(c.x - r, c.y - r * 0.7f, c.x - r * 0.3f, c.y - r * 1.2f, c.x, c.y - r * 2f)
        close()
    }
    drawPath(p, color.copy(alpha = fill))
    drawPath(p, color, style = Stroke(r * 0.11f))
    if (fill > 0.05f) star(Offset(c.x + r * 1.6f, c.y - r * 1.1f), r * 0.45f * fill, color)
}

/** A panel of red lamps; done, they light up and glow through the whole tile. */
private fun DrawScope.redLight(fill: Float, color: Color) {
    val c = Offset(size.width * 0.66f, size.height * 0.62f)
    if (fill > 0.01f) drawRect(Brush.radialGradient(listOf(color.copy(alpha = 0.75f * fill), Color.Transparent), c, size.width * 0.75f))
    val step = size.height * 0.125f
    for (row in 0 until 5) for (col in 0 until 5) {
        val o = Offset(c.x + (col - 2) * step, c.y + (row - 2) * step)
        drawCircle(color.copy(alpha = 0.22f + 0.78f * fill), step * 0.32f, o)
        if (fill > 0.5f) drawCircle(Color.White.copy(alpha = 0.7f * fill), step * 0.12f, o)
    }
    drawRect(color, Offset(c.x - step * 2.7f, c.y - step * 2.7f), Size(step * 5.4f, step * 5.4f), style = Stroke(step * 0.1f))
}

internal fun DrawScope.star(c: Offset, r: Float, color: Color) {
    val k = r * 0.2f
    drawPath(Path().apply {
        moveTo(c.x, c.y - r); lineTo(c.x + k, c.y - k); lineTo(c.x + r, c.y); lineTo(c.x + k, c.y + k)
        lineTo(c.x, c.y + r); lineTo(c.x - k, c.y + k); lineTo(c.x - r, c.y); lineTo(c.x - k, c.y - k); close()
    }, color)
}

/* ---- the reminders ---- */

/**
 * One alarm at a time, always for the next reminder of the day. Nothing is said about a habit
 * that's done or out of its hours. Buttons on the notification write straight to the daily note.
 */
object HabitBuzz {
    const val CHANNEL = "habits"
    private const val TASKS_ID = 59
    private val TASKS_AT: LocalTime = LocalTime.of(18, 0)
    private const val PREFS = "habit_buzz"

    private fun id(h: Habits.H) = 40 + Habits.LIST.indexOf(h)

    private fun pi(c: Context, code: Int, act: String, key: String = "") = PendingIntent.getBroadcast(
        c, code, Intent(c, HabitReceiver::class.java).setAction(act).putExtra("key", key),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun alarm(c: Context, ms: Long, p: PendingIntent) {
        val am = c.getSystemService(AlarmManager::class.java)
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, p)
    }

    private fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun schedule(c: Context) {
        val now = LocalDateTime.now()
        val next = (Habits.LIST.flatMap { it.remind } + TASKS_AT).minOf { t ->
            val at = now.toLocalDate().atTime(t); if (at.isAfter(now)) at else at.plusDays(1)
        }
        alarm(c, ms(next), pi(c, 200, "tick"))
    }

    /** Everything that came due since the last look (Android can run an alarm late), at most two hours back. */
    fun tick(c: Context) {
        val now = LocalDateTime.now()
        val prefs = c.getSharedPreferences(PREFS, 0)
        val last = maxOf(prefs.getLong("last", 0L), ms(now.minusHours(2)))
        prefs.edit().putLong("last", ms(now)).apply()
        fun due(t: LocalTime) = listOf(now.toLocalDate(), now.toLocalDate().minusDays(1))
            .any { val m = ms(it.atTime(t)); m > last && m <= ms(now) }
        Habits.LIST.filter { h -> h.remind.any { due(it) } }.forEach { remind(c, it) }
        if (due(TASKS_AT)) tasks(c)
    }

    private fun value(c: Context, h: Habits.H, now: LocalDateTime): String? {
        val root = Vault.root(c) ?: return null
        return Habits.read(Vault.daily(root, h.day(now), create = false))[h.key]
    }

    private fun channel(c: Context): NotificationManager {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Habits · reminders", NotificationManager.IMPORTANCE_HIGH))
        return nm
    }

    private fun openToday(c: Context) = PendingIntent.getActivity(
        c, 11, Intent(c, MainActivity::class.java).setAction(Buzz.OPEN_TODAY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun button(label: String, p: PendingIntent) = android.app.Notification.Action.Builder(null, label, p).build()

    fun remind(c: Context, h: Habits.H) {
        if (Vault.root(c) == null) return
        val now = LocalDateTime.now()
        if (!h.live(now.toLocalTime())) return
        val v = value(c, h, now)
        if (Habits.done(h, v)) return
        val n = v?.toIntOrNull() ?: 0
        if (h.count) {
            // on pace for the day: leave you alone
            val gone = java.time.Duration.between(h.from, now.toLocalTime()).toMinutes().toFloat()
            val whole = java.time.Duration.between(h.from, h.to).toMinutes().toFloat()
            if (n >= (h.goal * gone / whole).toInt()) return
        }
        val end = now.toLocalDate().atTime(h.to).let { if (it.isAfter(now)) it else it.plusDays(1) }
        val i = id(h)
        val note = android.app.Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("${h.label} · ${h.jp}")
            .setContentText(if (h.count) "$n of ${h.goal} glasses so far." else h.nudge)
            .setContentIntent(openToday(c))
            .addAction(button(if (h.count) "+1 GLASS" else "DONE", pi(c, 210 + i, "done", h.key)))
            .addAction(button("IN 1 HOUR", pi(c, 310 + i, "later", h.key)))
            .setTimeoutAfter((ms(end) - ms(now)).coerceAtLeast(60_000L))
            .setAutoCancel(true)
            .build()
        channel(c).notify(i, note)
    }

    /** Early evening: what's still open on today's list. */
    private fun tasks(c: Context) {
        val root = Vault.root(c) ?: return
        val open = Tasks.load(root, LocalDate.now()).first.filter { !it.done }
        if (open.isEmpty()) return
        val body = open.take(4).joinToString("\n") { "· " + Tasks.clean(it.text) } + if (open.size > 4) "\n+${open.size - 4} more" else ""
        channel(c).notify(
            TASKS_ID,
            android.app.Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("${open.size} STILL OPEN TODAY")
                .setContentText(Tasks.clean(open[0].text))
                .setStyle(android.app.Notification.BigTextStyle().bigText(body))
                .setContentIntent(openToday(c)).setAutoCancel(true).build(),
        )
    }

    fun cancel(c: Context, h: Habits.H) = c.getSystemService(NotificationManager::class.java).cancel(id(h))

    fun handle(c: Context, act: String?, key: String) {
        if (act == "tick") { try { tick(c) } finally { schedule(c) }; return }
        val h = Habits.LIST.firstOrNull { it.key == key } ?: return
        when (act) {
            "done" -> {
                val root = Vault.root(c) ?: return
                val now = LocalDateTime.now()
                val f = Vault.daily(root, h.day(now), create = true) ?: return
                Habits.set(f, h.key, if (h.count) "${(Habits.read(f)[h.key]?.toIntOrNull() ?: 0) + 1}" else "true")
                cancel(c, h)
            }
            "later" -> { cancel(c, h); alarm(c, System.currentTimeMillis() + 3_600_000L, pi(c, 410 + id(h), "again", h.key)) }
            "again" -> remind(c, h)
        }
    }
}

class HabitReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val p = goAsync()
        Thread { try { HabitBuzz.handle(c, i.action, i.getStringExtra("key") ?: "") } catch (_: Exception) {} finally { p.finish() } }.start()
    }
}
