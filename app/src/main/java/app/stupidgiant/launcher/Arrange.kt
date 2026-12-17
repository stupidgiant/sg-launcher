package app.stupidgiant.launcher

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/** The order of Today's sections, yours to change: hold the TODAY tab (or Settings > ARRANGE TODAY). */
object TodayOrder {
    val DEFAULT = listOf("postit", "today", "ref", "journal", "nudge", "personal", "content", "scan", "habits", "add")
    private val state = mutableStateOf<List<String>?>(null)
    /** True while the arrange board is open on Today. */
    val arranging = mutableStateOf(false)

    fun get(c: Context): List<String> = state.value ?: run {
        val saved = get(c, "todayOrder").split(",").filter { it in DEFAULT }
        // a saved order from before the journal card: it joins right under REF
        val withJournal = if (saved.isNotEmpty() && "journal" !in saved) {
            saved.toMutableList().apply { add(indexOf("ref").let { if (it < 0) size else it + 1 }, "journal") }
        } else saved
        (withJournal + DEFAULT).distinct().also { state.value = it }
    }

    fun set(c: Context, order: List<String>) {
        state.value = order
        save(c, "todayOrder", order.joinToString(","))
    }

    fun label(k: String) = when (k) {
        "postit" -> "POST-IT"
        "today" -> "TODAY"
        "ref" -> "REF"
        "journal" -> "JOURNAL"
        "nudge" -> "BRO, PLEASE"
        "personal" -> "PERSONAL"
        "content" -> "CONTENT"
        "scan" -> "SCANNING"
        "habits" -> "HABITS"
        else -> "ADD TASK"
    }

    fun hint(k: String) = when (k) {
        "postit" -> "THE STICKY NOTE"
        "today" -> "DATE · TO SORT · TRIAGE"
        "ref" -> "PHOTO · NOTE"
        "journal" -> "TODAY'S LOG · EVERY LINE STAMPED WITH THE HOUR"
        "nudge" -> "THE TASK YOU KEEP MOVING (ONLY WHEN THERE IS ONE)"
        "personal", "content", "scan" -> "TASKS · #${k.uppercase()}"
        "habits" -> "TAP TO COUNT"
        else -> "NEW TASK · OPEN NOTE IN OBSIDIAN"
    }

    fun color(k: String): Color = when (k) {
        "postit" -> Color(0xFFFFE45C)
        "today", "add" -> C.Paper
        "ref" -> B.Scan
        "journal" -> B.Travel
        "nudge", "personal" -> B.Personal
        "content" -> B.of(Block.CONTENT)
        "scan" -> B.of(Block.SCAN)
        else -> B.Habits
    }
}

/**
 * Today's sections as a stack of slabs. Press one and drag it up or down: it lifts, the others make room,
 * and it ticks as it passes each one. ▲ ▼ do the same a step at a time.
 */
@Composable
fun ArrangeToday(modifier: Modifier = Modifier) {
    val c = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var order by remember { mutableStateOf(TodayOrder.get(c)) }
    var held by remember { mutableStateOf<String?>(null) }
    var dy by remember { mutableFloatStateOf(0f) }
    val rowPx = with(LocalDensity.current) { 58.u().toPx() }
    fun done() { TodayOrder.set(c, order); TodayOrder.arranging.value = false }
    BackHandler { done() }

    fun move(from: Int, to: Int) {
        if (to !in order.indices || to == from) return
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    Column(modifier.fillMaxSize().padding(horizontal = 6.u()).padding(top = 40.u(), bottom = 10.u()), verticalArrangement = Arrangement.spacedBy(4.u())) {
        Block(C.Lime, Modifier.fillMaxWidth().height(70.u())) {
            Abs(l = 8, t = 2) { Txt("ARRANGE", FAnton, 50, C.Ink, 0f, 1.1f) }
            Abs(r = 10, t = 8) { Txt("[ 並べ替え ]", FPixel, 11, C.Ink) }
            Abs(r = 10, b = 8) { Txt("DRAG A SLAB · ▲▼ · BACK = SAVE", FMono, 8, C.Ink, 0.1f) }
        }
        order.forEachIndexed { i, k ->
            key(k) {
                val lifted = held == k
                Block(
                    TodayOrder.color(k),
                    Modifier.fillMaxWidth().height(54.u())
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) dy else 0f
                            scaleX = if (lifted) 1.03f else 1f; scaleY = if (lifted) 1.03f else 1f
                            shadowElevation = if (lifted) 18f else 0f
                        }
                        .pointerInput(k) {
                            detectDragGestures(
                                onDragStart = { held = k; dy = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragEnd = { held = null; dy = 0f },
                                onDragCancel = { held = null; dy = 0f },
                            ) { ch, d ->
                                ch.consume()
                                dy += d.y
                                val at = order.indexOf(k)
                                val steps = (dy / rowPx).roundToInt()
                                if (steps != 0) {
                                    val to = (at + steps).coerceIn(0, order.size - 1)
                                    if (to != at) { move(at, to); dy -= (to - at) * rowPx }
                                }
                            }
                        },
                ) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(44.u()).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            Txt("%02d".format(i + 1), FAnton, 26, C.Ink, 0f, 1.1f)
                        }
                        Column(Modifier.weight(1f)) {
                            Txt(TodayOrder.label(k), FAnton, 22, C.Ink, 0.01f, 1.1f)
                            Txt(TodayOrder.hint(k), FMono, 7, C.Ink, 0.08f)
                        }
                        Step("▲", i > 0) { move(order.indexOf(k), order.indexOf(k) - 1) }
                        Box(Modifier.width(4.u()))
                        Step("▼", i < order.size - 1) { move(order.indexOf(k), order.indexOf(k) + 1) }
                        Box(Modifier.width(6.u()))
                        Txt("≡", FArchivo, 22, C.Ink)
                        Box(Modifier.width(10.u()))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.u())) {
            Btn("DONE", C.Lime, solid = true) { done() }
            Btn("RESET", C.Paper) { order = TodayOrder.DEFAULT }
        }
    }
}

@Composable
private fun Step(t: String, on: Boolean, tap: () -> Unit) {
    val line = ink()
    Box(
        Modifier.size(34.u(), 30.u()).border(2.u(), if (on) line else line.copy(alpha = 0.25f))
            .pointerInput(on, tap) { detectTapGestures { if (on) tap() } },
        contentAlignment = Alignment.Center,
    ) { Txt(t, FArchivo, 12, if (on) C.Ink else C.Grey) }
}
