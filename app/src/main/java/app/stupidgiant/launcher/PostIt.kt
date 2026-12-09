package app.stupidgiant.launcher

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * A sticky note on top of Today: write it fast, glance at it, pull it off when the errand is done.
 *
 * Each post-it is its own note in THE VAULT at Post-its/2026-12-09 12.31.md, stamped with when you
 * started it (and when you tore it off). Tearing marks it torn rather than deleting it: the last week's
 * show in the TORN OFF pile on Today, and all of them stay in the folder. Without the vault they live
 * on the phone until it's reachable, then move in.
 */
object PostIt {
    data class Torn(val text: String, val at: Long, val id: String = "")

    const val FOLDER = "Post-its"
    private val NAME = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm")
    private val STAMP = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val note = mutableStateOf<String?>(null)
    private val torn = mutableStateOf<List<Torn>?>(null)
    private const val KEEP_DAYS = 7L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingWrite: Runnable? = null

    private fun dir(c: Context) = Vault.root(c)?.let { java.io.File(it, FOLDER) }

    private class Note(val file: java.io.File, val meta: Map<String, String>, val body: String)

    private fun read(f: java.io.File): Note? = runCatching {
        val t = f.readText()
        if (!t.startsWith("---")) return@runCatching Note(f, emptyMap(), t.trim())
        val end = t.indexOf("\n---", 3)
        val head = t.substring(3, end).lines().mapNotNull { l -> l.split(":", limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }.toMap()
        Note(f, head, t.substring(end + 4).trim())
    }.getOrNull()

    private fun render(created: java.time.LocalDateTime, status: String, tornAt: java.time.LocalDateTime?, body: String) = buildString {
        append("---\ntags:\n  - post-it\ncreated: ${created.format(STAMP)}\nstatus: $status\n")
        if (tornAt != null) append("torn: ${tornAt.format(STAMP)}\n")
        append("---\n\n").append(body.trim()).append("\n")
    }

    private fun notes(c: Context): List<Note> =
        dir(c)?.listFiles { f -> f.isFile && f.name.endsWith(".md") }.orEmpty().mapNotNull { read(it) }

    /** The one on top: the newest note marked on-top (or the phone's copy when there's no vault). */
    private fun current(c: Context): Note? = notes(c).filter { it.meta["status"] == "on-top" }.maxByOrNull { it.meta["created"].orEmpty() }

    fun text(c: Context): String = note.value ?: run {
        migrate(c)
        (current(c)?.body ?: get(c, "postit")).also { note.value = it }
    }

    /** Typing: kept in memory at once, written to the note a moment after you stop. */
    fun set(c: Context, t: String) {
        note.value = t
        val app = c.applicationContext
        pendingWrite?.let { main.removeCallbacks(it) }
        pendingWrite = Runnable { writeCurrent(app, t) }.also { main.postDelayed(it, 700) }
    }

    private fun writeCurrent(c: Context, t: String) {
        val d = dir(c)
        if (d == null) { save(c, "postit", t); return }
        val cur = current(c)
        when {
            // emptied out: nothing worth keeping
            t.isBlank() -> cur?.file?.delete()
            cur != null -> cur.file.writeText(render(created(cur), "on-top", null, t))
            else -> {
                val now = java.time.LocalDateTime.now().withSecond(0).withNano(0)
                d.mkdirs()
                fresh(d, now).writeText(render(now, "on-top", null, t))
            }
        }
        save(c, "postit", "")
        Vault.tick.intValue++
    }

    private fun created(n: Note) = runCatching { java.time.LocalDateTime.parse(n.meta["created"], STAMP) }
        .getOrDefault(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(n.file.lastModified()), java.time.ZoneId.systemDefault()))

    private fun fresh(d: java.io.File, at: java.time.LocalDateTime): java.io.File {
        var f = java.io.File(d, at.format(NAME) + ".md"); var n = 2
        while (f.exists()) f = java.io.File(d, at.format(NAME) + " ($n).md").also { n++ }
        return f
    }

    /** Pulled-off notes from the last week, newest first. Older ones stay in the folder. */
    fun torn(c: Context): List<Torn> = torn.value ?: run {
        val cut = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
        val fromVault = notes(c).filter { it.meta["status"] == "torn" }.mapNotNull { n ->
            val at = runCatching { java.time.LocalDateTime.parse(n.meta["torn"], STAMP).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }
                .getOrDefault(n.file.lastModified())
            Torn(n.body, at, n.file.name).takeIf { at > cut }
        }
        val a = runCatching { JSONArray(get(c, "torn").ifEmpty { "[]" }) }.getOrElse { JSONArray() }
        val fromPhone = List(a.length()) { a.getJSONObject(it).let { o -> Torn(o.getString("t"), o.getLong("at")) } }.filter { it.at > cut }
        (fromVault + fromPhone).sortedByDescending { it.at }.also { torn.value = it }
    }

    fun tear(c: Context) {
        pendingWrite?.let { main.removeCallbacks(it) }
        val t = note.value ?: text(c)
        if (t.isNotBlank()) {
            val d = dir(c)
            val now = java.time.LocalDateTime.now().withSecond(0).withNano(0)
            if (d != null) {
                val cur = current(c)
                val f = cur?.file ?: fresh(d.also { it.mkdirs() }, now)
                f.writeText(render(cur?.let { created(it) } ?: now, "torn", now, t))
            } else {
                val a = runCatching { JSONArray(get(c, "torn").ifEmpty { "[]" }) }.getOrElse { JSONArray() }
                a.put(JSONObject().put("t", t).put("at", System.currentTimeMillis()))
                save(c, "torn", a.toString())
            }
        }
        note.value = ""; torn.value = null
        save(c, "postit", "")
        Vault.tick.intValue++
    }

    /** Back on top. Whatever was there gets torn off first, so nothing is lost. */
    fun putBack(c: Context, t: Torn) {
        if ((note.value ?: text(c)).isNotBlank()) tear(c)
        val d = dir(c)
        if (d != null && t.id.isNotEmpty()) {
            val n = read(java.io.File(d, t.id))
            if (n != null) n.file.writeText(render(created(n), "on-top", null, n.body))
        } else {
            // a phone-only torn note: back as the text on top
            val a = runCatching { JSONArray(get(c, "torn")) }.getOrElse { JSONArray() }
            val keep = JSONArray(); for (i in 0 until a.length()) a.getJSONObject(i).let { if (it.getLong("at") != t.at) keep.put(it) }
            save(c, "torn", keep.toString())
            set(c, t.text)
        }
        note.value = t.text; torn.value = null
        Vault.tick.intValue++
    }

    /** Post-its written while the vault wasn't reachable move into the folder. */
    private fun migrate(c: Context) {
        val d = dir(c) ?: return
        val phone = get(c, "postit")
        if (phone.isNotBlank() && current(c) == null) {
            val now = java.time.LocalDateTime.now().withSecond(0).withNano(0)
            d.mkdirs(); fresh(d, now).writeText(render(now, "on-top", null, phone))
            save(c, "postit", "")
        }
        val a = runCatching { JSONArray(get(c, "torn").ifEmpty { "[]" }) }.getOrElse { JSONArray() }
        if (a.length() > 0) {
            d.mkdirs()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val at = java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(o.getLong("at")), java.time.ZoneId.systemDefault()).withSecond(0).withNano(0)
                fresh(d, at).writeText(render(at, "torn", at, o.getString("t")))
            }
            save(c, "torn", "")
        }
    }

    /** A link to the post-it in today's daily note, under "#### Post-it". */
    suspend fun toVault(c: Context, t: String): Boolean = withContext(Dispatchers.IO) {
        val root = Vault.root(c) ?: return@withContext false
        val f = Vault.daily(root, LocalDate.now(), create = true) ?: return@withContext false
        val time = java.time.LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        val cur = current(c)
        val line = if (cur != null) "- $time [[$FOLDER/${cur.file.name.removeSuffix(".md")}|post-it]] " + t.trim().lines().first().take(60)
        else "- $time " + t.trim().lines().joinToString(" / ")
        runCatching { f.writeText(Refs.underHeading(f.readText(), "#### Post-it", line)) }.isSuccess
            .also { if (it) Vault.tick.intValue++ }
    }
}

private val YELLOW = Color(0xFFFFE45C)
private val AGO = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH)

@Composable
fun PostItCard() {
    val c = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val night = LocalNight.current
    var text by remember { mutableStateOf(PostIt.text(c)) }
    var editing by remember { mutableStateOf(false) }
    var pile by remember { mutableStateOf(false) }
    var torn by remember { mutableStateOf(PostIt.torn(c)) }
    val slide = remember { Animatable(0f) }
    var width by remember { mutableStateOf(1f) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(editing) { if (editing) { delay(80); runCatching { focus.requestFocus() } } }

    val paper = if (night) Color.Black else YELLOW
    val ink = if (night) YELLOW else C.Ink

    fun refresh() { text = PostIt.text(c); torn = PostIt.torn(c) }

    Column(Modifier.fillMaxWidth().padding(bottom = 4.u()), verticalArrangement = Arrangement.spacedBy(4.u())) {
        if (text.isBlank() && !editing) {
            // empty: a slim strip to start one
            Box(
                Modifier.fillMaxWidth().height(36.u()).background(paper).then(if (night) Modifier.border(2.u(), YELLOW) else Modifier)
                    .pointerInput(Unit) { detectTapGestures { editing = true } },
            ) {
                Abs(l = 10, t = 6) { Txt("+ POST-IT", FAnton, 20, ink, 0f, 1.1f) }
                Abs(r = 10, t = 13) { Txt("ERRANDS · NUMBERS · THE THING YOU'LL FORGET", FMono, 7, ink, 0.08f) }
            }
        } else {
            Box(Modifier.fillMaxWidth().padding(top = 6.u(), bottom = 2.u(), end = 4.u()).onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
                // the shadow it leaves on the page while you pull it
                Box(Modifier.matchParentSize().offset(4.u(), 4.u()).background(if (night) Color.Transparent else C.Ink.copy(alpha = 0.35f)))
                Box(
                    Modifier.fillMaxWidth()
                        .graphicsLayer {
                            translationX = slide.value
                            rotationZ = -1.2f + slide.value / width * 14f
                            alpha = 1f - (abs(slide.value) / width).coerceIn(0f, 1f) * 0.6f
                        }
                        .background(paper)
                        .then(if (night) Modifier.border(2.u(), YELLOW) else Modifier)
                        .pointerInput(editing) {
                            if (editing) return@pointerInput
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    scope.launch {
                                        if (abs(slide.value) > width * 0.38f) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            slide.animateTo(if (slide.value > 0) width * 1.4f else -width * 1.4f, tween(220))
                                            PostIt.tear(c)
                                            refresh()
                                            slide.snapTo(0f)
                                        } else slide.animateTo(0f, spring(dampingRatio = 0.5f))
                                    }
                                },
                                onDragCancel = { scope.launch { slide.animateTo(0f, spring(dampingRatio = 0.5f)) } },
                            ) { ch, dx -> ch.consume(); scope.launch { slide.snapTo(slide.value + dx) } }
                        }
                        .pointerInput(editing, text) {
                            if (editing) return@pointerInput
                            detectTapGestures(
                                onTap = { editing = true },
                                onLongPress = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    scope.launch {
                                        val ok = PostIt.toVault(c, text)
                                        Toast.makeText(c, if (ok) "Added to today's note" else "Vault not found: pick it in Settings", Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        },
                ) {
                    Column(Modifier.fillMaxWidth().padding(start = 12.u(), end = 12.u(), top = 14.u(), bottom = 8.u())) {
                        if (editing) {
                            BasicTextField(
                                value = text,
                                onValueChange = { text = it; PostIt.set(c, it) },
                                textStyle = TextStyle(fontFamily = FArchivo, fontSize = (20 * LocalU.current).sp, lineHeight = (24 * LocalU.current).sp, color = ink),
                                cursorBrush = SolidColor(ink),
                                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 52.u()).focusRequester(focus),
                                decorationBox = { inner -> Box { if (text.isEmpty()) Txt("milk, the 14:30 thing, gate code…", FArchivo, 18, ink.copy(alpha = 0.45f)); inner() } },
                            )
                        } else {
                            androidx.compose.foundation.text.BasicText(
                                text,
                                style = TextStyle(fontFamily = FArchivo, fontSize = (20 * LocalU.current).sp, lineHeight = (24 * LocalU.current).sp, color = ink),
                            )
                        }
                        Box(Modifier.fillMaxWidth().padding(top = 8.u()).height(14.u())) {
                            Abs(l = 0, t = 2) {
                                Txt(if (editing) "SAVES TO POST-ITS IN THE VAULT" else "◀ PULL OFF ▶ · HOLD = INTO TODAY'S NOTE", FMono, 7, ink, 0.1f)
                            }
                            if (editing) Box(
                                Modifier.align(Alignment.CenterEnd).background(ink).pointerInput(Unit) { detectTapGestures { editing = false } },
                            ) { Box(Modifier.padding(horizontal = 8.u(), vertical = 1.u())) { Txt("DONE", FMono, 9, paper, 0.1f) } }
                        }
                    }
                    // a strip of tape
                    Box(
                        Modifier.align(Alignment.TopCenter).offset(y = (-6).u()).size(70.u(), 14.u())
                            .graphicsLayer { rotationZ = 2f }
                            .background(Color.White.copy(alpha = if (night) 0.25f else 0.55f)),
                    )
                }
            }
        }

        if (torn.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.u()).pointerInput(Unit) { detectTapGestures { pile = !pile } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt("${if (pile) "▼" else "▶"} TORN OFF · ${torn.size}", FMono, 8, if (night) YELLOW else C.Grey, 0.12f)
                Box(Modifier.width(8.u()))
                Txt("LAST WEEK · ALL OF THEM IN POST-ITS", FMono, 7, C.Dim, 0.1f)
            }
            if (pile) torn.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().background(paper.copy(alpha = if (night) 1f else 0.55f))
                        .then(if (night) Modifier.border(1.u(), YELLOW.copy(alpha = 0.6f)) else Modifier)
                        .padding(horizontal = 10.u(), vertical = 6.u()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(t.text.lines().first().take(34), FArchivo, 14, ink, 0.01f)
                        Txt(Instant.ofEpochMilli(t.at).atZone(ZoneId.systemDefault()).format(AGO).uppercase(), FMono, 7, ink.copy(alpha = 0.6f), 0.1f)
                    }
                    Slip("BACK", ink, paper) { PostIt.putBack(c, t); refresh(); editing = false }
                    Box(Modifier.width(4.u()))
                    Slip("TODAY", ink, paper) {
                        scope.launch {
                            val ok = PostIt.toVault(c, t.text)
                            Toast.makeText(c, if (ok) "Added to today's note" else "Vault not found", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Slip(t: String, ink: Color, paper: Color, onTap: () -> Unit) {
    Box(Modifier.border(2.u(), ink).pointerInput(t) { detectTapGestures { onTap() } }) {
        Box(Modifier.padding(horizontal = 8.u(), vertical = 4.u())) { Txt(t, FMono, 9, ink, 0.1f) }
    }
}
