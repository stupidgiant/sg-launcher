package app.stupidgiant.launcher

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sin

/**
 * A little tile creature. Tap: it blinks and wiggles.
 * Press, hold and drag left past the line: Claude. Drag right: ChatGPT.
 */
@Composable
fun Gremlin(x: Int, y: Int, w: Int, h: Int) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val night = LocalNight.current
    val scale = LocalU.current
    val accent = LocalAccent.current

    var drag by remember { mutableFloatStateOf(0f) }   // -1 .. 1, how far toward each side
    var held by remember { mutableStateOf(false) }
    var blink by remember { mutableStateOf(false) }
    val wiggle = remember { Animatable(0f) }
    val lean by animateFloatAsState(drag, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), label = "lean")
    val squash by animateFloatAsState(if (held) 0.9f else 1f, spring(dampingRatio = 0.4f), label = "squash")

    // idle blink every few seconds
    LaunchedEffect(Unit) {
        while (true) {
            delay(3200L + (Math.random() * 2500).toLong())
            blink = true; delay(120); blink = false
        }
    }

    val side = when { drag <= -1f -> -1; drag >= 1f -> 1; else -> 0 }
    val bg = when (side) { -1 -> C.Orange; 1 -> C.Cyan; else -> C.Magenta }

    Tile(x, y, w, h, bg) {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                val reach = size.width * 0.32f
                awaitEachGesture {
                    val down = awaitFirstDown()
                    held = true
                    var dx = 0f
                    var last = 0
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        dx = c.position.x - down.position.x
                        drag = (dx / reach).coerceIn(-1.2f, 1.2f)
                        val now = when { drag < -1f -> -1; drag > 1f -> 1; else -> 0 }
                        if (now != last && now != 0) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        last = now
                        c.consume()
                    }
                    held = false
                    val result = drag
                    drag = 0f
                    when {
                        result <= -1f -> openOrStore(ctx, Config.CLAUDE)
                        result >= 1f -> openOrStore(ctx, Config.CHATGPT)
                        abs(dx) < 12f -> scope.launch {
                            blink = true
                            wiggle.snapTo(0f)
                            wiggle.animateTo(1f, tween(520))
                            blink = false
                        }
                    }
                }
            },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val ink = if (night) accent else C.Ink
                val cx = size.width / 2 + lean * size.width * 0.08f
                val cy = size.height * 0.5f
                val bw = size.width * 0.49f
                val bh = bw * 0.94f * squash
                val shake = sin(wiggle.value * Math.PI * 6).toFloat() * (1f - wiggle.value) * 12f
                rotate((lean * 8f + shake).coerceIn(-10f,10f), Offset(cx, cy)) {
                    // ears
                    for (s in listOf(-1f, 1f)) {
                        val p = Path().apply {
                            moveTo(cx + s * bw * 0.18f, cy - bh * 0.42f)
                            lineTo(cx + s * bw * 0.62f, cy - bh * 0.95f)
                            lineTo(cx + s * bw * 0.46f, cy - bh * 0.2f)
                            close()
                        }
                        drawPath(p, ink)
                    }
                    // body
                    drawRoundRect(ink, Offset(cx - bw / 2, cy - bh / 2), Size(bw, bh), CornerRadius(bw * 0.28f))
                    // eyes look the way you drag
                    val eyeY = cy - bh * 0.1f
                    for (s in listOf(-1f, 1f)) {
                        val ex = cx + s * bw * 0.2f
                        if (blink) {
                            drawLine(C.Lime, Offset(ex - bw * 0.09f, eyeY), Offset(ex + bw * 0.09f, eyeY), strokeWidth = 4f * scale)
                        } else {
                            drawCircle(C.Paper, bw * 0.11f, Offset(ex, eyeY))
                            drawCircle(C.Ink, bw * 0.05f, Offset(ex + lean * bw * 0.05f, eyeY + bw * 0.01f))
                        }
                    }
                    // grin with teeth
                    val my = cy + bh * 0.2f
                    val mw = bw * (0.44f + abs(lean) * 0.12f)
                    drawRect(if (night) C.Ink else C.Lime, Offset(cx - mw / 2, my), Size(mw, bh * 0.12f))
                    var tx = cx - mw / 2
                    val tw = mw / 6
                    while (tx < cx + mw / 2 - 1) {
                        drawLine(ink, Offset(tx, my), Offset(tx, my + bh * 0.12f), strokeWidth = 2f * scale)
                        tx += tw
                    }
                    // feet
                    drawRect(ink, Offset(cx - bw * 0.3f, cy + bh / 2 - 2), Size(bw * 0.16f, bh * 0.12f))
                    drawRect(ink, Offset(cx + bw * 0.14f, cy + bh / 2 - 2), Size(bw * 0.16f, bh * 0.12f))
                }
                // the two "doors" it walks toward
                val gy = size.height * 0.12f
                drawRect(ink, Offset(0f, gy), Size(4f * scale, size.height * 0.76f))
                drawRect(ink, Offset(size.width - 4f * scale, gy), Size(4f * scale, size.height * 0.76f))
            }
            Abs(l = 8, t = 6) { Txt("グレムリン", FPixel, 12, C.Ink) }
            Abs(r = 8, t = 6) { Txt("05", FAnton, 22, C.Ink, 0f, 1.1f) }
            // the tile is too narrow for both names side by side: each runs up its own door
            Abs(l = 8, b = 10) { VTxt("CLAUDE", FArchivo, 11, C.Ink, 0.06f) }
            Abs(r = 8, b = 10) { VTxt("CHATGPT", FArchivo, 11, C.Ink, 0.06f) }
            if (held && side == 0) Abs(l = 8, t = 24) { Txt("HOLD · DRAG", FMono, 8, C.Ink, 0.12f) }
            if (side == -1) Abs(l = 8, t = 24) { Txt("LET GO → CLAUDE", FMono, 8, C.Ink, 0.12f) }
            if (side == 1) Abs(l = 8, t = 24) { Txt("LET GO → CHATGPT", FMono, 8, C.Ink, 0.12f) }
        }
    }
}
