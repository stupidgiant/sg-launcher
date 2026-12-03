package app.stupidgiant.launcher

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Late at night, Instagram and Reddit don't open straight away: first a page with one of your own
 * Everydays from this day in an earlier year (or the painting of the day) and a prompt.
 * No extra time, no bargaining: you can still open the app, after a short breath.
 */
object Pause {
    const val ACTION = "app.stupidgiant.launcher.PAUSE"
    /** The app waiting behind the pause page. */
    val pkg = mutableStateOf<String?>(null)
    val tick = mutableIntStateOf(0)
    /** The one app you chose to open anyway. Cleared when you're back on the launcher. */
    @Volatile var passed: String? = null

    /** Inside the pause hours from the Mode screen (21:00 to 10:00 to start: evenings and early mornings). */
    fun late(c: Context): Boolean {
        Modes.load(c)
        return inWindow(LocalTime.now(), Modes.pauseStart.value, Modes.pauseEnd.value)
    }

    fun morning() = LocalTime.now().hour in 4..11

    /** Should opening this package go through the pause page first? */
    fun applies(c: Context, pkg: String): Boolean {
        if (pkg == passed) return false
        val a = Doom.appFor(c, pkg) ?: return false
        return !a.inspire && a.defLimit > 0 && late(c)
    }

    fun show(pkgName: String) { pkg.value = pkgName; tick.intValue++ }

    /** From the accessibility helper: bring the launcher forward with the pause page. */
    fun bring(c: Context, pkgName: String) {
        c.startActivity(
            Intent(c, MainActivity::class.java).setAction(ACTION).putExtra("pkg", pkgName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        )
    }
}

private val PROMPTS = listOf(
    "Model the last street light you walked under tonight.",
    "A brutalist building with one window still lit at 3 am.",
    "The power just went out. Render the room by candlelight.",
    "A wire pole from Santa Lucía, alone in a Madrid square.",
    "An empty bus stop in the rain. Nobody is coming.",
    "Liminal hallway, but it's your grandfather's village.",
    "Scan something on your desk and make it a monument.",
    "One colour only. Make it feel like 2 am.",
    "A night bus seen from above, the only light on the street.",
    "Make a room you've dreamt about but never been in.",
    "Concrete, fog, one sodium lamp. That's the whole brief.",
    "Turn today's most boring photo into a stage set.",
    "A place you miss, rebuilt from memory, slightly wrong.",
    "Something huge, seen from very far away, at night.",
)

class Memory(val image: ImageBitmap?, val title: String, val sub: String)

/** One of your own Everydays from this day in an earlier year; else any old one; else the painting of the day. */
private fun onThisDay(ctx: Context): Memory? {
    if (!photosGranted(ctx)) return null
    val today = LocalDate.now()
    return try {
        val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val hits = ArrayList<Pair<Long, LocalDate>>()
        ctx.contentResolver.query(
            base, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.DATE_ADDED),
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf("${Config.EVERYDAYS_PATH}%"), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val ms = c.getLong(1).takeIf { it > 0 } ?: (c.getLong(2) * 1000)
                hits.add(c.getLong(0) to Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate())
            }
        }
        if (hits.isEmpty()) return null
        val same = hits.filter { it.second.monthValue == today.monthValue && it.second.dayOfMonth == today.dayOfMonth && it.second.year < today.year }
        val pick = (same.ifEmpty { hits.filter { it.second.isBefore(today.minusDays(30)) }.ifEmpty { hits } })
            .let { it[Math.floorMod(today.toEpochDay().toInt() * 31 + LocalTime.now().hour, it.size)] }
        val img = ctx.contentResolver.loadThumbnail(ContentUris.withAppendedId(base, pick.first), Size(900, 900), null).asImageBitmap()
        val day = ChronoUnit.DAYS.between(Config.EVERYDAY_START, pick.second) + 1
        val title = if (same.isNotEmpty()) "ON THIS DAY · ${pick.second.year}" else "FROM YOUR ARCHIVE · ${pick.second}"
        Memory(img, title, "EVERYDAY · DAY $day · YOU MADE THIS")
    } catch (_: Exception) { null }
}

@Composable
fun PauseScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val pkg = Pause.pkg.value
    val app = pkg?.let { Doom.appFor(ctx, it) }
    val name = app?.name ?: "THE FEED"
    val mem by produceState<Memory?>(null) {
        value = withContext(Dispatchers.IO) {
            onThisDay(ctx) ?: PaintingOfTheDay.load(ctx)?.let { Memory(it.image, "PAINTING OF THE DAY", it.artist.uppercase()) }
        }
    }
    val used = remember { app?.let { Doom.minutes(ctx, it) } ?: 0 }
    val prompt = remember { PROMPTS[Math.floorMod(LocalDate.now().toEpochDay().toInt() * 7 + LocalTime.now().minute / 10, PROMPTS.size)] }
    val clock = remember { "%02d:%02d".format(LocalTime.now().hour, LocalTime.now().minute) }
    var wait by remember { mutableIntStateOf(5) }
    LaunchedEffect(pkg) { wait = 5; while (wait > 0) { delay(1000); wait-- } }

    Box(Modifier.fillMaxSize()) {
        // what you made
        Tile(6, 40, 378, 430, C.Ink, border = 2, borderColor = C.Dim) {
            mem?.image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.align(Alignment.TopStart).padding(8.u()).background(C.Lime)) {
                Box(Modifier.padding(horizontal = 8.u(), vertical = 3.u())) { Txt(mem?.title ?: "IT'S LATE", FMono, 9, C.Ink, 0.12f) }
            }
            Box(Modifier.align(Alignment.BottomStart).background(C.Ink).padding(horizontal = 10.u(), vertical = 6.u())) {
                Txt(mem?.sub ?: "NO PICTURE TONIGHT", FMono, 8, C.Paper, 0.1f)
            }
        }

        // the time and what it's been
        Tile(6, 474, 186, 96, C.Ink, border = 2, borderColor = C.Dim) {
            Abs(l = 10, t = 6) { Txt("IT'S", FMono, 8, C.Grey, 0.12f) }
            Abs(l = 8, t = 16) { Txt(clock, FAnton, 50, C.Paper, 0f, 1.1f) }
        }
        Tile(196, 474, 188, 96, C.Ink, border = 2, borderColor = C.Dim) {
            Abs(l = 10, t = 6) { Txt("$name TODAY", FMono, 8, C.Grey, 0.12f) }
            Abs(l = 8, t = 16) { Txt("$used MIN", FAnton, 50, C.Paper, 0f, 1.1f) }
        }

        // a prompt instead of a feed
        Tile(6, 574, 378, 120, C.Lime) {
            Abs(l = 10, t = 8) { Txt(if (Pause.morning()) "BEFORE THE FEED · TODAY'S PROMPT · 今日" else "TONIGHT'S PROMPT · 今夜", FMono, 8, C.Ink, 0.12f) }
            Abs(l = 10, t = 26) { Box(Modifier.width(356.u())) { Txt(prompt, FArchivo, 20, C.Ink, 0.01f, 1.15f) } }
        }

        // what to do
        Tile(6, 698, 124, 62, C.Paper, onClick = {
            Thread {
                try { Vault.root(ctx)?.let { Tasks.add(it, if (Pause.morning()) LocalDate.now() else LocalDate.now().plusDays(1), "$prompt #content") } } catch (_: Exception) {}
            }.start()
            Toast.makeText(ctx, if (Pause.morning()) "Saved to today's note" else "Saved to tomorrow's note", Toast.LENGTH_SHORT).show()
        }) {
            Abs(l = 8, t = 4) { Txt("SAVE", FAnton, 30, C.Ink, 0f, 1.1f) }
            Abs(l = 8, b = 4) { Txt(if (Pause.morning()) "TO TODAY" else "TO TOMORROW", FMono, 7, C.Ink, 0.1f) }
        }
        Tile(134, 698, 124, 62, C.Orange, onClick = { go(Screen.Inspire) }) {
            Abs(l = 8, t = 4) { Txt("INSPIRE", FAnton, 30, C.Ink, 0f, 1.1f) }
            Abs(l = 8, b = 4) { Txt("THE GOOD FEED", FMono, 7, C.Ink, 0.1f) }
        }
        val am = Pause.morning()
        Tile(262, 698, 122, 62, C.Purple, onClick = { Pause.pkg.value = null; if (am) go(Screen.Today) else LockService.lock(ctx) }) {
            Abs(l = 8, t = 4) { Txt(if (am) "MY DAY" else "SLEEP", FAnton, 30, C.Paper, 0f, 1.1f) }
            Abs(l = 8, b = 4) { Txt(if (am) "TODAY'S TASKS" else "LOCK THE PHONE", FMono, 7, C.Paper, 0.1f) }
        }

        // the way through: same limits as always, just a breath first
        Tile(6, 764, 378, 58, if (wait > 0) C.Panel else C.Ink, border = 2, borderColor = C.Dim, onClick = {
            if (wait > 0 || pkg == null) return@Tile
            Pause.passed = pkg
            Pause.pkg.value = null
            if (!Apps.launchPkg(ctx, pkg)) app?.let { Doom.openWeb(ctx, it) }
        }) {
            Abs(l = 14, t = 14) { Txt(if (wait > 0) "OPEN $name IN $wait" else "OPEN $name ANYWAY", FArchivo, 18, if (wait > 0) C.Dim else C.Grey, 0.04f) }
            Abs(r = 14, t = 20) { Txt("SAME LIMIT AS ALWAYS", FMono, 7, C.Dim, 0.1f) }
        }
    }
}
