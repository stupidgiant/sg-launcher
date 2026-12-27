package app.stupidgiant.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Screen on its side: the panels are a column on the side you pulled, with less air at the top. */
internal val LocalWide = compositionLocalOf { false }

/** Set when typing has to happen in a screen of its own: gets the notification's key. */
internal val LocalTyping = compositionLocalOf<((String) -> Unit)?> { null }

/** What a panel can ask of the window it hangs in; null when it's a normal screen. */
internal interface PanelRope {
    /** Follow the finger, in pixels. */
    fun nudge(dy: Float)
    fun let()
    fun close()
}
internal val LocalRope = compositionLocalOf<PanelRope?> { null }

/**
 * Messages and settings over any app, as a layer of the accessibility helper instead of a screen of
 * its own: it comes down with your finger, HyperOS has no say in it, and the app under it keeps going.
 * On the lock screen the old way is used, so nothing shows before your fingerprint.
 */
object PanelWindow : PanelRope {
    private val handler = Handler(Looper.getMainLooper())
    private var svc: LockService? = null
    private var root: FrameLayout? = null
    private var owner: WindowOwner? = null
    private var lp: WindowManager.LayoutParams? = null
    private var anim: ValueAnimator? = null
    private var receiver: BroadcastReceiver? = null

    private var pull by mutableFloatStateOf(0f)
    private var left by mutableStateOf(true)
    private var sheet by mutableStateOf<String?>(null)
    private var filled by mutableStateOf(false)
    private var turn by mutableIntStateOf(0)

    /** Up, or on its way. */
    @Volatile var open = false
        private set

    private var since = 0L
    /** Another screen came up at [at] (uptime). News of one from before the pull arrives late and doesn't count. */
    internal fun covered(at: Long) { if (open && at > since) close() }

    /** From anywhere: the layer if it can, else the screen. */
    fun show(c: Context, toLeft: Boolean, start: String? = null) {
        val s = LockService.instance
        if (s != null && begin(s, toLeft, start)) settle(1f) else ShadeActivity.open(c, toLeft, start)
    }

    /** Finger down: everything is built while it's still out of sight. False = use the screen instead. */
    internal fun begin(s: LockService, toLeft: Boolean, start: String? = null): Boolean {
        if (s.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return false
        if (!ensure(s)) return false
        handler.removeCallbacksAndMessages(null)
        anim?.cancel()
        since = android.os.SystemClock.uptimeMillis()
        left = toLeft; sheet = start; pull = 0f; turn++; filled = true
        owner?.rest(false)
        flags(false)
        root?.visibility = View.VISIBLE
        return true
    }

    /** How far the finger has come from where it touched, in pixels. */
    internal fun follow(dy: Float) {
        open = true
        pull = (dy / (travel() * 0.8f)).coerceIn(0f, 1f)
    }

    /** Let go, with this speed in pixels a second. */
    internal fun release(speed: Float) {
        val fast = 500 * (root?.resources?.displayMetrics?.density ?: 3f)
        settle(if (speed > fast || pull > 0.32f && speed > -fast) 1f else 0f)
    }

    /** It was only a tap. */
    internal fun cancel() { anim?.cancel(); pull = 0f; hide() }

    private fun travel() = (root?.height ?: 0).takeIf { it > 0 }?.toFloat() ?: 2000f

    override fun nudge(dy: Float) { anim?.cancel(); pull = (pull + dy / travel()).coerceIn(0f, 1f) }
    override fun let() = settle(if (pull < 0.9f) 0f else 1f)
    override fun close() { if (open) settle(0f) }

    /** Something else is about to open: out of its way, quickly. */
    fun away() = close()

    private fun settle(to: Float) {
        anim?.cancel()
        open = to > 0f
        if (to > 0f) { flags(true); listen(true) }
        val far = kotlin.math.abs(to - pull)
        var stopped = false
        anim = ValueAnimator.ofFloat(pull, to).apply {
            duration = (90 + 190 * far).toLong()
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener { pull = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationCancel(a: Animator) { stopped = true }
                override fun onAnimationEnd(a: Animator) { if (!stopped && to == 0f) hide() }
            })
            start()
        }
    }

    private fun hide() {
        open = false
        listen(false)
        flags(false)
        root?.visibility = View.GONE
        filled = false
        // one more moment awake, so what was on it is really taken down; then it costs nothing
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ owner?.rest(true) }, 250L)
    }

    private fun flags(live: Boolean) {
        val p = lp ?: return; val v = root ?: return
        val dead = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val f = if (live) p.flags and dead.inv() else p.flags or dead
        if (f == p.flags) return
        p.flags = f
        p.screenBrightness = if (live) sleepLight(v.context) else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        try { v.context.getSystemService(WindowManager::class.java).updateViewLayout(v, p) } catch (_: Exception) {}
    }

    /** Home, recent apps or the screen going off: put it away. */
    private fun listen(on: Boolean) {
        val s = svc ?: return
        if (on && receiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_OFF) cancel() else close() }
            }
            @Suppress("DEPRECATION")
            val f = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS) }
            try { androidx.core.content.ContextCompat.registerReceiver(s, r, f, androidx.core.content.ContextCompat.RECEIVER_EXPORTED); receiver = r } catch (_: Exception) {}
        } else if (!on) {
            receiver?.let { try { s.unregisterReceiver(it) } catch (_: Exception) {} }
            receiver = null
        }
    }

    /** Built once, a few seconds after the helper starts, so the first pull is as smooth as the rest. */
    internal fun warm(s: LockService) {
        handler.postDelayed({
            if (!open && s.getSystemService(android.os.PowerManager::class.java)?.isInteractive == true && begin(s, true)) handler.postDelayed({ if (!open) cancel() }, 700L)
        }, 5000L)
    }

    private fun ensure(s: LockService): Boolean {
        if (root?.isAttachedToWindow == true && svc === s) return true
        drop()
        val o = WindowOwner { close() }
        // anything a panel starts goes over the app, so the panel steps aside
        val ctx = object : ContextWrapper(s) {
            override fun startActivity(i: Intent) = startActivity(i, null)
            override fun startActivity(i: Intent, b: Bundle?) { away(); super.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), b) }
        }
        // a service can't ask for permissions: the app's own page can
        val ask = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: androidx.core.app.ActivityOptionsCompat?) =
                    Sys.open(ctx, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri = true)
            }
        }
        val v = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(e: KeyEvent): Boolean {
                if (e.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
                if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) o.onBackPressedDispatcher.onBackPressed()
                return true
            }
        }
        v.setViewTreeLifecycleOwner(o)
        v.setViewTreeSavedStateRegistryOwner(o)
        v.addView(ComposeView(ctx).apply {
            setContent {
                CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides o, LocalActivityResultRegistryOwner provides ask, LocalRope provides PanelWindow) {
                    if (filled) key(turn) { PanelHost(this@PanelWindow.left, this@PanelWindow.sheet, { pull }) { close() } }
                }
            }
        })
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            fitInsetsTypes = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        o.start()
        return try {
            v.visibility = View.GONE
            s.getSystemService(WindowManager::class.java).addView(v, p)
            root = v; owner = o; lp = p; svc = s
            true
        } catch (_: Exception) { o.stop(); false }
    }

    fun drop() {
        handler.removeCallbacksAndMessages(null)
        anim?.cancel(); listen(false)
        open = false; filled = false
        root?.let { v -> try { v.context.getSystemService(WindowManager::class.java).removeViewImmediate(v) } catch (_: Exception) {} }
        owner?.stop()
        root = null; owner = null; lp = null; svc = null
    }
}

/**
 * Lays a panel out for the way the phone is held: full width upright, a column on its own side when
 * it lies down. [pull] is how far it's down, 0 to 1.
 */
@Composable
internal fun PanelHost(left: Boolean, sheet: String?, pull: () -> Float, thread: String? = null, close: () -> Unit) {
    val c = LocalContext.current
    BoxWithConstraints(Modifier.fillMaxSize().asleep()) {
        val wide = maxWidth > maxHeight
        val u = if (wide) maxHeight.value / 390f * 0.94f else maxWidth.value / 390f
        val d = LocalDensity.current
        val rope = LocalRope.current
        val typing: ((String) -> Unit)? = if (rope == null || Over.allowed(c) == false) null else { k -> ShadeActivity.reply(c, k); rope.close() }
        CompositionLocalProvider(LocalNight provides Modes.nightNow(c), LocalU provides u, LocalWide provides wide, LocalTyping provides typing, LocalDensity provides Density(d.density, 1f)) {
            if (thread != null) { key(thread) { ThreadOver(thread, close) }; return@CompositionLocalProvider }
            // the app underneath, dimmed; touch it to go back
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = pull() * 0.6f }.background(Color.Black).pointerInput(Unit) { detectTapGestures { close() } })
            Box(
                Modifier.align(if (left) Alignment.TopStart else Alignment.TopEnd)
                    .then(if (wide) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)).width((390 * u).dp).fillMaxHeight() else Modifier.fillMaxSize())
                    .graphicsLayer { translationY = (pull() - 1f) * size.height },
            ) {
                if (left) InboxScreen { close() } else key(sheet) { PanelScreen(sheet) { close() } }
                // over other apps there's no bar of ours, so it comes with the panel
                if (!wide && rope != null) {
                    Box(Modifier.fillMaxWidth().height(40.u()).background(Color(0xFF050505)))
                    BarContent()
                }
            }
        }
    }
}
