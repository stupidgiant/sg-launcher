package app.stupidgiant.launcher

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.unit.dp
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
import androidx.compose.ui.draw.clipToBounds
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

enum class Screen { Rides, Journal, Spend, Order, Ids, Pause, Today, Widgets, WidgetPick, SlotPick, Mode, Doom, Inspire, Home, Home2, Drawer, Search, Index, Focus, Setup, Albums, Panel, Inbox }

private fun hm(minutes: Int) = "%d:%02d".format(minutes / 60, minutes % 60)
/** Big totals: "3H 05M", or "45M" under an hour. */
private fun hours(minutes: Int) = if (minutes < 60) "${minutes}M" else "%dH %02dM".format(minutes / 60, minutes % 60)

@Composable
fun HomeScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    fun swap(ref: AppRef) { Ui.slotTarget.value = ref; go(Screen.SlotPick) }
    val now by rememberNow()
    val date = now.format(DateTimeFormatter.ofPattern("EEE dd.MM.yyyy", Locale.ENGLISH)).uppercase()
    val day = EverydayCounter.read(ctx)
    val battery by rememberBattery()
    val charge = rememberCharge()
    val waiting by SignalListener.waiting.collectAsState()
    val render by rememberLatestRender()
    val focusEnd = remember(now) { Focus.endAt(ctx) }
    val focusLeftMin = if (focusEnd > System.currentTimeMillis()) ((focusEnd - System.currentTimeMillis()) / 60000L).toInt() else -1

    Box(Modifier.fillMaxSize()) {
        // clock: tap = 12h, hold = the other home, double-tap = lock (setup moved to the mode screen)
        ClockModule(now, date)

        // Signal
        val fxChat = rememberFx()
        Tile(6, 194, 186, 200, C.Paper, onClick = { Apps.launch(ctx, Config.CHAT) }, onLongClick = { fxChat.play(900) { Apps.launch(ctx, Config.CHAT) } }) {
            Abs(l = 8, t = 6) { VTxt("WHATSAPP", FAnton, 40, C.Red, -0.014f, 0.95f) }
            Abs(l = 60, t = 10) { VTxt("NAME ONLY · NO PREVIEW", FMono, 7, C.Ink, 0.12f) }
            Abs(r = 10, t = 8) { VTxt("チャット", FPixel, 13, C.Ink) }
            val counting = remember(now) { SignalListener.enabled(ctx) }
            Abs(r = 10, b = 28) { RollTxt(if (counting) "[%02d]".format(waiting) else "[--]", FPixel, 30, C.Ink) }
            Abs(l = 10, b = 8) { Txt(if (counting) "PEOPLE WAITING" else "COUNT OFF · SETUP", FArchivo, 12, if (counting) C.Ink else C.Red, 0.06f) }
            Abs(l = 10, b = 25) { Txt("↑ DISCORD", FMono, 7, C.Ink, 0.1f) }
            BubblesFx(fxChat.v)
            // swipe up: Discord
            Flick(up = true) { openOrStore(ctx, Config.DISCORD) }
        }

        // Everyday render + counter
        val fxFlip = rememberFx()
        var flip by remember { mutableStateOf<Pair<List<androidx.compose.ui.graphics.ImageBitmap>, android.net.Uri?>>(emptyList<androidx.compose.ui.graphics.ImageBitmap>() to null) }
        Tile(196, 194, 188, 200, Color(0xFF12123A), onClick = { Apps.launch(ctx, Config.GALLERY) }, onLongClick = {
            fxFlip.play(1300, before = { flip = withContext(Dispatchers.IO) { recentRenders(ctx, 16) } }) { openImage(ctx, flip.second) }
        }) {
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
            Abs(l = 8, b = 0) { RollTxt(day.toString(), FAnton, 68, C.Paper, 0f, 1.05f) }
            FlipFx(fxFlip.v, flip.first)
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
                Modifier.align(Alignment.TopEnd).padding(top = 62.u(), end = 4.u())
                    .rotate(-35f).width(74.u()).height(16.u()).background(C.Orange),
            )
            Abs(l = 8, t = 2) { Txt("01", FAnton, 46, C.Paper, 0f, 1.1f) }
            Abs(l = 10, t = 58) { Txt("● REC", FPixel, 12, C.Orange) }
            Abs(l = 8, b = 8) { Txt("CAMERA", FArchivo, 17, C.Paper, 0.02f) }
            ShutterOverlay(shutter.value, flash.value)
        }

        // EZ GO
        val fxScan = rememberFx()
        Tile(134, 398, 124, 150, C.Ink, border = 2, borderColor = C.Lime, onClick = { openOrStore(ctx, Config.EZGO) }, onLongClick = { fxScan.play(1100) { openOrStore(ctx, Config.EZGO) } }) {
            Abs(l = 6, t = 0) { Txt("02", FAnton, 46, C.Lime, 0f, 1.1f) }
            Abs(l = 8, t = 56) { Txt("スキャン", FPixel, 12, C.Lime) }
            Abs(l = 8, t = 76) { Txt("PHOTOGRAMMETRY", FMono, 7, C.Grey, 0.1f) }
            Abs(l = 8, t = 86) { Txt("EINSTAR", FMono, 7, C.Grey, 0.1f) }
            Abs(l = 6, b = 6) { Txt("EXSTAR", FArchivo, 19, C.Paper, 0.02f) }
            ScanFx(fxScan.v)
        }

        // Obsidian
        // Obsidian (Today lives on the page left of Home; the tile shows its open count)
        val todo by rememberTodoCount()
        val fxGraph = rememberFx()
        Tile(262, 398, 122, 150, C.Orange, onClick = { Apps.launch(ctx, Config.OBSIDIAN) }, onLongClick = { fxGraph.play(1000) { openDailyNote(ctx) } }) {
            Abs(l = 8, t = 2) { Txt("03", FAnton, 46, C.Ink, 0f, 1.1f) }
            Abs(l = 10, t = 58) { Txt(if (!quiet(ctx) && todo >= 0) "◀ $todo OPEN" else "THE VAULT", FMono, 8, C.Ink, 0.12f) }
            Abs(l = 10, t = 76) { Stripes(60, 10, C.Orange, C.Ink, 4) }
            Abs(l = 8, b = 8) { Txt("OBSIDIAN", FArchivo, 15, C.Ink, 0.02f) }
            GraphFx(fxGraph.v)
        }

        // Index
        val fxEq = rememberFx()
        Tile(6, 552, 186, 110, C.Paper, onClick = { go(Screen.Index) }, onLongClick = { fxEq.play(800) { go(Screen.Index) } }) {
            Abs(l = 6, t = 0) { Txt("INDEX", FAnton, 62, C.Ink, -0.01f, 1.0f) }
            Abs(l = 8, t = 62) { Txt("インデックス", FPixel, 12, C.Ink) }
            Abs(l = 8, b = 6) { Txt("TIME + LIMITS", FMono, 8, C.Ink, 0.1f) }
            Box(Modifier.align(Alignment.TopEnd).padding(top = 8.u(), end = 8.u()).width(30.u()).height(94.u()).background(ink())) {
                Txt("▲", FArchivo, 14, if (LocalNight.current) Color.Black else C.Lime, modifier = Modifier.align(Alignment.Center))
            }
            EqFx(fxEq.v)
        }

        // Spotify
        // tap: the CD wall · double tap: Spotify itself · hold: play/pause
        val fxCd = rememberFx()
        Tile(196, 552, 188, 110, C.Lime, onClick = { go(Screen.Albums) }, onDoubleClick = { Apps.launch(ctx, Config.SPOTIFY) }, onLongClick = { fxCd.play(900) { playPause(ctx) } }) {
            Abs(l = 6, t = 0) { Txt("SPOTIFY", FAnton, 52, C.Ink, -0.01f, 1.0f) }
            if (bagHasCovers()) {
                // what's in the bag right now, straight off the CD wall
                Abs(l = 10, b = 8) { BagStrip(size = 30, gap = 4) }
            } else {
                Abs(l = 10, t = 62) { Txt("♪ CD WALL · 音楽", FMono, 9, C.Ink, 0.12f) }
                Abs(l = 10, b = 7) { Barcode(110, 12, C.Ink) }
                Abs(r = 8, b = 2) { Txt("04", FAnton, 30, C.Ink, 0f, 1.1f) }
            }
            CdFx(fxCd.v)
        }

        // Focus
        val fxTunnel = rememberFx()
        Tile(6, 666, 186, 100, C.Cyan, onClick = { go(Screen.Focus) }, onLongClick = {
            fxTunnel.play(900) { if (Focus.granted(ctx)) Focus.start(ctx, Config.FOCUS_MINUTES); go(Screen.Focus) }
        }) {
            Abs(l = 8, t = 2) { Txt("FOCUS", FAnton, 60, C.Ink, 0f, 1.1f) }
            Abs(r = 8, t = 8) { Txt("集中", FPixel, 14, C.Ink) }
            val label = if (focusLeftMin >= 0) "ON · ${hm(focusLeftMin)} LEFT" else "HEADS DOWN · ${hm(Config.FOCUS_MINUTES)}"
            Abs(l = 10, b = 7) { Txt(label, FMono, 9, C.Ink, 0.1f) }
            TunnelFx(fxTunnel.v)
        }

        // Battery
        // tap to cycle night mode: AUTO / NIGHT / DAY
        // AUTO -> NIGHT -> SLEEP -> DAY -> AUTO
        val modeLabel = Modes.label()
        Tile(196, 666, 188, 100, C.Magenta, onClick = { Modes.next(ctx) }, onLongClick = { go(Screen.Mode) }) {
            Abs(l = 10, t = 8) { Txt("BATTERY", FMono, 9, C.Ink, 0.12f) }
            Abs(l = 8, t = 14) { RollTxt("$battery", FAnton, 64, C.Ink, 0f, 1.1f) }
            Abs(r = 8, t = 8) { Txt("$modeLabel · 電池", FPixel, 12, C.Ink) }
            // on the charger: how long, and the time it'll be done
            if (charge != null) Column(Modifier.align(Alignment.TopEnd).padding(top = 27.u(), end = 9.u()), horizontalAlignment = Alignment.End) {
                Txt(if (charge.full) "CHARGED" else if (charge.minutes == null) "PLUGGED IN" else "FULL IN", FMono, 8, C.Ink, 0.1f)
                Txt(if (charge.full) "満タン" else charge.left ?: "充電中", if (charge.minutes == null || charge.full) FPixel else FAnton, if (charge.minutes == null || charge.full) 18 else 25, C.Ink, 0f, 1.1f)
                if (!charge.full) charge.at()?.let { Txt("AT $it", FMono, 8, C.Ink, 0.1f) }
            }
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
        val fxWords = rememberFx()
        Tile(6, 770, 378, 56, C.Panel, onClick = { openStillword(ctx) }, onLongClick = { fxWords.play(1100) { openStillword(ctx) } }) {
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
            WordsFx(fxWords.v)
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
        val fxCd2 = rememberFx()
        Tile(6, 40, 262, 150, C.Lime, onClick = { go(Screen.Albums) }, onDoubleClick = { Apps.launch(ctx, Config.SPOTIFY) }, onLongClick = { fxCd2.play(900) { playPause(ctx) } }) {
            Abs(l = 6, t = 0) { Txt("SPOTIFY", FAnton, 74, C.Ink, -0.01f, 1.05f) }
            Abs(r = 8, t = 6) { Txt("音楽", FPixel, 14, C.Ink) }
            Abs(l = 10, t = 84) { Txt("♪ CD WALL · 2× = APP · HOLD = ⏯", FMono, 8, C.Ink, 0.12f) }
            if (bagHasCovers()) {
                Abs(l = 10, b = 8) { BagStrip(size = 34, gap = 5) }
            } else {
                Abs(l = 10, b = 8) { Barcode(130, 14, C.Ink) }
            }
            Abs(r = 8, b = 0) { Txt("04", FAnton, 50, C.Ink, 0f, 1.1f, outline = true) }
            CdFx(fxCd2.v)
        }

        // Mail
        val fxMail = rememberFx()
        Tile(272, 40, 112, 150, C.Ink, border = 2, borderColor = C.Red, onClick = { open(Config.MAIL) }, onLongClick = { fxMail.play(1000) { composeMail(ctx) } }) {
            Abs(l = 6, t = 6) { VTxt("MAIL", FAnton, 60, C.Red, 0f, 0.95f) }
            Abs(r = 8, t = 8) { VTxt("郵便", FPixel, 13, C.Paper) }
            Abs(r = 8, b = 8) { Txt("07", FAnton, 26, C.Paper, 0f, 1.1f) }
            Abs(l = 8, b = 6) { Stripes(30, 10, C.Ink, C.Red, 4) }
            EnvelopeFx(fxMail.v)
        }

        // Bank
        val fxDial = rememberFx()
        Tile(6, 194, 112, 176, C.Red, onClick = { open(Config.BANK) }, onLongClick = { fxDial.play(1200) { open(Config.BANK) } }) {
            Abs(l = 6, t = 6) { VTxt("BANK", FAnton, 60, C.Ink, 0f, 0.95f) }
            Abs(r = 8, t = 8) { VTxt("銀行 · LOOK ONLY", FMono, 7, C.Ink, 0.12f) }
            Abs(r = 8, b = 6) { Txt("05", FAnton, 26, C.Ink, 0f, 1.1f) }
            Abs(l = 8, b = 8) { Txt("↑ PAYPAL", FMono, 7, C.Ink, 0.1f) }
            DialFx(fxDial.v)
            // swipe up: PayPal
            Flick(up = true) { open(Config.PAYPAL) }
        }

        // Maps: tap = Google Maps, hold = directions home, hold + drag left / right = Google / Organic Maps
        MapsTile(122, 194, 262, 176) { open(it) }

        // Balatro
        val fxFan = rememberFx()
        Tile(6, 374, 186, 150, C.Purple, onClick = { open(Config.BALATRO) }, onLongClick = { fxFan.play(1100) { open(Config.BALATRO) } }) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(bottom = 30.u())
                    .rotate(-28f).width(108.u()).height(14.u()).background(C.Orange),
            )
            Abs(l = 8, t = 0) { Txt("BALATRO", FAnton, 46, C.Paper, 0f, 1.1f) }
            Abs(r = 8, t = 4) { Txt("♠", FArchivo, 20, C.Orange) }
            Abs(l = 10, t = 54) { Txt("ゲーム · 01", FPixel, 13, C.Orange) }
            Abs(l = 10, t = 76) { Txt("ONE MORE HAND", FMono, 8, C.Paper, 0.12f) }
            Abs(l = 8, b = 6) { Txt("PLAY", FArchivo, 18, C.Paper, 0.04f) }
            FanFx(fxFan.v)
        }

        // Chess
        val fxKnight = rememberFx()
        Tile(196, 374, 188, 150, C.Ink, border = 2, borderColor = C.Paper, onClick = { open(Config.CHESS) }, onLongClick = { fxKnight.play(1000) { open(Config.CHESS) } }) {
            Abs(l = 8, t = 0) { Txt("CHESS", FAnton, 58, C.Paper, 0f, 1.1f) }
            Abs(r = 8, t = 6) { Txt("♞", FArchivo, 24, C.Lime) }
            Abs(l = 10, t = 70) { Txt("チェス · 02", FPixel, 13, C.Lime) }
            Abs(l = 10, t = 92) { Txt("64 SQUARES · ↓ CLOCK", FMono, 8, C.Grey, 0.12f) }
            Abs(l = 8, b = 8) { Stripes(110, 10, C.Ink, C.Paper, 4) }
            KnightFx(fxKnight.v)
            // swipe down: the clock, for playing on a real board
            Flick(up = false) { openOrStore(ctx, Config.CHESS_CLOCK) }
        }

        // Gremlin: hold and drag left for Claude, right for ChatGPT
        // swipe-up thinking: doom up top (small, grey), inspiration below (big, loud)
        DoomStrip(6, 528, 262, 72, go)
        InspireTile(6, 604, 262, 156, go)
        Gremlin(272, 528, 112, 232)

        // All apps
        // Doomscroll: black and white, bars fill toward today's limits (all apps: swipe up)


        Tile(6, 764, 186, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("◀  HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 12, t = 20) { Txt("02 / 02", FMono, 9, C.Ink) }
        }
        // rides: Uber + Cabify behind a weekly cap
        val rev = Ledger.revision.intValue
        val cap = remember(rev) { Ledger.limit(ctx) }
        val spent = remember(rev) { Ledger.ridesThisWeek(ctx) }
        Tile(196, 764, 188, 58, C.Cyan, onClick = { go(Screen.Rides) }) {
            Abs(l = 10, t = 2) { Txt("RIDES", FAnton, 34, C.Ink, 0f, 1.1f) }
            Abs(r = 10, t = 8) { Txt("[ 乗車 ]", FPixel, 11, C.Ink) }
            Abs(r = 10, b = 7) { Txt(if (cap == 0L) "UBER · CABIFY" else if (spent >= cap) "CAP HIT" else "€${money(cap - spent)} LEFT", FMono, 8, C.Ink, 0.1f) }
            if (cap > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.u()).background(C.Ink.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth((spent.toFloat() / cap).coerceIn(0f, 1f)).height(4.u()).background(ink()))
            }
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
    val compact = LocalCompact.current
    val pane = LocalPaneHeight.current
    val fieldY = if (compact) 52 else 144
    val footerY = if (compact) pane - 64 else 764
    val kbUnits = keyboardUnits()
    val keyboardUp = kbUnits > 40f
    LaunchedEffect(list.isScrollInProgress) { if (list.isScrollInProgress && keyboardUp) kb?.hide() }
    val listH = if (compact) footerY - fieldY - 54 else if (keyboardUp) (844f - 194f - kbUnits - 8f).toInt().coerceAtLeast(120) else 566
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
        if (compact) Tile(6, 4, 378, 44, C.Orange, onClick = { showHidden = !showHidden }) {
            Abs(l = 8, t = 1) { Txt(if (showHidden) "HIDDEN" else "DRAWER", FAnton, 32, C.Ink, 0f, 1.1f) }
            Abs(r = 10, t = 16) { Txt(if (showHidden) "TAP = BACK TO APPS · ${apps.size}" else "TAP = HIDDEN · ${apps.size} APPS", FMono, 8, C.Ink, 0.1f) }
        } else Tile(6, 40, 378, 100, if (showHidden) C.Grey else C.Orange, onClick = { showHidden = !showHidden }) {
            Abs(l = 8, t = 2) { DecodeTxt("DRAWER", FAnton, 68, C.Ink, -0.01f, 1.0f) }
            Abs(r = 50, t = 8) { Txt("[ 全部 ]", FPixel, 13, C.Ink) }
            Abs(r = 50, t = 30) { Txt("${apps.size} APPS", FMono, 9, C.Ink, 0.1f) }
            Abs(r = 50, t = 44) { Txt(if (showHidden) "HIDDEN · TAP TO LEAVE" else "NOT ON HOME", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 50, t = 58) { Txt("${hiddenNow.size} HIDDEN · TAP", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 6, t = 8) { Stripes(30, 84, C.Orange, C.Ink, 4) }
        }

        Tile(6, fieldY, 378, 46, C.Paper) {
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

        Tile(6, fieldY + 50, 378, listH, C.Paper) {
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
            if (q.isBlank() && listH >= 320) {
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

        if (!keyboardUp) Tile(6, footerY, 378, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("▼  BACK · HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 18) { Txt("ホーム", FPixel, 14, C.Ink) }
        }

        // hold an app: uninstall / app info
        menu?.let { m ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).pointerInput(m) { detectTapGestures { menu = null } })
            Tile(6, footerY - 224, 378, 90, C.Paper) {
                Abs(l = 12, t = 8) { Txt(m.label.uppercase().take(24), FAnton, 40, C.Ink, 0f, 1.1f) }
                Abs(l = 12, b = 8) { Txt(m.pkg.take(44), FMono, 8, C.Dim, 0.06f) }
            }
            Tile(6, footerY - 130, 378, 60, C.Orange, onClick = { Hidden.toggle(ctx, m.pkg); menu = null }) {
                Abs(l = 10, t = 4) { Txt(if (m.pkg in hiddenNow) "UNHIDE" else "HIDE", FAnton, 40, C.Ink, 0f, 1.1f) }
                Abs(r = 10, t = 14) { Txt(if (m.pkg in hiddenNow) "BACK IN THE DRAWER" else "OUT OF THE DRAWER AND SEARCH", FMono, 8, C.Ink, 0.08f) }
            }
            Tile(6, footerY - 66, 186, 62, C.Red, onClick = {
                menu = null
                ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + m.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) {
                Abs(l = 10, t = 2) { Txt("UNINSTALL", FAnton, 32, C.Ink, 0f, 1.1f) }
                Abs(l = 10, b = 4) { Txt("削除", FPixel, 10, C.Ink) }
            }
            Tile(196, footerY - 66, 188, 62, C.Cyan, onClick = {
                menu = null
                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + m.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) {
                Abs(l = 10, t = 2) { Txt("APP INFO", FAnton, 32, C.Ink, 0f, 1.1f) }
                Abs(l = 10, b = 4) { Txt("情報", FPixel, 10, C.Ink) }
            }
            Tile(6, footerY, 378, 58, C.Paper, onClick = { menu = null }) {
                Abs(l = 14, t = 14) { Txt("✕  CANCEL", FArchivo, 20, C.Ink, 0.04f) }
            }
        }
    }
}

@Composable
private fun AppRow(rank: Int, name: String, minutes: Int, frac: Float, limit: Int?, onClick: () -> Unit) {
    val over = limit != null && minutes >= limit
    Box(
        Modifier.fillMaxWidth().height(44.u()).pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) },
    ) {
        Row(Modifier.fillMaxSize().padding(bottom = 6.u()), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(34.u())) { Txt("%02d".format(rank), FAnton, 18, if (rank <= 3) C.Ink else C.Dim, 0f, 1.1f) }
            // long names stop before the time instead of running under it
            Box(Modifier.weight(1f).clipToBounds()) { Txt(name, FArchivo, 17, C.Ink, 0.02f) }
            if (over) {
                Box(Modifier.padding(start = 6.u()).background(C.Red).padding(horizontal = 5.u(), vertical = 2.u())) { Txt("LIMIT", FMono, 8, Color.Black, 0.08f) }
            }
            Box(Modifier.width(62.u()), contentAlignment = Alignment.CenterEnd) { Txt(hm(minutes), FMono, 12, if (over) C.Red else C.Ink) }
        }
        // the bar: how this app compares to the top one
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.u()).background(ink().copy(alpha = 0.12f)))
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth(frac.coerceIn(0.02f, 1f)).height(4.u())
                .background(if (over) C.Red else ink()),
        )
    }
}

@Composable
fun IndexScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    var q by remember { mutableStateOf("") }
    var week by remember { mutableStateOf(false) }
    val apps by produceState(emptyList<AppInfo>()) { value = withContext(Dispatchers.IO) { Apps.list(ctx) } }
    val owner = LocalLifecycleOwner.current
    val usage by produceState(emptyMap<String, Int>(), owner, week) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = if (Usage.granted(ctx)) withContext(Dispatchers.IO) { if (week) Usage.weekMinutes(ctx) else Usage.todayMinutes(ctx) } else emptyMap()
                delay(30_000)
            }
        }
    }
    val mins = { a: AppInfo -> if (a.pkg == ctx.packageName) 0 else usage[a.pkg] ?: 0 }
    // only apps you actually used; typing a name finds the others too
    val shown = apps
        .filter { if (q.isBlank()) mins(it) > 0 else it.label.contains(q, ignoreCase = true) }
        .sortedByDescending { mins(it) }
    val total = apps.sumOf { mins(it) }
    val top = (shown.maxOfOrNull { mins(it) } ?: 0).coerceAtLeast(1)
    val used = apps.count { mins(it) > 0 }
    val granted = Usage.granted(ctx)

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Lime) {
            Abs(l = 8, t = 2) { DecodeTxt("INDEX", FAnton, 80, C.Ink, -0.01f, 1.0f) }
            Abs(r = 44, t = 8) { Txt("[ 索引 ]", FPixel, 13, C.Ink) }
            Abs(l = 10, b = 6) { Txt("$used APPS USED · ${if (week) "LAST 7 DAYS" else "TODAY"} · TAP = OPEN", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 6, t = 8) { Stripes(30, 84, C.Lime, C.Ink, 4) }
        }

        Tile(6, 144, 242, 46, C.Paper) {
            BasicTextField(
                value = q,
                onValueChange = { q = it },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FArchivo, fontSize = (20 * LocalU.current).sp, color = ink()),
                cursorBrush = SolidColor(ink()),
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.u()),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (q.isEmpty()) Txt("[ FIND ]", FArchivo, 20, C.Grey, 0.06f)
                        inner()
                    }
                },
            )
        }
        // today / the last seven days
        Tile(252, 144, 64, 46, if (!week) C.Ink else C.Paper, border = if (!week) 2 else 0, borderColor = C.Lime, onClick = { week = false }) {
            Box(Modifier.align(Alignment.Center)) { Txt("DAY", FAnton, 22, if (!week) C.Lime else C.Ink, 0f, 1.1f) }
        }
        Tile(320, 144, 64, 46, if (week) C.Ink else C.Paper, border = if (week) 2 else 0, borderColor = C.Lime, onClick = { week = true }) {
            Box(Modifier.align(Alignment.Center)) { Txt("WEEK", FAnton, 22, if (week) C.Lime else C.Ink, 0f, 1.1f) }
        }

        Tile(6, 194, 378, 496, C.Paper) {
            when {
                !granted -> Box(
                    Modifier.fillMaxSize().padding(14.u())
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = {
                                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            })
                        },
                ) {
                    Txt("TAP TO ALLOW USAGE ACCESS", FArchivo, 16, C.Red, 0.02f)
                }
                shown.isEmpty() -> {
                    Abs(l = 14, t = 14) { Txt(if (q.isBlank()) "NOTHING USED YET" else "NO APP CALLED THAT", FAnton, 40, C.Ink, 0f, 1.1f) }
                    Abs(l = 14, t = 70) { Txt(if (q.isBlank()) "APPS SHOW UP HERE ONCE THEY HAVE MINUTES" else "TRY PART OF THE NAME", FMono, 9, C.Dim, 0.06f) }
                }
                else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 6.u())) {
                    itemsIndexed(shown, key = { _, a -> a.pkg }) { i, a ->
                        val m = mins(a)
                        AppRow(
                            rank = i + 1,
                            name = a.label.uppercase(),
                            minutes = m,
                            frac = m.toFloat() / top,
                            // limits are per day: only shown on the day view
                            limit = if (week) null else Doom.appFor(ctx, a.pkg)?.let { d -> Doom.limit(ctx, d).takeIf { it > 0 } } ?: Config.LIMITS_MIN[a.pkg],
                            onClick = { Apps.launchPkg(ctx, a.pkg) },
                        )
                    }
                }
            }
        }

        Tile(6, 694, 186, 66, C.Purple) {
            Abs(l = 10, t = 6) { Txt(if (week) "7 DAY TOTAL" else "TODAY TOTAL", FMono, 9, C.Paper, 0.12f) }
            Abs(l = 8, t = 18) { Txt(hours(total), FAnton, 40, C.Paper, 0f, 1.1f) }
        }
        Tile(196, 694, 188, 66, C.Orange) {
            if (week) {
                Abs(l = 10, t = 6) { Txt("A DAY, ON AVERAGE", FMono, 9, C.Ink, 0.12f) }
                Abs(l = 8, t = 18) { Txt(hours(total / 7), FAnton, 40, C.Ink, 0f, 1.1f) }
            } else {
                Abs(l = 10, t = 8) { Txt("RED = OVER LIMIT", FArchivo, 16, C.Ink, 0.03f) }
                Abs(l = 10, t = 34) { Txt("THE NUMBERS DO THE NUDGING.", FMono, 8, C.Ink, 0.1f) }
            }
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

        // how much of today is left: one glance
        val (toMidnight, dayGone) = untilMidnight(tickNow)
        Tile(6, 680, 378, 76, C.Magenta) {
            Abs(l = 10, t = 6) { Txt("TILL MIDNIGHT", FMono, 8, C.Ink, 0.14f) }
            Abs(l = 8, t = 17) { Txt(hoursMinutes(toMidnight), FAnton, 27, C.Ink, 0f, 1.1f) }
            Abs(r = 10, t = 6) { Txt("今日", FPixel, 13, C.Ink) }
            // 24 cells, one per hour: gone = filled, now = part filled, left = outlined
            Row(Modifier.align(Alignment.BottomStart).padding(start = 10.u(), end = 10.u(), bottom = 9.u()).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.u())) {
                val hourNow = dayGone * 24
                repeat(24) { i ->
                    Box(Modifier.weight(1f).height(16.u()).border(1.u(), ink())) {
                        val f = (hourNow - i).coerceIn(0f, 1f)
                        if (f > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(f).background(ink().copy(alpha = if (f >= 1f) 0.45f else 1f)))
                    }
                }
            }
        }

        Tile(6, 760, 378, 62, C.Paper, onClick = {
            if (active) Focus.stop(ctx) else Focus.start(ctx, Config.FOCUS_MINUTES)
        }) {
            Abs(l = 14, t = 18) { Txt(if (active) "END EARLY" else "START · ${Config.FOCUS_MINUTES} MIN", FArchivo, 22, C.Ink, 0.06f) }
            Abs(r = 14, t = 22) { Txt(if (active) "終了" else "開始", FPixel, 16, C.Ink) }
        }
    }
}


/** A swipe on a tile, one direction only: the other way still reaches the screen's own gesture. */
@Composable
private fun Flick(up: Boolean, onFlick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val act by androidx.compose.runtime.rememberUpdatedState(onFlick)
    Box(Modifier.fillMaxSize().pointerInput(up) {
        val min = 40.dp.toPx()
        val sign = if (up) -1f else 1f
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = awaitVerticalTouchSlopOrCancellation(down.id) { c, over -> if (over * sign > 0) c.consume() } ?: return@awaitEachGesture
            var dy = start.position.y - down.position.y
            val ok = verticalDrag(start.id) { c -> c.consume(); dy = c.position.y - down.position.y }
            if (ok && dy * sign > min) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                act()
            }
        }
    })
}
