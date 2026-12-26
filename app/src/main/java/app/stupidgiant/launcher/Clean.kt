package app.stupidgiant.launcher

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** The phone's memory, in bytes. */
class Ram(val total: Long, val free: Long) {
    val used get() = total - free
    val part get() = if (total > 0) used.toFloat() / total else 0f

    companion object {
        fun now(c: Context): Ram {
            val m = ActivityManager.MemoryInfo()
            try { c.getSystemService(ActivityManager::class.java).getMemoryInfo(m) } catch (_: Exception) {}
            return Ram(m.totalMem, m.availMem)
        }
    }
}

internal fun gb(b: Long) = "%.1f".format(java.util.Locale.US, b / 1_073_741_824.0)

/**
 * Really closing the apps. Android lets only the phone's own recent apps screen do that, so the
 * accessibility helper opens it, presses its "close all" button and goes home, with our own curtain
 * in front the whole time. Apps you've locked there stay open, as always.
 */
object Clean {
    private val handler = Handler(Looper.getMainLooper())
    private val freed = mutableStateOf<Long?>(null)
    private var view: View? = null
    private var owner: WindowOwner? = null

    /** The only screens where we press anything: the same words in another app could wipe something else. */
    private val HOMES = setOf("com.miui.home", "com.mi.android.globallauncher", "com.android.systemui")
    private val IDS = listOf(
        "com.miui.home:id/clearAnimView", "com.miui.home:id/clearAnimView2", "com.miui.home:id/clear_all_button",
        "com.mi.android.globallauncher:id/clearAnimView", "com.android.systemui:id/clearAnimView", "com.android.systemui:id/clear_all_recents_button",
    )
    private val ID_WORDS = listOf("clearanim", "clear_anim", "clear_all", "clearall", "clear_button", "recents_clear")

    fun run(c: Context) {
        val s = LockService.instance
        if (s == null) { Toast.makeText(c, "Turn on the SG accessibility helper first", Toast.LENGTH_LONG).show(); return }
        if (view != null) return
        val before = Ram.now(s).free
        freed.value = null
        curtain(s)
        // our own recents have to be out of the way first
        handler.postDelayed({
            if (!s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)) { failed(s); return@postDelayed }
            press(s, before, 0)
        }, 250L)
    }

    private fun press(s: LockService, before: Long, tries: Int) {
        val hit = tries >= 2 && button(s)?.let { click(it) } == true
        when {
            hit -> handler.postDelayed({
                s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                handler.postDelayed({
                    freed.value = (Ram.now(s).free - before).coerceAtLeast(0L)
                    Recents.clear(s)
                    handler.postDelayed({ drop() }, 1500L)
                }, 700L)
            }, 800L)
            tries > 22 -> failed(s)
            else -> handler.postDelayed({ press(s, before, tries + 1) }, 150L)
        }
    }

    /** Couldn't find the button: leave the phone's own screen up, so it's one tap by hand. */
    private fun failed(s: LockService) {
        drop()
        Toast.makeText(s, "Couldn't find the close button. Press it here", Toast.LENGTH_LONG).show()
    }

    private fun button(s: LockService): AccessibilityNodeInfo? {
        val root = try { s.rootInActiveWindow } catch (_: Exception) { null } ?: return null
        if (root.packageName?.toString() !in HOMES) return null
        for (id in IDS) root.findAccessibilityNodeInfosByViewId(id)?.firstOrNull { it.isVisibleToUser }?.let { return it }
        // another version of the screen: by what the id is called
        val q = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        var seen = 0
        while (q.isNotEmpty() && seen++ < 400) {
            val n = q.removeFirst()
            val id = n.viewIdResourceName?.substringAfterLast('/')?.lowercase().orEmpty()
            if (n.isVisibleToUser && ID_WORDS.any { it in id }) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return null
    }

    private fun click(n: AccessibilityNodeInfo): Boolean {
        var at: AccessibilityNodeInfo? = n
        repeat(4) {
            val x = at ?: return false
            if (x.isClickable) return x.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            at = x.parent
        }
        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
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
                CompositionLocalProvider(LocalU provides u, LocalNight provides Modes.nightNow(s), LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    val t = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { while (true) { t.snapTo(0f); t.animateTo(1f, tween(900, easing = LinearEasing)) } }
                    CleanFrame(freed.value) { t.value }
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
        // whatever happens, the screen comes back
        handler.postDelayed({ drop() }, 9000L)
    }

    fun drop() {
        handler.removeCallbacksAndMessages(null)
        val v = view ?: return
        view = null
        try { v.context.getSystemService(WindowManager::class.java).removeViewImmediate(v) } catch (_: Exception) {}
        owner?.stop(); owner = null
    }
}

/** The curtain: stripes on the move while it works, then what came free. */
@Composable
internal fun CleanFrame(freed: Long?, t: () -> Float) {
    val night = LocalNight.current
    val bg = if (night) Color.Black else if (freed == null) C.Orange else C.Lime
    val ink = if (!night) C.Ink else if (freed == null) C.Orange else C.Lime
    CompositionLocalProvider(LocalNight provides false) {
        Box(Modifier.fillMaxSize().background(bg)) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.u())) {
                Txt(if (freed == null) "掃除中" else "完了", FPixel, 40, ink)
                if (freed == null) Txt("CLOSING", FAnton, 104, ink, -0.01f, 1.05f)
                else if (freed < 52_428_800L) Txt("CLEAN", FAnton, 118, ink, -0.01f, 1.05f)
                else {
                    Txt(gb(freed), FAnton, 170, ink, -0.01f, 1.05f)
                    Txt("GB FREED", FArchivo, 24, ink, 0.04f)
                }
            }
            if (freed == null) Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 90.u()).height(34.u())) {
                val s = size.height
                var x = -2 * s + t() * s * 1.4f
                while (x < size.width + s) { drawLine(ink, Offset(x, s), Offset(x + s, 0f), strokeWidth = s * 0.5f); x += s * 1.4f }
            }
        }
    }
}

/** How full the memory is: 24 cells, lime while there's room, orange, then red. */
@Composable
internal fun RamBar(r: Ram, modifier: Modifier) {
    val night = LocalNight.current
    val part by animateFloatAsState(r.part, tween(500), label = "ram")
    val hue = if (r.part > 0.88f) C.Red else if (r.part > 0.75f) C.Orange else C.Lime
    CompositionLocalProvider(LocalNight provides false) {
        Column(
            modifier.background(if (night) Color.Black else C.Panel).then(if (night) Modifier.border(2.u(), hue) else Modifier)
                .padding(horizontal = 10.u(), vertical = 7.u()),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.u())) {
                Txt("RAM", FAnton, 20, hue)
                Txt("メモリ", FPixel, 13, C.Paper)
                Box(Modifier.weight(1f))
                Txt("${gb(r.used)} / ${gb(r.total)} GB", FMono, 11, C.Paper)
                Txt("${Math.round(r.part * 100)}%", FAnton, 20, hue)
            }
            Canvas(Modifier.fillMaxWidth().height(12.u())) {
                val n = 24; val gap = size.width * 0.006f; val w = (size.width - gap * (n - 1)) / n
                for (i in 0 until n) drawRect(if (part * n > i + 0.5f) hue else Color(0xFF3A3A37), Offset(i * (w + gap), 0f), Size(w, size.height))
            }
        }
    }
}
