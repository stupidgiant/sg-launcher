package app.stupidgiant.launcher

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.content.res.ResourcesCompat

/**
 * Our volume pop-up in place of the phone's. The accessibility helper takes the volume keys, moves
 * the media volume itself and slides this in from the right. The keys are left alone on the lock
 * screen (camera shortcut), in calls, while something rings or an alarm sounds, and in the camera.
 */
object VolumePop {
    private const val PREFS = "volume_pop"
    fun on(c: Context) = c.getSharedPreferences(PREFS, 0).getBoolean("on", true)
    fun set(c: Context, v: Boolean) = c.getSharedPreferences(PREFS, 0).edit().putBoolean("on", v).apply()

    private val handler = Handler(Looper.getMainLooper())
    private var held = 0
    private var repeat: Runnable? = null
    private var view: VolumeView? = null
    private val hide = Runnable { leave() }

    private fun ours(s: AccessibilityService, front: String?): Boolean {
        if (!on(s)) return false
        if (s.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return false
        val am = s.getSystemService(AudioManager::class.java)
        if (am.mode != AudioManager.MODE_NORMAL) return false
        if (front != null && ("camera" in front || "clock" in front)) return false
        return am.activePlaybackConfigurations.none {
            it.audioAttributes.usage == AudioAttributes.USAGE_ALARM || it.audioAttributes.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
        }
    }

    /** True = the key was ours and the phone never sees it. */
    fun key(s: AccessibilityService, e: KeyEvent, front: String?): Boolean {
        val dir = when (e.keyCode) { KeyEvent.KEYCODE_VOLUME_UP -> 1; KeyEvent.KEYCODE_VOLUME_DOWN -> -1; else -> return false }
        if (e.action == KeyEvent.ACTION_UP) {
            val mine = held == e.keyCode
            if (mine) { held = 0; repeat?.let { handler.removeCallbacks(it) }; repeat = null }
            return mine
        }
        if (held == e.keyCode) return true
        if (!ours(s, front)) return false
        held = e.keyCode
        repeat?.let { handler.removeCallbacks(it) }
        step(s, dir)
        // keep moving while it's held
        repeat = object : Runnable {
            override fun run() { if (held != 0) { step(s, dir); handler.postDelayed(this, 80L) } }
        }.also { handler.postDelayed(it, 420L) }
        return true
    }

    private fun step(s: AccessibilityService, dir: Int) {
        try {
            val am = s.getSystemService(AudioManager::class.java)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val now = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (now + dir * maxOf(1, max / 15)).coerceIn(0, max), 0)
        } catch (_: Exception) {
        }
        show(s)
    }

    private fun show(s: AccessibilityService) {
        val v = view ?: VolumeView(s).also { nv ->
            val d = s.resources.displayMetrics.density
            val lp = WindowManager.LayoutParams(
                (VolumeView.W * d).toInt(), (VolumeView.H * d).toInt(),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL; x = (6 * d).toInt(); y = if (s.resources.displayMetrics.let { it.widthPixels > it.heightPixels }) 0 else (-40 * d).toInt() }
            try { s.getSystemService(WindowManager::class.java).addView(nv, lp) } catch (_: Exception) { return }
            nv.translationX = VolumeView.W * d
            view = nv
        }
        v.animate().cancel()
        v.animate().translationX(0f).setDuration(170).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        v.refresh()
        stay()
    }

    /** Touched or stepped: another moment on screen. */
    fun stay() { handler.removeCallbacks(hide); handler.postDelayed(hide, 1700L) }

    private fun leave() {
        val v = view ?: return
        v.animate().translationX(v.width.toFloat()).setDuration(160).withEndAction { remove(v) }.start()
    }

    private fun remove(v: VolumeView) {
        try { v.context.getSystemService(WindowManager::class.java).removeView(v) } catch (_: Exception) {}
        if (view === v) view = null
    }

    fun drop() {
        held = 0
        handler.removeCallbacksAndMessages(null)
        view?.let { it.animate().cancel(); remove(it) }
    }
}

/** The light bar's sibling: orange rising through 音量, with the ringer and the sound output under it. */
internal class VolumeView(c: Context) : View(c) {
    companion object {
        /** The window is a little wider than the strip, so it's still easy to grab. */
        const val W = 46f; const val H = 328f
        private const val BAR = 28f; private const val CARD = 236f
    }

    private val d = resources.displayMetrics.density
    private val anton = ResourcesCompat.getFont(c, R.font.anton)
    private val dot = ResourcesCompat.getFont(c, R.font.dotgothic16)
    private val am = c.getSystemService(AudioManager::class.java)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private var target = 0f
    private var level = -1f
    private var away = false

    private val pink = 0xFFFF2E93.toInt()
    private val paper = 0xFFF2F1EC.toInt()
    private val poster = 0xFFFF5A1F.toInt()
    private val black = 0xFF090909.toInt()
    private val pale = 0xFFFFE9DC.toInt()

    /** Black with thin lines at night, like the tiles; warm and dim in sleep mode. */
    internal var night = Modes.nightNow(c)
    private val hush = 0xFF9C9C95.toInt()
    init { setRenderEffect(sleepEffect(c)) }

    fun refresh() {
        target = am.getStreamVolume(AudioManager.STREAM_MUSIC) / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
        if (level < 0f) level = target
        away = Audio.current(context).kind != "PHONE"
        invalidate()
    }

    /** Centred on the strip. */
    private fun text(cv: Canvas, s: String, y: Float, size: Float, color: Int, f: android.graphics.Typeface?) {
        p.typeface = f; p.textSize = size * d; p.color = color; p.textAlign = Paint.Align.CENTER
        cv.drawText(s, (W - BAR / 2) * d, y * d, p)
    }

    private inline fun card(cv: Canvas, top: Float, bottom: Float, color: Int, line: Int, draw: () -> Unit) {
        cv.save()
        clip.reset(); clip.addRoundRect(RectF((W - BAR) * d, top * d, W * d, bottom * d), 5 * d, 5 * d, Path.Direction.CW)
        cv.clipPath(clip); cv.drawColor(if (night) 0xFF000000.toInt() else color); draw(); cv.restore()
        if (night) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = line
            cv.drawRoundRect(RectF((W - BAR + 0.75f) * d, (top + 0.75f) * d, (W - 0.75f) * d, (bottom - 0.75f) * d), 5 * d, 5 * d, p)
            p.style = Paint.Style.FILL
        }
    }

    override fun onDraw(cv: Canvas) {
        level += (target - level) * 0.35f
        if (kotlin.math.abs(target - level) > 0.002f) postInvalidateOnAnimation() else level = target

        card(cv, 0f, CARD, 0xFF2A1408.toInt(), 0xFF8A3A1C.toInt()) {
            p.color = if (night) 0xFF7A2D12.toInt() else poster
            cv.drawRect(0f, CARD * d * (1f - level), width.toFloat(), CARD * d, p)
            text(cv, "${Math.round(target * 100)}", 20f, 14f, pale, anton)
            text(cv, "音", 204f, 20f, pale, dot)
            text(cv, "量", 226f, 20f, pale, dot)
        }
        val (icon, ring) = when (am.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "silent" to "静"
            AudioManager.RINGER_MODE_VIBRATE -> "vibrate" to "振"
            else -> "ring" to "鳴"
        }
        val on = if (night) hush else black
        card(cv, 242f, 282f, paper, hush) { icon(cv, icon, 247f, on); text(cv, ring, 277.5f, 11f, on, dot) }
        // where the sound goes; pink when it isn't the phone itself
        val ink = if (night) (if (away) 0xFFC2327A.toInt() else hush) else if (away) black else paper
        card(cv, 288f, 328f, if (away) pink else 0xFF1E1E1C.toInt(), if (away) ink else 0xFF34342F.toInt()) { icon(cv, if (away) "phones" else "speaker", 293f, ink); text(cv, "出", 323.5f, 11f, ink, dot) }
    }

    private val shapes = HashMap<String, Path>()

    private fun icon(cv: Canvas, name: String, top: Float, color: Int) {
        val shape = shapes.getOrPut(name) { androidx.core.graphics.PathParser.createPathFromPathData(SgIcons.D.getValue(name)) }
        val k = 18f * d / 24f
        cv.save(); cv.translate((W - BAR / 2 - 9f) * d, top * d); cv.scale(k, k)
        p.color = color; cv.drawPath(shape, p); cv.restore()
    }

    private var sliding = false

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        VolumePop.stay()
        val y = e.y / d
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sliding = y < CARD; if (sliding) slide(y) }
            MotionEvent.ACTION_MOVE -> if (sliding) slide(y)
            MotionEvent.ACTION_UP -> if (!sliding) {
                if (y in 239f..285f) { Sys.cycleRinger(context); refresh() }
                else if (y > 285f) { VolumePop.drop(); PanelWindow.show(context, false, "out") }
            }
        }
        return true
    }

    private fun slide(y: Float) {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round((1f - y / CARD).coerceIn(0f, 1f) * max), 0) } catch (_: Exception) {}
        refresh()
    }
}
