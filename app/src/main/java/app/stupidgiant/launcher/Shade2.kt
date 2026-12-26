package app.stupidgiant.launcher

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * Our panels replacing the phone's own shade everywhere: a strip the height of the status bar,
 * laid over every app by the accessibility helper. Swipe down on its left half for messages,
 * right half for settings. The real shade is still one tap away (SHADE tile).
 */
object ShadeSwap {
    private const val PREFS = "shade_swap"
    fun on(c: Context) = c.getSharedPreferences(PREFS, 0).getBoolean("on", true)
    fun set(c: Context, v: Boolean) {
        c.getSharedPreferences(PREFS, 0).edit().putBoolean("on", v).apply()
        LockService.instance?.let { if (v) attach(it) else detach(it) }
    }

    private var strip: View? = null

    fun attach(svc: android.accessibilityservice.AccessibilityService) {
        if (!on(svc)) return
        strip?.let { if (it.isAttachedToWindow) return else detach(svc) }
        val wm = svc.getSystemService(WindowManager::class.java) ?: return
        val res = svc.resources
        val sbId = res.getIdentifier("status_bar_height", "dimen", "android")
        val h = if (sbId != 0) res.getDimensionPixelSize(sbId) else (28 * res.displayMetrics.density).toInt()
        val trigger = 24 * res.displayMetrics.density
        val v = View(svc)
        var x0 = 0f
        var y0 = 0f
        var fired = false
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; fired = false }
                MotionEvent.ACTION_MOVE -> if (!fired && e.rawY - y0 > trigger) {
                    fired = true
                    val left = x0 < view.width / 2f
                    val at = ShadeActivity.shown
                    ShadeActivity.open(svc, left)
                    // blocked by HyperOS: the swipe still has to do something
                    Over.check(svc, { ShadeActivity.shown != at }) { if (left) Shade.open(svc) else Shade.quick(svc) }
                }
                // a tap or a hold in the middle is for HyperOS's island, under us: hand it down
                MotionEvent.ACTION_UP -> if (!fired && x0 > view.width * 0.3f && x0 < view.width * 0.7f && kotlin.math.abs(e.rawX - x0) < trigger) {
                    through(svc, e.rawX, e.rawY, e.eventTime - e.downTime)
                }
            }
            true
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
        try { wm.addView(v, lp); strip = v } catch (_: Exception) {}
    }

    /** The strip lets go for a moment and the same press is made again on what's below it. */
    private fun through(svc: android.accessibilityservice.AccessibilityService, x: Float, y: Float, held: Long) {
        val v = strip ?: return
        val wm = svc.getSystemService(WindowManager::class.java) ?: return
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        fun solid(on: Boolean) {
            if (!v.isAttachedToWindow) return
            lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv() else lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
        }
        val ms = if (held > 400) 650L else 60L
        solid(false)
        v.postDelayed({
            val path = android.graphics.Path().apply { moveTo(x, y) }
            val g = android.accessibilityservice.GestureDescription.Builder()
                .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, ms)).build()
            try { svc.dispatchGesture(g, null, null) } catch (_: Exception) {}
        }, 60L)
        v.postDelayed({ solid(true) }, 60L + ms + 120L)
    }

    fun detach(svc: android.accessibilityservice.AccessibilityService) {
        val v = strip ?: return
        try { svc.getSystemService(WindowManager::class.java)?.removeView(v) } catch (_: Exception) {}
        strip = null
    }
}

/** The panels as their own screen over whatever app you're in; closing goes back to that app. */
class ShadeActivity : ComponentActivity() {
    companion object {
        /** Goes up each time it reaches the screen. */
        @Volatile var shown = 0
            private set

        /** Just the reply sheet of one conversation, over the app you're in. */
        fun reply(c: Context, key: String) {
            val at = shown
            c.startActivity(
                Intent(c, ShadeActivity::class.java).putExtra("left", true).putExtra("thread", key)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            Over.check(c, { shown != at }) {}
        }

        fun open(c: Context, left: Boolean, sheet: String? = null) {
            c.startActivity(
                Intent(c, ShadeActivity::class.java).putExtra("left", left).putExtra("sheet", sheet)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    private var left by mutableStateOf(true)
    private var sheet by mutableStateOf<String?>(null)
    private var thread by mutableStateOf<String?>(null)

    override fun onResume() { super.onResume(); shown++ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        left = intent.getBooleanExtra("left", true)
        sheet = intent.getStringExtra("sheet")
        thread = intent.getStringExtra("thread")
        enableEdgeToEdge()
        slideIn()
        // on the lock screen: ask for the fingerprint first, then show (replies stay private)
        val km = getSystemService(KeyguardManager::class.java)
        if (km?.isKeyguardLocked == true) {
            setShowWhenLocked(true)
            km.requestDismissKeyguard(this, null)
        }
        setContent {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val u = maxWidth.value / 390f
                val d = LocalDensity.current
                CompositionLocalProvider(LocalU provides u, LocalDensity provides Density(d.density, 1f)) {
                    val t = thread
                    if (t != null) androidx.compose.runtime.key(t) { ThreadOver(t) { close() } }
                    else if (left) InboxScreen { close() } else androidx.compose.runtime.key(sheet) { PanelScreen(sheet) { close() } }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        left = intent.getBooleanExtra("left", left)
        sheet = intent.getStringExtra("sheet")
        thread = intent.getStringExtra("thread")
        shown++
    }

    private fun slideIn() {
        if (thread != null) { // the sheet rises by itself
            if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
            return
        }
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, R.anim.shade_in, R.anim.shade_stay)
        else @Suppress("DEPRECATION") overridePendingTransition(R.anim.shade_in, R.anim.shade_stay)
    }

    private fun close() {
        finish()
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.shade_stay, R.anim.shade_out)
        else @Suppress("DEPRECATION") overridePendingTransition(0, R.anim.shade_out)
    }

    // Home from inside the panel: just put it away
    override fun onUserLeaveHint() { super.onUserLeaveHint(); finish() }
}
