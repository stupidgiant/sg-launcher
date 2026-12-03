package app.stupidgiant.launcher

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.util.Locale

/** The zbar calendar's colours (zebar/wireframe styles.css and calendar.css). */
private object Z {
    val Bg = Color(0xFF161618)
    val Line = Color(0xFF5B47D6)
    val Text = Color(0xFFB9B4D8)
    val Dim = Color(0xFF8D8D96)
    val Other = Color(0xFF4A4A52)
    val Bright = Color(0xFFFFFFFF)
    val Accent = Color(0xFFFF7A33)
    val Week = Color(0xFF6B5FC0)
    val Neon = Color(0xFF39FF14)
    val OnNeon = Color(0xFF071A02)
    val Special = Color(0xFFFF2BD6)
    val Photoshop = Color(0xFF31A8FF)
    fun heat(level: Int) = when (level) {
        1 -> Line.copy(alpha = 0.22f)
        2 -> Line.copy(alpha = 0.42f)
        3 -> Line.copy(alpha = 0.68f)
        4 -> Color(0xFF6D58F0)
        else -> Color.Transparent
    }
}

/** The everyday journey, same rules as zebar/wireframe/journey.js. */
private object Journey {
    private val last: Int get() = number(Config.EVERYDAY_START.plusYears(10).minusDays(1))
    fun number(d: LocalDate) = ChronoUnit.DAYS.between(Config.EVERYDAY_START, d).toInt() + 1
    fun lastDay() = last
    fun special(d: LocalDate) = d.monthValue == 1 && d.dayOfMonth == 10

    enum class Kind { FINAL, FINALWEEK, BIG, HUNDRED, COOL }

    fun milestone(n: Int): Kind? {
        if (n < 1 || n > last) return null
        val left = last - n
        if (left == 0) return Kind.FINAL
        if (left < 7) return Kind.FINALWEEK
        val s = n.toString()
        val repdigit = s.length >= 3 && s.all { it == s[0] }
        if (n % 500 == 0 || repdigit || (n >= 1024 && n and (n - 1) == 0)) return Kind.BIG
        if (left == 1000 || left == 500 || left == 100) return Kind.BIG
        if (n % 100 == 0) return Kind.HUNDRED
        val palindrome = s.length >= 4 && s == s.reversed()
        val straight = s.length >= 3 && (s.zipWithNext().all { (a, b) -> b - a == 1 } || s.zipWithNext().all { (a, b) -> a - b == 1 })
        return if (palindrome || straight || left <= 10) Kind.COOL else null
    }

    fun next(from: Int): Int? = (maxOf(1, from)..last).firstOrNull { milestone(it) != null }
}

/** Seconds of Blender, Photoshop and rendering on one day. */
data class Work(val blender: Int, val photoshop: Int, val render: Int, val names: List<String>)

/** The same JSON zebar's work-stats.ps1 prints, if the PC drops a copy in the vault. */
fun workStats(root: File): Map<LocalDate, Work> {
    val f = File(root, "99 - System/work-stats.json")
    if (!f.exists()) return emptyMap()
    val days = JSONObject(f.readText().removePrefix("\uFEFF")).getJSONObject("days")
    return days.keys().asSequence().mapNotNull { k ->
        val d = runCatching { LocalDate.parse(k) }.getOrNull() ?: return@mapNotNull null
        val o = days.getJSONObject(k)
        val n = o.optJSONArray("n")
        d to Work(o.optInt("b"), o.optInt("p"), o.optInt("r"), (0 until (n?.length() ?: 0)).map { n!!.getString(it) })
    }.toMap()
}

/** Which days have a render in the Everydays folder: date -> newest image id. Names like 11.16.26 win over file times. */
fun renderDays(c: Context): Map<LocalDate, Long> {
    if (!photosGranted(c)) return emptyMap()
    val out = HashMap<LocalDate, Long>()
    val named = Regex("""^(\d{2})\.(\d{2})\.(\d{2})""")
    c.contentResolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_MODIFIED),
        "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
        arrayOf("${Config.EVERYDAYS_PATH}%"),
        "${MediaStore.Images.Media.DATE_MODIFIED} DESC",
    )?.use {
        while (it.moveToNext()) {
            val fromName = named.find(it.getString(1) ?: "")?.destructured?.let { (m, d, y) ->
                runCatching { LocalDate.of(2000 + y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
            }
            val date = fromName ?: Instant.ofEpochSecond(it.getLong(2)).atZone(ZoneId.systemDefault()).toLocalDate()
            out.putIfAbsent(date, it.getLong(0))
        }
    }
    return out
}

private fun heatLevel(w: Work?): Int {
    val m = ((w?.blender ?: 0) + (w?.photoshop ?: 0)) / 60
    return listOf(1, 45, 120, 240).count { m >= it }
}

private fun time(s: Int) = if (s >= 3600) "%dh%02dm".format(s / 3600, s / 60 % 60) else "${s / 60}m"

@Composable
fun ZCalendar(
    today: LocalDate, month: YearMonth, picked: LocalDate,
    work: Map<LocalDate, Work>, renders: Map<LocalDate, Long>, trips: Set<LocalDate>,
    onShift: (Int) -> Unit, onPick: (LocalDate) -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(Z.Bg).border(2.u(), Z.Line).padding(8.u()), verticalArrangement = Arrangement.spacedBy(3.u())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Arrow("<") { onShift(-1) }
            Box(Modifier.weight(1f).height(34.u()).pointerInput(Unit) { detectTapGestures(onTap = { onShift(0) }) }, contentAlignment = Alignment.Center) {
                Txt("CAL/ " + month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)).uppercase(), FMono, 12, Z.Bright)
            }
            Arrow(">") { onShift(1) }
        }
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.width(24.u()))
            listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su").forEach { Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Txt(it, FMono, 10, Z.Dim) } }
        }
        var start = month.atDay(1).minusDays(month.atDay(1).dayOfWeek.value - 1L)
        repeat(6) {
            val monday = start
            Row(Modifier.fillMaxWidth().height(32.u()), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(24.u())) { Txt("${monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)}", FMono, 9, Z.Week) }
                (0L..6L).forEach { i ->
                    val d = monday.plusDays(i)
                    Cell(d, d == today, d == picked, YearMonth.from(d) == month, heatLevel(work[d]), d in renders, d in trips) { onPick(d) }
                }
            }
            start = start.plusDays(7)
        }
        val n = Journey.number(today)
        val next = Journey.next(n + 1)
        Row(Modifier.fillMaxWidth().padding(top = 4.u()), horizontalArrangement = Arrangement.SpaceBetween) {
            Txt("DAY $n / ${Journey.lastDay()}", FMono, 11, Z.Bright)
            if (next != null) Txt("next: $next in ${next - n}d", FMono, 11, Z.Dim)
        }
    }
}

@Composable
private fun Arrow(t: String, onTap: () -> Unit) =
    Box(Modifier.size(34.u()).pointerInput(t) { detectTapGestures(onTap = { onTap() }) }, contentAlignment = Alignment.Center) { Txt(t, FMono, 16, Z.Text) }

@Composable
private fun androidx.compose.foundation.layout.RowScope.Cell(
    d: LocalDate, isToday: Boolean, picked: Boolean, inMonth: Boolean, heat: Int, rendered: Boolean, trip: Boolean, onTap: () -> Unit,
) {
    val kind = Journey.milestone(Journey.number(d))
    val special = Journey.special(d)
    val neonFill = kind == Journey.Kind.BIG || kind == Journey.Kind.FINAL
    val fill = when {
        isToday -> Z.Accent
        special -> Z.Special
        neonFill -> Z.Neon
        else -> Z.heat(heat)
    }
    val ring = when {
        picked -> Z.Bright
        kind == Journey.Kind.BIG || kind == Journey.Kind.FINAL || kind == Journey.Kind.FINALWEEK -> Z.Neon
        kind == Journey.Kind.HUNDRED -> Z.Accent
        kind == Journey.Kind.COOL -> Z.Line
        else -> Color.Transparent
    }
    val ink = when {
        isToday -> Z.Bg
        special -> Z.Bright
        neonFill -> Z.OnNeon
        !inMonth -> Z.Other
        heat > 1 -> Z.Bright
        else -> Z.Text
    }
    Box(
        Modifier.weight(1f).height(30.u()).padding(horizontal = 2.u()).background(fill).border(1.u(), ring)
            .pointerInput(d) { detectTapGestures(onTap = { onTap() }) },
        contentAlignment = Alignment.Center,
    ) {
        Txt("${d.dayOfMonth}", FMono, 11, ink)
        if (rendered) Box(Modifier.align(Alignment.TopEnd).padding(2.u()).size(4.u()).background(ink))
        if (trip) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.u()).background(B.Travel))
    }
}

/** The tapped day: journey number, milestone, time worked and that day's render. */
@Composable
fun DayPeek(d: LocalDate, today: LocalDate, work: Work?, render: Long?) {
    val ctx = LocalContext.current
    val image by produceState<ImageBitmap?>(null, render) {
        value = render?.let { id ->
            withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.loadThumbnail(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id), Size(720, 720), null).asImageBitmap()
                }.getOrNull()
            }
        }
    }
    val n = Journey.number(d)
    Column(Modifier.fillMaxWidth().background(Z.Bg).border(1.u(), Z.Line).padding(8.u()), verticalArrangement = Arrangement.spacedBy(5.u())) {
        Txt("${d.format(DAY_FMT).uppercase()}  ·  EVERYDAY $n", FMono, 12, Z.Bright)
        Journey.milestone(n)?.let { Txt("MILESTONE · ${it.name}", FMono, 10, Z.Neon) }
        if (Journey.special(d)) Txt("A SPECIAL DAY", FMono, 10, Z.Special)
        if (work != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.u())) {
                Txt("bl ${time(work.blender)}", FMono, 11, Z.Text)
                Txt("ps ${time(work.photoshop)}", FMono, 11, Z.Photoshop)
                Txt("render ${time(work.render)}", FMono, 11, Z.Dim)
            }
            work.names.take(3).forEach { Txt(it, FMono, 10, Z.Dim) }
        } else Txt("no work time from the PC yet", FMono, 10, Z.Dim)
        val shown = image
        if (shown != null) Image(shown, null, Modifier.fillMaxWidth().height(180.u()), contentScale = ContentScale.Crop)
        else if (render == null) Txt(if (d.isAfter(today)) "still ahead" else "no render on this phone", FMono, 10, Z.Dim)
    }
}
