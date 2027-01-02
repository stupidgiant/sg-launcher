package app.stupidgiant.launcher

import androidx.compose.foundation.layout.size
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

    /** Anytime outside the feed hour (21:00 to 22:00 to start, set on the Mode screen). */
    fun late(c: Context): Boolean {
        Modes.load(c)
        return !inWindow(LocalTime.now(), Modes.feedStart.value, Modes.feedEnd.value)
    }

    fun night() = LocalTime.now().hour >= 22 || LocalTime.now().hour < 4

    fun morning() = LocalTime.now().hour in 4..11

    /** Should opening this package go through the pause page first? */
    fun applies(c: Context, pkg: String): Boolean {
        if (pkg == passed) return false
        if (pkg == PostPass.PKG && PostPass.active(c)) return false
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

/**
 * Today's Everyday waiting on the phone: an animation first (they land in Downloads, or in
 * Pictures/Everydays), else a still from Pictures/Everydays. While there's one you haven't had your
 * turn with, Instagram opens without the pause page or the daily limit ([PostPass]).
 * Past midnight still counts as the day before, since late uploads are the whole point.
 */
object TodayRender {
    /** [key] tells one piece from the next, whichever way it was found. */
    class Render(val uri: android.net.Uri, val name: String, val video: Boolean, val key: String)
    internal class Found(val file: java.io.File, val video: Boolean, val at: Long)

    private val VIDEO = setOf("mp4", "mov", "webm", "mkv", "m4v", "gif")
    private val STILL = setOf("png", "jpg", "jpeg", "webp")
    private val NAMED = Regex("""^(\d{2})\.(\d{2})\.(\d{2})""")

    fun videosGranted(c: Context) =
        androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.READ_MEDIA_VIDEO) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** The day an upload belongs to: before 5 am it's still yesterday's piece. */
    private fun days(): Set<LocalDate> {
        val now = java.time.LocalDateTime.now()
        val d = now.toLocalDate()
        return if (now.hour < 5) setOf(d, d.minusDays(1)) else setOf(d)
    }

    internal fun nameDay(name: String): LocalDate? = NAMED.find(name)?.destructured?.let { (m, d, y) ->
        runCatching { LocalDate.of(2000 + y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
    }

    /**
     * Is this file today's piece? In the Everydays folder the date in the name decides. In Downloads
     * whatever arrived today counts too, as it may be yesterday's render; deeper down only dated names do.
     */
    internal fun counts(name: String, arrived: LocalDate, want: Set<LocalDate>, downloads: Boolean, deep: Boolean): Boolean {
        val named = nameDay(name)
        if (named != null && named in want) return true
        return when { deep -> false; downloads -> arrived in want; else -> named == null && arrived in want }
    }

    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

    /** When it landed on this phone: a synced or copied file keeps the PC's own date otherwise. */
    private fun landed(f: java.io.File) = maxOf(f.lastModified(), runCatching { android.system.Os.stat(f.path).st_ctime * 1000L }.getOrDefault(0L))

    /** Straight from the folders, so it doesn't matter if the gallery has noticed the file yet. */
    private fun look(): Found? {
        val want = days()
        val store = android.os.Environment.getExternalStorageDirectory()
        val hits = ArrayList<Found>()
        fun dir(d: java.io.File, downloads: Boolean, deep: Boolean) {
            for (f in d.listFiles() ?: return) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) { if (downloads && !deep) dir(f, true, true); continue }
                val ext = f.extension.lowercase()
                val video = ext in VIDEO
                if (!video && (downloads || ext !in STILL) || f.length() == 0L) continue
                val at = if (downloads) landed(f) else f.lastModified()
                if (counts(f.name, day(at), want, downloads, deep)) hits += Found(f, video, at)
            }
        }
        dir(java.io.File(store, Config.EVERYDAYS_PATH), false, false)
        dir(java.io.File(store, android.os.Environment.DIRECTORY_DOWNLOADS), true, false)
        return best(hits, want)
    }

    /** An animation before a still, one named after the day before any other, then the newest. */
    internal fun best(hits: List<Found>, want: Set<LocalDate>): Found? =
        hits.maxWithOrNull(compareBy<Found> { it.video }.thenBy { nameDay(it.file.name)?.let { d -> d in want } == true }.thenBy { it.at })

    /** Without all-files access: what the gallery knows. */
    private fun scan(c: Context, uri: android.net.Uri, video: Boolean, want: Set<LocalDate>): Render? {
        val m = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.RELATIVE_PATH)
        val rel = MediaStore.MediaColumns.RELATIVE_PATH
        val down = android.os.Environment.DIRECTORY_DOWNLOADS + "/"
        val where = if (video) "($rel LIKE ? OR $rel LIKE ?)" else "$rel LIKE ?"
        val args = if (video) arrayOf("${Config.EVERYDAYS_PATH}%", "$down%") else arrayOf("${Config.EVERYDAYS_PATH}%")
        c.contentResolver.query(uri, m, where, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use {
            var n = 0
            while (it.moveToNext() && n++ < 60) {
                val name = it.getString(1) ?: ""
                val path = it.getString(4) ?: ""
                val downloads = path.startsWith(down)
                val at = (if (downloads) maxOf(it.getLong(2), it.getLong(3)) else it.getLong(2)) * 1000L
                if (counts(name, day(at), want, downloads, downloads && path != down)) {
                    val u = ContentUris.withAppendedId(uri, it.getLong(0))
                    return Render(u, name, video, u.toString())
                }
            }
        }
        return null
    }

    private fun gallery(c: Context): Render? {
        val want = days()
        return (if (videosGranted(c)) scan(c, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, want) else null)
            ?: (if (photosGranted(c)) scan(c, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, want) else null)
    }

    /** Quick, for deciding at the door: which piece is there, if any. */
    internal fun key(c: Context): String? = try { if (FileIndex.granted()) look()?.file?.path else gallery(c)?.key } catch (_: Exception) { null }

    /** With everything needed to show and share it. Not for the main thread. */
    fun find(c: Context): Render? = try {
        if (!FileIndex.granted()) gallery(c) else look()?.let { f ->
            // the gallery's address for it, which also makes Instagram's own picker see it
            val done = java.util.concurrent.CountDownLatch(1)
            var uri: android.net.Uri? = null
            android.media.MediaScannerConnection.scanFile(c, arrayOf(f.file.path), null) { _, u -> uri = u; done.countDown() }
            done.await(4, java.util.concurrent.TimeUnit.SECONDS)
            uri?.let { Render(it, f.file.name, f.video, f.file.path) }
        }
    } catch (_: Exception) { null }

    /** Straight into Instagram's share screen with the file (Reel / Post / Story). */
    fun post(c: Context, r: Render) {
        PostPass.start(c, r.key)
        val gif = r.name.endsWith(".gif", true)
        val send = Intent(Intent.ACTION_SEND).setType(if (r.video && !gif) "video/*" else "image/*")
            .putExtra(Intent.EXTRA_STREAM, r.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            c.startActivity(Intent(send).setPackage(PostPass.PKG))
        } catch (_: Exception) {
            c.startActivity(Intent.createChooser(send, "Post today's render").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun thumb(c: Context, r: Render): ImageBitmap? = try {
        c.contentResolver.loadThumbnail(r.uri, android.util.Size(720, 720), null).asImageBitmap()
    } catch (_: Exception) { null }
}

/**
 * Your turn to post: every new piece opens Instagram for [MINUTES], however you get there (the share
 * button of the gallery too), with no pause page and no daily limit. It starts when you go in.
 */
object PostPass {
    const val PKG = "com.instagram.android"
    const val MINUTES = 20
    private fun p(c: Context) = c.getSharedPreferences("today_render", 0)

    fun active(c: Context): Boolean = (p(c).getLong("until", 0L) - System.currentTimeMillis()) in 1..MINUTES * 60_000L

    /** There's a piece you haven't had your turn with. */
    fun waiting(c: Context): Boolean = TodayRender.key(c).let { it != null && !used(c, it) }
    fun used(c: Context, key: String) = p(c).getString("used", null) == key

    fun start(c: Context, key: String) {
        p(c).edit().putString("used", key).putLong("until", System.currentTimeMillis() + MINUTES * 60_000L).apply()
    }

    /** At the door, from anywhere but the launcher: true = go right in. */
    fun enter(c: Context, pkg: String): Boolean {
        if (pkg != PKG) return false
        if (active(c)) return true
        val key = TodayRender.key(c) ?: return false
        if (used(c, key)) return false
        start(c, key)
        Toast.makeText(c, "Instagram's open for $MINUTES min, go post it", Toast.LENGTH_SHORT).show()
        return true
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

/** A prompt, where it came from, and the note to open (if any). */
class Prompt(val text: String, val source: String, val file: java.io.File? = null)

/** Prompts from your own vault: content ideas waiting, open content and scan tasks, and what you wrote a year ago. */
private fun vaultPrompts(ctx: Context): List<Prompt> {
    val root = try { Vault.root(ctx) } catch (_: Exception) { null } ?: return emptyList()
    val out = ArrayList<Prompt>()
    val today = LocalDate.now()
    try {
        Ideas.load(root).take(12).forEach { out.add(Prompt("${it.name}. It's still waiting as ${it.status.lowercase()}: push it one step today.", "CONTENT IDEA · 07 - CONTENT", it.file)) }
    } catch (_: Exception) {}
    try {
        val (now, old) = Tasks.load(root, today)
        (now + old).filter { !it.done && (it.block == Block.CONTENT || it.block == Block.SCAN) }.distinctBy { it.text }.take(12).forEach {
            val what = Tasks.clean(it.text)
            out.add(Prompt(if (it.block == Block.SCAN) "You planned to scan: $what. Make it the start of today's piece." else "From your list: $what.", if (it.block == Block.SCAN) "SCAN TASK · DAILY LOG" else "CONTENT TASK · DAILY LOG", it.file))
        }
    } catch (_: Exception) {}
    try {
        for (back in listOf(365L, 730L, 182L, 30L)) {
            val d = today.minusDays(back)
            val f = Vault.dailyFile(root, d)
            if (!f.exists()) continue
            val lines = f.readLines()
            val body = if (lines.firstOrNull()?.trim() == "---") lines.drop(1).dropWhile { it.trim() != "---" }.drop(1) else lines
            val line = body.map { it.trim().removePrefix("- [ ] ").removePrefix("- [x] ").removePrefix("- ").trim() }
                .firstOrNull { it.length in 12..140 && !it.startsWith("#") && !it.startsWith("!") && !it.startsWith("|") && !it.startsWith("```") }
            if (line != null) out.add(Prompt("“$line” Make something from it today.", (if (back >= 365) "${back / 365} YEAR${if (back >= 730) "S" else ""} AGO" else "$back DAYS AGO") + " · YOUR DAILY NOTE", f))
        }
    } catch (_: Exception) {}
    return out
}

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
    val seed = remember { LocalDate.now().toEpochDay().toInt() * 7 + LocalTime.now().hour * 3 + LocalTime.now().minute / 20 }
    val fallback = remember { Prompt(PROMPTS[Math.floorMod(seed, PROMPTS.size)], "PROMPT") }
    val fromVault by produceState<List<Prompt>>(emptyList()) { value = withContext(Dispatchers.IO) { vaultPrompts(ctx) } }
    val p = if (fromVault.isEmpty()) fallback else fromVault[Math.floorMod(seed, fromVault.size)]
    val prompt = p.text
    val night = Pause.night()
    val clock = remember { "%02d:%02d".format(LocalTime.now().hour, LocalTime.now().minute) }
    // today's render still to post? then no waiting: this is work, not the feed
    val render by produceState<TodayRender.Render?>(null, pkg) {
        value = if (pkg == PostPass.PKG) withContext(Dispatchers.IO) { TodayRender.find(ctx) } else null
    }
    val renderThumb by produceState<ImageBitmap?>(null, render) { value = render?.let { r -> withContext(Dispatchers.IO) { TodayRender.thumb(ctx, r) } } }
    // had your turn with this one: posting stays one tap, just looking waits like always
    val had = remember(render) { render?.let { PostPass.used(ctx, it.key) } == true }
    var wait by remember { mutableIntStateOf(5) }
    LaunchedEffect(pkg, render) { if (render != null && !had) { wait = 0; return@LaunchedEffect }; wait = 5; while (wait > 0) { delay(1000); wait-- } }
    fun postIt() {
        val r = render ?: return
        Pause.passed = pkg
        Pause.pkg.value = null
        TodayRender.post(ctx, r)
    }

    Box(Modifier.fillMaxSize()) {
        // what you made
        val r = render
        Tile(6, 40, 378, 430, C.Ink, border = 2, borderColor = if (r != null) C.Lime else C.Dim, onClick = if (r != null) ({ postIt() }) else null) {
            (if (r != null) renderThumb else mem?.image)?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(Modifier.align(Alignment.TopStart).padding(8.u()).background(C.Lime)) {
                Box(Modifier.padding(horizontal = 8.u(), vertical = 3.u())) {
                    Txt(if (r != null) (if (r.video) "TODAY'S ANIMATION · READY" else "TODAY'S RENDER · READY") else mem?.title ?: "IT'S LATE", FMono, 9, C.Ink, 0.12f)
                }
            }
            if (r != null && r.video) {
                Box(Modifier.align(Alignment.Center).size(64.u()).background(C.Lime, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    Txt("▶", FArchivo, 26, C.Ink)
                }
            }
            Box(Modifier.align(Alignment.BottomStart).background(C.Ink).padding(horizontal = 10.u(), vertical = 6.u())) {
                Txt(if (r != null) r.name.uppercase() else mem?.sub ?: "NO PICTURE TONIGHT", FMono, 8, C.Paper, 0.1f)
            }
        }

        // the time and what it's been
        Tile(6, 474, 186, 96, C.Ink, border = 2, borderColor = C.Dim) {
            Abs(l = 10, t = 6) { Txt("IT'S", FMono, 8, C.Grey, 0.12f) }
            Abs(l = 8, t = 16) { Txt(clock, FAnton, 50, C.Paper, 0f, 1.1f) }
            Abs(r = 10, t = 6) { Txt("FEED ${"%02d:%02d".format(Modes.feedStart.value.hour, Modes.feedStart.value.minute)}", FMono, 8, C.Lime, 0.12f) }
        }
        Tile(196, 474, 188, 96, C.Ink, border = 2, borderColor = C.Dim) {
            Abs(l = 10, t = 6) { Txt("$name TODAY", FMono, 8, C.Grey, 0.12f) }
            Abs(l = 8, t = 16) { Txt("$used MIN", FAnton, 50, C.Paper, 0f, 1.1f) }
        }

        // a prompt instead of a feed
        Tile(6, 574, 378, 120, C.Lime, onClick = {
            val f = p.file ?: return@Tile
            Thread {
                val root = try { Vault.root(ctx) } catch (_: Exception) { null } ?: return@Thread
                val rel = f.absolutePath.removePrefix(root.absolutePath + "/").removeSuffix(".md")
                try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("obsidian://open?vault=" + android.net.Uri.encode(root.name) + "&file=" + android.net.Uri.encode(rel))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
            }.start()
        }) {
            Abs(l = 10, t = 8) { Txt((if (night) "TONIGHT · " else "TODAY · ") + p.source + if (p.file != null) " · TAP TO OPEN" else "", FMono, 8, C.Ink, 0.1f) }
            Abs(l = 10, t = 26) { Box(Modifier.width(356.u())) { Txt(if (prompt.length > 120) prompt.take(118) + "…" else prompt, FArchivo, 20, C.Ink, 0.01f, 1.15f) } }
        }

        // what to do
        Tile(6, 698, 124, 62, C.Paper, onClick = {
            Thread {
                try { Vault.root(ctx)?.let { Tasks.add(it, if (night) LocalDate.now().plusDays(1) else LocalDate.now(), "$prompt #content") } } catch (_: Exception) {}
            }.start()
            Toast.makeText(ctx, if (night) "Saved to tomorrow's note" else "Saved to today's note", Toast.LENGTH_SHORT).show()
        }) {
            Abs(l = 8, t = 4) { Txt("SAVE", FAnton, 30, C.Ink, 0f, 1.1f) }
            Abs(l = 8, b = 4) { Txt(if (night) "TO TOMORROW" else "TO TODAY", FMono, 7, C.Ink, 0.1f) }
        }
        Tile(134, 698, 124, 62, C.Orange, onClick = { go(Screen.Inspire) }) {
            Abs(l = 8, t = 4) { Txt("INSPIRE", FAnton, 30, C.Ink, 0f, 1.1f) }
            Abs(l = 8, b = 4) { Txt("THE GOOD FEED", FMono, 7, C.Ink, 0.1f) }
        }
        val am = !night
        Tile(262, 698, 122, 62, C.Purple, onClick = { Pause.pkg.value = null; if (am) go(Screen.Today) else LockService.lock(ctx) }) {
            Abs(l = 8, t = 4) { Txt(if (am) "MY DAY" else "SLEEP", FAnton, 30, C.Paper, 0f, 1.1f) }
            Abs(l = 8, b = 4) { Txt(if (am) "TODAY'S TASKS" else "LOCK THE PHONE", FMono, 7, C.Paper, 0.1f) }
        }

        // today's piece is waiting: post it in one tap, or just go in
        if (r != null) {
            Tile(6, 764, 250, 58, C.Lime, onClick = { postIt() }) {
                Abs(l = 14, t = 8) { Txt("POST IT ▸", FAnton, 28, C.Ink, 0f, 1.1f) }
                Abs(r = 12, t = 22) { Txt(if (r.video) "REEL · POST · STORY" else "POST · STORY", FMono, 7, C.Ink, 0.08f) }
            }
            Tile(260, 764, 124, 58, C.Ink, border = 2, borderColor = C.Dim, onClick = {
                if (had && wait > 0) return@Tile
                if (!had) PostPass.start(ctx, r.key)
                Pause.passed = pkg
                Pause.pkg.value = null
                if (!Apps.launchPkg(ctx, pkg ?: return@Tile)) app?.let { Doom.openWeb(ctx, it) }
            }) {
                Abs(l = 10, t = 10) { Txt(if (had && wait > 0) "OPEN IN $wait" else "JUST OPEN", FArchivo, 14, C.Grey, 0.04f) }
                Abs(l = 10, b = 8) { Txt(if (had) "SAME LIMIT" else "${PostPass.MINUTES} MIN, NO LIMIT", FMono, 7, C.Dim, 0.1f) }
            }
        } else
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
