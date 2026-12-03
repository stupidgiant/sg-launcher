package app.stupidgiant.launcher

import java.time.temporal.ChronoUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import android.net.Uri
import android.content.Intent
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

private class Head(val small: String, val number: String, val caption: String, val numColor: Color, val strip: Color, val stripText: String)

@Composable
private fun Page(modifier: Modifier, title: String, head: Head, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxWidth().padding(horizontal = 4.u()).padding(top = 30.u(), bottom = 6.u()), verticalArrangement = Arrangement.spacedBy(3.u())) {
        item {
            Row(Modifier.fillMaxWidth().height(96.u()), horizontalArrangement = Arrangement.spacedBy(3.u())) {
                Box(Modifier.weight(1f).height(96.u()).background(C.Paper)) {
                    Abs(l = 8, t = 6) { Txt(head.small, FMono, 9, C.Ink, 0.1f) }
                    Abs(l = 6, t = 14) { Txt(title, FAnton, 58, C.Ink, -0.01f, 1.05f) }
                    Abs(l = 8, b = 6) { Txt("SG // 23-S", FMono, 8, C.Ink, 0.1f) }
                }
                Column(Modifier.width(96.u()).height(96.u()), verticalArrangement = Arrangement.spacedBy(3.u())) {
                    Box(Modifier.fillMaxWidth().weight(1f).background(head.numColor), contentAlignment = Alignment.Center) { Txt(head.number, FPixel, 34, C.Ink) }
                    Box(Modifier.fillMaxWidth().height(22.u()).background(B.Panel), contentAlignment = Alignment.Center) { Txt(head.caption, FMono, 8, C.Paper, 0.08f) }
                }
                Box(Modifier.width(30.u()).height(96.u()).background(head.strip)) {
                    Abs(l = 6, t = 8) { VTxt(head.stripText, FPixel, 12, C.Ink) }
                }
            }
        }
        content()
    }
}

/** A value in a box; the filled one is the headline. */
@Composable
private fun RowScope.Stat(label: String, value: String, color: Color, filled: Boolean = false) {
    Column(Modifier.weight(1f).height(58.u()).background(if (filled) C.Ink else Color.Transparent).border(2.u(), C.Ink).padding(horizontal = 8.u(), vertical = 4.u())) {
        Txt(label, FMono, 9, if (filled) color else C.Ink, 0.08f)
        Txt(value, FPixel, 24, if (filled) color else C.Ink)
    }
}

@Composable
private fun Stats(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.u()), content = content)

/** Seven day bars with the weekday under each; an empty day is a sliver. */
@Composable
private fun Bars(days: List<Pair<LocalDate, Float>>) {
    val top = days.maxOfOrNull { it.second }?.takeIf { it > 0f } ?: 1f
    Row(Modifier.fillMaxWidth().height(80.u()), horizontalArrangement = Arrangement.spacedBy(4.u()), verticalAlignment = Alignment.Bottom) {
        days.forEach { (d, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.u())) {
                Box(Modifier.fillMaxWidth().height((4f + 58f * v / top).u()).background(C.Ink))
                Txt(d.dayOfWeek.name.take(1), FMono, 9, C.Ink)
            }
        }
    }
}

/** A labelled horizontal bar. */
@Composable
private fun Share(name: String, value: String, part: Float) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.u())) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(name.take(24), FMono, 11, C.Ink)
            Txt(value, FMono, 11, C.Ink)
        }
        Box(Modifier.fillMaxWidth(part.coerceIn(0.02f, 1f)).height(10.u()).background(C.Ink))
    }
}

/** The ticket tear line: dashes with a diamond biting each edge. */
@Composable
private fun Tear() {
    val bite = 8.u()
    Canvas(Modifier.fillMaxWidth().height(14.u())) {
        val y = size.height / 2
        val r = size.height / 2
        drawLine(C.Ink, Offset(r * 2, y), Offset(size.width - r * 2, y), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(r, r / 2)))
        val out = bite.toPx()
        listOf(-out, size.width + out).forEach { x ->
            drawPath(Path().apply { moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close() }, C.Ink)
        }
    }
}

private fun open(c: Context, uri: String) {
    runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun openNote(c: Context, root: String, path: String) =
    open(c, "obsidian://open?vault=" + Uri.encode(root) + "&file=" + Uri.encode(path))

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
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    var shift by remember { mutableIntStateOf(0) }
    val work = load(emptyMap<LocalDate, Work>()) { _, root, _ -> root?.let { workStats(it) } ?: emptyMap() }
    val renders = load(emptyMap<LocalDate, Long>()) { c, _, _ -> renderDays(c) }
    val ctx = LocalContext.current
    val vault = load<String?>(null) { _, root, _ -> root?.name }
    val upcoming = all.firstOrNull { !it.date.isBefore(day) }
    val away = upcoming?.let { ChronoUnit.DAYS.between(day, it.date).toInt() }
    Page(modifier, "CAL", Head("ZBAR SYNC // ${day.month.name.take(3)}", away?.let { "%02d".format(it) } ?: "--", if (away == null) "NO TRIP" else "DAYS TO GO", B.Travel, B.Scan, "移動 · TRANSIT")) {
        item {
            ZCalendar(
                day, YearMonth.from(day).plusMonths(shift.toLong()), picked ?: day,
                work, renders, all.map { it.date }.toSet(),
                onShift = { shift = if (it == 0) 0 else shift + it },
                onPick = { picked = it },
            )
        }
        item { DayPeek(picked ?: day, day, work[picked ?: day], renders[picked ?: day]) }
        val next = all.filter { !it.date.isBefore(day) }.take(3)
        if (next.isEmpty()) item {
            Card("TRAVEL", B.Travel, "NOTHING SAVED", tongue = 0.12f) {
                Big("MAD > ---")
                Tear()
                Para("Add a note in the vault folder \"$TRAVEL\" with date: YYYY-MM-DD at the top. from, to, flight, seat, ref, bags and pass (a link) fill this ticket.")
            }
        }
        next.forEachIndexed { i, t ->
            item {
                Card("TRAVEL", B.Travel, t.date.format(DAY_FMT).uppercase(), tongue = if (i % 2 == 0) 0.12f else 0.6f) {
                    fun v(k: String) = t.info[k]?.takeIf { it.isNotBlank() } ?: "--"
                    Big(if (v("from") == "--" && v("to") == "--") t.name else "${v("from")} > ${v("to")}")
                    Tear()
                    Stats { Stat("FLIGHT", v("flight"), B.Travel, true); Stat("SEAT", v("seat"), B.Travel) }
                    Stats { Stat("REF", v("ref"), B.Travel); Stat("BAGS", v("bags"), B.Travel) }
                    Btns {
                        t.info["pass"]?.takeIf { it.isNotBlank() }?.let { link -> Btn("BOARDING PASS", B.Travel, solid = true) { open(ctx, link) } }
                        Btn("OPEN NOTE", B.Travel) { vault?.let { openNote(ctx, it, "$TRAVEL/${t.name}") } }
                    }
                }
            }
        }
        item { Card("FROM GMAIL", B.Travel, "NOT CONNECTED") { Para("Flight emails will wait here for SAVE TO VAULT or IGNORE.") } }
    }
}

// ---- body ------------------------------------------------------------------

private data class Day(val date: LocalDate, val sleep: Float?, val exercise: List<Task>)

@Composable
private fun BodyPage(modifier: Modifier) {
    val ctx = LocalContext.current
    val now by rememberNow()
    val today = now.toLocalDate()
    val vault = load<String?>(null) { _, root, _ -> root?.name }
    val days = load(emptyList<Day>()) { _, root, day ->
        (6 downTo 0).map { back ->
            val d = day.minusDays(back.toLong())
            val f = root?.let { Vault.dailyFile(it, d) }
            Day(d, f?.let { Habits.read(it)["SleepHours"]?.toFloatOrNull() }, f?.let { Tasks.read(it, d).filter { t -> "#exercise" in t.text.lowercase() } } ?: emptyList())
        }
    }
    val nights = days.mapNotNull { it.sleep }
    val last = days.lastOrNull()?.sleep
    val all = days.flatMap { it.exercise }
    val mine = days.lastOrNull()?.exercise ?: emptyList()
    Page(modifier, "BODY", Head("VAULT // BAND", last?.let { "%.1f".format(it) } ?: "--", "HOURS SLEPT", B.Sleep, B.Exercise, "身体 · VITALS")) {
        item {
            Card("SLEEP", B.Sleep, if (nights.isEmpty()) "BAND NOT CONNECTED" else "7 DAYS", tongue = 0.6f) {
                Stats {
                    Stat("LAST NIGHT", last?.let { "%.1fH".format(it) } ?: "--", B.Sleep, true)
                    Stat("7 DAY AVG", if (nights.isEmpty()) "--" else "%.1fH".format(nights.average()), B.Sleep)
                }
                Bars(days.map { it.date to (it.sleep ?: 0f) })
            }
        }
        item {
            Card("EXERCISE", B.Exercise, "${all.count { it.done }} DONE / 7 DAYS") {
                if (mine.isEmpty()) Para("No #exercise task in today's note.")
                mine.forEachIndexed { i, t ->
                    if (i > 0) Tear()
                    Row(Modifier.fillMaxWidth().heightIn(min = 36.u()).pointerInput(t.raw) { detectTapGestures(onTap = { Thread { runCatching { Tasks.toggle(t, today) } }.start() }) }, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(18.u()).border(2.u(), C.Ink).background(if (t.done) C.Ink else Color.Transparent))
                        Box(Modifier.padding(start = 10.u())) { Txt(Tasks.clean(t.text).replace("#exercise", "").trim().take(28), FArchivo, 15, C.Ink) }
                    }
                }
                Btns {
                    Btn("OPEN TODAY'S NOTE", B.Exercise, solid = true) { vault?.let { openNote(ctx, it, "${Vault.DAILY}/${today.year}/%02d/%s".format(today.monthValue, today)) } }
                }
                Bars(days.map { d -> d.date to d.exercise.count { it.done }.toFloat() })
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
    val pc = load(Pair(0, 0)) { _, root, day ->
        val w = root?.let { workStats(it) }?.filterKeys { !it.isBefore(day.minusDays(6)) && !it.isAfter(day) }?.values ?: emptyList()
        w.sumOf { it.blender } / 60 to w.sumOf { it.photoshop } / 60
    }
    val sleep = load<Double?>(null) { _, root, day ->
        root?.let { v -> (0..6).mapNotNull { Habits.read(Vault.dailyFile(v, day.minusDays(it.toLong())))["SleepHours"]?.toDoubleOrNull() } }
            ?.takeIf { it.isNotEmpty() }?.average()
    }
    val work = pc.first + pc.second
    val where = (listOf("Blender" to pc.first, "Photoshop" to pc.second) + r.phone.map { "Phone: ${it.first}" to it.second })
        .filter { it.second > 0 }.sortedByDescending { it.second }.take(6)
    Page(modifier, "ROUND", Head("LAST 7 DAYS", "%02d".format(r.done), "TASKS DONE", B.Content, B.Habits, "週報 · DEBRIEF")) {
        item {
            Card("SCREENS", C.Paper, "THIS WEEK", tongue = 0.1f) {
                Stats {
                    Stat("BL + PS", if (work == 0) "--" else hm(work), C.Paper, true)
                    Stat("PHONE", if (r.total == 0) "--" else hm(r.total), C.Paper)
                }
            }
        }
        item {
            Card("WHERE IT WENT", B.Content, "HOURS", tongue = 0.62f) {
                if (where.isEmpty()) Para("No data yet.")
                where.forEach { (name, m) -> Share(name, hm(m), m.toFloat() / where.first().second) }
            }
        }
        item {
            Card("SLEEP", B.Sleep, "AVERAGE", tongue = 0.22f) {
                Big(sleep?.let { "%.1f H PER NIGHT".format(it) } ?: "-- PER NIGHT")
            }
        }
        item {
            Card("TASKS", B.Personal, "ALL BLOCKS") {
                Stats { Stat("DONE", "${r.done}", B.Personal, true); Stat("DROPPED", "${r.dropped}", B.Personal); Stat("WAITING", "${r.waiting}", B.Personal) }
            }
        }
    }
}
