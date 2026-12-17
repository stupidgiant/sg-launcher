@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.stupidgiant.launcher

import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.imePadding
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

/** One colour per block, the same everywhere (mockup: SG daily hub). */
object B {
    val Personal = Color(0xFFFF8FC0)
    val Content = Color(0xFFC2FE0B)
    val Scan = Color(0xFF7DB4FF)
    val Habits = Color(0xFF6FE8D8)
    val Travel = Color(0xFFFFD95C)
    val Sleep = Color(0xFFC0AEFF)
    val Exercise = Color(0xFFFF9A66)
    val Panel = Color(0xFF272B2C)
    fun of(b: Block) = when (b) { Block.PERSONAL -> Personal; Block.CONTENT -> Content; Block.SCAN -> Scan }
}

private class Board(
    val root: File?,
    val today: List<Task> = emptyList(),
    val old: List<Task> = emptyList(),
    val ideas: List<Ideas.Idea> = emptyList(),
    val habits: Map<String, String> = emptyMap(),
    val accepted: Set<String> = emptySet(),
    val snoozed: Set<String> = emptySet(),
    val postedWeek: Int = 0,
)

@Composable
fun TodayScreen(modifier: Modifier = Modifier, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val now by rememberNow()
    val day = now.toLocalDate()
    val clock = "%02d:%02d".format(now.hour, now.minute)
    val tick = Vault.tick.intValue
    val board by produceState(Board(null), tick, day) {
        value = withContext(Dispatchers.IO) {
            val root = Vault.root(ctx) ?: return@withContext Board(null)
            val (t, o) = Tasks.load(root, day)
            Board(
                root, t, o, Ideas.load(root),
                Habits.read(Vault.daily(root, day, create = false)),
                Triage.accepted(ctx, day), Ideas.snoozed(ctx, day),
                Ideas.postedSince(root, day.minusDays(6)),
            )
        }
    }
    var shrinking by remember { mutableStateOf<Task?>(null) }
    var adding by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<String?>(null) }  // raw line of the task being edited
    var doingNow by remember { mutableStateOf(Doing.get(ctx)) }
    fun focus(text: String?) { Doing.set(ctx, day, text); doingNow = text?.let { "$day|$it" } }

    // Never silent: a task that can't be changed says so, instead of the button seeming to do nothing.
    fun say(m: String) { android.os.Handler(android.os.Looper.getMainLooper()).post { android.widget.Toast.makeText(ctx, m, android.widget.Toast.LENGTH_SHORT).show() } }
    fun io(block: () -> Unit) { Thread { try { block() } catch (e: Exception) { say("Couldn't save: ${e.message ?: e.javaClass.simpleName}") } }.start() }
    val root = board.root

    val hidden = quiet(ctx)
    if (TodayOrder.arranging.value) { ArrangeToday(modifier); return }
    LazyColumn(
        modifier.fillMaxWidth().imePadding().padding(horizontal = 6.u()).padding(top = 40.u(), bottom = 10.u()),
        verticalArrangement = Arrangement.spacedBy(3.u()),
    ) {
        val open = board.today.filter { !it.done }
        val toSort = open.filter { it.text !in board.accepted } + board.old
        val order = TodayOrder.get(ctx)
        // the three that always show, in your order
        val top = mapOf<String, () -> Unit>(
            "postit" to {
                item(key = "postit") { PostItCard() }
            },
            "today" to {
                item(key = "today") { Header(day, clock, toSort.size, open.size, hidden, go) { toggleQuiet(ctx) } }
            },
            "journal" to {
                item(key = "journal") { JournalCard(day, go) }
            },
            "ref" to {
                item(key = "idea") { IdeaCard() }
                item {
                    Card("REF", B.Scan, "PHOTO · NOTE · SHARE TO SG") {
                        Btns {
                            Btn("PHOTO", B.Scan, solid = true) { ctx.startActivity(Intent(ctx, RefActivity::class.java).setAction(RefActivity.ACTION_PHOTO).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            Btn("NOTE", B.Scan) { ctx.startActivity(Intent(ctx, RefActivity::class.java).setAction(RefActivity.ACTION_NOTE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                    }
                }
            },
        )
        fun showTop() = order.forEach { k -> top[k]?.invoke() }

        if (hidden) {
            showTop()
            item {
                Card("TO-DOS", C.Paper, "HIDDEN") {
                    Big("QUIET DAY")
                    Para("${open.size} open, out of sight. The Obsidian tile stops counting them too.")
                    Btns {
                        Btn("SHOW TO-DOS", C.Lime, solid = true) { toggleQuiet(ctx) }
                        Btn("LOG", C.Paper) { hubTab.intValue = LOG_TAB }
                    }
                }
            }
            return@LazyColumn
        }

        if (root == null) {
            showTop()
            item {
                Card("VAULT", C.Paper, "NOT FOUND") {
                    Para(
                        if (!FileIndex.granted()) "Turn on ALL FILES ACCESS so the launcher can read THE VAULT that Resilio syncs."
                        else "No folder called \"${Config.VAULT_NAME}\" with an .obsidian inside it was found in the phone's storage. Check that Resilio syncs it to the phone.",
                    )
                    Btns {
                        Btn("ALLOW", C.Paper, solid = true) {
                            ctx.startActivity(Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                        Btn("LOOK AGAIN", C.Paper) { Vault.forget(ctx); Vault.bump() }
                    }
                }
            }
            return@LazyColumn
        }

        // doing it right now: everything else goes away
        val current = board.today.firstOrNull { !it.done && "$day|${it.text}" == doingNow }
        if (current != null) {
            showTop()
            val col = B.of(current.block)
            item {
                Card("DOING NOW", col, current.block.label) {
                    Big(Tasks.clean(current.text))
                    Btns {
                        Btn("DONE", col, solid = true) { io { Tasks.toggle(current, day) }; focus(null) }
                        Btn("LATER", col) { io { Tasks.later(root, current, day) }; focus(null) }
                        Btn("BACK", col) { focus(null) }
                    }
                }
            }
            return@LazyColumn
        }

        // the nudge: the one you keep moving
        // once you said yes to it (DO IT, hold, TODAY) it stops nagging and shows with the rest
        val stuck = (open + board.old).filter { it.moved >= Config.NUDGE_AFTER && it.text !in board.accepted }.maxByOrNull { it.moved }
        val nudge = { if (stuck != null) item {
            Card("PERSONAL", B.Personal, "MOVED ${stuck.moved} DAYS", tongue = 0.1f) {
                Big("BRO, PLEASE.")
                Para(Tasks.clean(stuck.text))
                Btns {
                    Btn("DO IT", B.Personal, solid = true) {
                        val text = if (stuck.date == day) stuck.text else stuck.text.withMovedPlusOne()
                        io { Tasks.pull(root, stuck, day); Triage.accept(ctx, day, text) }
                        focus(text) // the same as holding it: this is what you are doing now
                    }
                    Btn("SHRINK", B.Personal) { shrinking = stuck }
                    Btn("DROP", B.Personal) { io { if (!Tasks.drop(stuck)) say("Couldn't find that task in the note") } }
                }
                shrinking?.takeIf { it == stuck }?.let { t ->
                    LineField("smaller first step", Tasks.clean(t.text)) { s -> io { if (!Tasks.shrink(t, s)) say("Couldn't find that task in the note") }; shrinking = null }
                }
            }
        } }

        fun block(bi: Int, b: Block) {
            val col = B.of(b)
            val mine = board.today.filter { it.block == b && it != stuck }
            val carried = board.old.filter { it.block == b && it != stuck }
            val ideas = if (b == Block.CONTENT) board.ideas.filter { it.name !in board.snoozed } else emptyList()
            val sort = mine.filter { !it.done && it.text !in board.accepted } + carried
            val doing = mine.filter { !it.done && it.text in board.accepted }
            val done = mine.filter { it.done }
            item(key = b.name) {
                val count = when {
                    sort.isNotEmpty() -> "${sort.size} TO SORT"
                    doing.isNotEmpty() -> "${doing.size} OPEN"
                    else -> "CLEAR"
                } + if (b == Block.CONTENT && board.postedWeek > 0) " · ${board.postedWeek} POSTED/WK" else ""
                val foldKey = "blk${b.name}"
                Card(
                    b.label, col, count, tongue = listOf(0.62f, 0.12f, 0.5f)[bi],
                    onHeader = { Folds.toggle(ctx, foldKey, false) }, open = Folds.open(ctx, foldKey, false),
                ) {
                    if (sort.isEmpty() && doing.isEmpty() && done.isEmpty() && ideas.isEmpty()) Para("Nothing here today.")
                    sort.forEach { t ->
                        SwipeLater(
                            t.raw, col,
                            onDouble = { editing = t.raw },
                            onLater = { io { Tasks.later(root, t, day) } },
                            onHold = {
                                val text = if (t.date == day) t.text else t.text.withMovedPlusOne()
                                io { if (t.date != day) Tasks.pull(root, t, day); Triage.accept(ctx, day, text) }
                                focus(text)
                            },
                        ) { Item(Tasks.clean(t.text), if (t.date != day) "FROM ${t.date.format(DAY_FMT).uppercase()}" else if (t.moved > 0) "MOVED ${t.moved}" else null) }
                        Btns {
                            Btn("TODAY", col, solid = true) {
                                io { if (t.date == day) Triage.accept(ctx, day, t.text) else { Tasks.pull(root, t, day); Triage.accept(ctx, day, t.text.withMovedPlusOne()) } }
                            }
                            Btn("LATER", col) { io { Tasks.later(root, t, day) } }
                            Btn("SAVE", col) { io { Tasks.park(root, t, day) } }
                            Btn("EDIT", col) { editing = if (editing == t.raw) null else t.raw }
                        }
                        if (editing == t.raw) Editor(t, col, ::io) { editing = null }
                    }
                    doing.forEach { t ->
                        SwipeLater(t.raw, col, onLater = { io { Tasks.later(root, t, day) } }, onHold = { focus(t.text) }, onTap = { io { Tasks.toggle(t, day) } }, onDouble = { editing = t.raw }) {
                            Check(Tasks.clean(t.text), false, col, onTap = null)
                        }
                        if (editing == t.raw) Editor(t, col, ::io) { editing = null }
                        if (b == Block.CONTENT) Btns {
                            Btn("POSTED", col, solid = true) {
                                io { Ideas.linked(root, t.text)?.let { Ideas.posted(it, day) }; Tasks.toggle(t, day) }
                            }
                        }
                    }
                    done.forEach { t ->
                        SwipeLater(t.raw, col, onLater = {}, onHold = {}, onTap = { io { Tasks.toggle(t, day) } }, onDouble = { editing = t.raw }, swipe = false) {
                            Check(Tasks.clean(t.text), true, col, onTap = null)
                        }
                        if (editing == t.raw) Editor(t, col, ::io) { editing = null }
                    }
                    if (ideas.isNotEmpty()) {
                        Rule("IDEAS · 07 - CONTENT")
                        ideas.take(4).forEach { i ->
                            Item(i.name, i.status)
                            Btns {
                                Btn("TODAY", col, solid = true) { io { Tasks.add(root, day, "[[${i.name}]] #content"); Ideas.snooze(ctx, day, i.name); Triage.accept(ctx, day, "[[${i.name}]] #content") } }
                                Btn("LATER", col) { Ideas.snooze(ctx, day, i.name) }
                                Btn("SAVE", col) { io { Ideas.park(i) } }
                                Btn("POSTED", col) { io { Ideas.posted(i, day) } }
                            }
                        }
                        if (ideas.size > 4) Para("+${ideas.size - 4} more ideas")
                    }
                }
            }
        }

        val habits = {
            item(key = "habits") {
                Card("HABITS", B.Habits, "${Habits.LIST.count { Habits.done(it, board.habits[it.key]) }}/${Habits.LIST.size} DONE") {
                    val f = Vault.dailyFile(root, day)
                    Habits.LIST.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.u())) {
                            pair.forEach { h ->
                                val v = board.habits[h.key]
                                val n = v?.toIntOrNull() ?: 0
                                val on = Habits.done(h, v)
                                HabitTile(h.label, if (h.count) "$n/${h.goal}" else if (on) "DONE" else "--", on || n > 0,
                                    onTap = { io { Vault.daily(root, day, create = true); Habits.set(f, h.key, if (h.count) "${n + 1}" else if (on) "" else "true") } },
                                    onHold = { io { if (h.count && n > 0) Habits.set(f, h.key, "${n - 1}") } },
                                )
                            }
                            if (pair.size == 1) Box(Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        val add = {
            item(key = "add") {
                Card("ADD", C.Paper, "TO TODAY'S NOTE") {
                    LineField("new task · #scan #content #personal", adding) { s ->
                        if (s.isNotBlank()) io { Tasks.add(root, day, s); Triage.accept(ctx, day, s.trim()) }
                        adding = ""
                    }
                    Btns {
                        Btn("OPEN NOTE IN OBSIDIAN", C.Paper, solid = true) {
                            val path = "${Vault.DAILY}/${day.year}/%02d/%s".format(day.monthValue, day)
                            val uri = Uri.parse("obsidian://open?vault=" + Uri.encode(root.name) + "&file=" + Uri.encode(path))
                            try { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            catch (_: Exception) { Apps.launch(ctx, Config.OBSIDIAN) }
                        }
                    }
                }
            }
        }

        val all = top + mapOf(
            "nudge" to nudge,
            "personal" to { block(0, Block.PERSONAL) },
            "content" to { block(1, Block.CONTENT) },
            "scan" to { block(2, Block.SCAN) },
            "habits" to habits,
            "add" to add,
        )
        order.forEach { k -> all[k]?.invoke() }

    }
}

/** Today's log on Today: each line with the hour it was written, a field to add one, tap the header to fold. */
@Composable
private fun JournalCard(day: LocalDate, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val rev = Journal.revision.intValue
    val tick = Vault.tick.intValue
    val note = remember(rev, tick, day) { Journal.read(ctx, day) }
    val entries = remember(note) { JournalLines.entries(note) }
    var adding by remember { mutableStateOf("") }
    val count = if (entries.isEmpty()) "EMPTY" else "${entries.size} · LAST ${entries.last().time ?: "--:--"}"
    Card(
        "JOURNAL", B.Travel, count, tongue = 0.15f,
        onHeader = { Folds.toggle(ctx, "journal", true) }, open = Folds.open(ctx, "journal", true),
    ) {
        if (entries.isEmpty()) Para("Nothing logged yet today.")
        entries.takeLast(6).forEach { e ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.u())) {
                Box(Modifier.width(38.u())) { Txt(e.time ?: "--:--", FMono, 10, if (e.time != null) C.Ink else C.Dim, 0.04f) }
                Box(Modifier.weight(1f)) { Para(e.text) }
            }
        }
        if (entries.size > 6) Para("+${entries.size - 6} earlier today")
        LineField("log something · gets the hour", adding) { s ->
            if (s.isNotBlank()) { Journal.write(ctx, day, JournalLines.add(Journal.read(ctx, day), s, java.time.LocalTime.now())); Journal.flush(ctx) }
            adding = ""
        }
        Btns { Btn("OPEN JOURNAL", B.Travel, solid = true) { go(Screen.Journal) } }
    }
}

/** Which Today cards are folded open, kept across launches. */
object Folds {
    private val state = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

    fun open(c: android.content.Context, key: String, default: Boolean): Boolean =
        state[key] ?: get(c, "fold_$key").let { if (it.isEmpty()) default else it == "1" }

    fun toggle(c: android.content.Context, key: String, default: Boolean) {
        val next = !open(c, key, default)
        state[key] = next
        save(c, "fold_$key", if (next) "1" else "0")
    }
}

/** Edit a task in place: new words, or delete it. */
@Composable
private fun Editor(t: Task, color: Color, io: (() -> Unit) -> Unit, close: () -> Unit) {
    var words by remember(t.raw) { mutableStateOf(Tasks.clean(t.text).replace(Regex("\\s+$"), "")) }
    var sure by remember(t.raw) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(C.Ink).padding(8.u()), verticalArrangement = Arrangement.spacedBy(6.u())) {
        Txt("EDIT TASK", FMono, 8, color, 0.12f)
        LineField("task words · #scan #content #personal", words, autoFocus = true, keep = true, onChange = { words = it }) { s ->
            if (s.isNotBlank()) io { Tasks.rename(t, s) }; close()
        }
        Btns {
            Btn("SAVE", color, solid = true) { if (words.isNotBlank()) io { Tasks.rename(t, words) }; close() }
            Btn(if (sure) "SURE? DELETE" else "DELETE", if (sure) C.Red else color) {
                if (sure) { io { Tasks.delete(t) }; close() } else sure = true
            }
            Btn("CANCEL", color) { close() }
        }
    }
}

/** A task moved into today gets one more on its counter; triage remembers it by its new text. */
private fun String.withMovedPlusOne(): String {
    val m = Regex("""\[moved:: (\d+)]""").find(this)
    val n = (m?.groupValues?.get(1)?.toInt() ?: 0) + 1
    return replace(Regex("""\s*\[moved:: \d+]"""), "").trimEnd() + " [moved:: $n]"
}

// ---- pieces --------------------------------------------------------------

@Composable
private fun Header(day: LocalDate, clock: String, toSort: Int, open: Int, hidden: Boolean, go: (Screen) -> Unit, hide: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Row(Modifier.fillMaxWidth().height(96.u()), horizontalArrangement = Arrangement.spacedBy(3.u())) {
        Block(C.Paper, Modifier.weight(1f).height(96.u()).pointerInput(Unit) {
            detectTapGestures(onTap = { go(Screen.Home) }, onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); hide() })
        }) {
            Abs(l = 8, t = 6) { Txt("${day.format(DAY_FMT).uppercase()} · $clock", FMono, 9, C.Ink, 0.1f) }
            Abs(l = 6, t = 14) { Txt("TODAY", FAnton, 58, C.Ink, -0.01f, 1.05f) }
            Abs(l = 8, b = 6) { Txt(if (hidden) "SG // 23-S · HOLD = SHOW" else "SG // 23-S · ◀ HOME · HOLD = HIDE", FMono, 8, C.Ink, 0.1f) }
        }
        Column(Modifier.width(96.u()).height(96.u()), verticalArrangement = Arrangement.spacedBy(3.u())) {
            Block(if (hidden) B.Panel else B.Content, Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Txt(if (hidden) "--" else "%02d".format(toSort), FPixel, 34, if (hidden) C.Paper else C.Ink)
            }
            Block(B.Panel, Modifier.fillMaxWidth().height(22.u()), contentAlignment = Alignment.Center) {
                Txt(if (hidden) "HIDDEN" else if (toSort > 0) "TO SORT · $open OPEN" else "$open OPEN", FMono, 8, C.Paper, 0.08f)
            }
        }
        Block(B.Scan, Modifier.width(30.u()).height(96.u())) {
            Abs(l = 6, t = 8) { VTxt("今日 · TRIAGE", FPixel, 12, C.Ink) }
        }
    }
}

/** A block: coloured header strip, then its contents, with a stepped tab biting into the next block. */
@Composable
fun Card(
    name: String, color: Color, count: String, tongue: Float? = null,
    // a card that folds: tap the header to open or close it
    onHeader: (() -> Unit)? = null, open: Boolean? = null,
    content: @Composable () -> Unit,
) {
    // at night: black with an outline in the card's colour, and the card's ink turns that colour
    val night = LocalNight.current
    val accent = nightAccent(color)
    CompositionLocalProvider(LocalAccent provides accent) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 400f))
                    .background(if (night) Color.Black else color)
                    .then(if (night) Modifier.border(2.u(), accent) else Modifier)
                    .padding(start = 8.u(), end = 8.u(), top = 6.u(), bottom = 8.u()),
                verticalArrangement = Arrangement.spacedBy(5.u()),
            ) {
                Row(
                    Modifier.fillMaxWidth().then(if (onHeader != null) Modifier.pointerInput(Unit) { detectTapGestures { onHeader() } } else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Txt(if (open == null) name else (if (open) "▼ " else "▶ ") + name, FArchivo, 16, C.Ink, 0.02f)
                    Box(Modifier.weight(1f).padding(horizontal = 8.u()).height(8.u())) { Dashes(ink()) }
                    Box(Modifier.border(2.u(), ink()).padding(horizontal = 6.u(), vertical = 1.u())) { Txt(count, FMono, 9, C.Ink, 0.08f) }
                }
                if (open != false) content()
            }
            if (tongue != null) Tongue(if (night) accent else color, tongue)
        }
    }
}

@Composable
private fun Tongue(color: Color, at: Float) {
    val wd = 132.u()
    Canvas(Modifier.fillMaxWidth().height(12.u())) {
        val w = wd.toPx(); val h = size.height
        val x = (size.width - w) * at
        val p = Path().apply {
            moveTo(x, 0f); lineTo(x + w, 0f); lineTo(x + w - h, h); lineTo(x + h, h); close()
        }
        drawPath(p, color)
        val s = h * 0.45f
        for (k in 0 until 3) drawRect(C.Ink, Offset(x + w / 2 - s * 2.5f + k * s * 1.8f, h * 0.2f), androidx.compose.ui.geometry.Size(s, s))
    }
}

@Composable
private fun Dashes(c: Color) {
    val dd = 6.u(); val sw = 2.u()
    Canvas(Modifier.fillMaxSize()) {
        val y = size.height / 2
        var x = 0f
        val d = dd.toPx()
        while (x < size.width) { drawLine(c, Offset(x, y), Offset((x + d * 0.6f).coerceAtMost(size.width), y), sw.toPx()); x += d }
    }
}

@Composable
fun Big(t: String) = Txt(t, FArchivo, 26, C.Ink, 0.01f)

@Composable
fun Para(t: String) = BasicText(t, style = TextStyle(fontFamily = FMono, fontSize = 11.us(), color = ink()))

@Composable
fun Rule(t: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.u())) {
        Box(Modifier.background(C.Ink).padding(horizontal = 6.u(), vertical = 2.u())) { Txt(t, FMono, 8, C.Paper, 0.1f) }
        Box(Modifier.weight(1f).padding(start = 6.u()).height(6.u())) { Dashes(ink()) }
    }
}

@Composable
private fun Item(text: String, tag: String?) {
    Row(Modifier.fillMaxWidth().background(ink().copy(alpha = 0.1f)).padding(horizontal = 6.u(), vertical = 6.u()), verticalAlignment = Alignment.CenterVertically) {
        BasicText(
            text, Modifier.weight(1f),
            style = TextStyle(fontFamily = FArchivo, fontSize = 15.us(), color = ink()),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (tag != null) Box(Modifier.padding(start = 6.u()).background(C.Ink).padding(horizontal = 5.u(), vertical = 2.u())) { Txt(tag, FMono, 8, C.Paper, 0.06f) }
    }
}

@Composable
fun Btns(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.u()), content = content)

/** Cut-corner shape for the Marathon-style buttons: the top right is chopped off. */
val CutCorner = androidx.compose.foundation.shape.GenericShape { size, _ ->
    val cut = size.height * 0.32f
    moveTo(0f, 0f); lineTo(size.width - cut, 0f); lineTo(size.width, cut)
    lineTo(size.width, size.height); lineTo(0f, size.height); close()
}

/**
 * A hub button: chopped corner, big condensed label, chevrons. Solid = a black slab with the label in the
 * card's colour; plain = outlined. Pressing flips it to the other one for a beat.
 */
@Composable
fun RowScope.Btn(t: String, color: Color, solid: Boolean = false, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val click by rememberUpdatedState(onClick)
    var down by remember { mutableStateOf(false) }
    val filled = solid != down
    val press by animateFloatAsState(if (down) 0.95f else 1f, spring(dampingRatio = 0.45f), label = "btn")
    val line = ink()
    Box(
        Modifier.weight(1f).height(46.u())
            .graphicsLayer { scaleX = press; scaleY = press }
            .background(if (filled) C.Ink else Color.Transparent, CutCorner)
            .border(2.u(), line, CutCorner)
            .pointerInput(t) {
                detectTapGestures(
                    onPress = { down = true; tryAwaitRelease(); down = false },
                    onTap = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); click() },
                )
            },
    ) {
        val fg = if (filled) (if (color == C.Paper) C.Paper else color) else C.Ink
        Abs(l = 9, t = if (t.length > 9) 8 else 5) { Txt(t, FAnton, if (t.length > 9) 18 else 22, fg, 0.01f, 1.1f) }
        Abs(r = 16, b = 6) { Txt("▶▶", FArchivo, 9, fg) }
        Abs(l = 9, b = 3) { Box(Modifier.size(14.u(), 2.u()).background(fg)) }
    }
}

@Composable
private fun Check(text: String, done: Boolean, color: Color, onTap: (() -> Unit)?) {
    val haptic = LocalHapticFeedback.current
    val tapped by rememberUpdatedState(onTap)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.u()).background(C.Ink).padding(horizontal = 8.u(), vertical = 6.u())
            .then(
                if (onTap == null) Modifier else Modifier.pointerInput(text, done) {
                    detectTapGestures(onTap = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); tapped?.invoke() })
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.u()).border(2.u(), color).background(if (done) color else Color.Transparent))
        BasicText(
            text, Modifier.weight(1f).padding(start = 10.u()),
            style = TextStyle(
                fontFamily = FArchivo, fontSize = 14.us(), color = if (done) C.Grey else C.Paper,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            ),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (!done) Txt("HOLD NOW · SWIPE LATER · 2× EDIT", FMono, 7, C.Grey, 0.04f)
    }
}

@Composable
fun RowScope.HabitTile(label: String, value: String, on: Boolean, onTap: () -> Unit, onHold: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val tapped by rememberUpdatedState(onTap)
    val held by rememberUpdatedState(onHold)
    Column(
        Modifier.weight(1f).height(58.u()).background(if (on) C.Ink else Color.Transparent).border(2.u(), ink())
            .pointerInput(label, value) {
                detectTapGestures(
                    onTap = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); tapped() },
                    onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); held() },
                )
            }
            .padding(horizontal = 8.u(), vertical = 4.u()),
    ) {
        Txt(label, FMono, 9, if (on) B.Habits else C.Ink, 0.08f)
        Txt(value, FPixel, 26, if (on) B.Habits else C.Ink)
    }
}

@Composable
fun LineField(hint: String, start: String, autoFocus: Boolean = false, keep: Boolean = false, onChange: (String) -> Unit = {}, onDone: (String) -> Unit) {
    var v by remember(start) { mutableStateOf(start) }
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val imeBottom = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
    // once the keyboard is up (and the list has shrunk above it), scroll this field into sight
    LaunchedEffect(focused, imeBottom) { if (focused) { kotlinx.coroutines.delay(60); bring.bringIntoView() } }
    if (autoFocus) LaunchedEffect(Unit) { kotlinx.coroutines.delay(80); try { fr.requestFocus() } catch (_: Exception) {} }
    Box(
        Modifier.fillMaxWidth().background(C.Ink).padding(horizontal = 8.u(), vertical = 10.u())
            .bringIntoViewRequester(bring),
    ) {
        if (v.isEmpty()) Txt(hint, FMono, 11, C.Grey)
        BasicTextField(
            value = v, onValueChange = { v = it; onChange(it) }, singleLine = true,
            textStyle = TextStyle(fontFamily = FMono, fontSize = 13.us(), color = C.Paper),
            cursorBrush = SolidColor(B.Content),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone(v); if (!keep) v = "" }),
            modifier = Modifier.fillMaxWidth().focusRequester(fr).onFocusChanged { focused = it.isFocused },
        )
    }
}


/** Hold: "I'm doing this now". Swipe sideways until it buzzes, then let go: later. */
@Composable
private fun SwipeLater(key: String, face: Color, onLater: () -> Unit, onHold: () -> Unit, onTap: (() -> Unit)? = null, onDouble: (() -> Unit)? = null, swipe: Boolean = true, content: @Composable () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val reach = 96.u()
    var dx by remember(key) { mutableStateOf(0f) }
    var armed by remember(key) { mutableStateOf(false) }
    val later by rememberUpdatedState(onLater)
    val hold by rememberUpdatedState(onHold)
    val tap by rememberUpdatedState(onTap)
    val double by rememberUpdatedState(onDouble)
    Box(Modifier.fillMaxWidth().background(if (dx != 0f) C.Ink else Color.Transparent)) {
        if (dx != 0f) Box(Modifier.matchParentSize().padding(horizontal = 10.u()), contentAlignment = if (dx > 0) Alignment.CenterStart else Alignment.CenterEnd) {
            Txt(if (armed) "LET GO" else "LATER", FArchivo, 12, if (armed) B.Content else C.Paper)
        }
        Box(
            Modifier
                .offset { IntOffset(dx.roundToInt(), 0) }
                .background(if (dx != 0f) face else Color.Transparent)
                .pointerInput(key, swipe) {
                    if (!swipe) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragEnd = { if (armed) later(); dx = 0f; armed = false },
                        onDragCancel = { dx = 0f; armed = false },
                    ) { change, d ->
                        change.consume()
                        dx += d
                        val past = abs(dx) >= reach.toPx()
                        if (past && !armed) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        armed = past
                    }
                }
                .pointerInput(key) {
                    detectTapGestures(
                        onTap = { tap?.let { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); it() } },
                        onDoubleTap = { double?.let { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); it() } },
                        onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); hold() },
                    )
                },
        ) { content() }
    }
}

/** The task you said you're on, remembered until it's done, moved or the day ends. */
private object Doing {
    private fun prefs(c: android.content.Context) = c.getSharedPreferences("doing", android.content.Context.MODE_PRIVATE)
    fun get(c: android.content.Context): String? = prefs(c).getString("now", null)
    fun set(c: android.content.Context, d: LocalDate, text: String?) =
        prefs(c).edit().putString("now", text?.let { "$d|$it" }).apply()
}
