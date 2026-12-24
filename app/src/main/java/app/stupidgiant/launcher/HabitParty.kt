package app.stupidgiant.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/** The big moment when a habit is finished for the day. One at a time, tap to skip. */
object HabitParty {
    class Show(val group: String, val days: Int)
    val now = MutableStateFlow<Show?>(null)

    private fun prefs(c: android.content.Context) = c.getSharedPreferences("habit_party", 0)

    /** Once per habit and day, however it was ticked (here, or from the notification). */
    fun offer(c: android.content.Context, group: String, day: java.time.LocalDate, days: Int) {
        if (group != "WATER" && group != "TEETH") return
        if (prefs(c).getString(group, null) == day.toString()) return
        prefs(c).edit().putString(group, day.toString()).apply()
        now.value = Show(group, days)
    }

    /** Ticked off again: finishing it once more earns the show once more. */
    fun forget(c: android.content.Context, group: String) = prefs(c).edit().remove(group).apply()
}

private const val WATER_MS = 3000
private const val TEETH_MS = 3400

@Composable
fun HabitPartyOverlay() {
    val show by HabitParty.now.collectAsState()
    val s = show ?: return
    val haptic = LocalHapticFeedback.current
    val t = remember(s) { Animatable(0f) }
    LaunchedEffect(s) {
        val ms = if (s.group == "TEETH") TEETH_MS else WATER_MS
        launch {
            // felt as well as seen: each chomp, or the water reaching the top
            val beats = if (s.group == "TEETH") listOf(0.17f, 0.33f) else listOf(0.32f)
            var at = 0f
            for (b in beats) { delay(((b - at) * ms).toLong()); at = b; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
        }
        t.animateTo(1f, tween(ms, easing = LinearEasing))
        HabitParty.now.value = null
    }
    Box(Modifier.fillMaxSize().pointerInput(s) { detectTapGestures { HabitParty.now.value = null } }) {
        HabitPartyFrame(s.group, s.days) { t.value }
    }
}

private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun smooth(x: Float) = x * x * (3 - 2 * x)

/** One frame of the show at [time] 0..1. */
@Composable
internal fun HabitPartyFrame(group: String, days: Int, time: () -> Float) {
    // brushing happens at night: same show, softer light
    val dim = if (LocalNight.current) 0.62f else 1f
    val teeth = group == "TEETH"
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) { if (teeth) mouth(time(), dim) else flood(time(), dim) }
        val on = if (teeth) 0.40f else 0.24f
        val off = if (teeth) 0.86f else 0.80f
        Column(
            Modifier.align(Alignment.Center).graphicsLayer {
                val t = time()
                alpha = smooth(seg(t, on, on + 0.08f)) * (1f - smooth(seg(t, off - 0.05f, off)))
                // lands with a small overshoot
                val k = seg(t, on, on + 0.14f)
                val pop = 1f + 0.18f * sin(k * PI).toFloat() - 0.35f * (1f - smooth(k))
                scaleX = pop; scaleY = pop
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.u()),
        ) {
            val main = if (teeth) C.Lime else C.Paper
            Txt(if (teeth) "ピカピカ" else "満タン", FPixel, 34, if (teeth) C.Paper else C.Ink)
            Txt(if (teeth) "CLEAN" else "FULL", FAnton, 118, main, -0.01f, 1f)
            Txt(if (teeth) "BOTH BRUSHES DONE" else "ALL THE WATER, DONE", FMono, 10, if (teeth) C.Grey else C.Ink, 0.12f)
            if (days > 0) Row(Modifier.padding(top = 6.u()), verticalAlignment = Alignment.CenterVertically) {
                Flame(26, if (teeth) C.Orange else C.Ink)
                Box(Modifier.size(8.u()))
                Txt("$days", FAnton, 44, if (teeth) C.Orange else C.Ink, 0f, 1f)
                Box(Modifier.size(8.u()))
                Txt(if (days == 1) "日目 · DAY ONE" else "日連続 · DAYS", FPixel, 16, if (teeth) C.Paper else C.Ink)
            }
        }
    }
}

/** The streak's flame. */
@Composable
fun Flame(tall: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size((tall * 0.78f).u(), tall.u())) {
        val w = size.width; val h = size.height
        val p = Path().apply {
            moveTo(w * 0.52f, 0f)
            cubicTo(w * 0.62f, h * 0.24f, w, h * 0.38f, w, h * 0.66f)
            cubicTo(w, h * 0.88f, w * 0.78f, h, w * 0.5f, h)
            cubicTo(w * 0.22f, h, 0f, h * 0.88f, 0f, h * 0.64f)
            cubicTo(0f, h * 0.48f, w * 0.12f, h * 0.38f, w * 0.2f, h * 0.27f)
            cubicTo(w * 0.24f, h * 0.38f, w * 0.3f, h * 0.43f, w * 0.38f, h * 0.44f)
            cubicTo(w * 0.36f, h * 0.27f, w * 0.4f, h * 0.12f, w * 0.52f, 0f)
            close()
            // the hollow at the bottom
            moveTo(w * 0.5f, h * 0.58f)
            cubicTo(w * 0.62f, h * 0.68f, w * 0.7f, h * 0.74f, w * 0.7f, h * 0.82f)
            cubicTo(w * 0.7f, h * 0.97f, w * 0.3f, h * 0.97f, w * 0.3f, h * 0.82f)
            cubicTo(w * 0.3f, h * 0.74f, w * 0.4f, h * 0.68f, w * 0.5f, h * 0.58f)
            close()
            fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
        }
        drawPath(p, color)
    }
}

/** The whole screen fills like the glass did, bubbles, then drains away. */
private fun DrawScope.flood(t: Float, dim: Float) {
    val up = smooth(seg(t, 0f, 0.34f))
    val down = smooth(seg(t, 0.80f, 1f))
    val level = up - down
    drawRect(Color.Black.copy(alpha = 0.55f * level))
    fun wave(offset: Float, phase: Float, color: Color) {
        val y = size.height * (1.06f - 1.12f * level) + offset
        val amp = size.height * 0.018f
        val p = Path().apply {
            moveTo(0f, size.height); lineTo(0f, y)
            var x = 0f
            while (x <= size.width + 8f) { lineTo(x, y + sin(x / size.width * 3 * PI + phase).toFloat() * amp); x += 8f }
            lineTo(size.width, size.height); close()
        }
        drawPath(p, color)
    }
    fun shade(c: Color) = Color(c.red * dim, c.green * dim, c.blue * dim)
    wave(-size.height * 0.03f, t * 22f + 1.6f, shade(Color(0xFF1668C9)))
    wave(0f, t * 28f, shade(Color(0xFF2E9BFF)))
    for (i in 0 until 26) {
        val seed = (i * 0.6180339f) % 1f
        val life = (t * (1.1f + seed) + i * 0.137f) % 1f
        val x = size.width * ((i * 0.381966f) % 1f) + sin(life * 9f + i) * size.width * 0.012f
        val y = size.height * (1.05f - 1.1f * life)
        if (y > size.height * (1.1f - 1.12f * level)) drawCircle(Color.White.copy(alpha = 0.30f * dim), size.width * (0.008f + 0.016f * seed), Offset(x, y))
    }
}

/** Two rows of teeth bite twice, then open wide on the result. */
private fun DrawScope.mouth(t: Float, dim: Float) {
    val h = size.height; val w = size.width
    fun mix(a: Float, b: Float, k: Float) = a + (b - a) * smooth(k)
    val gap = h * when {
        t < 0.17f -> mix(1.15f, 0f, seg(t, 0f, 0.17f))
        t < 0.25f -> mix(0f, 0.13f, seg(t, 0.17f, 0.25f))
        t < 0.33f -> mix(0.13f, 0f, seg(t, 0.25f, 0.33f))
        t < 0.46f -> mix(0f, 0.44f, seg(t, 0.33f, 0.46f))
        t < 0.86f -> 0.44f
        else -> mix(0.44f, 1.15f, seg(t, 0.86f, 1f))
    }
    drawRect(C.Ink.copy(alpha = seg(t, 0.05f, 0.17f) * (1f - seg(t, 0.90f, 1f))))
    fun shade(c: Color) = Color(c.red * dim, c.green * dim, c.blue * dim)
    val gum = shade(C.Magenta); val white = shade(C.Paper); val shadow = shade(Color(0xFFCFCDC2))
    val n = 6; val tw = w / n; val th = h * 0.2f
    val top = h / 2 - gap / 2; val bottom = h / 2 + gap / 2
    drawRect(gum, Offset(0f, top - h), Size(w, h - th * 0.7f))
    drawRect(gum, Offset(0f, bottom + th * 0.7f), Size(w, h))
    for (i in 0 until n) {
        val r = CornerRadius(tw * 0.3f, tw * 0.3f)
        val x = i * tw + tw * 0.04f; val s = Size(tw * 0.92f, th)
        drawRoundRect(white, Offset(x, top - th), s, r)
        drawRoundRect(shadow, Offset(x + tw * 0.72f, top - th * 0.8f), Size(tw * 0.08f, th * 0.5f), r)
        drawRoundRect(white, Offset(x, bottom), s, r)
        drawRoundRect(shadow, Offset(x + tw * 0.72f, bottom + th * 0.3f), Size(tw * 0.08f, th * 0.5f), r)
    }
    // a glint runs along the clean teeth
    for (i in 0 until 6) {
        val k = seg(t, 0.46f + i * 0.045f, 0.60f + i * 0.045f)
        val size = sin(k * PI).toFloat() * tw * 0.42f
        if (size > 1f) star(Offset(tw * (i + 0.3f), if (i % 2 == 0) top - th * 0.72f else bottom + th * 0.72f), size, shade(C.Cyan))
    }
}
