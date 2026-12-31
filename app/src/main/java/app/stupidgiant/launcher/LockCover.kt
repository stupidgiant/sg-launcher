package app.stupidgiant.launcher

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager

/**
 * Our lock screen, without asking Xiaomi for the wallpaper: a layer of the accessibility helper over
 * the phone's own. It only covers. Touches go straight through to the real one, and at the first touch
 * the layer is gone, so the fingerprint, PIN, emergency call and notifications work as always.
 */
internal object LockCover {
    private const val PREFS = "lock_cover"
    fun on(c: Context) = c.getSharedPreferences(PREFS, 0).getBoolean("on", false)
    fun set(c: Context, v: Boolean) {
        c.getSharedPreferences(PREFS, 0).edit().putBoolean("on", v).apply()
        if (!v) drop()
    }

    private val handler = Handler(Looper.getMainLooper())
    private var svc: LockService? = null
    private var ear: BroadcastReceiver? = null
    private var cover: View? = null
    private var feeler: View? = null
    private var up = false

    private class Face(c: Context) : View(c) {
        private val face = LockFace(c)
        override fun onDraw(canvas: Canvas) = face.paint(canvas)
    }

    fun attach(s: LockService) {
        detach()
        svc = s
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    // built in the dark, so waking up only has to show it
                    Intent.ACTION_SCREEN_OFF -> { hide(); if (on(s)) build(s) }
                    Intent.ACTION_SCREEN_ON -> show()
                    // unlocked, or the standby clock took the screen
                    else -> drop()
                }
            }
        }
        val f = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_DREAMING_STARTED)
        }
        try { androidx.core.content.ContextCompat.registerReceiver(s, r, f, androidx.core.content.ContextCompat.RECEIVER_EXPORTED); ear = r } catch (_: Exception) {}
    }

    fun detach() {
        drop()
        ear?.let { r -> try { svc?.unregisterReceiver(r) } catch (_: Exception) {} }
        ear = null; svc = null
    }

    private fun locked(s: Context) = s.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    /** A call: that screen matters more. */
    private fun calling(s: Context) = s.getSystemService(AudioManager::class.java)?.mode.let { it != null && it != AudioManager.MODE_NORMAL }

    private fun show() {
        val s = svc ?: return
        if (!on(s) || !locked(s) || calling(s)) { drop(); return }
        if (cover?.isAttachedToWindow != true && !build(s)) return
        val v = cover ?: return
        SignalListener.sync(s)
        v.animate().cancel()
        v.alpha = 1f
        v.visibility = View.VISIBLE
        v.invalidate()
        up = true
        feel(s)
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, 400L)
    }

    private var beats = 0
    private val watch = object : Runnable {
        override fun run() {
            val s = svc ?: return
            if (!up) return
            if (!locked(s)) { drop(); return }
            if (calling(s)) { aside(); return }
            // the minute, new chats, the few pixels of drift
            if (++beats % 10 == 0) cover?.invalidate()
            handler.postDelayed(this, 400L)
        }
    }

    /** Out of the way until the screen wakes the next time. */
    fun aside() {
        if (!up) return
        up = false
        handler.removeCallbacks(watch)
        unfeel()
        cover?.animate()?.alpha(0f)?.setDuration(130L)?.withEndAction { if (!up) cover?.visibility = View.GONE }?.start()
    }

    private fun hide() {
        up = false
        handler.removeCallbacks(watch)
        unfeel()
        cover?.animate()?.cancel()
        cover?.visibility = View.GONE
    }

    private fun build(s: LockService): Boolean {
        if (cover?.isAttachedToWindow == true) return true
        cover = null
        val v = Face(s).apply { visibility = View.GONE; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { fitInsetsTypes = 0; layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }
        return try { s.getSystemService(WindowManager::class.java).addView(v, lp); cover = v; true } catch (_: Exception) { false }
    }

    /** One pixel in the corner that hears every touch outside of it, without taking any. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun feel(s: LockService) {
        unfeel()
        val v = View(s).apply { setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE || e.actionMasked == MotionEvent.ACTION_DOWN) aside(); false } }
        val lp = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        try { s.getSystemService(WindowManager::class.java).addView(v, lp); feeler = v }
        // without it nothing would take the cover away at a touch: then rather no cover
        catch (_: Exception) { drop() }
    }

    private fun unfeel() {
        val v = feeler ?: return
        feeler = null
        // often called from its own touch, so not "immediate"
        try { v.context.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Exception) {}
    }

    fun drop() {
        up = false
        handler.removeCallbacks(watch)
        unfeel()
        val v = cover ?: return
        cover = null
        v.animate().cancel()
        try { v.context.getSystemService(WindowManager::class.java).removeViewImmediate(v) } catch (_: Exception) {}
    }
}
