package app.stupidgiant.launcher

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * The temperature at a glance: now, today's high and low, and the day's hourly curve (Open-Meteo, no key).
 * The place is the one already stamped in today's daily note; the last forecast is kept on the phone,
 * so offline it still shows (dimmed once it is more than 6 hours old).
 */
object Weather {
    data class W(val now: Int, val hi: Int, val lo: Int, val hours: List<Float>, val at: Long, val day: String)

    val state = mutableStateOf<W?>(null)
    private val busy = AtomicBoolean(false)
    private const val FRESH_MS = 30 * 60_000L

    private fun file(c: Context) = File(c.filesDir, "weather.json")
    private fun prefs(c: Context) = c.getSharedPreferences("weather", Context.MODE_PRIVATE)

    fun parse(json: String, at: Long): W? = try {
        val o = JSONObject(json)
        val h = o.getJSONObject("hourly").getJSONArray("temperature_2m")
        val hours = List(h.length()) { h.optDouble(it, Double.NaN).toFloat() }.filter { !it.isNaN() }
        val d = o.getJSONObject("daily")
        W(
            o.getJSONObject("current").getDouble("temperature_2m").roundToInt(),
            d.getJSONArray("temperature_2m_max").getDouble(0).roundToInt(),
            d.getJSONArray("temperature_2m_min").getDouble(0).roundToInt(),
            hours, at, o.getJSONObject("daily").getJSONArray("time").optString(0),
        )
    } catch (_: Exception) { null }

    /** Reads the saved forecast into [state] (cheap; safe to call from composition). */
    fun restore(c: Context) {
        if (state.value != null) return
        val f = file(c)
        if (f.exists()) state.value = parse(f.readText(), f.lastModified())
    }

    private fun coords(c: Context): Pair<Double, Double>? {
        val root = Vault.root(c)
        val raw = root?.let { Habits.read(Vault.daily(it, LocalDate.now(), create = false))["location"] }.orEmpty()
        val n = Regex("""-?\d+(\.\d+)?""").findAll(raw).map { it.value.toDouble() }.toList()
        if (n.size >= 2) {
            prefs(c).edit().putString("lat", n[0].toString()).putString("lon", n[1].toString()).apply()
            return n[0] to n[1]
        }
        val p = prefs(c)
        val la = p.getString("lat", null)?.toDoubleOrNull(); val lo = p.getString("lon", null)?.toDoubleOrNull()
        return if (la != null && lo != null) la to lo else null
    }

    /** Fetches a new forecast if the saved one is older than 30 minutes (or is from another day). Does nothing offline. */
    fun refresh(c: Context) {
        val app = c.applicationContext
        val cur = state.value
        if (cur != null && System.currentTimeMillis() - cur.at < FRESH_MS && cur.day == LocalDate.now().toString()) return
        if (!busy.compareAndSet(false, true)) return
        Thread {
            try {
                val (la, lo) = coords(app) ?: return@Thread
                val u = "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f".format(Locale.US, la, lo) +
                    "&current=temperature_2m&hourly=temperature_2m&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1"
                val conn = URL(u).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                conn.setRequestProperty("User-Agent", "SG-Launcher")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val now = System.currentTimeMillis()
                parse(body, now)?.let { file(app).writeText(body); state.value = it }
            } catch (_: Exception) {
            } finally { busy.set(false) }
        }.start()
    }
}

/**
 * Sits on the clock's bottom rail between the date and the day bar: the temperature now, and the day's
 * curve with a dot where you are. [hour] is the clock's hour, so the dot moves.
 */
@Composable
fun BoxScope.WeatherRail(hour: Int, color: Color) {
    val w by Weather.state
    val d = w ?: return
    val stale = System.currentTimeMillis() - d.at > 6 * 3600_000L
    val c = (if (LocalNight.current) LocalAccent.current else color).let { if (stale) it.copy(alpha = 0.5f) else it }
    Abs(l = 108, t = 118) { Txt("${d.now}°", FAnton, 19, c, 0f, 1.1f) }
    Abs(l = 108, t = 108) { Txt("↑${d.hi} ↓${d.lo}", FMono, 7, c, 0.06f) }
    val hs = d.hours
    if (hs.size >= 2) Canvas(Modifier.offset(142.u(), 118.u()).size(68.u(), 22.u())) {
        val lo = hs.min(); val hi = hs.max(); val span = (hi - lo).coerceAtLeast(1f)
        fun pt(i: Int) = Offset(size.width * i / (hs.size - 1), size.height - (hs[i] - lo) / span * size.height)
        val p = Path()
        for (i in hs.indices) { val o = pt(i); if (i == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }
        drawPath(p, c.copy(alpha = 0.7f), style = Stroke(1.5f))
        drawCircle(c, 3.2f, pt(hour.coerceIn(0, hs.size - 1)))
    }
}
