@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package app.stupidgiant.launcher

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Palette, straight from the mockup. */
object C {
    val Ink = Color(0xFF0A0A0A)
    val Paper = Color(0xFFF2F1EC)
    val Lime = Color(0xFFC6FF00)
    val Red = Color(0xFFFF3A1D)
    val Cyan = Color(0xFF19D8FF)
    val Magenta = Color(0xFFFF2E93)
    val Orange = Color(0xFFFF7A00)
    val Purple = Color(0xFF6A2CFF)
    val Grey = Color(0xFF9A9A92)
    val Panel = Color(0xFF1E1E1C)
    val Dim = Color(0xFF55554F)
}

val FAnton = FontFamily(Font(R.font.anton))
val FArchivo = FontFamily(
    Font(R.font.archivo, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800)))
)
val FMono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400)))
)
val FPixel = FontFamily(Font(R.font.dotgothic16))

/**
 * The mockup is drawn on a 390 x 844 canvas. Everything is expressed in those units
 * and scaled by the real screen width, so the layout matches on any phone.
 */
val LocalU = compositionLocalOf { 1f }

/**
 * Night mode: pure black AMOLED. Every tile loses its fill and keeps a thin outline,
 * and the text that was dark-on-colour becomes that colour on black.
 */
val LocalNight = compositionLocalOf { false }
val LocalAccent = compositionLocalOf { C.Lime }
/** Sleep mode: plain, warm and dim. Decoration (stripes, barcodes) disappears. */
val LocalSleep = compositionLocalOf { false }
/** On the swipeable pages: how far this page is on screen (0 = off, 1 = settled). Tiles build in with it. */
val LocalPage = compositionLocalOf<(() -> Float)?> { null }

fun nightAccent(bg: Color): Color = when {
    bg == C.Paper -> Color(0xFFBDBDB6)
    bg.luminance() < 0.05f -> C.Lime
    else -> bg
}

/** The "ink" colour of the current tile: near-black by day, the tile's accent at night. */
@Composable
fun ink(): Color = if (LocalNight.current) LocalAccent.current else C.Ink

@Composable
fun nightText(c: Color): Color {
    if (!LocalNight.current) return c
    return when (c) {
        C.Ink -> LocalAccent.current
        C.Paper -> Color(0xFFD6D6CF)
        C.Dim -> C.Grey
        else -> c
    }
}

@Composable fun Int.u(): Dp = (this * LocalU.current).dp
@Composable fun Int.us(): TextUnit = (this * LocalU.current).sp
@Composable fun Float.u(): Dp = (this * LocalU.current).dp

/** A mosaic tile placed at an absolute spot on the 390 x 844 canvas. */
@Composable
fun Tile(
    x: Int, y: Int, w: Int, h: Int, bg: Color,
    border: Int = 0, borderColor: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val night = LocalNight.current
    val accent = nightAccent(bg)
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(if (pressed) 0.94f else 1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium), label = "press")
    // tiles assemble in from the top of the screen down, a few milliseconds apart
    val page = LocalPage.current
    val stagger = (y * 0.42f + x * 0.22f) / 440f
    val appear = remember { Animatable(if (page != null) 1f else 0f) }
    if (page == null) LaunchedEffect(Unit) {
        delay((y * 0.42f + x * 0.22f).toLong())
        appear.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow))
    }
    var bounds by remember { mutableStateOf<android.graphics.Rect?>(null) }
    val lift = 28.u()
    var m = Modifier.offset(x.u(), y.u()).size(w.u(), h.u())
        .onGloballyPositioned { c ->
            val b = c.boundsInWindow()
            bounds = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
        }
        .drawWithContent {
            drawContent()
            // the frame arrives first, then the tile fills it
            val a = if (page != null) (page() * 1.6f - stagger * 0.6f).coerceIn(0f, 1f) else appear.value
            if (a < 0.98f) drawRect(C.Paper.copy(alpha = (1f - a) * 0.8f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f * density))
        }
        .graphicsLayer {
            // on the pages the squares follow your finger, each a little behind the one before
            val a = if (page != null) (page() * 1.6f - stagger * 0.6f).coerceIn(0f, 1f) else appear.value
            alpha = a.coerceIn(0f, 1f)
            translationY = (1f - a) * lift.toPx()
            scaleX = press * (0.82f + 0.18f * a)
            scaleY = press * (0.82f + 0.18f * a)
        }
        .clipToBounds()
        .background(if (night) Color.Black else bg)
    val borderW = if (border > 0) border else if (night) 2 else 0
    if (borderW > 0) m = m.border(borderW.u(), if (border > 0) borderColor else accent)
    if (onClick != null || onLongClick != null || onDoubleClick != null) {
        m = m.pointerInput(onClick, onLongClick, onDoubleClick) {
            detectTapGestures(
                onPress = { pressed = true; tryAwaitRelease(); pressed = false },
                onLongPress = if (onLongClick == null) null else { _ ->
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    onLongClick()
                },
                onDoubleTap = if (onDoubleClick == null) null else { _ -> onDoubleClick() },
                onTap = { Ui.tapped(bounds); Motion.tapped(bounds, bg); onClick?.invoke() },
            )
        }
    }
    CompositionLocalProvider(LocalAccent provides accent) {
        Box(m) { content() }
    }
}

/** Absolute positioning inside a tile, from whichever edges you give. */
@Composable
fun BoxScope.Abs(l: Int? = null, t: Int? = null, r: Int? = null, b: Int? = null, content: @Composable () -> Unit) {
    val align = when {
        r != null && b != null -> Alignment.BottomEnd
        l != null && b != null -> Alignment.BottomStart
        r != null -> Alignment.TopEnd
        b != null -> Alignment.BottomStart
        else -> Alignment.TopStart
    }
    // padding can't be negative (Compose throws), so a negative nudge becomes an offset instead
    val L = l ?: 0; val T = t ?: 0; val R = r ?: 0; val B = b ?: 0
    Box(
        Modifier.align(align)
            .padding(start = maxOf(L, 0).u(), top = maxOf(T, 0).u(), end = maxOf(R, 0).u(), bottom = maxOf(B, 0).u())
            .offset(x = (minOf(L, 0) - minOf(R, 0)).u(), y = (minOf(T, 0) - minOf(B, 0)).u()),
    ) { content() }
}

@Composable
fun Txt(
    text: String, font: FontFamily, size: Int, color: Color,
    spacing: Float = 0f, lh: Float = 1f, outline: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (font == FAnton) {
        // Anton carries a lot of air above its letters, and some phones (HyperOS) ignore a line height that
        // would trim it: titles then sit a fifth too low, on top of the text under them. So place it by its
        // baseline ourselves, exactly where the design has it, on every phone.
        val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.us().toPx() }
        BasicText(
            text = text,
            modifier = modifier.layout { m, c ->
                val p = m.measure(c.copy(minHeight = 0, maxHeight = Constraints.Infinity))
                val base = p[androidx.compose.ui.layout.FirstBaseline]
                val want = px * (lh / 2f + 0.4236f)
                val y = if (base == androidx.compose.ui.layout.AlignmentLine.Unspecified) 0 else (want - base).toInt()
                layout(p.width, (px * lh).toInt()) { p.place(0, y) }
            },
            style = TextStyle(
                fontFamily = font, fontSize = size.us(), color = nightText(color), letterSpacing = spacing.em,
                drawStyle = if (outline) Stroke(width = 5f) else null,
            ),
            maxLines = 1,
            softWrap = false,
        )
        return
    }
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            fontFamily = font,
            fontSize = size.us(),
            color = nightText(color),
            letterSpacing = spacing.em,
            lineHeight = size.us() * lh,
            // centre the glyphs in the line box like CSS does (Anton is much taller than its line height)
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            drawStyle = if (outline) Stroke(width = 5f) else null,
        ),
        maxLines = 1,
        softWrap = false,
    )
}

/** Swaps width and height so rotated text takes the space it really uses. */
fun Modifier.vertical(): Modifier = layout { measurable, _ ->
    val p = measurable.measure(Constraints())
    layout(p.height, p.width) {
        p.place(-(p.width / 2 - p.height / 2), -(p.height / 2 - p.width / 2))
    }
}

/** Vertical text, reading top to bottom (like CSS writing-mode: vertical-rl). */
@Composable
fun VTxt(text: String, font: FontFamily, size: Int, color: Color, spacing: Float = 0f, lh: Float = 1f) {
    Txt(text, font, size, color, spacing, lh, modifier = Modifier.vertical().rotate(90f))
}

@Composable
fun Barcode(w: Int, h: Int, color: Color) {
    if (LocalSleep.current) return
    val pat = intArrayOf(3, 1, 4, 1, 2, 1, 3, 1, 4, 2, 1, 3, 1, 2, 4, 1, 3, 2, 1, 4)
    Canvas(Modifier.size(w.u(), h.u())) {
        val unit = size.width / w
        var x = 0f
        var i = 0
        while (x < size.width) {
            val bw = (pat[i % pat.size] * unit).coerceAtMost(size.width - x)
            drawRect(color, Offset(x, 0f), Size(bw, size.height))
            x += bw + (1 + pat[(i + 5) % pat.size] % 3) * unit * 1.2f
            i++
        }
    }
}

@Composable
fun Stripes(w: Int, h: Int, a: Color, b: Color, period: Int = 8) {
    if (LocalSleep.current) return
    val night = LocalNight.current
    val ca = if (night) Color.Black else a
    val cb = if (night) LocalAccent.current else b
    Canvas(Modifier.size(w.u(), h.u()).clipToBounds()) {
        drawRect(ca)
        val p = period * size.width / w
        var k = -size.height
        while (k < size.width) {
            drawLine(cb, Offset(k, size.height), Offset(k + size.height, 0f), strokeWidth = p * 0.7f)
            k += p * 1.4f
        }
    }
}

/** Fallback for the render tile until a real Everyday is found. */
@Composable
fun Blob(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = size.minDimension * 0.32f
        val c = Offset(size.width * 0.5f, size.height * 0.45f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFF6FFC0), C.Lime, Color(0xFF3C7A00)),
                center = Offset(c.x - r * 0.3f, c.y - r * 0.35f),
                radius = r * 1.6f,
            ),
            radius = r,
            center = c,
        )
        drawOval(
            color = C.Cyan,
            topLeft = Offset(c.x - r * 1.25f, c.y - r * 0.3f),
            size = Size(r * 2.5f, r * 0.6f),
            style = Stroke(width = 4f),
        )
    }
}

/**
 * A flat colour block outside a Tile (the hub's cards and headers). By day: the colour, with black ink.
 * At night it goes black with a thin outline in its colour, and its ink becomes that colour, like a Tile.
 */
@Composable
fun Block(
    color: Color,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val night = LocalNight.current
    val accent = nightAccent(color)
    Box(
        modifier.background(if (night) Color.Black else color)
            .then(if (night) Modifier.border(2.u(), accent) else Modifier),
        contentAlignment = contentAlignment,
    ) {
        CompositionLocalProvider(LocalAccent provides accent) { content() }
    }
}
