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
    // looked up again each minute you're on the launcher, so landing somewhere is enough
    val now by rememberNow()
    val place = remember(now) { homeHere(ctx) }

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
                    home -> "LET GO → ${place.name}"
                    else -> "%s · %.4f N · %.4f W".format(java.util.Locale.US, place.name, place.lat, -place.lon)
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

/**
 * The home for where you are now: the nearest one if the phone knows its position (from the last few
 * hours), else the country of the mobile network, else the clock's time zone.
 */
fun homeHere(ctx: android.content.Context): Home {
    if (Place.granted(ctx)) {
        val lm = ctx.getSystemService(android.location.LocationManager::class.java)
        val cutoff = System.currentTimeMillis() - 3 * 3600_000L
        @Suppress("MissingPermission")
        val at = runCatching {
            lm.getProviders(true).mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.filter { it.time > cutoff }.maxByOrNull { it.time }
        }.getOrNull()
        if (at != null) return Config.HOMES.minBy { haversineKm(at.latitude, at.longitude, it.lat, it.lon) }
    }
    val net = runCatching { ctx.getSystemService(android.telephony.TelephonyManager::class.java).networkCountryIso.lowercase() }.getOrNull()
    Config.HOMES.firstOrNull { it.country == net }?.let { return it }
    val hours = java.time.ZonedDateTime.now().offset.totalSeconds / 3600
    return Config.HOMES.minBy { abs(it.lon / 15 - hours) }
}

/** Straight-line distance over the globe. */
internal fun haversineKm(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val dLat = Math.toRadians(bLat - aLat); val dLon = Math.toRadians(bLon - aLon)
    val h = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(aLat)) * Math.cos(Math.toRadians(bLat)) * Math.sin(dLon / 2).let { it * it }
    return 12742.0 * Math.asin(Math.sqrt(h))
}

/** Google Maps directions to the home of the country you're in. */
fun directionsHome(ctx: android.content.Context) {
    val home = homeHere(ctx)
    val to = Uri.encode(home.address)
    val maps = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$to&travelmode=${home.mode}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try { ctx.startActivity(Intent(maps).setPackage("com.google.android.apps.maps")) }
    catch (_: Exception) { try { ctx.startActivity(maps) } catch (_: Exception) {} }
}
