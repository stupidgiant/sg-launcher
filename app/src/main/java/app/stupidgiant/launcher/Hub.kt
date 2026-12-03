package app.stupidgiant.launcher

import android.app.usage.UsageStatsManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

private val TABS = listOf("TODAY", "CAL", "BODY", "WEEK")

/** The daily hub: Today, calendar and travel, body, weekly round. */
@Composable
fun HubScreen(go: (Screen) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        val body = Modifier.weight(1f)
        when (tab) {
            0 -> TodayScreen(body, go)
            1 -> CalPage(body)
            2 -> BodyPage(body)
            else -> WeekPage(body)
        }
        Row(Modifier.fillMaxWidth().padding(start = 4.u(), end = 4.u(), bottom = 10.u()), horizontalArrangement = Arrangement.spacedBy(2.u())) {
            TABS.forEachIndexed { i, t ->
                Box(
                    Modifier.weight(1f).height(44.u()).background(if (i == tab) C.Paper else B.Panel)
                        .pointerInput(i) { detectTapGestures(onTap = { tab = i }) },
                    contentAlignment = Alignment.Center,
                ) { Txt(t, FArchivo, 11, if (i == tab) C.Ink else C.Paper) }
            }
        }
    }
}

@Composable
private fun Page(modifier: Modifier, title: String, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxWidth().padding(horizontal = 4.u()).padding(top = 30.u(), bottom = 6.u()), verticalArrangement = Arrangement.spacedBy(3.u())) {
        item {
            Box(Modifier.fillMaxWidth().background(C.Paper).padding(horizontal = 8.u(), vertical = 4.u())) { Txt(title, FAnton, 58, C.Ink, -0.01f, 1.05f) }
        }
        content()
    }
}

/** A value read off the main thread, re-read after every vault write and at midnight. */
@Composable
private fun <T> load(start: T, read: (Context, File?, LocalDate) -> T): T {
    val ctx = LocalContext.current
    val now by rememberNow()
    val day = now.toLocalDate()
    val v by produceState(start, Vault.tick.intValue, day) {
        value = withContext(Dispatchers.IO) { runCatching { read(ctx, Vault.root(ctx), day) }.getOrDefault(start) }
    }
    return v
}

// ---- calendar and travel ---------------------------------------------------

private const val TRAVEL = "Travel"

private data class Trip(val date: LocalDate, val name: String, val info: Map<String, String>)

private fun trips(root: File): List<Trip> =
    (File(root, TRAVEL).listFiles() ?: emptyArray()).filter { it.name.endsWith(".md") }.mapNotNull { f ->
        val p = Habits.read(f)
        val d = p["date"]?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
        Trip(d, f.name.removeSuffix(".md"), p)
    }.sortedBy { it.date }

@Composable
private fun CalPage(modifier: Modifier) {
    val now by rememberNow()
    val day = now.toLocalDate()
    val all = load(emptyList<Trip>()) { _, root, _ -> root?.let { trips(it) } ?: emptyList() }
    Page(modifier, "CAL") {
        item {
            val month = YearMonth.from(day)
            val blank = month.atDay(1).dayOfWeek.value - 1
            val marked = all.filter { YearMonth.from(it.date) == month }.map { it.date.dayOfMonth }.toSet()
            Card("CALENDAR", C.Paper, month.month.name) {
                (List(blank) { 0 } + (1..month.lengthOfMonth())).chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth()) {
                        (week + List(7 - week.size) { 0 }).forEach { n ->
                            val bg = when { n == day.dayOfMonth -> C.Ink; n in marked -> B.Travel; else -> Color.Transparent }
                            Box(Modifier.weight(1f).height(26.u()).background(bg), contentAlignment = Alignment.Center) {
                                if (n > 0) Txt("$n", FMono, 11, if (n == day.dayOfMonth) C.Paper else C.Ink)
                            }
                        }
                    }
                }
            }
        }
        val next = all.filter { !it.date.isBefore(day) }.take(4)
        if (next.isEmpty()) item {
            Card("TRAVEL", B.Travel, "NOTHING SAVED") { Para("Add a note in the vault folder \"$TRAVEL\" with date: YYYY-MM-DD at the top. from, to, flight, seat, ref and bags show here too. Gmail is not connected yet.") }
        }
        next.forEach { t ->
            item {
                Card("TRAVEL", B.Travel, t.date.format(DAY_FMT).uppercase()) {
                    Big(t.name)
                    listOf("from", "to", "flight", "seat", "ref", "bags").forEach { k ->
                        t.info[k]?.takeIf { it.isNotBlank() }?.let { Para("${k.uppercase()}  $it") }
                    }
                }
            }
        }
    }
}

// ---- body ------------------------------------------------------------------

private data class Day(val date: LocalDate, val sleep: Float?, val exercise: List<Task>)

@Composable
private fun BodyPage(modifier: Modifier) {
    val days = load(emptyList<Day>()) { _, root, today ->
        if (root == null) emptyList() else (6 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            val f = Vault.dailyFile(root, d)
            Day(d, Habits.read(f)["SleepHours"]?.toFloatOrNull(), Tasks.read(f, d).filter { "#exercise" in it.text.lowercase() })
        }
    }
    Page(modifier, "BODY") {
        item {
            val nights = days.mapNotNull { it.sleep }
            Card("SLEEP", B.Sleep, if (nights.isEmpty()) "NOT CONNECTED" else "${nights.size} NIGHTS") {
                if (nights.isEmpty()) Para("The band is not connected yet. A SleepHours: 6.5 line at the top of a daily note shows here.")
                else {
                    Big("%.1f H AVG".format(nights.average()))
                    days.forEach { d -> Para("${d.date.format(DAY_FMT).uppercase()}  ${d.sleep?.let { "%.1f H".format(it) } ?: "--"}") }
                }
            }
        }
        item {
            val all = days.flatMap { it.exercise }
            Card("EXERCISE", B.Exercise, "${all.count { it.done }} DONE / 7 DAYS") {
                if (all.isEmpty()) Para("Tasks tagged #exercise in your daily notes show here.")
                all.reversed().take(10).forEach { t ->
                    Para("${if (t.done) "[x]" else "[ ]"} ${t.date.format(DAY_FMT).uppercase()}  ${Tasks.clean(t.text).replace("#exercise", "").trim()}")
                }
            }
        }
    }
}

// ---- weekly round ------------------------------------------------------------

private data class Round(val phone: List<Pair<String, Int>> = emptyList(), val total: Int = 0, val done: Int = 0, val dropped: Int = 0, val waiting: Int = 0)

private fun round(c: Context, root: File?, today: LocalDate): Round {
    var apps = emptyList<Pair<String, Int>>()
    var total = 0
    if (Usage.granted(c)) {
        val start = today.minusDays(6).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val mins = c.getSystemService(UsageStatsManager::class.java)
            .queryAndAggregateUsageStats(start, System.currentTimeMillis())
            .filterKeys { it != c.packageName }
            .mapValues { (it.value.totalTimeInForeground / 60000L).toInt() }
            .filterValues { it > 0 }
        total = mins.values.sum()
        val pm = c.packageManager
        apps = mins.entries.sortedByDescending { it.value }.take(5).map { e ->
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(e.key, 0)).toString() }.getOrDefault(e.key.substringAfterLast('.'))
            label to e.value
        }
    }
    var done = 0
    var dropped = 0
    var waiting = 0
    if (root != null) for (back in 0..6) {
        val f = Vault.dailyFile(root, today.minusDays(back.toLong()))
        if (!f.exists()) continue
        f.readLines().map { it.trim() }.forEach { l ->
            if (l.startsWith("- [x]", true)) done++
            else if (l.startsWith("- [-]")) dropped++
            else if (l.startsWith("- [ ]")) waiting++
        }
    }
    return Round(apps, total, done, dropped, waiting)
}

private fun hm(m: Int) = "%dH%02d".format(m / 60, m % 60)

@Composable
private fun WeekPage(modifier: Modifier) {
    val r = load(Round()) { c, root, day -> round(c, root, day) }
    Page(modifier, "ROUND") {
        item {
            Card("PHONE", C.Paper, "ABOUT 7 DAYS") {
                if (r.total == 0) Para("No data. Check that Usage access is on in Settings.") else {
                    Big(hm(r.total))
                    r.phone.forEach { (name, m) -> Para("${hm(m)}  $name") }
                }
            }
        }
        item {
            Card("TASKS", B.Personal, "7 DAYS") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.u())) {
                    HabitTile("DONE", "${r.done}", true, {}, {})
                    HabitTile("DROPPED", "${r.dropped}", false, {}, {})
                    HabitTile("WAITING", "${r.waiting}", false, {}, {})
                }
            }
        }
        item { Card("COMPUTER", B.Content, "NOT CONNECTED") { Para("PC hours and where the time went come with the PC tracker.") } }
    }
}
