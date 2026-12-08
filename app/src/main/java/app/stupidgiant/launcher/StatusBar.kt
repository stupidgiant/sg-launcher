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
    // the system bar is showing (pulled down for a moment, or the phone won't hide it): don't draw over it
    if (WindowInsets.statusBars.getTop(LocalDensity.current) > 0) return

    val now by rememberNow()
    val battery by rememberBattery()
    val waiting by SignalListener.waiting.collectAsState()
    val net by rememberNet()
    val y = 9
    val h = 24

    Block(C.Lime, Modifier.offset(6.u(), y.u()).size(62.u(), h.u()).pullDown { Shade.open(ctx) }, contentAlignment = Alignment.Center) {
        Txt(now.format(DateTimeFormatter.ofPattern("HH:mm")), FAnton, 17, C.Ink, 0.02f, 1.1f)
    }
    Block(C.Paper, Modifier.offset(71.u(), y.u()).size(64.u(), h.u()).pullDown { Shade.open(ctx) }, contentAlignment = Alignment.Center) {
        Txt(now.format(DateTimeFormatter.ofPattern("EEE dd", Locale.ENGLISH)).uppercase(), FMono, 9, C.Ink, 0.1f)
    }
    // keep clear of the camera hole: find where it sits in the launcher's own units
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.size(1.u()).onGloballyPositioned { origin = it.positionInWindow() })
    val unitPx = with(LocalDensity.current) { 1.u().toPx() }
    val holes = view.rootWindowInsets?.displayCutout?.boundingRects.orEmpty()
        .filter { (it.top - origin.y) / unitPx < y + h }
        .map { ((it.left - origin.x) / unitPx) to ((it.right - origin.x) / unitPx) }
    fun clear(x: Int, w: Int) = holes.none { (l, r) -> l < x + w + 3 && r > x - 3 }

    if (waiting > 0) {
        // the full tile after the date if the hole leaves room, else a short one just past the hole
        val spots = listOf(138) + holes.map { (_, r) -> kotlin.math.ceil(r).toInt() + 4 }
        val place = spots.firstNotNullOfOrNull { x ->
            val room = 252 - x
            when {
                room >= 88 && clear(x, 88) -> x to 88
                room >= 40 && clear(x, 40) -> x to 40
                else -> null
            }
        }
        if (place != null) {
            val (x, w) = place
            Block(C.Magenta, Modifier.offset(x.u(), y.u()).size(w.u(), h.u()).pullDown { Shade.open(ctx) }, contentAlignment = Alignment.Center) {
                Txt(if (w >= 88) "● $waiting WAITING" else "● $waiting", FMono, 9, C.Ink, 0.06f)
            }
        }
    }
    Block(if (battery <= 15) C.Red else C.Cyan, Modifier.offset(256.u(), y.u()).size(128.u(), h.u()).pullDown { Shade.quick(ctx) }) {
        val inkC = ink()
        Row(Modifier.fillMaxSize().padding(horizontal = 8.u()), verticalAlignment = Alignment.CenterVertically) {
            WifiIcon(net.wifi, net.level, inkC)
            Box(Modifier.width(6.u()))
            BluetoothIcon(net.bt, net.btAudio, inkC)
            Box(Modifier.width(6.u()))
            if (!net.wifi && net.mobile) { Txt("MOB", FMono, 8, C.Ink, 0.04f); Box(Modifier.width(5.u())) }
            Box(Modifier.weight(1f))
            Txt("$battery", FMono, 9, C.Ink, 0.02f)
            Box(Modifier.width(4.u()))
            Box(Modifier.size(20.u(), 10.u()).border(1.u(), inkC)) {
                Box(Modifier.fillMaxWidth(battery.coerceIn(0, 100) / 100f).height(10.u()).background(inkC))
            }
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
