package app.stupidgiant.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** A painting from The Met's open collection, one per day, kept on the phone for when you're offline. */
class Painting(val title: String, val artist: String, val date: String, val url: String, val image: ImageBitmap?)

object PaintingOfTheDay {
    @Volatile private var mem: Pair<LocalDate, Painting>? = null

    private fun get(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "SG-Launcher")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun bitmap(f: File): ImageBitmap? = try { BitmapFactory.decodeFile(f.path)?.asImageBitmap() } catch (_: Exception) { null }

    /** Today's painting; yesterday's (or any earlier one) if today's can't be fetched. */
    fun load(c: Context): Painting? {
        val today = LocalDate.now()
        mem?.let { if (it.first == today) return it.second }
        val dir = File(c.filesDir, "potd").apply { mkdirs() }
        val meta = File(dir, "meta.json"); val img = File(dir, "image.jpg")
        fun cached(): Painting? = try {
            val j = JSONObject(meta.readText())
            Painting(j.getString("title"), j.getString("artist"), j.getString("date"), j.getString("url"), bitmap(img))
        } catch (_: Exception) { null }

        val stamp = try { JSONObject(meta.readText()).optString("day") } catch (_: Exception) { "" }
        if (stamp == today.toString()) cached()?.let { mem = today to it; return it }

        return try {
            // European paintings the museum marks as highlights, with an image; pick one by the date
            val ids = JSONObject(get("https://collectionapi.metmuseum.org/public/collection/v1/search?departmentId=11&isHighlight=true&hasImages=true&q=painting"))
                .getJSONArray("objectIDs")
            val n = ids.length()
            val day = ChronoUnit.DAYS.between(LocalDate.of(2026, 1, 1), today).toInt()
            var picked: JSONObject? = null
            for (k in 0 until 6) {
                val o = JSONObject(get("https://collectionapi.metmuseum.org/public/collection/v1/objects/" + ids.getInt(Math.floorMod(day * 7 + k, n))))
                if (o.optBoolean("isPublicDomain") && o.optString("primaryImageSmall").isNotEmpty()) { picked = o; break }
            }
            val o = picked ?: return cached()
            val bytes = URL(o.getString("primaryImageSmall")).openStream().use { it.readBytes() }
            img.writeBytes(bytes)
            val p = Painting(
                o.optString("title").ifEmpty { "UNTITLED" },
                o.optString("artistDisplayName").ifEmpty { "UNKNOWN" },
                o.optString("objectDate"),
                o.optString("objectURL").ifEmpty { "https://www.metmuseum.org" },
                bitmap(img),
            )
            meta.writeText(JSONObject().put("day", today.toString()).put("title", p.title).put("artist", p.artist)
                .put("date", p.date).put("url", p.url).toString())
            mem = today to p
            p
        } catch (_: Exception) { cached() }
    }
}

@Composable
private fun rememberPainting(): Painting? {
    val ctx = LocalContext.current
    val p by produceState<Painting?>(null) { value = withContext(Dispatchers.IO) { PaintingOfTheDay.load(ctx) } }
    return p
}

/** The pinned-page tile: today's painting, full bleed, with a loud INSPIRE plate. */
@Composable
fun InspireTile(x: Int, y: Int, w: Int, h: Int, go: (Screen) -> Unit) {
    val p = rememberPainting()
    val sleep = LocalSleep.current
    val fx = rememberFx()
    Tile(x, y, w, h, C.Purple, onClick = { go(Screen.Inspire) }, onLongClick = { fx.play(1100) { go(Screen.Inspire) } }) {
        if (p?.image != null) {
            Image(p.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = if (sleep) 0.35f else 1f)
        } else {
            Stripes(w, h, C.Purple, C.Orange, 14)
        }
        // the plate
        Box(Modifier.align(Alignment.BottomStart).size(w.u(), 52.u()).background(C.Lime))
        Abs(l = 8, b = 14) { Txt("INSPIRE", FAnton, 36, C.Ink, 0f, 1.1f) }
        Abs(l = 10, b = 4) { Txt((p?.artist ?: "PAINTING OF THE DAY").uppercase().take(30), FMono, 7, C.Ink, 0.1f) }
        Abs(r = 8, b = 20) { Txt("刺激 ▶", FPixel, 13, C.Ink) }
        Box(Modifier.align(Alignment.TopStart).padding(8.u()).background(C.Ink)) {
            Box(Modifier.padding(horizontal = 6.u(), vertical = 2.u())) { Txt("今日の名画", FPixel, 11, C.Lime) }
        }
        UncropFx(fx.v, p?.image)
    }
}

/** The Doomscroll strip above it: black and white, two bars. */
@Composable
fun DoomStrip(x: Int, y: Int, w: Int, h: Int, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val used = rememberDoomUsage()
    val bad = Doom.apps.filter { !it.inspire && it.defLimit > 0 }
    val fx = rememberFx()
    Tile(x, y, w, h, C.Ink, border = 2, borderColor = C.Paper, onClick = { go(Screen.Doom) }, onLongClick = { fx.play(700) { go(Screen.Doom) } }) {
        Abs(l = 8, t = 0) { Txt("DOOMSCROLL", FAnton, 34, C.Paper, 0f, 1.1f) }
        Abs(r = 8, t = 6) { Txt("無限", FPixel, 11, C.Paper) }
        bad.forEachIndexed { i, a ->
            val lim = Doom.limit(ctx, a)
            val f = if (lim <= 0) 0f else (Doom.minutes(ctx, a, used).toFloat() / lim).coerceIn(0f, 1f)
            val sf = sweep(f)
            val by = 44 + i * 12
            Abs(l = 8, t = by - 2) { Txt(a.name.take(2), FMono, 7, C.Paper, 0.1f) }
            Box(Modifier.offset(28.u(), by.u()).size((w - 40).u(), 6.u()).background(C.Dim)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(sf).background(if (f >= 1f) C.Grey else C.Paper))
            }
        }
        StaticFx(fx.v)
    }
}

@Composable
fun InspireScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val used = rememberDoomUsage()
    val p = rememberPainting()
    var unlockFor by remember { mutableStateOf<DoomApp?>(null) }
    val good = Doom.apps.filter { it.inspire }
    val input = good.sumOf { Doom.minutes(ctx, it, used) }
    val day = ChronoUnit.DAYS.between(Config.EVERYDAY_START, LocalDate.now()) + 1
    val colors = listOf(C.Red, C.Cyan, C.Lime)

    fun open(a: DoomApp, web: Boolean = false) {
        if (Doom.over(ctx, a, used) && Doom.unlocked != a.key) { unlockFor = a; return }
        val pk = Doom.pkg(ctx, a)
        if (pk == null || web) Doom.openWeb(ctx, a) else Apps.launchPkg(ctx, pk)
    }

    Box(Modifier.fillMaxSize()) {
        // painting of the day: tap to read about it
        Tile(6, 40, 378, 300, C.Purple, onClick = {
            p?.let { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                ?: Toast.makeText(ctx, "No painting yet: it loads the first time you're online", Toast.LENGTH_SHORT).show()
        }) {
            if (p?.image != null) Image(p.image, null, Modifier.fillMaxSize().kenBurns(!LocalSleep.current), contentScale = ContentScale.Crop, alpha = if (LocalSleep.current) 0.35f else 1f)
            else Stripes(378, 300, C.Purple, C.Orange, 16)
            Box(Modifier.align(Alignment.TopStart).padding(8.u()).background(C.Lime)) {
                Box(Modifier.padding(horizontal = 8.u(), vertical = 3.u())) { Txt("PAINTING OF THE DAY · 今日の名画", FMono, 8, C.Ink, 0.12f) }
            }
            Box(Modifier.align(Alignment.BottomStart).size(378.u(), 70.u()).background(C.Ink))
            Abs(l = 10, b = 36) { Txt((p?.title ?: "WAITING FOR THE INTERNET").uppercase().take(30), FArchivo, 16, C.Paper, 0.02f) }
            Abs(l = 10, b = 20) { Txt((p?.artist ?: "THE MET · OPEN ACCESS").uppercase().take(44), FMono, 8, C.Lime, 0.1f) }
            Abs(l = 10, b = 6) { Txt(((p?.date ?: "") + " · TAP TO READ ABOUT IT").uppercase().take(50), FMono, 7, C.Grey, 0.1f) }
        }

        // the three good feeds
        good.forEachIndexed { i, a ->
            val y = 344 + i * 96
            val lim = Doom.limit(ctx, a)
            val min = Doom.minutes(ctx, a, used)
            val f = if (lim > 0) (min.toFloat() / lim).coerceIn(0f, 1f) else 0f
            val sf = sweep(f)
            val full = lim > 0 && f >= 1f
            val col = if (full) C.Grey else colors[i % colors.size]
            Tile(6, y, 378, 92, col, onClick = { open(a) }, onDoubleClick = { open(a, web = true) },
                onLongClick = { if (!full && lim > 0) Doom.nextLimit(ctx, a) }) {
                Abs(l = 10, t = 0) { Txt(a.name, FAnton, 44, C.Ink, 0f, 1.1f) }
                Abs(r = 10, t = 8) { Txt(a.kanji, FPixel, 13, C.Ink) }
                Abs(l = 12, b = 22) {
                    Txt(
                        when {
                            full -> "ENOUGH INPUT · TIME TO MAKE · TAP = PC UNLOCK"
                            lim <= 0 -> "${min} MIN OF STUDY TODAY · NO CAP"
                            else -> "${min} MIN OF INPUT · ${lim - min} LEFT · 2×TAP = WEB"
                        }, FMono, 8, C.Ink, 0.1f,
                    )
                }
                if (lim > 0) Box(Modifier.align(Alignment.BottomStart).padding(start = 12.u(), bottom = 8.u()).size(300.u(), 7.u()).background(C.Ink.copy(alpha = 0.25f))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(sf).background(C.Ink))
                }
                Abs(r = 10, b = 2) { Txt(if (lim > 0) "%02d".format(min) else "∞", FAnton, 30, C.Ink, 0f, 1.1f) }
            }
        }

        // input -> output
        Tile(6, 632, 378, 128, C.Orange, onClick = { openOrStore(ctx, Config.MAKE) }, onLongClick = { Ui.slotTarget.value = Config.MAKE; go(Screen.SlotPick) }) {
            Abs(l = 8, t = 0) { Txt("NOW MAKE", FAnton, 76, C.Ink, -0.01f, 1.05f) }
            Abs(r = 10, t = 8) { Txt("創作", FPixel, 14, C.Ink) }
            Abs(l = 12, b = 26) { Txt("EVERYDAY $day · $input MIN OF INPUT TODAY", FMono, 9, C.Ink, 0.1f) }
            Abs(l = 12, b = 10) { Txt("TAP = ${Config.MAKE.label.uppercase()} · HOLD = PICK THE APP", FMono, 8, C.Ink, 0.1f) }
        }

        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home2) }) {
            Abs(l = 14, t = 14) { Txt("◀  BACK", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 20) { Txt("INPUT IS FUEL, NOT THE TRIP", FMono, 8, C.Ink, 0.1f) }
        }

        unlockFor?.let { a -> UnlockPanel(a) { unlockFor = null } }
    }
}
