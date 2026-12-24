package app.stupidgiant.launcher

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The Maps tile, worked like the gremlin.
 * Tap: Google Maps. Hold still, then let go: Google Maps directions to home.
 * Hold and drag left past the line: Google Maps. Drag right: Organic Maps (offline).
 */
@Composable
fun MapsTile(x: Int, y: Int, w: Int, h: Int, openApp: (AppRef) -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val fx = rememberFx()

    var drag by remember { mutableFloatStateOf(0f) }   // -1 .. 1, how far toward each side
    var home by remember { mutableStateOf(false) }      // held still long enough: letting go goes home
    val side = when { drag <= -1f -> -1; drag >= 1f -> 1; else -> 0 }
    val bg = when {
        side == -1 -> C.Orange
        side == 1 -> C.Lime
        home -> C.Purple
        else -> C.Cyan
    }

    Tile(x, y, w, h, bg) {
        Abs(l = 8, t = 0) { Txt("MAPS", FAnton, 96, C.Ink, -0.01f, 1.05f) }
        Abs(r = 8, t = 4) { Txt("◎", FArchivo, 24, C.Ink) }
        Abs(r = 8, t = 40) { VTxt("地図", FPixel, 13, C.Ink) }
        Abs(l = 10, t = 104) {
            Txt(
                when {
                    side == -1 -> "LET GO → GOOGLE MAPS"
                    side == 1 -> "LET GO → ORGANIC MAPS"
                    home -> "LET GO → HOME"
                    java.time.ZonedDateTime.now().offset.totalSeconds == -6 * 3600 -> "14.0723 N · 87.1921 W"
                    else -> "40.4168 N · 3.7038 W"
                },
                FMono, 8, C.Ink, 0.12f,
            )
        }
        Abs(l = 10, t = 120) { Txt("◀ GOOGLE   HOLD = HOME   ORGANIC ▶", FMono, 7, C.Ink, 0.08f) }
        Abs(l = 10, b = 8) { Stripes(120, 10, bg, C.Ink, 5) }
        Abs(r = 8, b = 0) { Txt("06", FAnton, 40, C.Ink, 0f, 1.1f, outline = true) }
        RadarFx(fx.v)

        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                val reach = size.width * 0.32f
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var dx = 0f
                    var moved = false
                    var last = 0
                    home = false
                    // still for half a second: arm "home"
                    val timer: Job = scope.launch {
                        delay(450)
                        if (!moved) { home = true; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                    }
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        dx = c.position.x - down.position.x
                        if (!moved && abs(dx) > slop) { moved = true; home = false }
                        drag = (dx / reach).coerceIn(-1.2f, 1.2f)
                        val now = when { drag < -1f -> -1; drag > 1f -> 1; else -> 0 }
                        if (now != last && now != 0) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        last = now
                        c.consume()
                    }
                    timer.cancel()
                    val result = drag
                    val goHome = home && !moved
                    drag = 0f
                    home = false
                    when {
                        result <= -1f -> openApp(Config.MAPS)
                        result >= 1f -> openApp(Config.OMAPS)
                        goHome -> fx.play(1300) { directionsHome(ctx) }
                        !moved -> openApp(Config.MAPS)
                    }
                }
            },
        )
    }
}

/** Google Maps, directions on public transport to Config.HOME_ADDRESS. */
fun directionsHome(ctx: android.content.Context) {
    val to = Uri.encode(Config.HOME_ADDRESS)
    val maps = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$to&travelmode=transit"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try { ctx.startActivity(Intent(maps).setPackage("com.google.android.apps.maps")) }
    catch (_: Exception) { try { ctx.startActivity(maps) } catch (_: Exception) {} }
}
