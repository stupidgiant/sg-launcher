package app.stupidgiant.launcher

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.BatteryManager
import android.service.dreams.DreamService
import android.view.View
import androidx.core.content.res.ResourcesCompat
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Minutes left until midnight, and how much of the day has gone (0..1). */
fun untilMidnight(now: LocalDateTime = LocalDateTime.now()): Pair<Int, Float> {
    val left = Duration.between(now, now.toLocalDate().plusDays(1).atStartOfDay()).toMinutes().toInt()
    return left to (1f - left / 1440f).coerceIn(0f, 1f)
}

fun hoursMinutes(m: Int) = if (m < 60) "${m}M" else "%dH %02dM".format(m / 60, m % 60)

/**
 * SG STANDBY: Android's screen saver, shown while the phone charges (wireless pad included) when it's
 * picked in Settings > Display > Screen saver. Black and orange like the launcher at night: the time,
 * how long until midnight as a bar of the day's 24 hours, and the Focus timer if one is running.
 * It drifts a few pixels each minute so nothing burns in. A tap wakes the phone.
 */
class FocusDream : DreamService() {
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false
        setContentView(StandbyView(this))
    }
}

class StandbyView(c: Context) : View(c) {
    private val orange = 0xFFFF7635.toInt()
    private val dim = 0x55FF7635
    private fun font(id: Int) = ResourcesCompat.getFont(context, id) ?: Typeface.DEFAULT
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font(R.font.anton); color = orange }
    private val mono = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font(R.font.jetbrains_mono); color = orange; letterSpacing = 0.12f }
    private val pixel = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = font(R.font.dotgothic16); color = orange }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = orange }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dim; style = Paint.Style.STROKE }
    private val tick = object : Runnable { override fun run() { invalidate(); postDelayed(this, 30_000) } }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }

    override fun onDraw(cv: Canvas) {
        cv.drawColor(0xFF000000.toInt())
        val w = width.toFloat(); val h = height.toFloat()
        val now = LocalDateTime.now()
        // drift: a different few pixels every minute
        val m = now.minute + now.hour * 60
        val dx = ((m * 37) % 25 - 12) * resources.displayMetrics.density
        val dy = ((m * 53) % 25 - 12) * resources.displayMetrics.density
        cv.save(); cv.translate(dx, dy)

        val pad = w * 0.08f
        val u = w / 390f
        var y = h * 0.22f

        mono.textSize = 11 * u
        cv.drawText(now.format(DateTimeFormatter.ofPattern("EEEE dd MMM", Locale.ENGLISH)).uppercase(), pad, y, mono)
        pixel.textSize = 13 * u
        cv.drawText("[ 待機 ]", w - pad - pixel.measureText("[ 待機 ]"), y, pixel)

        big.textSize = 150 * u
        y += 150 * u
        cv.drawText(now.format(DateTimeFormatter.ofPattern("HH:mm")), pad - 6 * u, y, big)

        // until midnight
        val (left, gone) = untilMidnight(now)
        y += 46 * u
        cv.drawText("TILL MIDNIGHT", pad, y, mono)
        big.textSize = 44 * u
        y += 48 * u
        cv.drawText(hoursMinutes(left), pad, y, big)

        // the day as 24 cells: spent ones filled, the current one part-filled, the rest outlined
        y += 22 * u
        val cells = 24; val gap = 3 * u
        val cw = (w - pad * 2 - gap * (cells - 1)) / cells
        val ch = 26 * u
        line.strokeWidth = 1.5f * u
        val hourNow = gone * cells
        for (i in 0 until cells) {
            val x = pad + i * (cw + gap)
            val r = RectF(x, y, x + cw, y + ch)
            when {
                i + 1 <= hourNow -> { fill.alpha = 90; cv.drawRect(r, fill) }
                i < hourNow -> { fill.alpha = 255; cv.drawRect(RectF(x, y, x + cw * (hourNow - i), y + ch), fill); cv.drawRect(r, line) }
                else -> cv.drawRect(r, line)
            }
        }
        fill.alpha = 255
        mono.textSize = 8 * u
        y += ch + 14 * u
        listOf(0, 6, 12, 18).forEach { hr -> cv.drawText("%02d".format(hr), pad + hr * (cw + gap), y, mono) }

        // Focus, if a timer is running
        val end = Focus.endAt(context)
        val nowMs = System.currentTimeMillis()
        mono.textSize = 11 * u
        y += 40 * u
        if (end > nowMs) {
            val fl = ((end - nowMs) / 60000L).toInt()
            cv.drawText("FOCUS · ${hoursMinutes(fl)} LEFT · ENDS ${LocalTime.now().plusMinutes(fl.toLong()).format(DateTimeFormatter.ofPattern("HH:mm"))}", pad, y, mono)
            y += 20 * u
        }
        // battery
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: -1
        val plug = b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val how = when (plug) { BatteryManager.BATTERY_PLUGGED_WIRELESS -> "ON THE PAD"; 0 -> "ON BATTERY"; else -> "CHARGING" }
        if (lvl >= 0) cv.drawText("$lvl% · $how", pad, y, mono)
        cv.restore()
    }
}
