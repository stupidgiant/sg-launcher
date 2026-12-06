package app.stupidgiant.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.delay

/** Where the last tile tap happened, so the page it opens can grow out of it. */
object Motion {
    @Volatile var rect: android.graphics.Rect? = null
    @Volatile var at = 0L
    @Volatile var color: Color = C.Lime
    fun tapped(r: android.graphics.Rect?, c: Color) { rect = r; at = System.currentTimeMillis(); color = c }
}

private fun ease(t: Float) = 1f - (1f - t.coerceIn(0f, 1f)).let { it * it * it }
private fun seg(k: Float, a: Float, b: Float) = ((k - a) / (b - a)).coerceIn(0f, 1f)

private fun colorFor(s: Screen): Color = when (s) {
    Screen.Drawer -> C.Orange
    Screen.Search -> C.Cyan
    Screen.Mode -> C.Magenta
    Screen.Doom -> C.Paper
    Screen.Setup -> C.Orange
    Screen.Home -> C.Ink
    else -> C.Lime
}

/**
 * Drawn on top of every screen change: the tile you tapped grows to fill the screen in its own colour,
 * otherwise a block in the new screen's colour wipes across. Off in sleep mode.
 */
@Composable
fun TransitionOverlay(target: Screen) {
    val sleep = LocalSleep.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    val k = remember { Animatable(1f) }
    var from by remember { mutableStateOf<android.graphics.Rect?>(null) }
    var color by remember { mutableStateOf(C.Lime) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(target) {
        if (first) { first = false; return@LaunchedEffect }
        if (sleep) return@LaunchedEffect
        val r = Motion.rect?.takeIf { System.currentTimeMillis() - Motion.at < 700 && target != Screen.Home }
        Motion.rect = null
        if (target == Screen.Search || (target == Screen.Drawer && r == null)) {
            k.snapTo(1f)
            return@LaunchedEffect
        }
        from = r
        color = if (r != null) Motion.color else colorFor(target)
        k.snapTo(0f)
        k.animateTo(1f, tween(if (r != null) 460 else 380, easing = FastOutSlowInEasing))
    }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        val t = k.value
        if (t >= 1f) return@Canvas
        val w = size.width; val h = size.height
        val r = from
        if (r != null) {
            val g = ease(seg(t, 0f, 0.55f)); val fade = 1f - seg(t, 0.55f, 1f)
            val l = (r.left - origin.x) * (1 - g); val tp = (r.top - origin.y) * (1 - g)
            val rr = (r.right - origin.x) + (w - (r.right - origin.x)) * g
            val b = (r.bottom - origin.y) + (h - (r.bottom - origin.y)) * g
            drawRect(color.copy(alpha = fade), Offset(l, tp), Size(rr - l, b - tp))
        } else {
            val l = ((t * 2 - 1) * w).coerceAtLeast(0f); val rr = (t * 2 * w).coerceAtMost(w)
            if (rr > l) {
                drawRect(color, Offset(l, 0f), Size(rr - l, h))
                drawRect(C.Lime, Offset((rr - w * 0.012f).coerceAtLeast(0f), 0f), Size(w * 0.012f, h))
            }
        }
    }
}

/** A number or short label that rolls like a split-flap when it changes. */
@Composable
fun RollTxt(text: String, font: FontFamily, size: Int, color: Color, spacing: Float = 0f, lh: Float = 1f) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (slideInVertically(tween(300)) { it } + fadeIn(tween(200))) togetherWith
                (slideOutVertically(tween(260)) { -it } + fadeOut(tween(160))) using SizeTransform(clip = true)
        },
        label = "roll",
    ) { Txt(it, font, size, color, spacing, lh) }
}

private object Decoded { val seen = java.util.Collections.synchronizedSet(mutableSetOf<String>()) }
private const val GLYPHS = "ABCDEFGHJKLMNPRSTUVWXYZ0123456789#/+"

/** A header that scrambles through random characters before settling, the first time it's shown each session. */
@Composable
fun DecodeTxt(text: String, font: FontFamily, size: Int, color: Color, spacing: Float = 0f, lh: Float = 1f) {
    val sleep = LocalSleep.current
    var shown by remember(text) { mutableStateOf(if (sleep || text in Decoded.seen) text else scramble(text, 0f)) }
    LaunchedEffect(text) {
        if (sleep || text in Decoded.seen) { shown = text; return@LaunchedEffect }
        Decoded.seen += text
        for (step in 1..12) { delay(32); shown = scramble(text, step / 12f) }
        shown = text
    }
    Txt(shown, font, size, color, spacing, lh)
}

private fun scramble(t: String, done: Float): String {
    val keep = (t.length * done).toInt()
    return t.mapIndexed { i, c -> if (i < keep || c == ' ') c else GLYPHS[(i * 7 + (System.nanoTime() / 1000).toInt() + i * i) .mod(GLYPHS.length)] }.joinToString("")
}

/** A bar's fill that sweeps up from zero when it first shows, then follows changes. */
@Composable
fun sweep(f: Float): Float {
    val a = remember { Animatable(0f) }
    val sleep = LocalSleep.current
    LaunchedEffect(f) { if (sleep) a.snapTo(f) else a.animateTo(f, tween(750, easing = FastOutSlowInEasing)) }
    return a.value
}

/** Slow drift and zoom, like a documentary pan over a painting. */
fun Modifier.kenBurns(on: Boolean = true): Modifier = composed {
    if (!on) return@composed this
    val tr = rememberInfiniteTransition(label = "pan")
    val x by tr.animateFloat(-1f, 1f, infiniteRepeatable(tween(16000), RepeatMode.Reverse), label = "x")
    val z by tr.animateFloat(1.08f, 1.16f, infiniteRepeatable(tween(11000), RepeatMode.Reverse), label = "z")
    graphicsLayer { scaleX = z; scaleY = z; translationX = x * size.width * 0.035f }
}
