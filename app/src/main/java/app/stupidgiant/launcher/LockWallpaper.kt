package app.stupidgiant.launcher

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import androidx.core.content.res.ResourcesCompat
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The AMOLED lock screen, as a live wallpaper: pure black, thin outlines, outlined clock,
 * people waiting and the Everyday counter. It only draws while it's on screen, once a minute,
 * and nudges everything a few pixels each minute so nothing burns into the panel.
 */
class LockWallpaper : WallpaperService() {

    override fun onCreateEngine(): Engine = LockEngine()

    companion object {
        fun isActive(c: Context) = WallpaperManager.getInstance(c).wallpaperInfo?.packageName == c.packageName

        fun pick(c: Context) {
            val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(c, LockWallpaper::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { c.startActivity(i) } catch (e: Exception) {
                c.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    inner class LockEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private var visible = false
        private val draw = Runnable { frame() }

        private val anton: Typeface = ResourcesCompat.getFont(this@LockWallpaper, R.font.anton) ?: Typeface.DEFAULT_BOLD
        private val archivo: Typeface = (ResourcesCompat.getFont(this@LockWallpaper, R.font.archivo) ?: Typeface.DEFAULT).let { Typeface.create(it, 800, false) }
        private val mono: Typeface = ResourcesCompat.getFont(this@LockWallpaper, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
        private val pixel: Typeface = ResourcesCompat.getFont(this@LockWallpaper, R.font.dotgothic16) ?: Typeface.MONOSPACE

        private val lime = 0xFFC6FF00.toInt()
        private val paper = 0xFFD6D6CF.toInt()
        private val grey = 0xFF77776F.toInt()
        private val line = 0xFF3A3A37.toInt()
        private val silver = 0xFFBDBDB6.toInt()
        private val red = 0xFFFF3A1D.toInt()
        private val purple = 0xFF6A2CFF.toInt()
        private val orange = 0xFFFF7A00.toInt()

        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val sleepFilter = android.graphics.ColorMatrixColorFilter(sleepMatrix())
        private var fx: android.graphics.ColorFilter? = null

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            handler.removeCallbacks(draw)
            if (v) frame()
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            frame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(draw)
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            handler.removeCallbacks(draw)
            super.onDestroy()
        }

        private fun frame() {
            val holder = surfaceHolder
            var c: Canvas? = null
            try {
                c = holder.lockCanvas()
                if (c != null) paint(c)
            } catch (_: Exception) {
            } finally {
                try { if (c != null) holder.unlockCanvasAndPost(c) } catch (_: Exception) {}
            }
            handler.removeCallbacks(draw)
            if (visible) {
                // next redraw on the next minute (or sooner, to catch new chats)
                val ms = 60_000L - System.currentTimeMillis() % 60_000L
                handler.postDelayed(draw, minOf(ms + 50, 20_000L))
            }
        }

        // ---------- drawing helpers, in the same 390 x 844 units as the launcher ----------
        private var s = 1f
        private var ox = 0f
        private var oy = 0f

        private fun box(x: Float, y: Float, w: Float, h: Float, color: Int, width: Float = 1.5f) {
            p.reset(); p.isAntiAlias = true; p.colorFilter = fx
            p.style = Paint.Style.STROKE; p.strokeWidth = width * s; p.color = color
            val hw = width * s / 2
            c.drawRect(RectF(ox + x * s + hw, oy + y * s + hw, ox + (x + w) * s - hw, oy + (y + h) * s - hw), p)
        }

        private fun fill(x: Float, y: Float, w: Float, h: Float, color: Int) {
            p.reset(); p.colorFilter = fx; p.style = Paint.Style.FILL; p.color = color
            c.drawRect(ox + x * s, oy + y * s, ox + (x + w) * s, oy + (y + h) * s, p)
        }

        /** Text whose line box (size x lh) starts at [top], glyphs centred in it like the design canvas. */
        private fun text(str: String, tf: Typeface, size: Float, color: Int, x: Float, top: Float,
                         lh: Float = 1.1f, spacing: Float = 0f, stroke: Float = 0f, right: Boolean = false) {
            p.reset(); p.isAntiAlias = true; p.colorFilter = fx
            p.typeface = tf; p.textSize = size * s; p.color = color; p.letterSpacing = spacing
            if (stroke > 0f) { p.style = Paint.Style.STROKE; p.strokeWidth = stroke * s } else p.style = Paint.Style.FILL
            val fm = p.fontMetrics
            val box = size * lh * s
            val base = oy + top * s + (box - (fm.descent - fm.ascent)) / 2f - fm.ascent
            val px = if (right) ox + x * s - p.measureText(str) else ox + x * s
            c.drawText(str, px, base, p)
        }

        private fun vtext(str: String, tf: Typeface, size: Float, color: Int, x: Float, y: Float, spacing: Float = 0f) {
            c.save()
            c.rotate(90f, ox + x * s, oy + y * s)
            text(str, tf, size, color, x, y - size * 1.1f, spacing = spacing)
            c.restore()
        }

        private fun stripes(x: Float, y: Float, w: Float, h: Float, color: Int, period: Float = 8f) {
            if (fx != null) return
            c.save()
            c.clipRect(ox + x * s, oy + y * s, ox + (x + w) * s, oy + (y + h) * s)
            p.reset(); p.isAntiAlias = true; p.colorFilter = fx; p.color = color; p.strokeWidth = 2f * s
            var k = -h
            while (k < w + h) {
                c.drawLine(ox + (x + k) * s, oy + (y + h) * s, ox + (x + k + h) * s, oy + y * s, p)
                k += period
            }
            c.restore()
        }

        private fun barcode(x: Float, y: Float, w: Float, h: Float, color: Int) {
            if (fx != null) return
            val pat = intArrayOf(4, 1, 5, 2, 1, 4, 1, 6, 2, 1, 4, 2, 1, 5, 1, 3, 2, 1, 5, 2)
            var cx = 0f; var i = 0
            while (cx < w) {
                val bw = minOf(pat[i % pat.size].toFloat(), w - cx)
                fill(x + cx, y, bw, h, color)
                cx += bw + 2f + (pat[(i + 3) % pat.size] % 3)
                i++
            }
        }

        private lateinit var c: Canvas

        private fun paint(canvas: Canvas) {
            c = canvas
            c.drawColor(Color.BLACK)
            val w = c.width.toFloat(); val h = c.height.toFloat()
            s = minOf(w / 390f, h / 844f)
            // centre the 390 x 844 layout; then drift a few px per minute against burn-in
            val now = LocalDateTime.now()
            val o = Ui.nightOverride.intValue
            val sleep = o == 3 || (o == 0 && inWindow(now.toLocalTime(), Config.SLEEP_START, Config.SLEEP_END))
            fx = if (sleep) sleepFilter else null
            val m = now.minute
            ox = (w - 390f * s) / 2f + ((m % 7) - 3) * s
            oy = (h - 844f * s) / 2f + (((m / 7) % 7) - 3) * s

            val hh = now.format(DateTimeFormatter.ofPattern("HH"))
            val mm = now.format(DateTimeFormatter.ofPattern("mm"))
            val date = now.format(DateTimeFormatter.ofPattern("EEEE dd.MM.yyyy", Locale.ENGLISH)).uppercase()
            val day = ChronoUnit.DAYS.between(Config.EVERYDAY_START, now.toLocalDate()) + 1
            val waiting = SignalListener.waiting.value
            val battery = try {
                registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let {
                    val l = it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = it.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (l >= 0 && sc > 0) l * 100 / sc else null
                }
            } catch (_: Exception) { null }

            // --- clock
            box(6f, 40f, 378f, 424f, line)
            text(hh, anton, 186f, lime, 12f, 20f, lh = 0.9f, spacing = -0.016f, stroke = 2f)
            text(mm, anton, 186f, lime, 12f, 20f + 186f * 0.9f, lh = 0.9f, spacing = -0.016f, stroke = 2f)
            text("[ ロック ]", pixel, 15f, lime, 374f, 48f, right = true)
            vtext("SG-02 / LOCKED · AMOLED · GRID 6×N", mono, 8f, grey, 352f, 76f, 0.14f)
            vtext("LIT PIXELS ~6% · BATTERY ${battery ?: "--"}%", mono, 8f, grey, 338f, 76f, 0.14f)
            stripes(367f, 76f, 9f, 300f, lime)
            text(date, archivo, 20f, paper, 18f, 464f - 34f - 22f)
            text("NOTHING NEW EXCEPT PEOPLE.", mono, 9f, grey, 18f, 464f - 12f - 12f, spacing = 0.14f)

            // --- people waiting
            box(6f, 468f, 378f, 112f, lime)
            text("%02d".format(waiting), anton, 98f, lime, 16f, 470f)
            text("PEOPLE WAITING", archivo, 24f, lime, 138f, 488f)
            text("NO NAMES · NO PREVIEWS · NO BADGES", mono, 9f, grey, 140f, 522f, spacing = 0.1f)
            text("チャット", pixel, 14f, lime, 374f, 556f, right = true)

            // --- locked
            box(6f, 584f, 186f, 130f, silver)
            text("LOCKED", anton, 56f, red, 16f, 592f, lh = 1f)
            text("ロック中", pixel, 18f, silver, 18f, 654f)
            text("STATE 04/04", mono, 8f, silver, 182f, 698f, spacing = 0.12f, right = true)

            // --- everyday counter
            box(196f, 584f, 188f, 130f, purple)
            barcode(206f, 594f, 168f, 40f, purple)
            text("EVERYDAY · DAY", mono, 8f, orange, 206f, 642f, spacing = 0.14f)
            text("$day", anton, 56f, orange, 206f, 652f)

            // --- silent strip
            box(6f, 718f, 378f, 42f, orange)
            stripes(6f, 718f, 378f, 6f, orange)
            text("EVERYTHING ELSE IS SILENT · EVERYTHING ELSE IS SILENT", mono, 9f, orange, 16f, 738f, spacing = 0.16f)

            // --- unlock hint
            box(6f, 764f, 378f, 58f, silver)
            text("▲  SWIPE UP · UNLOCK", archivo, 20f, silver, 20f, 780f, spacing = 0.04f)
            text("解除", pixel, 14f, silver, 370f, 784f, right = true)
        }
    }
}
