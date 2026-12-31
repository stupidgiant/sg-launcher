package app.stupidgiant.launcher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Works the phone's own settings for you. Android lets no other app join a Wi-Fi network, flip Wi-Fi or
 * silence another app's pop-ups, so the accessibility helper opens the page, presses the one thing
 * asked for and goes back, behind our curtain. When it can't, the page stays open, one tap from done.
 */
object Robot {
    internal class Scene(val title: String, val jp: String, val sub: String, val done: Boolean, val hue: Color)

    private val handler = Handler(Looper.getMainLooper())
    private val scene = mutableStateOf<Scene?>(null)
    private var view: View? = null
    private var owner: WindowOwner? = null

    /** Nothing is ever pressed outside the phone's settings. */
    private val PAGES = setOf("com.android.settings", "com.miui.notification", "com.xiaomi.misettings", "com.miui.securitycenter", "com.android.phone", "com.android.nfc")
    /** The phone's own sound list, wherever this HyperOS keeps it; only used by [sound]. */
    private val SOUND = setOf("com.android.systemui", "com.miui.systemui", "miui.systemui.plugin", "com.milink.service")
    private val CONNECT = setOf("connect", "conectar", "conectarse", "join", "unirse", "ok", "aceptar")
    private val DISCONNECT = setOf("disconnect", "desconectar", "ok", "aceptar")

    /* ---- Wi-Fi ---- */

    /** [pass] is typed for you and kept nowhere; without one, our own box asks if the network wants it. */
    fun join(c: Context, ssid: String, pass: String? = null) {
        val s = helper(c) ?: return
        val wm = s.getSystemService(WifiManager::class.java)
        begin(s, Scene("JOINING", "接続中", ssid, false, C.Cyan), Intent(Settings.ACTION_WIFI_SETTINGS)) {
            var switched = false
            var idle = 0
            until(45, {
                val root = page(s)
                when {
                    root == null -> false
                    !wm.isWifiEnabled -> { if (!switched) { switched = main(root)?.let { click(it) } == true }; false }
                    else -> {
                        val row = root.findAccessibilityNodeInfosByText(ssid)?.firstOrNull { it.isVisibleToUser && it.text?.toString()?.trim('"', ' ') == ssid }
                        // further down the list, or still being found
                        if (row == null && ++idle % 6 == 0) scroll(root)
                        row?.let { click(it) } == true
                    }
                }
            }, { failed(s, "Couldn't find $ssid. Pick it here") }) {
                var typed = false
                var sent = false
                until(75, {
                    if (pass != null && !sent) page(s)?.let { r ->
                        if (!typed) any(r) { it.isEditable && it.isVisibleToUser }?.let { box ->
                            typed = box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pass) })
                        } else sent = any(r) { it.isVisibleToUser && it.isEnabled && word(it) in CONNECT }?.let { click(it) } == true
                    }
                    Links.ssid(s) == ssid
                }, { failed(s, "$ssid didn't connect. Check it here") }, stop = {
                    // first time on this network: ask for the password in our own panel
                    val ask = pass == null && page(s)?.let { r -> any(r) { it.isEditable && it.isVisibleToUser } } != null
                    if (ask) {
                        drop()
                        if (Over.allowed(s) != false) ShadeActivity.open(s, false, "wifi|$ssid")
                        else Toast.makeText(s, "Type the password, then connect", Toast.LENGTH_LONG).show()
                    }
                    ask
                }) { end(s, Scene("CONNECTED", "接続完了", ssid, true, C.Cyan)) }
            }
        }
    }

    fun flipWifi(c: Context) {
        val s = helper(c) ?: return
        val wm = s.getSystemService(WifiManager::class.java)
        val was = wm.isWifiEnabled
        begin(s, Scene(if (was) "WI-FI OFF" else "WI-FI ON", "無線", "ONE MOMENT", false, C.Cyan), Intent(Settings.ACTION_WIFI_SETTINGS)) {
            until(25, { page(s)?.let { main(it) }?.let { click(it) } == true }, { failed(s, "Couldn't find the switch. Press it here") }) {
                until(25, { wm.isWifiEnabled != was }, { failed(s, "Wi-Fi didn't change. Try it here") }) {
                    end(s, Scene(if (was) "WI-FI OFF" else "WI-FI ON", "完了", "DONE", true, C.Cyan))
                }
            }
        }
    }

    /* ---- the other switches ---- */

    internal fun flip(c: Context, one: Flip.One) {
        val s = helper(c) ?: return
        val was = one.on(s)
        val name = one.name + when (was) { true -> " OFF"; false -> " ON"; null -> "" }
        begin(s, Scene(name, one.jp, "ONE MOMENT", false, C.Cyan), Intent(one.page)) {
            var n = 0
            until(30, {
                val root = page(s)
                if (root == null) false else {
                    n++
                    val sw = rowSwitch(root, one.labels) ?: if (one.top && n > 6) main(root) else null
                    if (sw == null && n % 5 == 0) scroll(root)
                    sw?.let { click(it) } == true
                }
            }, { failed(s, "Couldn't find the switch. Press it here") }) {
                until(35, { was == null || one.on(s) != was }, { failed(s, "It didn't change. Try it here") }) {
                    end(s, Scene(name, "完了", "DONE", true, C.Cyan))
                }
            }
        }
    }

    /* ---- Bluetooth devices ---- */

    fun device(c: Context, name: String, connect: Boolean) {
        val s = helper(c) ?: return
        fun there() = Links.bonded(s).any { it.name.equals(name, true) && it.connected }
        begin(s, Scene(if (connect) "CONNECTING" else "LETTING GO", "接続", name.uppercase(), false, C.Cyan), Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) {
            var n = 0
            var switched = false
            until(45, {
                val root = page(s)
                when {
                    root == null -> false
                    !Sys.bt(s) -> { if (!switched) switched = (rowSwitch(root, listOf("bluetooth")) ?: main(root))?.let { click(it) } == true; false }
                    else -> {
                        val row = root.findAccessibilityNodeInfosByText(name)?.firstOrNull { it.isVisibleToUser && it.text?.toString()?.trim().equals(name, true) }
                        if (row == null && ++n % 5 == 0) scroll(root)
                        row?.let { click(it) } == true
                    }
                }
            }, { failed(s, "Couldn't find $name. Pick it here") }) {
                var pressed = false
                until(60, {
                    // letting go asks first, or has a button of its own
                    if (!connect && !pressed) page(s)?.let { r -> pressed = any(r) { it.isVisibleToUser && word(it) in DISCONNECT }?.let { click(it) } == true }
                    there() == connect
                }, { failed(s, if (connect) "$name didn't connect. Is it on?" else "$name is still connected") }) {
                    end(s, Scene(if (connect) "CONNECTED" else "LET GO", "完了", name.uppercase(), true, C.Cyan))
                }
            }
        }
    }

    /* ---- where the sound goes ---- */

    private val PHONE = setOf("this phone", "phone", "phone speaker", "speaker", "this device", "este teléfono", "teléfono", "altavoz", "altavoz del teléfono", "este dispositivo", "dispositivo local", "local device")

    /** Presses the phone's own sound list for us, where [Route] isn't allowed. */
    internal fun sound(c: Context, o: Audio.Out) {
        val s = helper(c) ?: return
        val names = if (o.kind == "PHONE") PHONE + android.os.Build.MODEL.lowercase() else setOf(o.name.lowercase())
        begin(s, Scene("SOUND", "音声出力", o.name.uppercase(), false, C.Magenta), null, { Audio.openSwitcher(s) }) {
            var wait = 0
            until(60, {
                if (wait > 0) wait--
                else s.rootInActiveWindow?.takeIf { it.packageName?.toString() in SOUND }?.let { r ->
                    if (any(r) { it.isVisibleToUser && word(it) in names }?.let { click(it) } == true) wait = 12
                }
                Audio.isAt(Audio.current(s), o)
            }, { failed(s, "Couldn't press it. Pick ${o.name} here") }) {
                end(s, Scene("SOUND", "完了", o.name.uppercase(), true, C.Magenta))
            }
        }
    }

    /* ---- the phone's own pop-ups ---- */

    private val FLOAT = listOf("floating", "flotante", "pop on screen", "mostrar en pantalla", "emergente")

    /** Turns off "Floating notifications" for these apps, one page after the other. */
    fun hush(c: Context, apps: List<Pair<String, String>>) {
        val s = helper(c) ?: return
        if (apps.isEmpty()) return
        val missed = ArrayList<String>()
        fun next(i: Int) {
            if (i == apps.size) {
                if (missed.size == apps.size) failed(s, "Couldn't find it. Turn Floating notifications off here")
                else {
                    end(s, Scene("ONLY OURS", "完了", "${apps.size - missed.size} OF ${apps.size} APPS", true, Neon))
                    if (missed.isNotEmpty()) Toast.makeText(s, "By hand: " + missed.joinToString(), Toast.LENGTH_LONG).show()
                }
                return
            }
            val (pkg, label) = apps[i]
            val go = {
                var n = 0
                until(18, {
                    val root = page(s)
                    // the page of the app before can linger: this app's name has to be on it
                    if (root == null || root.findAccessibilityNodeInfosByText(label).isNullOrEmpty()) false
                    else {
                        val t = any(root) { x -> x.isVisibleToUser && x.text?.toString()?.lowercase()?.let { w -> FLOAT.any { it in w } } == true }
                        if (t == null && ++n % 4 == 0) scroll(root)
                        val sw = t?.let { switchBy(it) }
                        when { sw == null -> false; !sw.isChecked -> true; else -> { click(sw); false } }
                    }
                }, { missed += label; next(i + 1) }) { next(i + 1) }
            }
            val page = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
            val look = Scene("HIDING", "通知", label.uppercase(), false, Neon)
            if (i == 0) begin(s, look, page, go = go) else { scene.value = look; start(s, page); handler.postDelayed(go, 700L) }
        }
        next(0)
    }

    /* ---- the hands ---- */

    private fun helper(c: Context): LockService? {
        val s = LockService.instance
        if (s == null) Toast.makeText(c, "Turn on the SG accessibility helper first", Toast.LENGTH_LONG).show()
        return if (view != null) null else s
    }

    private fun begin(s: LockService, first: Scene, page: Intent?, open: () -> Unit = {}, go: () -> Unit) {
        PanelWindow.away()
        scene.value = first
        curtain(s)
        handler.postDelayed({ if (page != null) start(s, page) else open(); handler.postDelayed(go, 600L) }, 220L)
        // whatever happens, the screen comes back
        handler.postDelayed({ drop() }, 45_000L)
    }

    private fun start(s: LockService, page: Intent) {
        try {
            s.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        } catch (_: Exception) {}
    }

    /** Tries [step] five times a second until it's true. [stop] true = somebody else takes it from here. */
    private fun until(tries: Int, step: () -> Boolean, fail: () -> Unit, stop: () -> Boolean = { false }, done: () -> Unit) {
        if (view == null) return
        val ok = try { step() } catch (_: Exception) { false }
        when {
            ok -> done()
            try { stop() } catch (_: Exception) { false } -> {}
            tries <= 0 -> fail()
            else -> handler.postDelayed({ until(tries - 1, step, fail, stop, done) }, 200L)
        }
    }

    private fun end(s: LockService, last: Scene) {
        s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        handler.postDelayed({ scene.value = last; handler.postDelayed({ drop() }, 900L) }, 250L)
    }

    private fun failed(s: LockService, why: String) { drop(); Toast.makeText(s, why, Toast.LENGTH_LONG).show() }

    private fun page(s: LockService): AccessibilityNodeInfo? = s.rootInActiveWindow?.takeIf { it.packageName?.toString() in PAGES }

    private fun any(root: AccessibilityNodeInfo, want: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val q = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (q.isNotEmpty() && seen++ < 600) {
            val n = q.removeFirst()
            if (want(n)) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return null
    }

    /** The highest switch on the page: the one for Wi-Fi itself. */
    private fun main(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null; var top = Int.MAX_VALUE
        val r = android.graphics.Rect()
        any(root) { n -> if (n.isCheckable && n.isVisibleToUser) { n.getBoundsInScreen(r); if (r.top < top) { top = r.top; best = n } }; false }
        return best
    }

    private fun word(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString()?.trim()?.lowercase() ?: ""

    /** The switch of the row that carries one of these names, the first name first. */
    private fun rowSwitch(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        val rows = ArrayList<AccessibilityNodeInfo>()
        any(root) { if (it.isVisibleToUser && word(it).let { w -> labels.any { l -> w == l || w.startsWith("$l ") } }) rows += it; false }
        for (l in labels) for (r in rows) if (word(r).startsWith(l)) switchBy(r)?.let { return it }
        return null
    }

    /** The switch on the same row as this text. */
    private fun switchBy(t: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val a = android.graphics.Rect().also { t.getBoundsInScreen(it) }
        val b = android.graphics.Rect()
        var up: AccessibilityNodeInfo? = t
        repeat(4) {
            up = up?.parent ?: return null
            any(up!!) { n -> n.isCheckable && n.let { it.getBoundsInScreen(b); b.top < a.bottom && b.bottom > a.top } }?.let { return it }
        }
        return null
    }

    private fun scroll(root: AccessibilityNodeInfo) { any(root) { it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var at: AccessibilityNodeInfo? = n
        repeat(5) {
            val x = at ?: return false
            if (x.isClickable) return x.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            at = x.parent
        }
        return false
    }

    private fun curtain(s: LockService) {
        val dm = s.resources.displayMetrics
        val u = minOf(dm.widthPixels, dm.heightPixels) / dm.density / 390f
        val o = WindowOwner()
        val v = ComposeView(s).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setContent {
                val now = scene.value ?: return@setContent
                CompositionLocalProvider(LocalU provides u, LocalNight provides Modes.nightNow(s), LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    val t = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { while (true) { t.snapTo(0f); t.animateTo(1f, tween(900, easing = LinearEasing)) } }
                    RobotFrame(now) { t.value }
                }
            }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        o.start()
        try { s.getSystemService(WindowManager::class.java).addView(v, lp); view = v; owner = o } catch (_: Exception) { o.stop() }
    }

    fun drop() {
        handler.removeCallbacksAndMessages(null)
        val v = view ?: return
        view = null
        try { v.context.getSystemService(WindowManager::class.java).removeViewImmediate(v) } catch (_: Exception) {}
        owner?.stop(); owner = null
        scene.value = null
    }
}

@Composable
internal fun RobotFrame(s: Robot.Scene, t: () -> Float) {
    val night = LocalNight.current
    val bg = if (night) Color.Black else s.hue
    val ink = if (night) s.hue else C.Ink
    CompositionLocalProvider(LocalNight provides false) {
        Box(Modifier.fillMaxSize().background(bg)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.u())) {
                Txt(s.jp, FPixel, 40, ink)
                Txt(s.title, FAnton, if (s.title.length > 8) 84 else 104, ink, -0.01f, 1.05f)
                Txt(s.sub.take(26), FArchivo, 20, ink, 0.04f)
            }
            if (!s.done) Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 90.u()).height(34.u())) {
                val h = size.height
                var x = -2 * h + t() * h * 1.4f
                while (x < size.width + h) { drawLine(ink, Offset(x, h), Offset(x + h, 0f), strokeWidth = h * 0.5f); x += h * 1.4f }
            }
        }
    }
}
