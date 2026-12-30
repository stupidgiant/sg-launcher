package app.stupidgiant.launcher

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray

// ---- storage: the launcher's private prefs (journal, ledger, search order) ----

internal fun personal(c: Context) = c.getSharedPreferences("personal", 0)

internal fun get(c: Context, key: String) = personal(c).getString(key, "").orEmpty()

internal fun save(c: Context, key: String, value: String) {
    personal(c).edit().putString(key, value).apply()
}

private val hiddenTasks = mutableStateOf<Boolean?>(null)

/** To-dos hidden: Today folds away and Home stops showing the open count. */
fun quiet(c: Context) = hiddenTasks.value ?: (get(c, "quiet") == "true")

fun toggleQuiet(c: Context) {
    hiddenTasks.value = !quiet(c)
    save(c, "quiet", hiddenTasks.value.toString())
}

/**
 * One entry a day, kept in that day's note in THE VAULT: the space under "# Journal" (after its
 * date line) and before the next heading, which is where the daily template puts it. Typing is
 * written to the note a moment after you stop; edits made in Obsidian show up here. Without the
 * vault it falls back to the phone (and the backup).
 */
object Journal {
    val revision = mutableIntStateOf(0)
    private val pending = HashMap<LocalDate, String>()
    /** The note as it was when the text being written started from it: tells the PC's lines from ours. */
    private val base = HashMap<LocalDate, String>()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val flusher = Runnable { app?.let { flush(it) } }
    private var app: Context? = null

    fun read(c: Context, d: LocalDate): String {
        synchronized(pending) { pending[d] }?.let { return it }
        return disk(c, d)
    }

    /** For the editor: the text, remembered as its starting point. */
    fun open(c: Context, d: LocalDate): String = read(c, d).also { t -> synchronized(pending) { if (d !in pending) base[d] = t } }

    /**
     * Something changed in the vault while the editor shows [shown]: the text with the PC's lines in
     * it, or null when there's nothing new or your own words are still on their way to the note.
     */
    fun incoming(c: Context, d: LocalDate, shown: String): String? {
        synchronized(pending) { if (d in pending) return null }
        val there = disk(c, d)
        if (there.trimEnd() == shown.trimEnd()) { synchronized(pending) { base[d] = there }; return null }
        val merged = JournalNote.merge(synchronized(pending) { base[d] } ?: shown, shown, there)
        synchronized(pending) { base[d] = there }
        return merged.takeIf { it.trimEnd() != shown.trimEnd() }
    }

    private fun disk(c: Context, d: LocalDate): String {
        val root = Vault.root(c)
        val f = root?.let { Vault.dailyFile(it, d) }
        if (f != null && f.isFile) return runCatching { JournalNote.section(f.readText()) }.getOrDefault("")
        return get(c, "note$d")
    }

    fun write(c: Context, d: LocalDate, text: String) {
        app = c.applicationContext
        synchronized(pending) { if (d !in base) base[d] = disk(c, d); pending[d] = text }
        revision.intValue++
        main.removeCallbacks(flusher)
        main.postDelayed(flusher, 800)
    }

    /** Writes whatever is waiting into the notes (also called when JOURNAL closes). */
    fun flush(c: Context) {
        main.removeCallbacks(flusher)
        val todo = synchronized(pending) { pending.toMap().also { pending.clear() } }
        if (todo.isEmpty()) return
        val ctx = c.applicationContext
        Thread {
            val root = Vault.root(ctx)
            todo.forEach { (d, text) ->
                val f = root?.let { Vault.daily(it, d, create = text.isNotBlank()) }
                val ok = f != null && runCatching {
                    val note = f.readText()
                    val there = JournalNote.section(note)
                    val out = JournalNote.merge(synchronized(pending) { base[d] } ?: there, text, there)
                    f.writeText(JournalNote.put(note, out))
                    synchronized(pending) { base[d] = out.trim('\n', ' ') }
                }.isSuccess
                if (ok) personal(ctx).edit().remove("note$d").apply()
                else if (text.isBlank()) personal(ctx).edit().remove("note$d").apply()
                else save(ctx, "note$d", text)
            }
            if (root != null) Vault.tick.intValue++
        }.start()
    }

    fun words(t: String) = t.split(Regex("\\s+")).count { it.isNotBlank() }
}

/** Finding and replacing the journal part of a daily note. Pure, so it's tested without a phone. */
object JournalNote {
    private val HEADING = Regex("""^#{1,6}\s""")
    private val LONG_DATE = Regex("""^(Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday), .*\d{4}\s*$""")

    /** [from, to) of the journal lines, or null when the note has no "# Journal" / "#### Journal". */
    private fun span(lines: List<String>): Pair<Int, Int>? {
        val h = lines.indexOfFirst { it.trim() == "# Journal" || it.trim() == "#### Journal" }
        if (h < 0) return null
        var from = h + 1
        while (from < lines.size && (lines[from].trim() == "---" || LONG_DATE.matches(lines[from].trim()))) from++
        var to = from
        while (to < lines.size && !HEADING.containsMatchIn(lines[to])) to++
        return from to to
    }

    fun section(note: String): String {
        val lines = note.split("\n")
        val (from, to) = span(lines) ?: return ""
        return lines.subList(from, to).joinToString("\n").trim('\n', ' ')
    }

    private val TIMED = Regex("""^\s*(?:[-*]\s+)?(\d{1,2}:\d{2})\b.*""")

    /**
     * Both sides wrote since [base]: keeps [mine], puts in the lines only [theirs] has (by their hour
     * when they carry one, else at the end) and leaves out the ones they removed.
     */
    fun merge(base: String, mine: String, theirs: String): String {
        if (theirs.trimEnd() == base.trimEnd() || theirs.trimEnd() == mine.trimEnd()) return mine
        if (mine.trimEnd() == base.trimEnd()) return theirs
        fun key(l: String) = l.trim()
        val b = base.lines().map(::key).toSet(); val m = mine.lines().map(::key).toSet(); val t = theirs.lines().map(::key).toSet()
        val out = mine.lines().filterNot { key(it).isNotEmpty() && key(it) in b && key(it) !in t }.toMutableList()
        fun hour(l: String) = TIMED.matchEntire(l)?.groupValues?.get(1)?.padStart(5, '0')
        for (l in theirs.lines()) {
            if (key(l).isEmpty() || key(l) in b || key(l) in m) continue
            val h = hour(l)
            val at = if (h == null) -1 else out.indexOfFirst { x -> hour(x)?.let { it > h } == true }
            if (at >= 0) out.add(at, l)
            else { var end = out.size; while (end > 0 && out[end - 1].isBlank()) end--; out.add(end, l) }
        }
        return out.joinToString("\n")
    }

    fun put(note: String, text: String): String {
        val lines = note.split("\n").toMutableList()
        val body = text.trim('\n', ' ').split("\n")
        val span = span(lines)
        if (span == null) {
            if (text.isBlank()) return note
            while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
            return (lines + listOf("", "#### Journal") + body).joinToString("\n") + "\n"
        }
        val (from, to) = span
        val keep = if (text.isBlank()) emptyList() else body + if (to < lines.size) listOf("") else emptyList()
        return (lines.subList(0, from) + keep + lines.subList(to, lines.size)).joinToString("\n")
    }
}

/**
 * The journal as a log: one line per entry, "- 14:32 what happened", the same shape the post-it
 * lines already take in the daily note. Pure, so it's tested without a phone.
 */
object JournalLines {
    data class Entry(val time: String?, val text: String)

    private val STAMPED = Regex("""^\s*(?:[-*]\s+)?(\d{1,2}:\d{2})\s+(.*)$""")
    private val BARE = Regex("""^- \d{2}:\d{2} ?$""")

    fun stamp(at: java.time.LocalTime) = "- %02d:%02d ".format(at.hour, at.minute)

    fun entries(note: String): List<Entry> = note.lines().filter { it.isNotBlank() }.map { l ->
        STAMPED.matchEntire(l)?.let { Entry(it.groupValues[1].padStart(5, '0'), it.groupValues[2].trim()) }
            ?: Entry(null, l.trim().removePrefix("- "))
    }

    /** [text] as a new stamped line at the end of [note]. */
    fun add(note: String, text: String, at: java.time.LocalTime): String {
        val line = stamp(at) + text.trim().lines().joinToString(" / ")
        return if (note.isBlank()) line else note.trimEnd() + "\n" + line
    }

    /**
     * What typing does to today's journal: the first words of the day get the hour, and Enter at
     * the end starts the next stamped line (Enter on a bare stamp ends the list instead).
     */
    fun onType(old: String, new: String, at: java.time.LocalTime): String {
        if (old.isBlank() && new.isNotBlank() && !STAMPED.matches(new.lines().first())) return stamp(at) + new.trimStart()
        if (new == old + "\n" && old.isNotBlank()) {
            val last = old.substringAfterLast('\n')
            return if (BARE.matches(last)) old.dropLast(last.length) + "\n" else new + stamp(at)
        }
        return new
    }
}

// ---- search sources ----

private val sources =
    linkedMapOf(
        "ID" to ("Papers" to 0xFF8294AD),
        "DO" to ("Actions" to 0xFFE8432E),
        "SG" to ("Launcher" to 0xFFFF7635),
        "=" to ("Calculate / convert" to 0xFFFFCA24),
        "APP" to ("Apps" to 0xFFBBDE18),
        "PIN" to ("Pinterest" to 0xFFEC3053),
        "ART" to ("ArtStation" to 0xFF00CFEA),
        "MET" to ("Arts & Culture" to 0xFFAB6CFF),
        "PLAY" to ("Play Store" to 0xFF00CFAB),
        "SET" to ("System settings" to 0xFF94735D),
        "FILE" to ("Files / folders" to 0xFFEB49BD),
        "WEB" to ("Google" to 0xFF467BFF),
        "MAP" to ("Maps" to 0xFF31AC46),
    )

fun group(kind: String) =
    when (kind) {
        "DIR" -> "FILE"
        "FX", "TIME", "UNIT" -> "="
        "TIMER", "OK" -> "DO"
        else -> kind
    }

fun sourceColor(kind: String) = Color(sources[kind]?.second ?: 0xFF888888)

fun sourceOrder(c: Context): List<String> {
    val saved = get(c, "order").split(",").filter { it in sources }
    // actions go on top of an order saved before they existed
    val first = if ("DO" in saved) emptyList() else listOf("DO")
    return (first + saved + sources.keys).distinct()
}

fun history(c: Context): List<String> {
    val a = runCatching { JSONArray(get(c, "history").ifEmpty { "[]" }) }.getOrElse { JSONArray() }
    return List(a.length()) { a.getString(it) }
}

private val DOW = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val DMY = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ENGLISH)

// ---- JOURNAL ------------------------------------------------------------------

@Composable
fun JournalScreen(go: (Screen) -> Unit) {
    val c = LocalContext.current
    val today = LocalDate.now()
    var date by remember { mutableStateOf(today) }
    val rev = Journal.revision.intValue
    val week = remember(date, rev) { (0L..6L).map { monday(date).plusDays(it) }.map { it to Journal.read(c, it).isNotBlank() } }
    val kbUnits = keyboardUnits()
    val keyboardUp = kbUnits > 40f
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { Journal.flush(c) } }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, B.Travel) {
            Abs(l = 8, t = 2) { DecodeTxt("JOURNAL", FAnton, 80, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ 日記 ]", FPixel, 13, C.Ink) }
            Abs(l = 10, b = 6) { Txt("ONE A DAY · IN THAT DAY'S NOTE IN THE VAULT", FMono, 8, C.Ink, 0.1f) }
        }

        // day picker: back a day, the date (tap = calendar), forward a day
        Tile(6, 144, 64, 72, C.Ink, border = 2, borderColor = C.Dim, onClick = { date = date.minusDays(1) }) {
            Box(Modifier.align(Alignment.Center)) { Txt("◀", FArchivo, 24, C.Paper) }
        }
        Tile(74, 144, 242, 72, C.Paper, onClick = {
            android.app.DatePickerDialog(c, { _, y, m, d ->
                val picked = LocalDate.of(y, m + 1, d)
                if (!picked.isAfter(today)) date = picked
            }, date.year, date.monthValue - 1, date.dayOfMonth).show()
        }) {
            Abs(l = 10, t = 7) { Txt(date.format(DOW).uppercase() + if (date == today) " · TODAY" else "", FMono, 8, C.Ink, 0.12f) }
            Abs(l = 8, b = 0) { Txt(date.format(DMY), FAnton, 38, C.Ink, 0f, 1.1f) }
            // the week: filled = written
            Row(Modifier.align(Alignment.TopEnd).padding(top = 9.u(), end = 10.u())) {
                week.forEach { (d, wrote) ->
                    Box(
                        Modifier.padding(start = 3.u()).size(9.u())
                            .background(if (wrote) (if (d == date) C.Red else ink()) else Color.Transparent)
                            .border(1.u(), if (d == date) C.Red else ink()),
                    )
                }
            }
        }
        val canForward = date.isBefore(today)
        Tile(320, 144, 64, 72, C.Ink, border = 2, borderColor = C.Dim, onClick = { if (canForward) date = date.plusDays(1) }) {
            Box(Modifier.align(Alignment.Center)) { Txt("▶", FArchivo, 24, if (canForward) C.Paper else C.Dim) }
        }

        val pageH = if (keyboardUp) (844f - 220f - kbUnits - 8f).toInt().coerceAtLeast(120) else 540
        Tile(6, 220, 378, pageH, C.Paper) {
            key(date) {
                var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(Journal.open(c, date))) }
                // a line written on the PC shows up here too
                val tick = Vault.tick.intValue
                androidx.compose.runtime.LaunchedEffect(tick) {
                    Journal.incoming(c, date, field.text)?.let { t ->
                        val at = if (field.selection.end >= field.text.length) t.length else field.selection.end.coerceAtMost(t.length)
                        field = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(at))
                    }
                }
                val text = field.text
                Abs(l = 12, t = 8) { Txt("${Journal.words(text)} WORDS · ENTER STAMPS THE HOUR", FMono, 8, C.Dim, 0.1f) }
                Abs(r = 12, t = 6) { Txt("書く", FPixel, 11, C.Ink) }
                Box(Modifier.padding(top = 24.u()).fillMaxWidth().height(2.u()).background(ink()))
                BasicTextField(
                    value = field,
                    onValueChange = { v ->
                        // today's entries get the hour; older days are left as they are
                        val s = if (date == today) JournalLines.onType(field.text, v.text, java.time.LocalTime.now()) else v.text
                        field = if (s != v.text) androidx.compose.ui.text.input.TextFieldValue(s, androidx.compose.ui.text.TextRange(s.length)) else v
                        Journal.write(c, date, s)
                    },
                    textStyle = TextStyle(fontFamily = FMono, fontSize = (14 * LocalU.current).sp, lineHeight = (21 * LocalU.current).sp, color = ink()),
                    cursorBrush = SolidColor(ink()),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxSize().padding(start = 12.u(), end = 12.u(), top = 36.u(), bottom = 12.u()),
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty()) Txt(if (date == today) "WHAT HAPPENED TODAY" else "NOTHING WRITTEN THIS DAY", FArchivo, 16, C.Grey, 0.03f)
                            inner()
                        }
                    },
                )
            }
        }

        if (!keyboardUp) {
            Tile(6, 764, 186, 58, C.Paper, onClick = { hubTab.intValue = LOG_TAB; go(Screen.Today) }) {
                Abs(l = 12, t = 14) { Txt("◀  LOG", FArchivo, 20, C.Ink, 0.04f) }
            }
            Tile(196, 764, 188, 58, C.Ink, border = 2, borderColor = C.Dim, onClick = { date = today }) {
                Abs(l = 12, t = 4) { Txt("TODAY", FAnton, 38, if (date == today) C.Dim else C.Paper, 0f, 1.1f) }
            }
        }
    }
}

// ---- SEARCH ORDER ---------------------------------------------------------------

@Composable
fun OrderScreen(go: (Screen) -> Unit) {
    val c = LocalContext.current
    var order by remember { mutableStateOf(sourceOrder(c)) }
    var recent by remember { mutableStateOf(history(c).size) }
    var armed by remember { mutableStateOf(false) }

    fun move(i: Int, d: Int) {
        if (i + d !in order.indices) return
        order = order.toMutableList().apply { add(i + d, removeAt(i)) }
        save(c, "order", order.joinToString(","))
    }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Cyan) {
            Abs(l = 8, t = 2) { DecodeTxt("ORDER", FAnton, 78, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ 順番 ]", FPixel, 13, C.Ink) }
            Abs(r = 10, t = 30) { Txt("WHO ANSWERS FIRST IN FIND", FMono, 8, C.Ink, 0.1f) }
            Abs(l = 10, b = 6) { Txt("▲ ▼ MOVES A SOURCE · TOP = FIRST RESULT", FMono, 8, C.Ink, 0.1f) }
        }

        Tile(6, 144, 378, 556, C.Paper) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 4.u())) {
                itemsIndexed(order, key = { _, k -> k }) { i, k ->
                    Box(Modifier.fillMaxWidth().height(45.u())) {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(8.u()).height(31.u()).background(sourceColor(k)))
                            Box(Modifier.width(48.u()).padding(start = 8.u())) { Txt("%02d".format(i + 1), FAnton, 26, C.Ink, 0f, 1.1f) }
                            Column(Modifier.weight(1f)) {
                                Txt(sources[k]?.first?.uppercase() ?: k, FArchivo, 15, C.Ink, 0.02f)
                                Txt(k, FMono, 7, C.Dim, 0.12f)
                            }
                            Arrow("▲", i > 0) { move(i, -1) }
                            Box(Modifier.width(4.u()))
                            Arrow("▼", i < order.size - 1) { move(i, 1) }
                        }
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
                    }
                }
            }
        }

        Tile(6, 704, 378, 56, if (armed) C.Red else C.Ink, border = if (armed) 0 else 2, borderColor = C.Red, onClick = {
            if (recent > 0) {
                if (armed) { save(c, "history", "[]"); recent = 0; armed = false } else armed = true
            }
        }) {
            Abs(l = 10, t = 6) { Txt(if (armed) "TAP AGAIN" else "CLEAR HISTORY", FAnton, 30, if (armed) C.Ink else if (recent == 0) C.Dim else C.Red, 0f, 1.1f) }
            Abs(r = 12, t = 20) { Txt(if (recent == 0) "NO RECENT SEARCHES" else "$recent RECENT", FMono, 8, if (armed) C.Ink else C.Grey, 0.1f) }
        }

        Tile(6, 764, 186, 58, C.Paper, onClick = { go(Screen.Search) }) {
            Abs(l = 12, t = 14) { Txt("◀  FIND", FArchivo, 20, C.Ink, 0.04f) }
        }
        Tile(196, 764, 188, 58, C.Ink, border = 2, borderColor = C.Dim, onClick = {
            order = sources.keys.toList(); save(c, "order", "")
        }) {
            Abs(l = 12, t = 4) { Txt("RESET", FAnton, 38, C.Paper, 0f, 1.1f) }
            Abs(r = 12, t = 20) { Txt("DEFAULT ORDER", FMono, 7, C.Grey, 0.1f) }
        }
    }
}

@Composable
private fun Arrow(t: String, on: Boolean, tap: () -> Unit) {
    Box(
        Modifier.size(38.u(), 31.u())
            .background(if (on) C.Ink else Color.Transparent)
            .border(1.u(), if (on) C.Ink else C.Grey)
            .pointerInput(on, tap) { detectTapGestures { if (on) tap() } },
        contentAlignment = Alignment.Center,
    ) { Txt(t, FArchivo, 13, if (on) C.Paper else C.Grey) }
}
