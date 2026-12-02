package app.stupidgiant.launcher

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlinx.coroutines.launch
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

enum class Screen { Widgets, WidgetPick, SlotPick, Home, Home2, Drawer, Search, Index, Focus, Setup, Albums }

private fun hm(minutes: Int) = "%d:%02d".format(minutes / 60, minutes % 60)

@Composable
fun HomeScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    fun swap(ref: AppRef) { Ui.slotTarget.value = ref; go(Screen.SlotPick) }
    val now by rememberNow()
    val time = now.format(DateTimeFormatter.ofPattern("HH:mm"))
    val date = now.format(DateTimeFormatter.ofPattern("EEE dd.MM.yyyy", Locale.ENGLISH)).uppercase()
    val day = ChronoUnit.DAYS.between(Config.EVERYDAY_START, now.toLocalDate()) + 1
    val battery by rememberBattery()
    val waiting by SignalListener.waiting.collectAsState()
    val render by rememberLatestRender()
    val focusEnd = remember(now) { Focus.endAt(ctx) }
    val focusLeftMin = if (focusEnd > System.currentTimeMillis()) ((focusEnd - System.currentTimeMillis()) / 60000L).toInt() else -1

    Box(Modifier.fillMaxSize()) {
        // clock (long-press opens setup)
        Tile(6, 40, 378, 150, C.Lime, onLongClick = { go(Screen.Setup) }, onDoubleClick = { LockService.lock(ctx) }) {
            Abs(l = 8, t = 0) { ClockFace(time) }
            Abs(r = 8, t = 6) { Txt("[ ホーム ]", FPixel, 15, C.Ink) }
            Abs(r = 30, t = 30) { VTxt("SYS.UI/02 · GRID 6×N", FMono, 7, C.Ink, 0.12f) }
            Abs(r = 19, t = 30) { VTxt("S23+ · 1080×2340", FMono, 7, C.Ink, 0.12f) }
            Abs(r = 6, t = 30) { Stripes(8, 110, C.Lime, C.Ink, 6) }
            Abs(l = 10, b = 7) { Txt(date, FMono, 10, C.Ink, 0.1f) }
        }

        // Signal
        Tile(6, 194, 186, 200, C.Paper, onClick = { Apps.launch(ctx, Config.CHAT) }, onLongClick = { swap(Config.CHAT) }) {
            Abs(l = 8, t = 6) { VTxt("WHATSAPP", FAnton, 40, C.Red, -0.014f, 0.95f) }
            Abs(l = 60, t = 10) { VTxt("NAME ONLY · NO PREVIEW", FMono, 7, C.Ink, 0.12f) }
            Abs(r = 10, t = 8) { VTxt("チャット", FPixel, 13, C.Ink) }
            val counting = remember(now) { SignalListener.enabled(ctx) }
            Abs(r = 10, b = 28) { Txt(if (counting) "[%02d]".format(waiting) else "[--]", FPixel, 30, C.Ink) }
            Abs(l = 10, b = 8) { Txt(if (counting) "PEOPLE WAITING" else "COUNT OFF · SETUP", FArchivo, 12, if (counting) C.Ink else C.Red, 0.06f) }
        }

        // Everyday render + counter
        Tile(196, 194, 188, 200, Color(0xFF12123A), onClick = { Apps.launch(ctx, Config.GALLERY) }, onLongClick = { swap(Config.GALLERY) }) {
            val img = render
            if (img != null) {
                Image(
                    img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                    alpha = if (LocalSleep.current) 0.35f else if (LocalNight.current) 0.8f else 1f,
                )
            } else {
                Blob(Modifier.fillMaxSize())
            }
            Abs(l = 8, t = 8) { Txt("EVERYDAY · DAY", FMono, 8, C.Cyan, 0.12f) }
            Abs(r = 8, t = 6) { Txt("毎日", FPixel, 12, C.Paper) }
            Abs(l = 8, b = 0) { Txt(day.toString(), FAnton, 68, C.Paper, 0f, 1.05f) }
        }

        // Camera
        // Camera: tap = camera, hold = shutter snaps shut and the gallery opens
        val shutter = remember { androidx.compose.animation.core.Animatable(0f) }
        val flash = remember { androidx.compose.animation.core.Animatable(0f) }
        val camScope = rememberCoroutineScope()
        Tile(6, 398, 124, 150, C.Purple, onClick = { Apps.launch(ctx, Config.CAMERA) }, onLongClick = {
            camScope.launch {
                shutter.snapTo(0f); flash.snapTo(0f)
                shutter.animateTo(1f, androidx.compose.animation.core.tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                flash.snapTo(1f)
                Apps.launch(ctx, Config.GALLERY)
                flash.animateTo(0f, androidx.compose.animation.core.tween(380))
                kotlinx.coroutines.delay(250)
                shutter.animateTo(0f, androidx.compose.animation.core.tween(320))
            }
        }) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 54.u(), end = 0.u())
                    .rotate(-35f).width(110.u()).height(16.u()).background(C.Orange),
            )
            Abs(l = 8, t = 2) { Txt("01", FAnton, 46, C.Paper, 0f, 1.1f) }
            Abs(l = 10, t = 58) { Txt("● REC", FPixel, 12, C.Orange) }
            Abs(l = 8, b = 8) { Txt("CAMERA", FArchivo, 17, C.Paper, 0.02f) }
            ShutterOverlay(shutter.value, flash.value)
        }

        // EZ GO
        Tile(134, 398, 124, 150, C.Ink, border = 2, borderColor = C.Lime, onClick = { openOrStore(ctx, Config.EZGO) }, onLongClick = { swap(Config.EZGO) }) {
            Abs(l = 6, t = 0) { Txt("02", FAnton, 46, C.Lime, 0f, 1.1f) }
            Abs(l = 8, t = 56) { Txt("スキャン", FPixel, 12, C.Lime) }
            Abs(l = 8, t = 76) { Txt("PHOTOGRAMMETRY", FMono, 7, C.Grey, 0.1f) }
            Abs(l = 8, t = 86) { Txt("EINSTAR", FMono, 7, C.Grey, 0.1f) }
            Abs(l = 6, b = 6) { Txt("EXSTAR", FArchivo, 19, C.Paper, 0.02f) }
        }

        // Obsidian
        Tile(262, 398, 122, 150, C.Orange, onClick = { Apps.launch(ctx, Config.OBSIDIAN) }, onLongClick = { swap(Config.OBSIDIAN) }) {
            Abs(l = 8, t = 2) { Txt("03", FAnton, 46, C.Ink, 0f, 1.1f) }
            Abs(l = 10, t = 58) { Txt("THE VAULT", FMono, 8, C.Ink, 0.12f) }
            Abs(l = 10, t = 76) { Stripes(60, 10, C.Orange, C.Ink, 4) }
            Abs(l = 8, b = 8) { Txt("OBSIDIAN", FArchivo, 15, C.Ink, 0.02f) }
        }

        // Index
        Tile(6, 552, 186, 110, C.Paper, onClick = { go(Screen.Index) }) {
            Abs(l = 6, t = 0) { Txt("INDEX", FAnton, 62, C.Ink, -0.01f, 1.0f) }
            Abs(l = 8, t = 62) { Txt("インデックス", FPixel, 12, C.Ink) }
            Abs(l = 8, b = 6) { Txt("TIME + LIMITS", FMono, 8, C.Ink, 0.1f) }
            Box(Modifier.align(Alignment.TopEnd).padding(top = 8.u(), end = 8.u()).width(30.u()).height(94.u()).background(ink())) {
                Txt("▲", FArchivo, 14, if (LocalNight.current) Color.Black else C.Lime, modifier = Modifier.align(Alignment.Center))
            }
        }

        // Spotify
        // tap: the CD wall · hold: Spotify itself
        Tile(196, 552, 188, 110, C.Lime, onClick = { go(Screen.Albums) }, onLongClick = { Apps.launch(ctx, Config.SPOTIFY) }) {
            Abs(l = 6, t = 0) { Txt("SPOTIFY", FAnton, 52, C.Ink, -0.01f, 1.0f) }
            Abs(l = 10, t = 62) { Txt("♪ CD WALL · 音楽", FMono, 9, C.Ink, 0.12f) }
            Abs(l = 10, b = 7) { Barcode(110, 12, C.Ink) }
            Abs(r = 8, b = 2) { Txt("04", FAnton, 30, C.Ink, 0f, 1.1f) }
        }

        // Focus
        Tile(6, 666, 186, 100, C.Cyan, onClick = { go(Screen.Focus) }) {
            Abs(l = 8, t = 2) { Txt("FOCUS", FAnton, 60, C.Ink, 0f, 1.1f) }
            Abs(r = 8, t = 8) { Txt("集中", FPixel, 14, C.Ink) }
            val label = if (focusLeftMin >= 0) "ON · ${hm(focusLeftMin)} LEFT" else "HEADS DOWN · ${hm(Config.FOCUS_MINUTES)}"
            Abs(l = 10, b = 7) { Txt(label, FMono, 9, C.Ink, 0.1f) }
        }

        // Battery
        // tap to cycle night mode: AUTO / NIGHT / DAY
        // AUTO -> NIGHT -> SLEEP -> DAY -> AUTO
        val modeLabel = when (Ui.nightOverride.intValue) { 1 -> "NIGHT"; 2 -> "DAY"; 3 -> "SLEEP"; else -> "AUTO" }
        Tile(196, 666, 188, 100, C.Magenta, onClick = { Ui.nightOverride.intValue = when (Ui.nightOverride.intValue) { 0 -> 1; 1 -> 3; 3 -> 2; else -> 0 } }) {
            Abs(l = 10, t = 8) { Txt("BATTERY", FMono, 9, C.Ink, 0.12f) }
            Abs(l = 8, t = 14) { Txt("$battery", FAnton, 64, C.Ink, 0f, 1.1f) }
            Abs(r = 8, t = 8) { Txt("$modeLabel · 電池", FPixel, 12, C.Ink) }
            Row(
                Modifier.align(Alignment.BottomStart).padding(start = 10.u(), end = 10.u(), bottom = 8.u()).fillMaxWidth(),
            ) {
                val filled = (battery + 5) / 10
                for (i in 0 until 10) {
                    val m = Modifier.weight(1f).height(10.u()).padding(end = if (i < 9) 3.u() else 0.u())
                    Box(m) {
                        if (i < filled) Box(Modifier.fillMaxSize().background(ink()))
                        else Box(Modifier.fillMaxSize().border(1.u(), ink()))
                    }
                }
            }
        }

        // ticker
        // Stillword, the reader: installed web app if it's there, otherwise its page
        Tile(6, 770, 378, 56, C.Panel, onClick = { openStillword(ctx) }) {
            Abs(l = 10, t = 4) { Txt("STILLWORD", FAnton, 30, C.Paper, 0f, 1.1f) }
            // one word, red anchor letter, like the reader shows it
            Abs(l = 168, t = 8) {
                Row {
                    Txt("re", FArchivo, 22, C.Paper, 0.02f)
                    Txt("a", FArchivo, 22, C.Red, 0.02f)
                    Txt("d", FArchivo, 22, C.Paper, 0.02f)
                }
            }
            Abs(r = 10, t = 8) { Txt("読む", FPixel, 13, C.Lime) }
            Abs(r = 10, b = 6) { Txt("◀▶ PAGES ▲ APPS ▼ ALERTS", FMono, 7, C.Grey, 0.1f) }
        }
    }
}

/** Six aperture blades closing in on the tile, then a white flash. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ShutterOverlay(k: Float, flash: Float) {
    if (k <= 0f && flash <= 0f) return
    val night = LocalNight.current
    androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
        val c = center
        val far = size.maxDimension
        val hole = far * 0.75f * (1f - k)
        val blade = if (night) Color.Black else C.Ink
        // each blade: a big slab whose inner edge is tangent to the opening, spun as it closes
        for (i in 0 until 6) {
            rotate(i * 60f + k * 75f, c) {
                drawRect(blade, androidx.compose.ui.geometry.Offset(c.x - far, c.y - hole - far * 2),
                    androidx.compose.ui.geometry.Size(far * 2, far * 2))
                drawLine(C.Orange, androidx.compose.ui.geometry.Offset(c.x - far, c.y - hole),
                    androidx.compose.ui.geometry.Offset(c.x + far, c.y - hole), strokeWidth = 2.5f)
            }
        }
        if (k > 0.9f) {
            drawCircle(C.Orange, radius = 6f, center = c)
        }
        if (flash > 0f) drawRect(Color.White.copy(alpha = flash))
    }
    if (k > 0.85f) Abs(l = 8, t = 58) { Txt("● SNAP", FPixel, 12, C.Orange) }
}

/** HH:MM with a colon that breathes once a second, only while Home is on screen. */
@Composable
private fun ClockFace(time: String) {
    val owner = LocalLifecycleOwner.current
    var on by remember { mutableStateOf(true) }
    val sleep = LocalSleep.current
    LaunchedEffect(owner, sleep) {
        on = true
        if (!sleep) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) { delay(1000 - System.currentTimeMillis() % 1000); on = !on }
        }
    }
    val colon by androidx.compose.animation.core.animateFloatAsState(
        if (on) 1f else 0.2f, androidx.compose.animation.core.tween(260), label = "colon",
    )
    Row {
        Txt(time.take(2), FAnton, 124, C.Ink, -0.016f, 1.1f)
        Txt(":", FAnton, 124, C.Ink, -0.016f, 1.1f, modifier = Modifier.graphicsLayer { alpha = colon })
        Txt(time.drop(3), FAnton, 124, C.Ink, -0.016f, 1.1f)
    }
}

/** Opens the installed Stillword web app, or its page in the browser. */
fun openStillword(ctx: android.content.Context) {
    if (!Apps.launch(ctx, Config.STILLWORD)) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Config.STILLWORD_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Launch the app, or search the Play Store for it if it isn't installed. */
fun openOrStore(ctx: android.content.Context, ref: AppRef) {
    if (!Apps.launch(ctx, ref)) {
        android.widget.Toast.makeText(ctx, "${ref.label} not found, opening Play Store", android.widget.Toast.LENGTH_SHORT).show()
        openPlay(ctx, ref.label)
    }
}

@Composable
fun Home2Screen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val hidden by produceState(0) { value = withContext(Dispatchers.IO) { Apps.unpinned(ctx).size } }
    fun open(ref: AppRef) { if (!Apps.launch(ctx, ref)) go(Screen.Drawer) }
    fun swap(ref: AppRef) { Ui.slotTarget.value = ref; go(Screen.SlotPick) }

    Box(Modifier.fillMaxSize()) {
        // Spotify
        Tile(6, 40, 262, 150, C.Lime, onClick = { go(Screen.Albums) }, onLongClick = { open(Config.SPOTIFY) }) {
            Abs(l = 6, t = 0) { Txt("SPOTIFY", FAnton, 74, C.Ink, -0.01f, 1.05f) }
            Abs(r = 8, t = 6) { Txt("音楽", FPixel, 14, C.Ink) }
            Abs(l = 10, t = 84) { Txt("♪ CD WALL · HOLD = APP", FMono, 8, C.Ink, 0.12f) }
            Abs(l = 10, b = 8) { Barcode(130, 14, C.Ink) }
            Abs(r = 8, b = 0) { Txt("04", FAnton, 50, C.Ink, 0f, 1.1f, outline = true) }
        }

        // Mail
        Tile(272, 40, 112, 150, C.Ink, border = 2, borderColor = C.Red, onClick = { open(Config.MAIL) }, onLongClick = { swap(Config.MAIL) }) {
            Abs(l = 6, t = 6) { VTxt("MAIL", FAnton, 60, C.Red, 0f, 0.95f) }
            Abs(r = 8, t = 8) { VTxt("郵便", FPixel, 13, C.Paper) }
            Abs(r = 8, b = 8) { Txt("07", FAnton, 26, C.Paper, 0f, 1.1f) }
            Abs(l = 8, b = 6) { Stripes(30, 10, C.Ink, C.Red, 4) }
        }

        // Bank
        Tile(6, 194, 112, 176, C.Red, onClick = { open(Config.BANK) }, onLongClick = { swap(Config.BANK) }) {
            Abs(l = 6, t = 6) { VTxt("BANK", FAnton, 60, C.Ink, 0f, 0.95f) }
            Abs(r = 8, t = 8) { VTxt("銀行 · LOOK ONLY", FMono, 7, C.Ink, 0.12f) }
            Abs(r = 8, b = 6) { Txt("05", FAnton, 26, C.Ink, 0f, 1.1f) }
        }

        // Maps
        Tile(122, 194, 262, 176, C.Cyan, onClick = { open(Config.MAPS) }, onLongClick = { swap(Config.MAPS) }) {
            Abs(l = 8, t = 0) { Txt("MAPS", FAnton, 96, C.Ink, -0.01f, 1.05f) }
            Abs(r = 8, t = 4) { Txt("◎", FArchivo, 24, C.Ink) }
            Abs(r = 8, t = 40) { VTxt("地図", FPixel, 13, C.Ink) }
            Abs(l = 10, t = 118) { Txt("40.4168 N · 3.7038 W", FMono, 8, C.Ink, 0.12f) }
            Abs(l = 10, b = 8) { Stripes(120, 10, C.Cyan, C.Ink, 5) }
            Abs(r = 8, b = 0) { Txt("06", FAnton, 40, C.Ink, 0f, 1.1f, outline = true) }
        }

        // Balatro
        Tile(6, 374, 186, 150, C.Purple, onClick = { open(Config.BALATRO) }, onLongClick = { swap(Config.BALATRO) }) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(bottom = 30.u())
                    .rotate(-28f).width(130.u()).height(14.u()).background(C.Orange),
            )
            Abs(l = 8, t = 0) { Txt("BALATRO", FAnton, 46, C.Paper, 0f, 1.1f) }
            Abs(r = 8, t = 4) { Txt("♠", FArchivo, 20, C.Orange) }
            Abs(l = 10, t = 54) { Txt("ゲーム · 01", FPixel, 13, C.Orange) }
            Abs(l = 10, t = 76) { Txt("ONE MORE HAND", FMono, 8, C.Paper, 0.12f) }
            Abs(l = 8, b = 6) { Txt("PLAY", FArchivo, 18, C.Paper, 0.04f) }
        }

        // Chess
        Tile(196, 374, 188, 150, C.Ink, border = 2, borderColor = C.Paper, onClick = { open(Config.CHESS) }, onLongClick = { swap(Config.CHESS) }) {
            Abs(l = 8, t = 0) { Txt("CHESS", FAnton, 58, C.Paper, 0f, 1.1f) }
            Abs(r = 8, t = 6) { Txt("♞", FArchivo, 24, C.Lime) }
            Abs(l = 10, t = 70) { Txt("チェス · 02", FPixel, 13, C.Lime) }
            Abs(l = 10, t = 92) { Txt("64 SQUARES · NO CLOCK", FMono, 8, C.Grey, 0.12f) }
            Abs(l = 8, b = 8) { Stripes(110, 10, C.Ink, C.Paper, 4) }
        }

        // Gremlin: hold and drag left for Claude, right for ChatGPT
        Gremlin(6, 528, 262, 232)

        // All apps
        Tile(272, 528, 112, 232, C.Orange, onClick = { go(Screen.Drawer) }) {
            Abs(l = 6, t = 6) { VTxt("ALL APPS", FAnton, 54, C.Ink, 0f, 0.95f) }
            Abs(r = 8, t = 8) { VTxt("全部 · $hidden MORE · A→Z", FMono, 7, C.Ink, 0.12f) }
            Abs(r = 8, b = 4) { Txt("▲", FArchivo, 26, C.Ink) }
        }

        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("▶  BACK · HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 18) { Txt("02 / 02", FMono, 10, C.Ink) }
        }
    }
}

private val LETTERS = ('A'..'Z').map { it.toString() } + "#"

private fun letterOf(label: String): String {
    val c = java.text.Normalizer.normalize(label.trim(), java.text.Normalizer.Form.NFD).firstOrNull()?.uppercaseChar()
    return if (c != null && c in 'A'..'Z') c.toString() else "#"
}

@Composable
fun DrawerScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    val changed = Apps.changed.intValue
    val apps by produceState(emptyList<AppInfo>(), changed) { value = withContext(Dispatchers.IO) { Apps.unpinned(ctx) } }
    var menu by remember { mutableStateOf<AppInfo?>(null) }
    Hidden.init(ctx)
    var showHidden by remember { mutableStateOf(false) }
    val hiddenNow = Hidden.set.toList()
    val shown = remember(apps, q, showHidden, hiddenNow) {
        apps.filter { (q.isBlank() || it.label.contains(q, ignoreCase = true)) && ((it.pkg in hiddenNow) == showHidden) }
    }

    // rows = letter headers and apps, plus where each letter starts so the rail can jump there
    val rows = remember(shown) {
        val out = ArrayList<Any>()
        shown.groupBy { letterOf(it.label) }.toSortedMap(compareBy { LETTERS.indexOf(it) }).forEach { (l, list) ->
            out.add(l); out.addAll(list)
        }
        out
    }
    val starts = remember(rows) { rows.withIndex().filter { it.value is String }.associate { it.value as String to it.index } }

    val list = rememberLazyListState()
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { delay(120); try { fr.requestFocus() } catch (_: Exception) {}; kb?.show() }
    val kbUnits = keyboardUnits()
    val keyboardUp = kbUnits > 40f
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress && keyboardUp) kb?.hide() }
    val listH = if (keyboardUp) (844f - 194f - kbUnits - 8f).toInt().coerceAtLeast(120) else 566
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var active by remember { mutableStateOf<String?>(null) }

    fun jump(frac: Float) {
        val want = (frac * LETTERS.size).toInt().coerceIn(0, LETTERS.size - 1)
        // nearest letter that actually has apps, looking forward first
        val l = LETTERS.drop(want).firstOrNull { it in starts } ?: LETTERS.take(want).lastOrNull { it in starts } ?: return
        if (l != active) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        active = l
        scope.launch { list.scrollToItem(starts.getValue(l)) }
    }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, if (showHidden) C.Grey else C.Orange, onClick = { showHidden = !showHidden }) {
            Abs(l = 8, t = 2) { Txt("DRAWER", FAnton, 80, C.Ink, -0.01f, 1.0f) }
            Abs(r = 50, t = 8) { Txt("[ 全部 ]", FPixel, 13, C.Ink) }
            Abs(r = 50, t = 30) { Txt("${apps.size} APPS", FMono, 9, C.Ink, 0.1f) }
            Abs(r = 50, t = 44) { Txt(if (showHidden) "HIDDEN · TAP TO LEAVE" else "NOT ON HOME", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 50, t = 58) { Txt("${hiddenNow.size} HIDDEN · TAP", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 6, t = 8) { Stripes(30, 84, C.Orange, C.Ink, 4) }
        }

        Tile(6, 144, 378, 46, C.Paper) {
            BasicTextField(
                value = q,
                onValueChange = { q = it },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FArchivo, fontSize = (20 * LocalU.current).sp, color = ink()),
                cursorBrush = SolidColor(ink()),
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.u()).focusRequester(fr),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (q.isEmpty()) Txt("[ FIND ]", FArchivo, 20, C.Ink, 0.06f)
                        inner()
                    }
                },
            )
        }

        Tile(6, 194, 378, listH, C.Paper) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().padding(start = 10.u(), end = 30.u(), top = 8.u(), bottom = 8.u()),
            ) {
                items(rows.size, key = { i -> (rows[i] as? AppInfo)?.pkg ?: "h" + rows[i] }) { i ->
                    when (val r = rows[i]) {
                        is String -> Box(Modifier.fillMaxWidth().height(38.u())) {
                            Abs(l = 0, t = 2) { Txt(r, FAnton, 24, C.Ink, 0f, 1.0f) }
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.u()).background(ink()))
                        }
                        is AppInfo -> Box(
                            Modifier.fillMaxWidth().height(44.u())
                                .pointerInput(r.pkg) {
                                    detectTapGestures(
                                        onTap = { Apps.launchPkg(ctx, r.pkg) },
                                        onLongPress = { kb?.hide(); haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = r },
                                    )
                                },
                        ) {
                            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { Txt(r.label.uppercase(), FArchivo, 18, C.Ink, 0.02f) }
                                Txt("▸", FArchivo, 14, C.Ink)
                            }
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
                        }
                    }
                }
            }

            // A to Z rail: tap a letter or slide a finger along it
            if (q.isBlank()) {
                Column(
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(28.u()).padding(vertical = 6.u())
                        .pointerInput(starts) { detectTapGestures(onPress = { o -> kb?.hide(); jump(o.y / size.height); tryAwaitRelease(); active = null }) }
                        .pointerInput(starts) {
                            detectDragGestures(
                                onDragStart = { o -> jump(o.y / size.height) },
                                onDrag = { c, _ -> c.consume(); jump(c.position.y / size.height) },
                                onDragEnd = { active = null },
                                onDragCancel = { active = null },
                            )
                        },
                    verticalArrangement = Arrangement.SpaceEvenly,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LETTERS.forEach { l ->
                        Txt(l, FMono, 10, if (l in starts) C.Ink else C.Dim)
                    }
                }
            }

            // big letter while the finger is on the rail
            active?.let { l ->
                Box(Modifier.align(Alignment.Center).size(110.u()).background(ink()), contentAlignment = Alignment.Center) {
                    Txt(l, FAnton, 84, if (LocalNight.current) Color.Black else C.Lime, 0f, 1.0f)
                }
            }
        }

        if (!keyboardUp) Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("▼  BACK · HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 18) { Txt("ホーム", FPixel, 14, C.Ink) }
        }

        // hold an app: uninstall / app info
        menu?.let { m ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).pointerInput(m) { detectTapGestures { menu = null } })
            Tile(6, 540, 378, 90, C.Paper) {
                Abs(l = 12, t = 8) { Txt(m.label.uppercase().take(24), FAnton, 40, C.Ink, 0f, 1.1f) }
                Abs(l = 12, b = 8) { Txt(m.pkg.take(44), FMono, 8, C.Dim, 0.06f) }
            }
            Tile(6, 634, 378, 60, C.Orange, onClick = { Hidden.toggle(ctx, m.pkg); menu = null }) {
                Abs(l = 10, t = 4) { Txt(if (m.pkg in hiddenNow) "UNHIDE" else "HIDE", FAnton, 40, C.Ink, 0f, 1.1f) }
                Abs(r = 10, t = 14) { Txt(if (m.pkg in hiddenNow) "BACK IN THE DRAWER" else "OUT OF THE DRAWER · SEARCH STILL FINDS IT", FMono, 8, C.Ink, 0.08f) }
            }
            Tile(6, 698, 186, 62, C.Red, onClick = {
                menu = null
                ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + m.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) {
                Abs(l = 10, t = 2) { Txt("UNINSTALL", FAnton, 32, C.Ink, 0f, 1.1f) }
                Abs(l = 10, b = 4) { Txt("削除", FPixel, 10, C.Ink) }
            }
            Tile(196, 698, 188, 62, C.Cyan, onClick = {
                menu = null
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + m.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) {
                Abs(l = 10, t = 2) { Txt("APP INFO", FAnton, 32, C.Ink, 0f, 1.1f) }
                Abs(l = 10, b = 4) { Txt("情報", FPixel, 10, C.Ink) }
            }
            Tile(6, 764, 378, 58, C.Paper, onClick = { menu = null }) {
                Abs(l = 14, t = 14) { Txt("✕  CANCEL", FArchivo, 20, C.Ink, 0.04f) }
            }
        }
    }
}

@Composable
private fun AppRow(code: String, name: String, minutes: Int, limit: Int?, onClick: () -> Unit) {
    val over = limit != null && minutes >= limit
    Box(
        Modifier.fillMaxWidth().height(40.u()).pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) },
    ) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(38.u())) { Txt(code, FMono, 9, C.Dim) }
            Box(Modifier.weight(1f)) { Txt(name, FArchivo, 18, C.Ink, 0.02f) }
            if (over) {
                Box(Modifier.background(C.Red).padding(horizontal = 6.u(), vertical = 2.u())) { Txt("LIMIT", FMono, 9, Color.Black, 0.08f) }
                Box(Modifier.width(8.u()))
            }
            Txt(hm(minutes), FMono, 12, C.Ink)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
        Box(
            Modifier.align(Alignment.BottomStart).width((minutes * 2.6f).toInt().coerceIn(2, 330).u()).height(3.u())
                .background(if (over) C.Red else ink()),
        )
    }
}

@Composable
fun IndexScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    val apps by produceState(emptyList<AppInfo>()) { value = withContext(Dispatchers.IO) { Apps.list(ctx) } }
    val owner = LocalLifecycleOwner.current
    val usage by produceState(emptyMap<String, Int>(), owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = if (Usage.granted(ctx)) withContext(Dispatchers.IO) { Usage.todayMinutes(ctx) } else emptyMap()
                delay(30_000)
            }
        }
    }
    val shown = apps.filter { q.isBlank() || it.label.contains(q, ignoreCase = true) }
    val total = apps.sumOf { usage[it.pkg] ?: 0 }
    val granted = Usage.granted(ctx)

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Lime) {
            Abs(l = 8, t = 2) { Txt("INDEX", FAnton, 90, C.Ink, -0.01f, 1.0f) }
            Abs(r = 50, t = 8) { Txt("[ インデックス ]", FPixel, 13, C.Ink) }
            Abs(r = 50, t = 30) { Txt("${apps.size} APPS · ALL SHOWN", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 6, t = 8) { Stripes(30, 84, C.Lime, C.Ink, 4) }
        }

        Tile(6, 144, 378, 46, C.Paper) {
            BasicTextField(
                value = q,
                onValueChange = { q = it },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FArchivo, fontSize = (20 * LocalU.current).sp, color = ink()),
                cursorBrush = SolidColor(ink()),
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.u()),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (q.isEmpty()) Txt("[ FIND ]", FArchivo, 20, C.Ink, 0.06f)
                        inner()
                    }
                },
            )
        }

        Tile(6, 194, 378, 496, C.Paper) {
            if (!granted) {
                Box(
                    Modifier.fillMaxSize().padding(14.u())
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = {
                                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            })
                        },
                ) {
                    Txt("TAP TO ALLOW USAGE ACCESS", FArchivo, 16, C.Red, 0.02f)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 8.u())) {
                    itemsIndexed(shown) { i, a ->
                        AppRow(
                            code = "A%02d".format(i + 1),
                            name = a.label.uppercase(),
                            minutes = usage[a.pkg] ?: 0,
                            limit = Config.LIMITS_MIN[a.pkg],
                            onClick = { Apps.launchPkg(ctx, a.pkg) },
                        )
                    }
                }
            }
        }

        Tile(6, 694, 186, 66, C.Purple) {
            Abs(l = 10, t = 6) { Txt("TODAY TOTAL", FMono, 9, C.Paper, 0.12f) }
            Abs(l = 8, t = 14) { Txt(hm(total), FAnton, 48, C.Paper, 0f, 1.1f) }
        }
        Tile(196, 694, 188, 66, C.Orange) {
            Abs(l = 10, t = 8) { Txt("RED = OVER LIMIT", FArchivo, 16, C.Ink, 0.03f) }
            Abs(l = 10, t = 34) { Txt("THE NUMBERS DO THE NUDGING.", FMono, 8, C.Ink, 0.1f) }
        }

        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("▼  BACK · HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 18) { Txt("ホーム", FPixel, 14, C.Ink) }
        }
    }
}

@Composable
fun FocusScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val tickNow by rememberNow()
    val nowMs = tickNow.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    val end = Focus.endAt(ctx)
    val active = end > nowMs
    // timer ran out while we were not looking: release Do Not Disturb
    LaunchedEffect(end, active) { if (end != 0L && !active) Focus.stop(ctx) }
    val leftMin = if (active) ((end - nowMs) / 60000L).toInt() else Config.FOCUS_MINUTES
    val endsAt = DateTimeFormatter.ofPattern("HH:mm").format(
        LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(if (active) end else nowMs + Config.FOCUS_MINUTES * 60_000L), java.time.ZoneId.systemDefault()),
    )

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 14, C.Ink) { Stripes(378, 14, C.Lime, C.Ink, 7) }

        Tile(6, 58, 378, 440, C.Lime) {
            Abs(l = 10, t = 8) { Txt(if (active) "FOCUS · HEADS DOWN" else "FOCUS · READY", FMono, 10, C.Ink, 0.14f) }
            Abs(l = 6, t = 34) {
                Box {
                    Txt("%02d".format(leftMin / 60), FAnton, 190, C.Ink, -0.013f, 0.9f)
                }
            }
            Abs(l = 6, t = 204) {
                Txt("%02d".format(leftMin % 60), FAnton, 190, C.Ink, -0.013f, 0.9f, outline = true)
            }
            Abs(r = 34, t = 30) { VTxt("HOURS · MINUTES · REMAINING · ENDS $endsAt", FMono, 8, C.Ink, 0.14f) }
            Abs(r = 20, t = 30) { VTxt("DND ${if (active) "ON" else "OFF"} · TIMER ${Config.FOCUS_MINUTES} MIN", FMono, 8, C.Ink, 0.14f) }
            Abs(r = 6, t = 30) { Stripes(9, 330, C.Lime, C.Ink, 4) }
            Abs(l = 10, b = 34) { Txt("[ 集中モード ]", FPixel, 22, C.Ink) }
            Abs(l = 12, b = 12) { Txt("IT ENDS WHEN THE TIMER DOES.", FMono, 9, C.Ink, 0.14f) }
        }

        Tile(6, 502, 186, 80, C.Ink, border = 2, borderColor = C.Paper, onClick = {
            ctx.startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }) {
            Abs(l = 10, t = 8) { Txt("ALLOWED", FMono, 8, C.Lime, 0.12f) }
            Abs(l = 10, b = 8) { Txt("CALL", FArchivo, 30, C.Paper, 0.04f) }
            Abs(r = 10, t = 8) { Txt("電話", FPixel, 13, C.Paper) }
        }
        Tile(196, 502, 188, 80, C.Ink, border = 2, borderColor = C.Paper, onClick = { Apps.launch(ctx, Config.CHAT) }) {
            Abs(l = 10, t = 8) { Txt("ALLOWED", FMono, 8, C.Lime, 0.12f) }
            Abs(l = 10, b = 8) { Txt("WHATSAPP", FArchivo, 24, C.Paper, 0.04f) }
            Abs(r = 10, t = 8) { Txt("通信", FPixel, 13, C.Paper) }
        }

        Tile(6, 586, 186, 90, C.Purple) {
            Abs(l = 10, t = 8) { Txt("ENDS", FMono, 9, C.Paper, 0.12f) }
            Abs(l = 8, t = 16) { Txt(endsAt, FAnton, 66, C.Paper, 0f, 1.1f) }
        }
        Tile(196, 586, 188, 90, C.Paper) {
            Abs(l = 10, t = 8) { Txt("NOTIFICATIONS", FMono, 9, C.Ink, 0.12f) }
            Abs(l = 8, t = 16) { Txt(if (active) "OFF" else "ON", FAnton, 66, C.Red, 0f, 1.1f) }
        }

        Tile(6, 680, 378, 76, C.Magenta) {
            Abs(l = 10, t = 8) { Txt("NOTHING ELSE GETS IN.", FArchivo, 22, C.Ink, 0.03f) }
            Abs(l = 10, t = 40) { Txt("THE REST OF THE PHONE WAITS.", FMono, 9, C.Ink, 0.1f) }
            Abs(l = 10, t = 54) { Txt("NOTHING IS LOST, ONLY LATER.", FMono, 9, C.Ink, 0.1f) }
            Abs(r = 10, b = 8) { Txt("静か", FPixel, 16, C.Ink) }
        }

        Tile(6, 760, 378, 62, C.Paper, onClick = {
            if (active) Focus.stop(ctx) else Focus.start(ctx, Config.FOCUS_MINUTES)
        }) {
            Abs(l = 14, t = 18) { Txt(if (active) "END EARLY" else "START · ${Config.FOCUS_MINUTES} MIN", FArchivo, 22, C.Ink, 0.06f) }
            Abs(r = 14, t = 22) { Txt(if (active) "終了" else "開始", FPixel, 16, C.Ink) }
        }
    }
}

@Composable
fun SetupScreen(go: (Screen) -> Unit, requestPhotos: () -> Unit) {
    val ctx = LocalContext.current
    // refreshes whenever the screen comes back into view, so the ON/OFF labels update after a settings page
    val tick by rememberNow()
    if (tick.year < 0) return
    fun open(action: String) = ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    data class Item(val title: String, val why: String, val on: Boolean, val act: () -> Unit)

    val items = listOf(
        Item("HOME APP", "MAKE THIS YOUR LAUNCHER", false) { open(Settings.ACTION_HOME_SETTINGS) },
        Item("USAGE ACCESS", "SCREEN TIME IN INDEX", Usage.granted(ctx)) { open(Settings.ACTION_USAGE_ACCESS_SETTINGS) },
        Item("NOTIFICATION ACCESS", "CHAT PEOPLE COUNT", SignalListener.enabled(ctx)) { open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
        Item("DO NOT DISTURB", "FOCUS MODE", Focus.granted(ctx)) { open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) },
        Item("PHOTOS", "LATEST EVERYDAY TILE", photosGranted(ctx)) { requestPhotos() },
        Item("LOCK SCREEN", "BLACK AMOLED LOCK · LIVE WALLPAPER", LockWallpaper.isActive(ctx)) { LockWallpaper.pick(ctx) },
    )

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Orange) {
            Abs(l = 8, t = 2) { Txt("SETUP", FAnton, 90, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 10) { Txt("[ 設定 ]", FPixel, 14, C.Ink) }
            Abs(r = 10, t = 34) { Txt("ONE-TIME PERMISSIONS", FMono, 8, C.Ink, 0.1f) }
        }
        var y = 144
        for (item in items) {
            val status = if (item.title == "HOME APP") "OPEN" else if (item.on) "ON" else "OFF"
            Tile(6, y, 378, 72, if (item.on) C.Lime else C.Paper, onClick = item.act) {
                Abs(l = 12, t = 10) { Txt(item.title, FArchivo, 20, C.Ink, 0.02f) }
                Abs(l = 12, t = 42) { Txt(item.why, FMono, 9, C.Ink, 0.1f) }
                Abs(r = 12, t = 14) { Txt(status, FAnton, 30, if (item.on || status == "OPEN") C.Ink else C.Red) }
            }
            y += 76
        }
        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("▼  BACK · HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 18) { Txt("ホーム", FPixel, 14, C.Ink) }
        }
    }
}
