package app.stupidgiant.launcher

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------------------------
// 1. Your own picks for the Home and pinned tiles (hold a tile to change it)
// ---------------------------------------------------------------------------------------------
object Slots {
    private fun p(c: Context) = c.getSharedPreferences("slots", Context.MODE_PRIVATE)
    fun get(c: Context, ref: AppRef): String? = p(c).getString(ref.label, null)
    fun clearAll(c: Context) { p(c).edit().clear().apply(); Apps.forget() }

    fun set(c: Context, ref: AppRef, pkg: String?) {
        p(c).edit().apply { if (pkg == null) remove(ref.label) else putString(ref.label, pkg) }.apply()
        Apps.forget()
    }
}

@Composable
fun SlotPickScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val target = Ui.slotTarget.value ?: run { go(Screen.Home); return }
    var q by remember { mutableStateOf("") }
    val apps by produceState(emptyList<AppInfo>()) { value = withContext(Dispatchers.IO) { Apps.list(ctx) } }
    val shown = remember(apps, q) { apps.filter { q.isBlank() || it.label.contains(q, ignoreCase = true) } }
    val back = if (target in Config.PINNED_PAGE) Screen.Home2 else Screen.Home

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Lime) {
            Abs(l = 8, t = 2) { DecodeTxt("SWAP", FAnton, 80, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ 交換 ]", FPixel, 13, C.Ink) }
            Abs(r = 10, t = 30) { Txt("TILE: ${target.label.uppercase().take(14)}", FMono, 9, C.Ink, 0.1f) }
            Abs(r = 10, t = 46) { Txt("PICK THE APP IT OPENS", FMono, 8, C.Ink, 0.1f) }
        }
        Tile(6, 144, 378, 46, C.Paper) {
            BasicTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                textStyle = TextStyle(fontFamily = FArchivo, fontSize = (20 * LocalU.current).sp, color = ink()),
                cursorBrush = SolidColor(ink()),
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.u()),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (q.isEmpty()) Txt("[ FIND ]", FArchivo, 20, C.Ink, 0.06f)
                        inner()
                    }
                },
            )
        }
        Tile(6, 194, 378, 566, C.Paper) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 8.u())) {
                items(shown, key = { it.pkg }) { a ->
                    Box(
                        Modifier.fillMaxWidth().height(44.u())
                            .pointerInput(a.pkg) {
                                detectTapGestures {
                                    Slots.set(ctx, target, a.pkg)
                                    Toast.makeText(ctx, "${target.label} → ${a.label}", Toast.LENGTH_SHORT).show()
                                    Ui.slotTarget.value = null
                                    go(back)
                                }
                            },
                    ) {
                        Abs(l = 0, t = 10) { Txt(a.label.uppercase().take(28), FArchivo, 18, C.Ink, 0.02f) }
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
                    }
                }
            }
        }
        Tile(6, 764, 186, 58, C.Orange, onClick = {
            Slots.set(ctx, target, null); Ui.slotTarget.value = null; go(back)
        }) {
            Abs(l = 12, t = 4) { Txt("RESET", FAnton, 34, C.Ink, 0f, 1.1f) }
            Abs(l = 12, b = 4) { Txt("BACK TO DEFAULT", FMono, 8, C.Ink, 0.1f) }
        }
        Tile(196, 764, 188, 58, C.Paper, onClick = { Ui.slotTarget.value = null; go(back) }) {
            Abs(l = 14, t = 14) { Txt("✕  CANCEL", FArchivo, 20, C.Ink, 0.04f) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 2. Swipe down: pull the notification shade
// ---------------------------------------------------------------------------------------------
object Shade {
    fun open(c: Context) {
        // the accessibility service (if on) can do it on any phone; else the old hidden call
        LockService.instance?.let { if (it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) return }
        try {
            val sb = c.getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb)
        } catch (e: Exception) {
            Toast.makeText(c, "This phone won't let the launcher open notifications", Toast.LENGTH_SHORT).show()
        }
    }

    /** The quick settings panel (Wi-Fi, Bluetooth, torch…). */
    fun quick(c: Context) {
        LockService.instance?.let { if (it.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)) return }
        try {
            val sb = c.getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandSettingsPanel").invoke(sb)
        } catch (e: Exception) { open(c) }
    }
}

// ---------------------------------------------------------------------------------------------
// 3. Double-tap to lock: a tiny accessibility service that only presses "lock screen"
// ---------------------------------------------------------------------------------------------
class LockService : AccessibilityService() {
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var front: String? = null
    /** The app on screen, or null on our own. */
    val frontApp: String? get() = front
    private val recheck = object : Runnable {
        override fun run() {
            val p = front ?: return
            if (Doom.appFor(this@LockService, p) == null) return
            if (!Doom.allowed(this@LockService, p)) kick(p) else handler.postDelayed(this, 60_000L)
        }
    }

    override fun onServiceConnected() { instance = this; ShadeSwap.attach(this); PanelWindow.warm(this); LockCover.attach(this) }

    private var lying = false
    /** Turned on its side or back: what hangs over the apps is measured again. */
    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c)
        val now = c.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        if (now == lying) return
        lying = now
        PanelWindow.cancel(); MsgPop.drop(); VolumePop.drop()
        ShadeSwap.detach(this); ShadeSwap.attach(this)
    }

    // ---- websites: while a browser is in front, look at its address bar every few seconds
    private val browsers = setOf(
        "com.android.chrome", "com.chrome.beta", "com.sec.android.app.sbrowser", "com.mi.globalbrowser", "com.android.browser", "com.vivaldi.browser",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "com.brave.browser", "com.microsoft.emmx",
        "com.opera.browser", "com.opera.mini.native", "com.duckduckgo.mobile.android", "com.kiwibrowser.browser",
        "org.chromium.chrome", "com.google.android.googlequicksearchbox",
    )
    private var webApp: DoomApp? = null
    private var webSince = 0L
    private val webPoll = object : Runnable {
        override fun run() {
            val p = front ?: return
            if (p !in browsers) return
            if (activePackage() != p) { front = null; webApp = null; return }
            val now = System.currentTimeMillis()
            val a = currentUrl()?.let { Doom.forHost(it) }
            // add the time since the last look to whatever site was showing
            webApp?.let { prev -> Doom.addWeb(this@LockService, prev, ((now - webSince) / 1000L).coerceIn(0L, 10L)) }
            webApp = a; webSince = now
            if (a != null && !Doom.allowedApp(this@LockService, a)) { kick(p); return }
            handler.postDelayed(this, 4_000L)
        }
    }

    private fun currentUrl(): String? {
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return null
        val q = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
        q.add(root)
        var seen = 0
        var edit: String? = null
        while (q.isNotEmpty() && seen < 300) {
            val n = q.removeFirst(); seen++
            val id = n.viewIdResourceName ?: ""
            val t = n.text?.toString()
            if (t != null && (id.contains("url") || id.contains("location_bar") || id.contains("address") || id.contains("omnibox"))) return t
            if (t != null && edit == null && n.className?.toString()?.contains("EditText") == true) edit = t
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return edit
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = event.packageName?.toString() ?: return
        // a call, an alarm or the camera came up over the lock screen: ours must not hide it
        if (p != packageName && p != "com.android.systemui") LockCover.aside()
        // our panel lies over an app: that app is still the one in front, until home comes up under it
        if (PanelWindow.open && p == packageName) { if (event.className?.endsWith("MainActivity") == true) PanelWindow.covered(event.eventTime); return }
        // ignore the system bars, keyboards and our own windows
        if (p == packageName) { front = null; handler.removeCallbacks(recheck); handler.removeCallbacks(webPoll); webApp = null; return }
        if (p == "com.android.systemui" || p.contains("inputmethod") || p.contains("honeyboard")) return
        if (p == front) return
        front = p
        PanelWindow.covered(event.eventTime)
        ShadeSwap.attach(this) // HyperOS can drop the strip; this puts it back
        handler.removeCallbacks(recheck)
        handler.removeCallbacks(webPoll)
        webApp?.let { prev -> Doom.addWeb(this, prev, ((System.currentTimeMillis() - webSince) / 1000L).coerceIn(0L, 10L)) }
        webApp = null
        if (p in browsers) { webSince = System.currentTimeMillis(); handler.postDelayed(webPoll, 1_500L); return }
        if (Doom.appFor(this, p) == null) return
        // something of yours to post: straight in, also from the gallery's share button
        if (PostPass.enter(this, p)) { handler.postDelayed(recheck, 60_000L); return }
        if (!Doom.allowed(this, p)) { kick(p); return }
        if (Pause.applies(this, p) && activePackage() == p) { front = null; Pause.bring(this, p); return }
        handler.postDelayed(recheck, 60_000L)
    }

    private fun activePackage() = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()

    private fun kick(p: String) {
        if (activePackage() != p) { front = null; return }
        front = null
        performGlobalAction(GLOBAL_ACTION_HOME)
        Toast.makeText(this, "Daily limit hit. Doomscroll tile > PC unlock.", Toast.LENGTH_LONG).show()
    }
    override fun onKeyEvent(event: android.view.KeyEvent): Boolean = Timers.key(this, event) || VolumePop.key(this, event, front)
    override fun onInterrupt() {}
    override fun onUnbind(intent: Intent?): Boolean { VolumePop.drop(); MsgPop.drop(); Clean.drop(); Robot.drop(); PanelWindow.drop(); LockCover.detach(); ShadeSwap.detach(this); instance = null; return super.onUnbind(intent) }
    override fun onDestroy() { LockCover.detach(); instance = null; super.onDestroy() }

    companion object {
        @Volatile var instance: LockService? = null

        fun lock(c: Context) {
            val s = instance
            if (s != null) { s.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); return }
            Toast.makeText(c, "Turn on SG Launcher under Accessibility > Installed apps, once", Toast.LENGTH_LONG).show()
            c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 4. Apps hidden from the drawer (still found by search)
// ---------------------------------------------------------------------------------------------
object Hidden {
    val set = mutableStateListOf<String>()
    private var loaded = false
    private fun p(c: Context) = c.getSharedPreferences("hidden", Context.MODE_PRIVATE)

    fun init(c: Context) {
        if (loaded) return
        loaded = true
        set.addAll(p(c).getStringSet("pkgs", emptySet()) ?: emptySet())
    }

    fun toggle(c: Context, pkg: String) {
        init(c)
        if (pkg in set) set.remove(pkg) else set.add(pkg)
        p(c).edit().putStringSet("pkgs", set.toSet()).apply()
    }
}

// ---------------------------------------------------------------------------------------------
// 5. Focus ends on time, even if the launcher is closed
// ---------------------------------------------------------------------------------------------
class FocusEndReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Focus.stop(c) }
}

object FocusAlarm {
    private fun pi(c: Context) = PendingIntent.getBroadcast(
        c, 7, Intent(c, FocusEndReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun set(c: Context, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
    }

    fun cancel(c: Context) { c.getSystemService(AlarmManager::class.java).cancel(pi(c)) }
}

// ---------------------------------------------------------------------------------------------
// Crash log: the last crash's cause, kept so it can be copied and sent
// ---------------------------------------------------------------------------------------------
object CrashLog {
    private fun file(c: Context) = java.io.File(c.filesDir, "last_crash.txt")

    fun install(c: Context) {
        val app = c.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (prev is Saver) return
        Thread.setDefaultUncaughtExceptionHandler(Saver(app, prev))
    }

    private class Saver(val app: Context, val prev: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                file(app).writeText(java.time.LocalDateTime.now().toString() + "\n" + sw.toString().take(6000))
                app.getSharedPreferences("crash", Context.MODE_PRIVATE).edit().putBoolean("unseen", true).commit()
            } catch (_: Exception) {}
            prev?.uncaughtException(t, e)
        }
    }

    fun read(c: Context): String? = file(c).takeIf { it.exists() }?.readText()

    /** True once after a crash (for the toast on the next start). */
    fun fresh(c: Context): Boolean {
        val p = c.getSharedPreferences("crash", Context.MODE_PRIVATE)
        val u = p.getBoolean("unseen", false)
        if (u) p.edit().putBoolean("unseen", false).apply()
        return u
    }

    fun copy(c: Context) {
        val t = read(c) ?: return
        val cm = c.getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("SG crash", t))
        Toast.makeText(c, "Crash details copied. Paste them to Claude.", Toast.LENGTH_SHORT).show()
    }
}
