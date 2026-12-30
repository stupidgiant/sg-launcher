package app.stupidgiant.launcher

import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * SG's own status bar, drawn while the launcher is on screen (other apps keep the system one).
 * Tiles in the Home mosaic's colours (outlined at night): the time in 24 h, the date, chats waiting,
 * and Wi-Fi · Bluetooth · battery. Swipe down on the time: notifications. Swipe down on the icons:
 * quick settings. If the phone refuses to hide its own bar, this one steps aside instead of overlapping.
 */
@Composable
fun SgStatusBar(on: Boolean) {
    val view = LocalView.current
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val focused = LocalWindowInfo.current.isWindowFocused

    fun apply() {
        val w = (ctx as? Activity)?.window ?: return
        val c = WindowCompat.getInsetsController(w, view)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.statusBars())
        } else c.show(WindowInsetsCompat.Type.statusBars())
    }
    // HyperOS brings the bar back after other apps, the shade or a rotation: hide it again each time
    LaunchedEffect(on, focused) { apply() }
    DisposableEffect(owner, on) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) apply() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (!on) return
    // HyperOS sometimes keeps its own clock and icons on top whatever we ask. With the accessibility helper
    // on, our bar goes in a window above them, on a solid strip, so they can't show through.
    val svc = LockService.instance
    if (svc != null) {
        val life by owner.lifecycle.currentStateAsState()
        if (life == Lifecycle.State.RESUMED && focused) BarWindow(svc) { BarContent() }
        return
    }
    // the system bar is showing (pulled down for a moment, or the phone won't hide it): don't draw over it
    if (WindowInsets.statusBars.getTop(LocalDensity.current) > 0) return

    BarContent()
}

/** How far the bar reaches in from each side; between them the island is free. */
private const val BAR_LEFT = 146
private const val BAR_RIGHT = 137

/** Hosts [content] in a full-width window above the system's status bar, for as long as it's in the tree. */
@Composable
private fun BarWindow(svc: LockService, content: @Composable () -> Unit) {
    val activity = LocalContext.current as? androidx.activity.ComponentActivity ?: return
    val parent = androidx.compose.runtime.rememberCompositionContext()
    val latest by androidx.compose.runtime.rememberUpdatedState(content)
    val u = LocalU.current
    val density = LocalDensity.current
    val swap = ShadeSwap.on(svc)
    DisposableEffect(svc, u, swap) {
        val wm = svc.getSystemService(android.view.WindowManager::class.java)
        val v = androidx.compose.ui.platform.ComposeView(svc).apply {
            setViewTreeLifecycleOwner(activity)
            setViewTreeSavedStateRegistryOwner(activity)
            setParentCompositionContext(parent)
            setContent {
                androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides density) {
                    // a window of its own misses the launcher's sleep filter: it gets it here
                    Box(Modifier.fillMaxSize().asleep(LocalSleep.current)) {
                        // solid behind the two ends, see-through in the middle for the island
                        val bg = if (LocalNight.current) Color.Black else C.Ink
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.width(BAR_LEFT.u()).fillMaxHeight().background(bg))
                            Box(Modifier.weight(1f))
                            Box(Modifier.width(BAR_RIGHT.u()).fillMaxHeight().background(bg))
                        }
                        latest()
                    }
                }
            }
        }
        val lp = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT, (38 * u * density.density).toInt(),
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                // swipes belong to the strip that opens the SG panels; without it, the tiles take them
                (if (swap) android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else 0),
            android.graphics.PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = android.view.Gravity.TOP
            layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        val up = runCatching { wm.addView(v, lp) }.isSuccess
        onDispose { if (up) runCatching { wm.removeViewImmediate(v) }; v.disposeComposition() }
    }
}

/** What the bar shows, in the launcher's own units, wherever it's hosted. */
@Composable
internal fun BarContent() {
    val view = LocalView.current
    val ctx = LocalContext.current
    val now by rememberNow()
    val battery by rememberBattery()
    val waiting by SignalListener.waiting.collectAsState()
    val net by rememberNet()
    val y = 7
    val h = 28
    // the SG panels, unless they're switched off (SHADE tile): then the phone's own
    fun messages() { if (ShadeSwap.on(ctx)) PanelWindow.show(ctx, true) else Shade.open(ctx) }
    fun settings() { if (ShadeSwap.on(ctx)) PanelWindow.show(ctx, false) else Shade.quick(ctx) }

    // CLOCK: lime slab with a slanted end; the seconds run along the bottom as a tape
    Slab(C.Lime, 6, y, 84, h, right = 12, onPull = { messages() }) {
        Abs(l = 6, t = 2) { VTxt("時刻", FPixel, 10, C.Ink) }
        Abs(l = 21, t = 1) { Txt(now.format(DateTimeFormatter.ofPattern("HH:mm")), FAnton, 20, C.Ink, 0.02f, 1.1f) }
        SecondsTape(Modifier.align(Alignment.BottomStart))
    }
    // Next to it: the date, or the chats waiting for you. The middle of the bar stays empty on purpose,
    // that's where the camera and HyperOS's island (music, timers, calls) are.
    // A timer takes turns with the chats, every four seconds.
    val tnow = rememberTimerNow()
    val timer = Timers.live(tnow).firstOrNull()
    if (timer != null && (waiting == 0 || timer.ringing(tnow) || tnow / 4000 % 2 == 0L)) Slab(if (timer.ringing(tnow)) C.Red else C.Orange, 81, y, 66, h, left = 12, right = 12, onPull = { messages() }) {
        val left = timer.left(tnow)
        Abs(l = 13, t = 4) { Txt("計時", FPixel, 10, C.Ink) }
        Abs(l = 12, b = 4) { Txt("TIMER", FMono, 5, C.Ink, 0.02f) }
        Abs(r = 10, t = 4) { Txt(if (timer.ringing(tnow)) "UP!" else if (left >= 3600) "%dH%02d".format(left / 3600, left % 3600 / 60) else Timers.clock(left), FAnton, 14, C.Ink, 0f, 1.1f) }
    } else if (waiting > 0) Slab(C.Magenta, 81, y, 66, h, left = 12, right = 12, onPull = { messages() }) {
        Abs(l = 13, t = 4) { Txt("未読", FPixel, 11, C.Ink) }
        Abs(l = 12, b = 4) { Txt("WAITING", FMono, 5, C.Ink, 0.02f) }
        Abs(r = 12, t = 2) { Txt(if (waiting > 9) "9+" else "$waiting", FAnton, if (waiting > 9) 16 else 20, C.Ink, 0f, 1.1f) }
    } else Slab(C.Paper, 81, y, 66, h, left = 12, right = 12, onPull = { messages() }) {
        Abs(l = 13, t = 5) {
            Box(Modifier.size(18.u()).background(ink()), contentAlignment = Alignment.Center) {
                Txt("月火水木金土日"[now.dayOfWeek.value - 1].toString(), FPixel, 14, if (LocalNight.current) Color.Black else C.Paper)
            }
        }
        Abs(l = 34, t = 3) { Txt(now.format(DateTimeFormatter.ofPattern("dd")), FAnton, 15, C.Ink, 0f, 1f) }
        Abs(l = 34, b = 3) { Txt(now.format(DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)).uppercase(), FMono, 6, C.Ink, 0.1f) }
    }

    // LINKS + BATTERY: a dark instrument, so the colour is in the readings and not in a slab
    val low = battery <= 15
    val lit = if (low) C.Red else if (LocalNight.current) Hush else C.Cyan
    Slab(C.Ink, 254, y, 130, h, left = 12, edge = lit, onPull = { settings() }) {
        Row(Modifier.fillMaxSize().padding(start = 17.u(), end = 7.u()), verticalAlignment = Alignment.CenterVertically) {
            WifiIcon(net.wifi, net.level, lit)
            Box(Modifier.width(7.u()))
            BluetoothIcon(net.bt, net.btAudio, lit)
            if (!net.wifi && net.mobile) { Box(Modifier.width(6.u())); Txt("MOB", FMono, 7, lit, 0.04f) }
            Box(Modifier.weight(1f))
            Cells(battery, lit, if (!net.wifi && net.mobile) 26 else 38)
            Box(Modifier.width(5.u()))
            Txt("$battery", FAnton, 17, lit, 0f, 1.1f)
        }
    }
}

/** The bar's one quiet grey at night. */
private val Hush = Color(0xFF9C9C95)

/** A bar label with slanted ends, in the launcher's units, so neighbours lock into each other. */
@Composable
private fun Slab(
    color: Color, x: Int, y: Int, w: Int, h: Int, left: Int = 0, right: Int = 0, edge: Color? = null,
    onPull: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val night = LocalNight.current
    // at night only what needs you keeps a colour: chats waiting, a low battery
    val accent = edge ?: if (!night) nightAccent(color) else if (color == C.Magenta) Color(0xFFC2327A) else Hush
    val shape = remember(w, left, right) {
        androidx.compose.foundation.shape.GenericShape { s, _ ->
            val k = s.width / w
            moveTo(left * k, 0f); lineTo(s.width, 0f); lineTo(s.width - right * k, s.height); lineTo(0f, s.height); close()
        }
    }
    val line = if (night || edge != null) Modifier.border(1.5f.u(), accent, shape) else Modifier
    Box(
        Modifier.offset(x.u(), y.u()).size(w.u(), h.u()).clip(shape).background(if (night) Color.Black else color).then(line).pullDown(onPull),
    ) { androidx.compose.runtime.CompositionLocalProvider(LocalAccent provides accent) { content() } }
}

/** Sixty ticks along the clock, filling up through the minute. Rests while the screen sleeps. */
@Composable
private fun SecondsTape(modifier: Modifier) {
    val sleep = LocalSleep.current
    val owner = LocalLifecycleOwner.current
    var sec by remember { androidx.compose.runtime.mutableIntStateOf(java.time.LocalTime.now().second) }
    LaunchedEffect(owner, sleep) {
        if (!sleep) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { sec = java.time.LocalTime.now().second; kotlinx.coroutines.delay(1000L - System.currentTimeMillis() % 1000L) }
        }
    }
    if (sleep) return
    val c = ink()
    Canvas(modifier.fillMaxWidth().height(4.u())) {
        val step = size.width / 60f
        for (i in 0 until 60) {
            val on = i <= sec
            drawRect(if (on) c else c.copy(alpha = 0.25f), Offset(i * step, if (on) 0f else size.height * 0.5f), Size(step * 0.55f, size.height))
        }
    }
}

/** Battery as ten slanted cells. */
@Composable
private fun Cells(battery: Int, c: Color, wide: Int) {
    Canvas(Modifier.size(wide.u(), 11.u())) {
        val step = size.width / 10f
        val lean = step * 0.7f
        for (i in 0 until 10) {
            val x = i * step
            val p = Path().apply {
                moveTo(x + lean, 0f); lineTo(x + lean + step * 0.55f, 0f); lineTo(x + step * 0.55f, size.height); lineTo(x, size.height); close()
            }
            drawPath(p, if (battery > i * 10) c else c.copy(alpha = 0.22f))
        }
    }
}

/** A downward swipe (or a tap) on this tile runs [action]. */
private fun Modifier.pullDown(action: () -> Unit): Modifier = this.pointerInput(Unit) {
    awaitEachGesture {
        val d = awaitFirstDown()
        var fired = false
        var moved = 0f
        while (true) {
            val e = awaitPointerEvent()
            val c = e.changes.firstOrNull { it.id == d.id } ?: break
            if (!c.pressed) break
            moved = c.position.y - d.position.y
            if (!fired && moved > 18.dp.toPx()) { fired = true; action() }
            c.consume()
        }
        if (!fired && kotlin.math.abs(moved) < 10.dp.toPx()) action()
    }
}
private val Int.dp get() = androidx.compose.ui.unit.Dp(this.toFloat())

@Composable
private fun WifiIcon(on: Boolean, level: Int, c: Color) {
    Canvas(Modifier.size(16.u(), 13.u())) {
        val cx = size.width / 2; val by = size.height
        val sw = size.width * 0.11f
        for (i in 1..3) {
            val r = size.height * (0.32f * i)
            val lit = on && level >= i
            drawArc(
                if (lit) c else c.copy(alpha = 0.25f), 225f, 90f, false,
                Offset(cx - r, by - r), Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round),
            )
        }
        drawCircle(if (on) c else c.copy(alpha = 0.25f), sw * 0.9f, Offset(cx, by - sw))
        if (!on) drawLine(c, Offset(size.width * 0.15f, size.height * 0.15f), Offset(size.width * 0.85f, size.height * 0.95f), sw)
    }
}

@Composable
private fun BluetoothIcon(on: Boolean, connected: Boolean, c: Color) {
    Canvas(Modifier.size(10.u(), 14.u())) {
        val w = size.width; val h = size.height
        val p = Path().apply {
            moveTo(w * 0.1f, h * 0.28f); lineTo(w * 0.85f, h * 0.72f); lineTo(w * 0.5f, h * 0.95f)
            lineTo(w * 0.5f, h * 0.05f); lineTo(w * 0.85f, h * 0.28f); lineTo(w * 0.1f, h * 0.72f)
        }
        drawPath(p, if (on) c else c.copy(alpha = 0.25f), style = Stroke(w * 0.14f, cap = StrokeCap.Round))
        if (connected) drawCircle(c, w * 0.12f, Offset(w * 1.05f, h * 0.5f))
    }
}

data class Net(val wifi: Boolean = false, val level: Int = 0, val mobile: Boolean = false, val bt: Boolean = false, val btAudio: Boolean = false)

/** Wi-Fi (and how strong), mobile data, Bluetooth on, Bluetooth audio connected. Live while SG is open. */
@Composable
private fun rememberNet(): State<Net> {
    val ctx = LocalContext.current
    val state = remember { mutableStateOf(Net()) }
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val am = ctx.getSystemService(AudioManager::class.java)
        fun bt(): Pair<Boolean, Boolean> {
            val on = runCatching { ctx.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true }.getOrDefault(false)
            val audio = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
            }
            return on to audio
        }
        fun caps(nc: NetworkCapabilities?) {
            val wifi = nc?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val dbm = nc?.signalStrength ?: Int.MIN_VALUE
            val level = when { !wifi -> 0; dbm == Int.MIN_VALUE -> 3; dbm >= -60 -> 3; dbm >= -72 -> 2; else -> 1 }
            val (b, a) = bt()
            state.value = state.value.copy(wifi = wifi, level = level, mobile = nc?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true, bt = b, btAudio = a)
        }
        caps(cm.getNetworkCapabilities(cm.activeNetwork))
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: Network, nc: NetworkCapabilities) = caps(nc)
            override fun onLost(n: Network) = caps(null)
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
        val rx = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { val (b, a) = bt(); state.value = state.value.copy(bt = b, btAudio = a) }
        }
        ContextCompat.registerReceiver(
            ctx, rx,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY); addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") },
            ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { runCatching { cm.unregisterNetworkCallback(cb) }; runCatching { ctx.unregisterReceiver(rx) } }
    }
    return state
}
