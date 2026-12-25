package app.stupidgiant.launcher

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.util.Size as PixelSize
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** One year out of THE VAULT, the renders folder and the CD wall. A zero means "nothing found", and its page is left out. */
class YearData(
    val year: Int,
    /** The Everyday number reached, and which days have a render. */
    val number: Int, val made: Set<LocalDate>, val wall: List<ImageBitmap>,
    val km: Int, val towns: List<Pair<String, Int>>,
    val glasses: Int, val best: Map<String, Int>,
    val done: Int, val notes: Int,
    val records: Int, val covers: List<ImageBitmap>, val artists: List<Pair<String, Int>>,
)

object YearReview {
    val show = MutableStateFlow<Int?>(null)

    /** Until mid January it's still about the year that just ended. */
    fun current(today: LocalDate = LocalDate.now()) = if (today.monthValue == 1 && today.dayOfMonth <= 14) today.year - 1 else today.year

    /** From 18:00 on December 31, once. */
    fun eve(c: Context, now: LocalDateTime = LocalDateTime.now()) {
        if (now.monthValue != 12 || now.dayOfMonth != 31 || now.hour < 18) return
        val p = c.getSharedPreferences("year", 0)
        if (p.getInt("shown", 0) == now.year) return
        p.edit().putInt("shown", now.year).apply()
        show.value = now.year
    }

    suspend fun load(c: Context, year: Int): YearData = withContext(Dispatchers.IO) {
        val today = LocalDate.now()
        val end = minOf(LocalDate.of(year, 12, 31), today)
        val start = LocalDate.of(year, 1, 1)
        val days = (0..ChronoUnit.DAYS.between(start, end)).map { start.plusDays(it) }

        val inGallery = runCatching { renderDays(c) }.getOrDefault(emptyMap()).filterKeys { it.year == year }
        val inFolder = withTimeoutOrNull(15_000) { runCatching { EverydayCounter.daysOf(c, year) }.getOrNull() }.orEmpty()
        val sorted = inGallery.toSortedMap().values.toList()
        val pick = if (sorted.size <= WALL) sorted else (0 until WALL).map { sorted[it * (sorted.size - 1) / (WALL - 1)] }
        val wall = pick.mapNotNull { id ->
            runCatching { c.contentResolver.loadThumbnail(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id), PixelSize(256, 256), null).asImageBitmap() }.getOrNull()
        }

        var km = 0.0; var at: Pair<Double, Double>? = null
        val towns = HashMap<String, Int>()
        var glasses = 0; var done = 0; var notes = 0
        val root = runCatching { Vault.root(c) }.getOrNull()
        if (root != null) for (d in days) {
            val f = Vault.dailyFile(root, d)
            if (!f.exists()) continue
            runCatching {
                notes++
                val m = Habits.read(f)
                glasses += m["WaterIntake"]?.toIntOrNull() ?: 0
                m["place"]?.substringAfterLast(",")?.trim()?.takeIf { it.isNotEmpty() }?.let { towns[it] = (towns[it] ?: 0) + 1 }
                val n = Regex("""-?\d+\.\d+""").findAll(m["location"].orEmpty()).map { it.value.toDouble() }.toList()
                if (n.size >= 2) {
                    at?.let { (a, b) -> km += haversineKm(a, b, n[0], n[1]).takeIf { it > 1.0 } ?: 0.0 }
                    at = n[0] to n[1]
                }
                done += f.readLines().count { it.trimStart().startsWith("- [x]", true) }
            }
        }
        val best = root?.let { runCatching { Habits.best(it, days) }.getOrNull() }.orEmpty()

        runCatching { Spotify.init(c) }
        val added = Spotify.albums.value.filter { it.added.startsWith("$year") }.sortedByDescending { it.added }
        YearData(
            year, (ChronoUnit.DAYS.between(Config.EVERYDAY_START, end) + 1).toInt(), inGallery.keys + inFolder, wall,
            km.toInt(), towns.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
            glasses, best, done, notes,
            added.size, added.take(9).mapNotNull { runCatching { Covers.load(c, it.id) }.getOrNull() },
            added.groupingBy { it.artist }.eachCount().entries.sortedByDescending { it.value }.take(3).map { it.key to it.value },
        )
    }

    /** The last page as a picture, handed to whatever app you pick. */
    fun share(c: Context, b: Bitmap, year: Int) {
        val f = File(c.cacheDir, "SG-$year.png")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(c, c.packageName + ".files", f)
        c.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri("", uri) },
                "$year",
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }
}

private const val WALL = 24
private const val PAGE_MS = 6500f

internal enum class YearPage { COVER, EVERYDAYS, WALL, PLACES, HABITS, RECORDS, DONE, POSTER }

internal fun yearPages(d: YearData) = YearPage.entries.filter {
    when (it) {
        YearPage.WALL -> d.wall.size >= 6
        YearPage.PLACES -> d.towns.isNotEmpty()
        YearPage.HABITS -> d.glasses > 0 || d.best.values.any { n -> n > 0 }
        YearPage.RECORDS -> d.records > 0
        YearPage.DONE -> d.notes > 0
        else -> true
    }
}

/** Runs like a story: tap right or left to move, hold to stop the clock, back to leave. */
@Composable
fun YearOverlay() {
    val year = YearReview.show.collectAsState().value ?: return
    val c = LocalContext.current
    fun close() { YearReview.show.value = null }
    BackHandler { close() }
    val data by produceState<YearData?>(null, year) { value = YearReview.load(c.applicationContext, year) }
    val d = data
    var page by remember(year) { mutableIntStateOf(0) }
    var held by remember { mutableStateOf(false) }
    val time = remember { mutableFloatStateOf(0f) }
    val pages = remember(d) { d?.let { yearPages(it) } ?: listOf(YearPage.COVER) }
    LaunchedEffect(page, d) {
        if (page > 0 || d == null) time.floatValue = 0f
        var last = withFrameMillis { it }
        while (true) {
            val now = withFrameMillis { it }
            if (!held) time.floatValue += (now - last)
            last = now
            // the cover waits for the numbers; the last page stays
            if (d != null && page < pages.lastIndex && time.floatValue > PAGE_MS) { page++; break }
            if (page == pages.lastIndex && time.floatValue > PAGE_MS) break
        }
    }
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    Box(
        Modifier.fillMaxSize().background(C.Ink).pointerInput(pages) {
            awaitEachGesture {
                val down = awaitFirstDown()
                held = true
                val at = System.currentTimeMillis()
                val up = waitForUpOrCancellation()
                held = false
                if (up != null && System.currentTimeMillis() - at < 300) {
                    if (down.position.x < size.width * 0.33f) page = (page - 1).coerceAtLeast(0)
                    else if (page < pages.lastIndex) page++
                    else if (d != null) close()
                }
            }
        },
    ) {
        val p = pages[page.coerceAtMost(pages.lastIndex)]
        Box(Modifier.fillMaxSize().drawWithContent {
            if (p == YearPage.POSTER) { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) } else drawContent()
        }) { YearFrame(p, d, year) { time.floatValue / 1000f } }
        // where you are
        Row(Modifier.fillMaxWidth().padding(start = 8.u(), end = 8.u(), top = 42.u()), horizontalArrangement = Arrangement.spacedBy(3.u())) {
            pages.forEachIndexed { i, _ ->
                Canvas(Modifier.weight(1f).height(4.u())) {
                    val f = when { i < page -> 1f; i > page -> 0f; else -> (time.floatValue / PAGE_MS).coerceIn(0f, 1f) }
                    drawRect(Color.Black.copy(alpha = 0.55f)); drawRect(C.Paper, size = Size(size.width * f, size.height))
                }
            }
        }
        if (p == YearPage.POSTER && d != null) Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.u()).height(54.u()), horizontalArrangement = Arrangement.spacedBy(5.u()),
        ) {
            YearKey("SHARE", "共有", C.Lime, Modifier.weight(1f)) {
                scope.launch { runCatching { YearReview.share(c, layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false), year) } }
            }
            YearKey("CLOSE", "閉じる", C.Paper, Modifier.weight(1f)) { close() }
        }
    }
}

@Composable
private fun YearKey(label: String, jp: String, bg: Color, modifier: Modifier, on: () -> Unit) = CompositionLocalProvider(LocalNight provides false) {
    Box(modifier.fillMaxSize().background(bg).pointerInput(label) { detectTapGestures { on() } }) {
        Box(Modifier.align(Alignment.CenterStart).padding(start = 12.u())) { Txt(label, FAnton, 28, C.Ink) }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 12.u())) { Txt(jp, FPixel, 14, C.Ink) }
    }
}

private fun part(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)
private fun soft(x: Float) = 1f - (1f - x).let { it * it * it }
private fun big(n: Int) = "%,d".format(java.util.Locale.US, n)

/** A number that counts up over its first second and a half. */
@Composable
private fun Count(n: Int, size: Int, color: Color, t: () -> Float) {
    val now by remember(n) { derivedStateOf { (n * soft(part(t(), 0.15f, 1.6f))).toInt() } }
    // long numbers shrink instead of running off the edge
    val fit = minOf(size, 860 / big(n).length.coerceAtLeast(1))
    Txt(big(now), FAnton, fit, color, -0.01f, 1.05f)
}

/** Slides up into place at [at] seconds. */
@Composable
private fun In(t: () -> Float, at: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Box(modifier.graphicsLayer { val k = soft(part(t(), at, at + 0.45f)); alpha = k; translationY = (1f - k) * 40f * density }) { content() }

@Composable
private fun Fit(t: String, font: FontFamily, size: Int, color: Color, modifier: Modifier = Modifier) =
    BasicText(t, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(fontFamily = font, fontSize = size.us(), color = color))

/** One page at [t] seconds. The colours are the show, so night mode leaves them alone. */
@Composable
internal fun YearFrame(p: YearPage, d: YearData?, year: Int, t: () -> Float) = CompositionLocalProvider(LocalNight provides false) {
    when (p) {
        YearPage.COVER -> Sheet0(C.Orange) {
            // the year, stacked in halves as tall as they go
            In(t, 0f) { Abs(l = 8, t = 70) { Txt("$year".take(2), FAnton, 330, C.Ink, -0.02f, 1.02f) } }
            In(t, 0.18f) { Abs(l = 8, t = 390) { Txt("$year".drop(2), FAnton, 330, C.Paper, -0.02f, 1.02f) } }
            Abs(r = 12, t = 84) { VTxt("一年の記録", FPixel, 30, C.Ink) }
            In(t, 0.5f) { Abs(l = 12, t = 740) { Txt("IN REVIEW", FAnton, 52, C.Ink, 0f, 1.05f) } }
            Abs(l = 14, t = 804) { Txt(if (d == null) "READING THE VAULT…" else "STUPIDGIANT · TAP TO GO ON", FMono, 10, C.Ink, 0.12f) }
        }
        YearPage.EVERYDAYS -> Sheet0(C.Ink) {
            d!!
            Head("EVERYDAYS", "毎日", C.Lime)
            Abs(l = 10, t = 130) { Count(d.number, 170, C.Lime, t) }
            Abs(l = 14, t = 318) { Txt("THE DAY NUMBER, SINCE 2020 · 日目", FPixel, 16, C.Paper) }
            // the year as squares, one a day, a month to a row
            Box(Modifier.offset(12.u(), 372.u()).size(366.u(), 330.u())) {
                Canvas(Modifier.fillMaxSize()) {
                    val cw = size.width / 31f; val rh = size.height / 12f
                    val upTo = 366 * soft(part(t(), 0.5f, 2.6f))
                    var i = 0
                    for (m in 1..12) for (day in 1..java.time.YearMonth.of(year, m).lengthOfMonth()) {
                        val hit = LocalDate.of(year, m, day) in d.made
                        val c = if (i < upTo && hit) C.Lime else Color(0xFF242422)
                        drawRect(c, Offset((day - 1) * cw + 1f, (m - 1) * rh + 1f), Size(cw - 2.4f, rh * 0.72f)); i++
                    }
                }
            }
            In(t, 2.2f) { Abs(l = 14, t = 722) { Txt("${big(d.made.size)} OF THEM ON THIS PHONE", FArchivo, 20, C.Paper) } }
        }
        YearPage.WALL -> Sheet0(C.Ink) {
            d!!
            Head("THE WORK", "作品", C.Cyan)
            val rows = d.wall.take(d.wall.size / 4 * 4).ifEmpty { d.wall }.chunked(4)
            Column(Modifier.offset(12.u(), 142.u()).size(366.u(), 600.u()), verticalArrangement = Arrangement.spacedBy(4.u())) {
                rows.forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.u())) {
                        row.forEachIndexed { i, b -> In(t, 0.1f + (r * 4 + i) * 0.07f, Modifier.weight(1f)) { Image(b, null, Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Crop) } }
                        repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
            Abs(l = 14, b = 30) { Txt("JANUARY → DECEMBER", FMono, 10, C.Grey, 0.12f) }
        }
        YearPage.PLACES -> Sheet0(C.Cyan) {
            d!!
            Head("PLACES", "場所", C.Ink)
            if (d.km > 0) {
                Abs(l = 10, t = 130) { Count(d.km, 150, C.Ink, t) }
                Abs(l = 14, t = 300) { Txt("KM AT LEAST · 移動距離", FPixel, 16, C.Ink) }
            }
            Bars(d.towns, "DAYS", C.Ink, C.Cyan, if (d.km > 0) 372 else 170, t)
        }
        YearPage.HABITS -> Sheet0(Color(0xFF1668C9)) {
            d!!
            Head("HABITS", "習慣", C.Paper)
            if (d.glasses > 0) {
                Abs(l = 10, t = 130) { Count(d.glasses, 170, C.Paper, t) }
                Abs(l = 14, t = 318) { Txt("GLASSES OF WATER · 水", FPixel, 16, C.Paper) }
            }
            val names = listOf("WATER" to "水分補給", "TEETH" to "歯磨き", "SKIN" to "肌", "RED" to "赤い光")
            Column(Modifier.offset(12.u(), 390.u()).size(366.u(), 400.u()), verticalArrangement = Arrangement.spacedBy(8.u())) {
                Txt("BEST STREAKS · 最長記録", FPixel, 18, C.Paper)
                names.mapNotNull { (k, jp) -> d.best[k]?.takeIf { it > 0 }?.let { Triple(if (k == "RED") "RED LIGHT" else k, jp, it) } }.forEachIndexed { i, (k, jp, n) ->
                    In(t, 0.8f + i * 0.18f) {
                        Row(Modifier.fillMaxWidth().background(C.Paper).padding(horizontal = 12.u(), vertical = 8.u()), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Txt(k, FAnton, 28, C.Ink, 0f, 1.05f); Txt(jp, FPixel, 13, C.Ink) }
                            Flame(28, C.Orange)
                            Box(Modifier.size(8.u()))
                            Txt("$n", FAnton, 48, C.Ink, 0f, 1.05f)
                        }
                    }
                }
            }
        }
        YearPage.RECORDS -> Sheet0(C.Magenta) {
            d!!
            Head("NEW RECORDS", "新譜", C.Ink)
            Abs(l = 10, t = 130) { Count(d.records, 150, C.Ink, t) }
            Abs(l = 14, t = 300) { Txt("JOINED THE WALL THIS YEAR", FPixel, 16, C.Ink) }
            val covers = d.covers.chunked(3).filter { it.size == 3 }
            Column(Modifier.offset(12.u(), 344.u()).size(366.u(), (covers.size * 100).u()), verticalArrangement = Arrangement.spacedBy(4.u())) {
                covers.forEachIndexed { r, row -> Row(Modifier.height(96.u()), horizontalArrangement = Arrangement.spacedBy(4.u())) {
                    row.forEachIndexed { i, b -> In(t, 0.4f + (r * 3 + i) * 0.09f, Modifier.weight(1f)) { Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
                } }
            }
            Bars(d.artists, "CDS", C.Ink, C.Magenta, 360 + covers.size * 100, t)
        }
        YearPage.DONE -> Sheet0(C.Purple) {
            d!!
            Head("GOT DONE", "完了", C.Paper)
            Abs(l = 10, t = 130) { Count(d.done, 200, C.Paper, t) }
            Abs(l = 14, t = 350) { Txt("TO-DOS TICKED OFF", FPixel, 18, C.Paper) }
            In(t, 1.2f) { Abs(l = 10, t = 460) { Txt(big(d.notes), FAnton, 150, C.Lime, 0f, 1.05f) } }
            In(t, 1.3f) { Abs(l = 14, t = 626) { Txt("DAYS WRITTEN IN THE VAULT · 日記", FPixel, 18, C.Paper) } }
        }
        YearPage.POSTER -> Sheet0(C.Ink) {
            d!!
            // the launcher's own mosaic, made of the year
            Block0(6, 54, 378, 150, C.Orange) {
                Abs(l = 8, t = 2) { Txt("$year", FAnton, 128, C.Ink, -0.01f, 1.08f) }
                Abs(r = 10, t = 10) { VTxt("一年の記録", FPixel, 20, C.Ink) }
            }
            Block0(6, 208, 378, 150, C.Lime) {
                Abs(l = 8, t = 4) { Txt(big(d.number), FAnton, 112, C.Ink, -0.01f, 1.05f) }
                Abs(l = 11, b = 8) { Txt("EVERYDAYS", FArchivo, 14, C.Ink) }
                Abs(r = 10, t = 10) { VTxt("毎日", FPixel, 20, C.Ink) }
            }
            if (d.wall.size >= 6) Row(Modifier.offset(6.u(), 362.u()).size(378.u(), 60.u()), horizontalArrangement = Arrangement.spacedBy(3.6f.u())) {
                val step = d.wall.size / 6
                (0 until 6).forEach { Image(d.wall[it * step], null, Modifier.weight(1f).fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            val streak = d.best.maxByOrNull { it.value }?.takeIf { it.value > 0 }
            val cells = listOfNotNull(
                if (d.km > 0) Cell(big(d.km), "KM", "移動", C.Cyan) else null,
                if (d.glasses > 0) Cell(big(d.glasses), "GLASSES OF WATER", "水", Color(0xFF2E9BFF)) else null,
                if (d.records > 0) Cell(big(d.records), "NEW RECORDS", "新譜", C.Magenta) else null,
                if (d.done > 0) Cell(big(d.done), "TO-DOS DONE", "完了", C.Purple) else null,
                streak?.let { Cell("${it.value}", "DAYS · BEST STREAK · ${it.key}", "連続", C.Red) },
                d.towns.firstOrNull()?.let { Cell(it.first.uppercase(), "MOST DAYS IN", "場所", C.Paper) },
            )
            val y0 = if (d.wall.size >= 6) 426 else 362
            cells.chunked(2).forEachIndexed { r, row ->
                row.forEachIndexed { i, x ->
                    val w = if (row.size == 1) 378 else 187
                    Block0(6 + i * 191, y0 + r * 114, w, 110, x.bg) {
                        val ink = if (x.bg == C.Purple) C.Paper else C.Ink
                        Fit(x.big, FAnton, if (x.big.length > 7) 34 else 52, ink, Modifier.align(Alignment.CenterStart).padding(start = 8.u(), end = 8.u()))
                        Abs(l = 9, b = 7) { Txt(x.small, FMono, 8, ink, 0.06f) }
                        Abs(r = 8, t = 7) { Txt(x.jp, FPixel, 14, ink) }
                    }
                }
            }
        }
    }
}

private class Cell(val big: String, val small: String, val jp: String, val bg: Color)

@Composable
private fun Sheet0(bg: Color, content: @Composable BoxScope.() -> Unit) = Box(Modifier.fillMaxSize().background(bg), content = content)

@Composable
private fun Block0(x: Int, y: Int, w: Int, h: Int, bg: Color, content: @Composable BoxScope.() -> Unit) =
    Box(Modifier.offset(x.u(), y.u()).size(w.u(), h.u()).background(bg), content = content)

@Composable
private fun BoxScope.Head(t: String, jp: String, color: Color) {
    Abs(l = 12, t = 62) { Txt(t, FAnton, 46, color, 0f, 1.05f) }
    Abs(r = 12, t = 74) { Txt(jp, FPixel, 26, color) }
}

/** Names with how many, the longest bar first. */
@Composable
private fun Bars(list: List<Pair<String, Int>>, unit: String, color: Color, on: Color, y: Int, t: () -> Float) {
    val top = list.maxOfOrNull { it.second } ?: return
    Column(Modifier.offset(12.u(), y.u()).size(366.u(), (list.size * 62).u()), verticalArrangement = Arrangement.spacedBy(6.u())) {
        list.forEachIndexed { i, (name, n) ->
            In(t, 0.6f + i * 0.15f) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        Fit(name.uppercase(), FAnton, 26, color, Modifier.weight(1f))
                        Txt("$n $unit", FMono, 11, color, 0.06f)
                    }
                    Canvas(Modifier.fillMaxWidth().height(12.u())) { drawRect(color, size = Size(size.width * n / top * soft(part(t(), 0.7f + i * 0.15f, 1.6f + i * 0.15f)), size.height)) }
                }
            }
        }
    }
}
