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

/** A sticky note on top of Today: write it fast, glance at it, pull it off when the errand is done. */
object PostIt {
    data class Torn(val text: String, val at: Long)

    private val note = mutableStateOf<String?>(null)
    private val torn = mutableStateOf<List<Torn>?>(null)
    private const val KEEP_DAYS = 7L

    fun text(c: Context): String = note.value ?: get(c, "postit").also { note.value = it }

    fun set(c: Context, t: String) {
        note.value = t
        save(c, "postit", t)
    }

    /** Pulled-off notes, newest first. Kept a week, then they go for good. */
    fun torn(c: Context): List<Torn> = torn.value ?: run {
        val a = runCatching { JSONArray(get(c, "torn").ifEmpty { "[]" }) }.getOrElse { JSONArray() }
        val cut = System.currentTimeMillis() - KEEP_DAYS * 86_400_000L
        List(a.length()) { a.getJSONObject(it).let { o -> Torn(o.getString("t"), o.getLong("at")) } }
            .filter { it.at > cut }
            .also { torn.value = it }
    }

    private fun setTorn(c: Context, list: List<Torn>) {
        torn.value = list
        save(c, "torn", JSONArray(list.map { JSONObject().put("t", it.text).put("at", it.at) }).toString())
    }

    fun tear(c: Context) {
        val t = text(c)
        if (t.isNotBlank()) setTorn(c, (listOf(Torn(t, System.currentTimeMillis())) + torn(c)).take(30))
        set(c, "")
    }

    /** Back on top. Whatever was there goes to the torn pile instead of being lost. */
    fun putBack(c: Context, t: Torn) {
        val rest = torn(c) - t
        val cur = text(c)
        setTorn(c, if (cur.isNotBlank()) listOf(Torn(cur, System.currentTimeMillis())) + rest else rest)
        set(c, t.text)
    }

    fun forget(c: Context, t: Torn) = setTorn(c, torn(c) - t)

    /** Into today's daily note in THE VAULT, under its own "#### Post-it" heading. */
    suspend fun toVault(c: Context, t: String): Boolean = withContext(Dispatchers.IO) {
        val root = Vault.root(c) ?: return@withContext false
        val f = Vault.daily(root, LocalDate.now(), create = true) ?: return@withContext false
        val time = java.time.LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        val body = t.trim().lines().filter { it.isNotBlank() }
        val line = "- $time " + body.first() + body.drop(1).joinToString("") { "\n  $it" }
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
            Box(Modifier.fillMaxWidth().padding(horizontal = 6.u(), vertical = 4.u()).onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }) {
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
                                        Toast.makeText(c, if (ok) "Saved to today's note" else "Vault not found: pick it in Settings", Toast.LENGTH_SHORT).show()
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
                                Txt(if (editing) "SAVES AS YOU TYPE" else "◀ PULL OFF ▶ · HOLD = TO VAULT", FMono, 7, ink, 0.1f)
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
                Modifier.fillMaxWidth().padding(horizontal = 6.u()).pointerInput(Unit) { detectTapGestures { pile = !pile } },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt("${if (pile) "▼" else "▶"} TORN OFF · ${torn.size}", FMono, 8, if (night) YELLOW else C.Grey, 0.12f)
                Box(Modifier.width(8.u()))
                Txt("KEPT A WEEK", FMono, 7, C.Dim, 0.1f)
            }
            if (pile) torn.forEach { t ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.u()).background(paper.copy(alpha = if (night) 1f else 0.55f))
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
                    Slip("VAULT", ink, paper) {
                        scope.launch {
                            val ok = PostIt.toVault(c, t.text)
                            if (ok) { PostIt.forget(c, t); refresh() }
                            Toast.makeText(c, if (ok) "Saved to today's note" else "Vault not found", Toast.LENGTH_SHORT).show()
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
