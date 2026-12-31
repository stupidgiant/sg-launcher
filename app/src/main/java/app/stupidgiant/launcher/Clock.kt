package app.stupidgiant.launcher

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val MADRID = ZoneId.of("Europe/Madrid")
private val HONDURAS = ZoneId.of("America/Tegucigalpa")
private val MELBOURNE = ZoneId.of("Australia/Melbourne")

private fun code(z: ZoneId) = when (z.id) {
    "Europe/Madrid" -> "MAD"; "America/Tegucigalpa" -> "TGU"; "Australia/Melbourne" -> "MEL"
    "Europe/Paris" -> "PAR"; "Asia/Tokyo" -> "TYO"; "Europe/London" -> "LON"
    else -> z.id.substringAfterLast('/').take(3).uppercase()
}

private fun city(z: ZoneId) = when (z.id) {
    "Europe/Madrid" -> "MADRID"; "America/Tegucigalpa" -> "HONDURAS"; "Australia/Melbourne" -> "MELBOURNE"
    else -> z.id.substringAfterLast('/').replace('_', ' ').uppercase()
}

private fun utc(t: ZonedDateTime): String {
    val s = t.offset.totalSeconds
    val h = s / 3600; val m = Math.abs(s % 3600) / 60
    return "UTC" + (if (s >= 0) "+" else "−") + "%02d".format(Math.abs(h)) + (if (m > 0) ":%02d".format(m) else "")
}

/**
 * The clock module.
 * Tap: 12-hour for a few seconds. Hold: the other home (Honduras from Madrid, Madrid from Honduras).
 * Double-tap: lock. Melbourne always sits in the corner.
 */
@Composable
fun ClockModule(now: LocalDateTime, date: String) {
    val ctx = LocalContext.current
    val night = LocalNight.current
    val sleep = LocalSleep.current

    // 0 = 24h here, 1 = 12h here, 2 = the other home
    var mode by remember { mutableIntStateOf(0) }
    var bump by remember { mutableIntStateOf(0) }
    LaunchedEffect(mode, bump) {
        if (mode != 0) { delay(if (mode == 1) 5_000L else 7_000L); mode = 0 }
    }

    // the forecast: the saved one at once, a fresh one every half hour (nothing happens offline)
    LaunchedEffect(now.hour, now.minute / 30) { Weather.restore(ctx); Weather.refresh(ctx); Bank.sync(ctx) }

    val here = ZoneId.systemDefault()
    val hereNow = now.atZone(here)
    val inHonduras = here.id == HONDURAS.id || hereNow.offset.totalSeconds == -6 * 3600
    val other = if (inHonduras) MADRID else HONDURAS
    val zone = if (mode == 2) other else here
    val t = hereNow.withZoneSameInstant(zone)
    val mel = hereNow.withZoneSameInstant(MELBOURNE)

    val peek = mode == 2
    val bg = if (peek) C.Ink else C.Lime
    val fg = if (peek) C.Lime else C.Ink
    val digits = if (mode == 1) t.format(DateTimeFormatter.ofPattern("hh:mm")) else t.format(DateTimeFormatter.ofPattern("HH:mm"))
    val ampm = t.format(DateTimeFormatter.ofPattern("a", Locale.ENGLISH)).uppercase()

    Tile(
        6, 40, 378, 150, bg,
        onClick = { mode = if (mode == 0) 1 else 0; bump++ },
        onLongClick = { mode = 2; bump++ },
        onDoubleClick = { LockService.lock(ctx) },
    ) {
        // big digits roll like a split-flap when the view changes
        Abs(l = 8, t = 2) {
            AnimatedContent(
                targetState = mode to digits,
                transitionSpec = {
                    (slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(220))) togetherWith
                        (slideOutVertically(tween(260)) { -it / 2 } + fadeOut(tween(160)))
                },
                label = "digits",
            ) { (_, d) -> Digits(d, fg, sleep) }
        }

        // where this time is
        Abs(r = 10, t = 8) { Txt("[ ${code(zone)} ]", FPixel, 15, fg) }
        Abs(r = 10, t = 30) { Txt(utc(t), FMono, 8, fg, 0.12f) }
        Abs(r = 10, t = 44) {
            Txt(
                when (mode) { 1 -> ampm; 2 -> city(zone); else -> "24H" },
                if (mode == 1) FAnton else FArchivo, if (mode == 1) 26 else 12, fg, 0.04f, 1.1f,
            )
        }

        val tnow = rememberTimerNow()
        val timer = Timers.live(tnow).firstOrNull()
        if (timer != null) TimerPlate(timer, tnow) else {
            // Melbourne, unless a timer needs the spot: a small black plate in the corner
            Box(
                Modifier.offset(266.u(), 76.u()).size(104.u(), 40.u())
                    .background(if (night) Color.Black else C.Ink)
                    .let { if (night) it.border(1.u(), LocalAccent.current) else it },
            ) {
                val plate = if (night) LocalAccent.current else C.Lime
                val daytime = mel.hour in 7..19
                Abs(l = 6, t = 4) { Txt("MEL", FMono, 7, plate, 0.14f) }
                Abs(l = 6, b = 4) { Txt(if (daytime) "● DAY" else "○ NIGHT", FMono, 6, plate, 0.1f) }
                Abs(r = 6, t = 2) { Txt(mel.format(DateTimeFormatter.ofPattern("HH:mm")), FAnton, 26, plate, 0f, 1.1f) }
            }
        }

        // the bottom rail: date, then the day as 24 cells (filled = hours gone)
        Abs(l = 10, b = 8) { Txt(if (peek) t.format(DateTimeFormatter.ofPattern("EEE dd.MM", Locale.ENGLISH)).uppercase() + " · ${city(zone)}" else date, FMono, 9, fg, 0.1f) }
        DayBar(t.hour, t.minute, fg)
        if (!peek) WeatherRail(t.hour, fg)

        // a hazard notch on the left edge, Marathon style
        if (!sleep) Abs(l = 0, t = 0) { Stripes(6, 150, bg, fg, 6) }
    }
}

/** The timer that ends first. Tap = one more minute, hold = stop; once it rings, any tap stops it. */
@Composable
private fun TimerPlate(t: Timers.T, now: Long) {
    val ctx = LocalContext.current
    val night = LocalNight.current
    val up = t.ringing(now)
    val flash = up && now / 1000 % 2 == 0L
    val col = if (up) C.Red else if (night) LocalAccent.current else C.Lime
    val back = if (flash) col else if (night) Color.Black else C.Ink
    val text = if (flash) Color.Black else col
    Box(
        Modifier.offset(244.u(), 76.u()).size(126.u(), 40.u()).background(back)
            .let { if (night || up) it.border(1.u(), col) else it }
            .pointerInput(t.id, up) {
                detectTapGestures(onTap = { if (up) Timers.stop(ctx, t.id) else Timers.plus(ctx, t.id) }, onLongPress = { Timers.stop(ctx, t.id) })
            },
    ) {
        val left = Timers.clock(t.left(now))
        Abs(l = 6, t = 4) { Txt(t.name.uppercase().take(9).ifEmpty { "TIMER" }, FMono, 7, text, 0.06f) }
        Abs(l = 6, b = 5) { Txt(if (up) "TAP = STOP" else "+1 · HOLD=STOP", FMono, 6, text, 0.02f) }
        Abs(r = 6, t = if (left.length > 5) 7 else 2) { Txt(if (up) "UP!" else left, FAnton, if (left.length > 5) 19 else 26, text, 0f, 1.1f) }
    }
}

@Composable
private fun Digits(d: String, color: Color, sleep: Boolean) {
    // the colon breathes once a second while Home is on screen (not in sleep mode)
    val owner = LocalLifecycleOwner.current
    var on by remember { mutableStateOf(true) }
    LaunchedEffect(owner, sleep) {
        on = true
        if (!sleep) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { delay(1000 - System.currentTimeMillis() % 1000); on = !on }
        }
    }
    val colon by animateFloatAsState(if (on) 1f else 0.2f, tween(260), label = "colon")
    Row {
        Txt(d.take(2), FAnton, 104, color, -0.016f, 1.05f)
        Txt(":", FAnton, 104, color, -0.016f, 1.05f, modifier = Modifier.graphicsLayer { alpha = colon })
        Txt(d.drop(3), FAnton, 104, color, -0.016f, 1.05f)
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.DayBar(hour: Int, minute: Int, color: Color) {
    val c = if (LocalNight.current) LocalAccent.current else color
    Canvas(Modifier.offset(214.u(), 128.u()).size(156.u(), 12.u())) {
        val n = 24
        val gap = 2f * size.width / 156f
        val w = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val x = i * (w + gap)
            when {
                i < hour -> drawRect(c, Offset(x, 0f), Size(w, size.height))
                i == hour -> {
                    drawRect(c, Offset(x, 0f), Size(w, size.height), style = Stroke(1.2f))
                    val f = minute / 60f
                    drawRect(c, Offset(x, size.height * (1 - f)), Size(w, size.height * f))
                }
                else -> drawRect(c.copy(alpha = 0.35f), Offset(x, size.height - 2f), Size(w, 2f))
            }
        }
    }
}
