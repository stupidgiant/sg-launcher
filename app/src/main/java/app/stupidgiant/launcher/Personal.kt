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

/** One entry a day, on this phone only (not in THE VAULT). */
object Journal {
    val revision = mutableIntStateOf(0)
    fun read(c: Context, d: LocalDate) = get(c, "note$d")
    fun write(c: Context, d: LocalDate, text: String) {
        if (text.isBlank()) personal(c).edit().remove("note$d").apply() else save(c, "note$d", text)
        revision.intValue++
    }
    fun words(t: String) = t.split(Regex("\\s+")).count { it.isNotBlank() }
}

// ---- search sources ----

private val sources =
    linkedMapOf(
        "ID" to ("Papers" to 0xFF8294AD),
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
        "FX", "TIME" -> "="
        else -> kind
    }

fun sourceColor(kind: String) = Color(sources[kind]?.second ?: 0xFF888888)

fun sourceOrder(c: Context) =
    (get(c, "order").split(",").filter { it in sources } + sources.keys).distinct()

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

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, B.Travel) {
            Abs(l = 8, t = 2) { DecodeTxt("JOURNAL", FAnton, 80, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ 日記 ]", FPixel, 13, C.Ink) }
            Abs(l = 10, b = 6) { Txt("ONE A DAY · ON THIS PHONE · NOT IN THE VAULT", FMono, 8, C.Ink, 0.1f) }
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
                var text by remember { mutableStateOf(Journal.read(c, date)) }
                Abs(l = 12, t = 8) { Txt("${Journal.words(text)} WORDS · SAVES AS YOU TYPE", FMono, 8, C.Dim, 0.1f) }
                Abs(r = 12, t = 6) { Txt("書く", FPixel, 11, C.Ink) }
                Box(Modifier.padding(top = 24.u()).fillMaxWidth().height(2.u()).background(ink()))
                BasicTextField(
                    value = text,
                    onValueChange = { text = it; Journal.write(c, date, it) },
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
            Abs(l = 8, t = 2) { DecodeTxt("ORDER", FAnton, 90, C.Ink, -0.01f, 1.0f) }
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
