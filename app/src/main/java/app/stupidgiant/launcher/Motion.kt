package app.stupidgiant.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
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

/** Material "emphasized" curve: quick start, long soft landing. Used for every screen move so they all feel alike. */
val Emph = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Which way the colour travels across the screen. */
enum class Dir { Up, Down, Left, Right }

private fun colorFor(s: Screen): Color = when (s) {
    Screen.Drawer -> C.Orange
    Screen.Search -> C.Cyan
    Screen.Mode -> C.Magenta
    Screen.Doom -> C.Paper
    Screen.Setup -> C.Orange
    Screen.Home -> C.Ink
    else -> C.Lime
}

/** The second, thinner stripe that rides just ahead of the main one. */
private fun accentFor(c: Color): Color = when (c) {
    C.Lime -> C.Magenta
    C.Cyan -> C.Lime
    C.Orange -> C.Cyan
    C.Magenta -> C.Lime
    else -> C.Lime
}

/** The way a screen arrives: drawer rises, search drops, going back sweeps right, anything else enters from the right. */
private fun dirFor(from: Screen, to: Screen): Dir = when {
    to == Screen.Drawer -> Dir.Up
    to == Screen.Search -> Dir.Down
    from == Screen.Drawer -> Dir.Down
    from == Screen.Search -> Dir.Up
    to == Screen.Home -> Dir.Right
    else -> Dir.Left
}

/**
 * Drawn on top of every screen change: the tile you tapped grows to fill the screen in its own colour,
 * otherwise a band of colour sweeps across in the direction the screen is moving (up for the drawer,
 * down for search, sideways for the rest), with a thinner accent stripe out front. The band is never
 * wider than about half the screen, so the new screen shows through behind it. Off in sleep mode.
 */
@Composable
fun TransitionOverlay(target: Screen) {
    val sleep = LocalSleep.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    val k = remember { Animatable(1f) }
    var from by remember { mutableStateOf<android.graphics.Rect?>(null) }
    var color by remember { mutableStateOf(C.Lime) }
    var dir by remember { mutableStateOf(Dir.Left) }
    var prev by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        val before = prev
        prev = target
        if (before == target) return@LaunchedEffect
        if (sleep) { k.snapTo(1f); return@LaunchedEffect }
        val r = Motion.rect?.takeIf { System.currentTimeMillis() - Motion.at < 700 && target != Screen.Home }
        Motion.rect = null
        from = r
        dir = dirFor(before, target)
        color = when {
            r != null -> Motion.color
            target == Screen.Home -> colorFor(before).let { if (it == C.Ink || it == C.Paper) C.Lime else it }
            else -> colorFor(target)
        }
        k.snapTo(0f)
        k.animateTo(1f, tween(if (r != null) 460 else 420, easing = LinearEasing))
    }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        val t = k.value
        if (t >= 1f) return@Canvas
        val w = size.width; val h = size.height
        val r = from
        if (r != null) {
            val g = Emph.transform(seg(t, 0f, 0.55f)); val fade = 1f - seg(t, 0.55f, 1f)
            val l = (r.left - origin.x) * (1 - g); val tp = (r.top - origin.y) * (1 - g)
            val rr = (r.right - origin.x) + (w - (r.right - origin.x)) * g
            val b = (r.bottom - origin.y) + (h - (r.bottom - origin.y)) * g
            drawRect(color.copy(alpha = fade), Offset(l, tp), Size(rr - l, b - tp))
        } else {
            // front edge leaves first, back edge chases it: a band that stretches, then slips off the far side
            val lead = Emph.transform(seg(t, 0f, 0.72f)) * 1.06f
            val tail = Emph.transform(seg(t, 0.14f, 1f)) * 1.06f
            val stripe = 0.035f
            band(dir, tail, lead - stripe, color)
            band(dir, lead - stripe, lead, accentFor(color))
        }
    }
}

/** Fills the slice [a, b] (0 = where the sweep starts, 1 = far side) for a sweep going [d]. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.band(d: Dir, a: Float, b: Float, c: Color) {
    val lo = a.coerceIn(0f, 1f); val hi = b.coerceIn(0f, 1f)
    if (hi <= lo) return
    val w = size.width; val h = size.height
    when (d) {
        Dir.Up -> drawRect(c, Offset(0f, h * (1 - hi)), Size(w, h * (hi - lo)))
        Dir.Down -> drawRect(c, Offset(0f, h * lo), Size(w, h * (hi - lo)))
        Dir.Left -> drawRect(c, Offset(w * (1 - hi), 0f), Size(w * (hi - lo), h))
        Dir.Right -> drawRect(c, Offset(w * lo, 0f), Size(w * (hi - lo), h))
    }
}

/**
 * Between the side-by-side pages (Today, Home, Home 2): while you drag, a two-colour seam rides the
 * edge between the pages, following your finger. It's thin at rest and widest halfway across.
 */
@Composable
fun PageSeams(page: () -> Float, colors: List<Color>) {
    if (LocalSleep.current) return
    Canvas(Modifier.fillMaxSize()) {
        val pos = page()
        val i = kotlin.math.floor(pos).toInt()
        val f = pos - i
        if (f < 0.002f || f > 0.998f || i < 0 || i + 1 >= colors.size) return@Canvas
        val w = size.width; val h = size.height
        val x = (1f - f) * w
        val s = kotlin.math.sin(Math.PI * f).toFloat()
        val half = w * 0.045f * s
        drawRect(colors[i], Offset(x - half, 0f), Size(half, h))
        drawRect(colors[i + 1], Offset(x, 0f), Size(half, h))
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
