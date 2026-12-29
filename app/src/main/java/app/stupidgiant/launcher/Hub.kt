package app.stupidgiant.launcher

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.draw.clip
import androidx.compose.animation.togetherWith
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

private val TABS = listOf("TODAY", "CAL", "BODY", "WEEK", "LOG")
const val LOG_TAB = 4

/** Which hub tab is showing. Out here so JOURNAL and SPEND can come back to LOG. */
val hubTab = mutableIntStateOf(0)

/** The daily hub: Today, calendar and travel, body, weekly round. */
@Composable
fun HubScreen(go: (Screen) -> Unit) {
    var tab by hubTab
    Column(Modifier.fillMaxSize()) {
        androidx.compose.animation.AnimatedContent(
            targetState = tab,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                // the new page comes in from the side of the tab you tapped
                val dir = if (targetState > initialState) 1 else -1
                (androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(260)) { it * dir / 3 } +
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200))) togetherWith
                    (androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(220)) { -it * dir / 4 } +
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)))
            },
            label = "hub",
        ) { t ->
            val body = Modifier.fillMaxSize()
            when (t) {
                0 -> TodayScreen(body, go)
                1 -> CalPage(body)
                2 -> BodyPage(body)
                3 -> WeekPage(body, go)
                else -> LogPage(body, go)
            }
        }
        TabBar(tab) { tab = it }
    }
}

private val TAB_COLORS = listOf(C.Lime, C.Cyan, C.Orange, C.Magenta, B.Travel)
private val TAB_KANJI = listOf("今日", "暦", "体", "週", "記録")

/**
 * Marathon-style tab bar: the open tab stretches out into a coloured slab with its number, name and kanji;
 * the rest fold down to their number. Tapping one slides it open and the page follows from that side.
 */
@Composable
private fun TabBar(tab: Int, pick: (Int) -> Unit) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().padding(start = 6.u(), end = 6.u(), bottom = 10.u(), top = 3.u()).height(50.u()),
        horizontalArrangement = Arrangement.spacedBy(3.u()),
    ) {
        TABS.forEachIndexed { i, t ->
            val on = i == tab
            val w by androidx.compose.animation.core.animateFloatAsState(
                if (on) 3.2f else 1f,
                androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 380f), label = "tab",
            )
            Block(
                if (on) TAB_COLORS[i] else B.Panel,
                Modifier.weight(w).fillMaxHeight()
                    .clip(if (on) CutCorner else androidx.compose.ui.graphics.RectangleShape)
                    .pointerInput(i) {
                        detectTapGestures(
                            onTap = {
                                if (i != tab) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove); pick(i) }
                            },
                            // hold TODAY: rearrange its sections
                            onLongPress = {
                                if (i == 0) {
                                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                    pick(0); TodayOrder.arranging.value = true
                                }
                            },
                        )
                    },
            ) {
                Abs(l = 6, t = 4) { Txt("0${i + 1}", FPixel, 10, if (on) C.Ink else C.Grey) }
                if (on) {
                    Abs(l = 6, b = 1) { Txt(t, FAnton, 28, C.Ink, 0f, 1.1f) }
                    Abs(r = 14, t = 5) { Txt(TAB_KANJI[i], FPixel, 11, C.Ink) }
                    Abs(r = 6, b = 6) { Stripes(22, 14, TAB_COLORS[i], C.Ink, 4) }
                } else {
                    Abs(l = 6, b = 6) { Txt(t, FMono, 8, C.Grey, 0.08f) }
                }
            }
        }
    }
}

@Composable
private fun Page(modifier: Modifier, header: @Composable () -> Unit, content: LazyListScope.() -> Unit) {
    LazyColumn(modifier.fillMaxWidth().padding(horizontal = 6.u()).padding(top = 40.u(), bottom = 6.u()), verticalArrangement = Arrangement.spacedBy(3.u())) {
        item { header() }
        content()
    }
}

private enum class Pat { RINGS, DOTS, TRIS, QUARTERS }

/** The mockup's header: white label block, a pattern tile, and a big number in the screen's colour. */
@Composable
private fun HubHeader(title: String, code: String, foot: String, num: String, color: Color, pat: Pat) {
    Row(Modifier.fillMaxWidth().height(96.u()), horizontalArrangement = Arrangement.spacedBy(3.u())) {
        Block(C.Paper, Modifier.weight(1f).height(96.u())) {
            Abs(l = 8, t = 6) { Txt(code, FMono, 9, C.Ink, 0.1f) }
            Abs(l = 6, t = 14) { Txt(title, FAnton, 58, C.Ink, -0.01f, 1.05f) }
            Abs(l = 8, b = 6) { Txt(foot, FMono, 8, C.Ink, 0.1f) }
        }
        Block(B.Panel, Modifier.width(70.u()).height(96.u())) { Pattern(pat) }
        Block(color, Modifier.width(70.u()).height(96.u()), contentAlignment = Alignment.Center) { Txt(num, FPixel, 34, C.Ink) }
    }
}

@Composable
private fun Pattern(p: Pat, ink: Color = Color(0xFF6D777A)) {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width; val h = size.height
        when (p) {
            Pat.RINGS -> for (r in 1..7) drawCircle(ink, r * w / 9f, Offset(w / 2, h / 2), style = Stroke(w / 34f))
            Pat.DOTS -> {
                val r = w / 12f
                for (y in 0..5) for (x in 0..3) if ((x + y) % 2 == 0) drawCircle(C.Paper, r, Offset(w * (x + 0.5f) / 4f, h * (y + 0.5f) / 6f))
            }
            Pat.TRIS -> {
                val s = w / 5f
                var y = 0f
                while (y < h) { var x = 0f; while (x < w) { drawPath(Path().apply { moveTo(x, y + s); lineTo(x + s / 2, y + s * 0.1f); lineTo(x + s, y + s); close() }, ink); x += s }; y += s }
            }
            Pat.QUARTERS -> {
                val s = w / 3f
                var y = 0f
                while (y < h) { var x = 0f; while (x < w) { drawArc(ink, 90f, 90f, true, Offset(x, y - s), Size(s * 2, s * 2)); x += s }; y += s }
            }
        }
    }
}

/** A number in a box: solid black for the main one, outlined for the rest (the mockup's stat tiles). */
@Composable
private fun RowScope.Stat(label: String, value: String, accent: Color, solid: Boolean = false, size: Int = 26) {
    Column(Modifier.weight(1f).background(if (solid) C.Ink else Color.Transparent).border(2.u(), ink()).padding(horizontal = 8.u(), vertical = 4.u())) {
        Txt(label, FMono, 9, if (solid) accent else C.Ink, 0.08f)
        Txt(value, FPixel, size, if (solid) accent else C.Ink)
    }
}

@Composable
private fun Stats(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.u()), content = content)

/** Seven black bars, Monday-ish to today. */
@Composable
private fun Bars(days: List<LocalDate>, values: List<Float>) {
    val max = (values.maxOrNull() ?: 0f).coerceAtLeast(0.01f)
    Row(Modifier.fillMaxWidth().height(84.u()), horizontalArrangement = Arrangement.spacedBy(4.u()), verticalAlignment = Alignment.Bottom) {
        days.zip(values).forEach { (d, v) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height((4 + 60 * v / max).toInt().u()).background(ink()))
                Txt(d.dayOfWeek.name.take(1), FMono, 9, C.Ink, 0f)
            }
        }
    }
}

/** A labelled horizontal bar: where the time went. */
@Composable
private fun HBar(name: String, value: String, frac: Float) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.u())) {
        Row(Modifier.fillMaxWidth()) { Txt(name.uppercase(), FMono, 10, C.Ink, 0.04f); Box(Modifier.weight(1f)); Txt(value, FMono, 10, C.Ink, 0.04f) }
        Box(Modifier.fillMaxWidth(frac.coerceIn(0.03f, 1f)).height(9.u()).background(ink()))
    }
}

/** The ticket tear: a dashed line with diamond notches at both ends. */
@Composable
private fun Tear() {
    val d = 6.u(); val sw = 2.u(); val n = 7.u(); val tint = ink()
    Canvas(Modifier.fillMaxWidth().height(14.u())) {
        val y = size.height / 2
        var x = n.toPx() * 2
        while (x < size.width - n.toPx() * 2) { drawLine(tint, Offset(x, y), Offset(x + d.toPx() * 0.6f, y), sw.toPx()); x += d.toPx() }
        listOf(0f, size.width).forEach { cx ->
            drawPath(Path().apply { moveTo(cx, y - n.toPx()); lineTo(cx + n.toPx(), y); lineTo(cx, y + n.toPx()); lineTo(cx - n.toPx(), y); close() }, tint)
        }
    }
}

@Composable
private fun Mini(value: String, label: String, modifier: Modifier) {
    Row(modifier.background(ink().copy(alpha = 0.1f)).padding(horizontal = 6.u(), vertical = 6.u()), verticalAlignment = Alignment.CenterVertically) {
        Txt(value, FArchivo, 14, C.Ink, 0f); Box(Modifier.weight(1f)); Txt(label, FMono, 8, C.Ink, 0.08f)
    }
}

private fun openInObsidian(c: Context, root: File, f: File) {
    val rel = f.absolutePath.removePrefix(root.absolutePath).trimStart('/').removeSuffix(".md")
    val uri = Uri.parse("obsidian://open?vault=" + Uri.encode(root.name) + "&file=" + Uri.encode(rel))
    try { c.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { Apps.launch(c, Config.OBSIDIAN) }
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

/** When the PC last sent its hours, and what to do if that was a while ago. [sent] 0 = never, -1 = not read yet. */
@Composable
internal fun PcStamp(sent: Long, now: Long = System.currentTimeMillis()) {
    if (sent < 0) return
    val old = (now - sent) / 3_600_000L
    val stale = sent == 0L || old >= 36
    val at = java.time.Instant.ofEpochMilli(sent).atZone(java.time.ZoneId.systemDefault())
    Row(Modifier.fillMaxWidth().padding(top = 5.u()), horizontalArrangement = Arrangement.SpaceBetween) {
        Txt(
            when { sent == 0L -> "NO HOURS FROM THE PC YET"; old < 1 -> "PC HOURS · JUST NOW"; old < 24 -> "PC HOURS · ${old}H AGO"; else -> "PC HOURS · " + at.format(DAY_FMT).uppercase() },
            FMono, 9, if (stale) C.Red else C.Ink, 0.08f,
        )
        Txt(if (stale) "停止" else "同期", FPixel, 12, if (stale) C.Red else C.Ink)
    }
    if (stale) Para("Open the calendar on your PC's bar once: that's when it sends them.")
}

@Composable
private fun CalPage(modifier: Modifier) {
    val ctx = LocalContext.current
    val now by rememberNow()
    val day = now.toLocalDate()
    val root = load<File?>(null) { _, r, _ -> r }
    val all = load(emptyList<Trip>()) { _, r, _ -> r?.let { trips(it) } ?: emptyList() }
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    var shift by remember { mutableIntStateOf(0) }
    val work = load(emptyMap<LocalDate, Work>()) { _, r, _ -> r?.let { workStats(it) } ?: emptyMap() }
    val renders = load(emptyMap<LocalDate, Long>()) { c, _, _ -> renderDays(c) }
    val sent = load(-1L) { _, r, _ -> r?.let { File(it, "99 - System/work-stats.json").lastModified() } ?: -1L }
    val month = YearMonth.from(day).plusMonths(shift.toLong())
    Page(modifier, { HubHeader("CAL", "ZBAR SYNC // ${month.month.name.take(3)}", "SG // 23-S · ROUTE FILE", "%02d".format(month.monthValue), B.Travel, Pat.TRIS) }) {
        item {
            Card("CALENDAR", C.Paper, month.month.name, tongue = 0.6f) {
                ZCalendar(
                    day, month, picked ?: day,
                    work, renders, all.map { it.date }.toSet(),
                    onShift = { shift = if (it == 0) 0 else shift + it },
                    onPick = { picked = it },
                )
                PcStamp(sent)
            }
        }
        item { DayPeek(picked ?: day, day, work[picked ?: day], renders[picked ?: day]) }
        val next = all.filter { !it.date.isBefore(day) }.take(4)
        if (next.isEmpty()) item {
            Card("TRAVEL", B.Travel, "NOTHING SAVED") { Para("Add a note in the vault folder \"$TRAVEL\" with date: YYYY-MM-DD at the top. from, to, flight, seat, ref and bags show here.") }
        }
        next.forEachIndexed { i, t ->
            item {
                Card("TRAVEL", B.Travel, t.date.format(DAY_FMT).uppercase() + (t.info["time"]?.let { " · $it" } ?: ""), tongue = if (i < next.size - 1) 0.15f else null) {
                    val from = t.info["from"]; val to = t.info["to"]
                    Big(if (!from.isNullOrBlank() && !to.isNullOrBlank()) "${from.uppercase()} > ${to.uppercase()}" else t.name.uppercase())
                    Tear()
                    listOf("flight" to "FLIGHT", "seat" to "SEAT", "ref" to "REF", "bags" to "BAGS").chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.u())) {
                            pair.forEach { (k, l) -> Mini(t.info[k]?.takeIf { it.isNotBlank() } ?: "--", l, Modifier.weight(1f)) }
                        }
                    }
                    Btns {
                        Btn("BOARDING PASS", B.Travel, solid = true) { root?.let { r -> openInObsidian(ctx, r, File(File(r, TRAVEL), t.name + ".md")) } }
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
    val now by rememberNow()
    val today = now.toLocalDate()
    val days = load(emptyList<Day>()) { _, root, d0 ->
        if (root == null) emptyList() else (6 downTo 0).map { back ->
            val d = d0.minusDays(back.toLong())
            val f = Vault.dailyFile(root, d)
            Day(d, Habits.read(f)["SleepHours"]?.toFloatOrNull(), Tasks.read(f, d).filter { "#exercise" in it.text.lowercase() })
        }
    }
    val nights = days.mapNotNull { it.sleep }
    Page(modifier, { HubHeader("BODY", "VITALS FEED // BAND", "SG // 23-S · ${today.format(DAY_FMT).uppercase()}", "%02d".format(nights.size), B.Sleep, Pat.QUARTERS) }) {
        item {
            Card("SLEEP", B.Sleep, if (nights.isEmpty()) "NOT CONNECTED" else "${nights.size} NIGHTS", tongue = 0.6f) {
                Stats {
                    Stat("LAST NIGHT", days.lastOrNull()?.sleep?.let { "%.1fH".format(it) } ?: "--", B.Sleep, solid = true)
                    Stat("7 DAY AVG", if (nights.isEmpty()) "--" else "%.1fH".format(nights.average()), B.Sleep)
                }
                if (days.isNotEmpty()) Bars(days.map { it.date }, days.map { it.sleep ?: 0f })
                if (nights.isEmpty()) Para("The band isn't sending sleep yet. A SleepHours: 6.5 line at the top of a daily note shows here.")
            }
        }
        item {
            val all = days.flatMap { it.exercise }
            Card("EXERCISE", B.Exercise, "${all.count { it.done }} DONE / 7 DAYS") {
                Stats {
                    Stat("DONE", "${all.count { it.done }}", B.Exercise, solid = true)
                    Stat("OPEN", "${all.count { !it.done }}", B.Exercise)
                }
                val todays = days.lastOrNull()?.exercise ?: emptyList()
                if (todays.isNotEmpty()) {
                    Tear()
                    todays.forEach { t -> Mini(Tasks.clean(t.text).replace("#exercise", "").trim(), if (t.done) "DONE" else "TODAY", Modifier.fillMaxWidth()) }
                }
                if (days.isNotEmpty()) Bars(days.map { it.date }, days.map { d -> d.exercise.count { it.done }.toFloat() })
                if (all.isEmpty()) Para("Tasks tagged #exercise in your daily notes show here.")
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
        // same apps as INDEX counts, so both totals agree
        val launchable = Apps.list(c).map { it.pkg }.toSet()
        val mins = Usage.weekMinutes(c).filterKeys { it != c.packageName && it in launchable }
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
            else if (l.startsWith("- [ ]") && l.length > 5) waiting++
        }
    }
    return Round(apps, total, done, dropped, waiting)
}

private fun hm(m: Int) = "%dH%02d".format(m / 60, m % 60)

@Composable
private fun WeekPage(modifier: Modifier, go: (Screen) -> Unit) {
    val now by rememberNow()
    val today = now.toLocalDate()
    val r = load(Round()) { c, root, day -> round(c, root, day) }
    val work = load(emptyMap<LocalDate, Work>()) { _, root, _ -> root?.let { workStats(it) } ?: emptyMap() }
    val week = (0..6).mapNotNull { work[today.minusDays(it.toLong())] }
    val blender = week.sumOf { it.blender } / 60
    val photoshop = week.sumOf { it.photoshop } / 60
    val pc = blender + photoshop
    val wk = today.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR)
    Page(modifier, { HubHeader("ROUND", "DEBRIEF // WEEK $wk", "SG // 23-S · LAST 7 DAYS", "%02d".format(wk), C.Paper, Pat.DOTS) }) {
        item {
            Card("SCREENS", C.Paper, "THIS WEEK", tongue = 0.12f) {
                Stats {
                    Stat("COMPUTER", if (week.isEmpty()) "--" else hm(pc), B.Content, solid = true, size = 24)
                    Stat("PHONE", if (r.total == 0) "--" else hm(r.total), B.Content, size = 24)
                }
            }
        }
        item {
            val rows = buildList {
                if (blender > 0) add("Blender" to blender)
                if (photoshop > 0) add("Photoshop" to photoshop)
            }.sortedByDescending { it.second }
            val top = rows.maxOfOrNull { it.second } ?: 1
            Card("WHERE IT WENT", B.Content, "COMPUTER", tongue = 0.62f) {
                if (rows.isEmpty()) Para("Nothing yet. PC time comes from zebar's work stats.")
                rows.forEach { (n, m) -> HBar(n, hm(m), m.toFloat() / top) }
            }
        }
        item {
            // the phone's app-by-app time lives in INDEX now (day / week)
            Card("PHONE", B.Scan, if (r.total == 0) "NO USAGE ACCESS" else "7 DAYS", tongue = 0.3f) {
                Stats {
                    Stat("7 DAYS", if (r.total == 0) "--" else hm(r.total), B.Scan, solid = true, size = 24)
                    Stat("A DAY", if (r.total == 0) "--" else hm(r.total / 7), B.Scan, size = 24)
                }
                r.phone.firstOrNull()?.let { (n, m) -> Mini(n.uppercase().take(22), "TOP · ${hm(m)}", Modifier.fillMaxWidth()) }
                Btns { Btn("APP BY APP · INDEX", B.Scan, solid = true) { go(Screen.Index) } }
            }
        }
        item {
            Card("TASKS", B.Personal, "ALL BLOCKS · 7 DAYS") {
                Stats {
                    Stat("DONE", "${r.done}", B.Personal, solid = true)
                    Stat("DROPPED", "${r.dropped}", B.Personal)
                    Stat("WAITING", "${r.waiting}", B.Personal)
                }
            }
        }
    }
}

// ---- log: journal, spending, the Everyday counter ---------------------------------

@Composable
private fun LogPage(modifier: Modifier, go: (Screen) -> Unit) {
    val c = LocalContext.current
    val now by rememberNow()
    val today = now.toLocalDate()
    val mon = monday(today)
    val rev = Ledger.revision.intValue
    val jrev = Journal.revision.intValue
    val week = remember(rev, mon) { Ledger.thisWeek(Ledger.entries(c), today) }
    val spent = week.sumOf { it.amount }
    val rides = week.filter { it.ride }.sumOf { it.amount }
    val cap = remember(rev) { Ledger.limit(c) }
    val vtick = Vault.tick.intValue
    val note = remember(jrev, vtick, today) { Journal.read(c, today) }
    val days = (0L..6L).map { mon.plusDays(it) }
    val written = remember(jrev, vtick, mon) { days.count { Journal.read(c, it).isNotBlank() } }
    val euros = (spent / 100).let { if (it > 999) "999+" else "$it" }

    Page(modifier, { HubHeader("LOG", "JOURNAL + SPEND // PHONE", "SG // 23-S · € THIS WEEK ▶", euros, B.Personal, Pat.TRIS) }) {
        item {
            Card("JOURNAL", B.Travel, if (note.isBlank()) "EMPTY TODAY" else "${Journal.words(note)} WORDS", tongue = 0.15f) {
                Stats {
                    Stat("THIS WEEK", "$written/7", B.Travel, solid = true)
                    Stat("STREAK", "${streak(c, today)}D", B.Travel)
                }
                if (note.isNotBlank()) Para(note.lines().filter { it.isNotBlank() }.take(3).joinToString("\n").take(200))
                else Para("Nothing written today. It goes in today's note in THE VAULT, under # Journal.")
                Btns { Btn(if (note.isBlank()) "WRITE" else "KEEP WRITING", B.Travel, solid = true) { go(Screen.Journal) } }
            }
        }
        item {
            Card("SPEND", B.Exercise, "€${money(spent)} / WEEK", tongue = 0.7f) {
                Stats {
                    Stat("THIS WEEK", "€" + money(spent), B.Exercise, solid = true, size = 22)
                    Stat("RIDES", "€" + money(rides), B.Exercise, size = 22)
                }
                Bars(days, days.map { d -> week.filter { it.date == d }.sumOf { it.amount }.toFloat() })
                if (cap > 0) HBar("RIDE CAP · RESETS MONDAY", if (rides >= cap) "SPENT" else "€${money(cap - rides)} LEFT", rides.toFloat() / cap)
                if (week.isNotEmpty()) {
                    Tear()
                    week.take(3).forEach { e -> Mini(e.label.uppercase().take(22), "€" + money(e.amount), Modifier.fillMaxWidth()) }
                }
                Btns {
                    Btn("EXPENSE", B.Exercise, solid = true) { Ledger.draft.value = Ledger.Draft(ride = false); go(Screen.Spend) }
                    Btn("RECEIPT", B.Exercise) { Ledger.draft.value = null; Ledger.scanNow.value = true; go(Screen.Spend) }
                    Btn("ALL", B.Exercise) { Ledger.draft.value = null; go(Screen.Spend) }
                }
            }
        }
        item { EverydayCard(c) }
        item {
            val hidden = quiet(c)
            Card("TO-DOS", C.Paper, if (hidden) "HIDDEN" else "SHOWN") {
                Para(if (hidden) "Today's tasks and the open count on the Obsidian tile are hidden." else "A quiet day: fold Today away and drop the open count from Home.")
                Btns { Btn(if (hidden) "SHOW TO-DOS" else "HIDE TO-DOS", C.Lime, solid = true) { toggleQuiet(c) } }
            }
        }
    }
}

/** Days in a row, ending today or yesterday, with something written. */
private fun streak(c: Context, today: LocalDate): Int {
    var d = if (Journal.read(c, today).isNotBlank()) today else today.minusDays(1)
    var n = 0
    while (n < 90 && Journal.read(c, d).isNotBlank()) { n++; d = d.minusDays(1) }
    return n
}

@Composable
private fun EverydayCard(c: Context) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri -> everydayFolderPicked(c, uri) }
    val folder = everydayUsesFolder(c)
    val status = EverydayCounter.status
    Card("EVERYDAYS", B.Content, if (folder) "FROM FOLDER" else "FROM CALENDAR") {
        Stats {
            Stat("DAY", EverydayCounter.read(c), B.Content, solid = true)
            Stat("COUNTS", if (folder) "RENDERS" else "DATES", B.Content, size = 22)
        }
        Para(
            when {
                !folder -> "Counting days since 15.01.2020. Pick your renders folder (OneDrive or a synced copy) to count up to the newest dated image instead."
                status.startsWith("CHECK") -> "Couldn't read the folder, showing the last count (*). Check it's still synced."
                status.isNotEmpty() -> status.lowercase().replaceFirstChar { it.uppercase() } + ". Names starting MM.DD.YY or YYYY-MM-DD count."
                else -> "Names starting MM.DD.YY or YYYY-MM-DD count, subfolders too."
            }
        )
        Btns {
            Btn(if (folder) "CHANGE" else "PICK FOLDER", B.Content, solid = true) { picker.launch(null) }
            if (folder) {
                Btn("REFRESH", B.Content) { EverydayCounter.refresh(c, true) }
                Btn("CALENDAR", B.Content) { EverydayCounter.choose(c, null) }
            }
        }
    }
}
