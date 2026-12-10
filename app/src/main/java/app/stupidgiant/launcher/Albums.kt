package app.stupidgiant.launcher

import androidx.compose.animation.core.spring
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val CaseBody = Color(0xFF1B1B1B)

/** Plain text with ellipsis, no night remapping (the wall is always dark). */
@Composable
private fun T(
    text: String, font: FontFamily, size: Int, color: Color,
    spacing: Float = 0f, lines: Int = 1, lh: Float = 1.15f, modifier: Modifier = Modifier,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            fontFamily = font, fontSize = size.us(), color = color,
            letterSpacing = spacing.em, lineHeight = size.us() * lh,
        ),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

private val placeholderColors = listOf(C.Lime, C.Red, C.Cyan, C.Magenta, C.Orange, C.Purple, C.Paper, C.Grey)

/** The cover art, from disk; until it arrives, a flat colour with the title. */
@Composable
private fun Cover(album: Album, modifier: Modifier, titleSize: Int) {
    val ctx = LocalContext.current
    val tick by Spotify.coverTick.collectAsState()
    val img by produceState(Covers.cached(album.id), album.id, tick) {
        if (value == null) value = withContext(Dispatchers.IO) { Covers.load(ctx, album.id) }
    }
    val bmp = img
    if (bmp != null) {
        Image(bmp, album.name, modifier, contentScale = ContentScale.Crop)
    } else {
        val bg = placeholderColors[abs(album.id.hashCode()) % placeholderColors.size]
        val ink = if (bg == C.Purple || bg == C.Red) C.Paper else C.Ink
        Box(modifier.background(bg).padding(5.u())) {
            T(album.name.uppercase(), FAnton, titleSize, ink, lines = 3, lh = 1f, modifier = Modifier.align(Alignment.BottomStart))
        }
    }
}

/**
 * A CD jewel case, face on: hinge strip on the left, cover, a sliver of plastic shine and a
 * thin edge underneath for a little depth.
 */
@Composable
fun CdCase(
    album: Album?, modifier: Modifier = Modifier, selected: Boolean = false, titleSize: Int = 13,
    offline: Boolean = false,
) {
    Box(modifier.aspectRatio(1f)) {
        // edge + drop shadow
        Box(Modifier.matchParentSize().offset(4.u(), 5.u()).background(Color(0x99000000), RoundedCornerShape(3.u())))
        Box(Modifier.matchParentSize().offset(2.u(), 2.u()).background(Color(0xFF2C2C2C), RoundedCornerShape(3.u())))
        BoxWithConstraints(
            Modifier.matchParentSize()
                .clip(RoundedCornerShape(3.u()))
                .background(CaseBody)
                .border(if (selected) 2.u() else 1.dp, if (selected) C.Lime else Color(0x33FFFFFF), RoundedCornerShape(3.u())),
        ) {
            val w = maxWidth
            // hinge
            Canvas(Modifier.fillMaxHeight().width(w * 0.09f)) {
                var y = 0f
                val step = 2.dp.toPx()
                var dark = false
                while (y < size.height) {
                    drawRect(if (dark) Color(0xFF151515) else Color(0xFF2A2A2A), Offset(0f, y), Size(size.width, step))
                    y += step
                    dark = !dark
                }
                drawRect(Color(0x2EFFFFFF), Offset(size.width - 1.dp.toPx(), 0f), Size(1.dp.toPx(), size.height))
            }
            if (album != null) {
                Cover(
                    album,
                    Modifier.padding(start = w * 0.11f, end = w * 0.03f, top = w * 0.03f, bottom = w * 0.03f).fillMaxSize(),
                    titleSize,
                )
                if (offline) {
                    NoSignalSticker(
                        w * 0.34f,
                        Modifier.align(Alignment.BottomEnd).padding(end = w * 0.06f, bottom = w * 0.06f),
                    )
                }
            }
            // shine
            Canvas(Modifier.matchParentSize()) {
                val p = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(size.width * 0.62f, 0f)
                    lineTo(0f, size.height * 0.9f)
                    close()
                }
                drawPath(p, Brush.linearGradient(listOf(Color(0x40FFFFFF), Color(0x0AFFFFFF)), Offset.Zero, Offset(size.width * 0.35f, size.height * 0.45f)))
            }
        }
    }
}


/**
 * The "plays offline" sticker, in the spirit of the old advisory labels on CD covers:
 * NO SIGNAL / big black REQUIRED band / PLAYS OFFLINE. Sized from the case, so it reads the
 * same on a small grid CD and a big shelf one.
 */
@Composable
private fun NoSignalSticker(width: Dp, modifier: Modifier = Modifier) {
    val d = LocalDensity.current
    fun sp(f: Float) = with(d) { (width * f).toSp() }
    val line = Modifier.fillMaxWidth()
    Column(
        modifier.width(width).background(Color.White).border(width * 0.035f, Color.Black),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BasicText(
            "NO SIGNAL", line.padding(top = width * 0.03f),
            style = TextStyle(
                fontFamily = FArchivo, fontSize = sp(0.15f), lineHeight = sp(0.17f), color = Color.Black,
                textAlign = TextAlign.Center, letterSpacing = 0.04.em,
            ),
            maxLines = 1,
        )
        Box(line.background(Color.Black).padding(vertical = width * 0.02f), contentAlignment = Alignment.Center) {
            BasicText(
                "REQUIRED",
                style = TextStyle(fontFamily = FAnton, fontSize = sp(0.23f), lineHeight = sp(0.25f), color = Color.White, letterSpacing = 0.02.em),
                maxLines = 1,
            )
        }
        BasicText(
            "PLAYS OFFLINE", line.padding(bottom = width * 0.03f),
            style = TextStyle(
                fontFamily = FMono, fontSize = sp(0.095f), lineHeight = sp(0.12f), color = Color.Black,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
        )
    }
}

private const val OFFLINE = "__offline"

private data class Stack(val artist: String, val artistId: String, val albums: List<Album>, val fav: Album)

@Composable
fun AlbumsScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val raw by Spotify.albums.collectAsState()
    // the same record under two Spotify IDs (re-release, region, deluxe that kept the name) shows once
    val all = remember(raw) { raw.distinctBy { it.artistId + "|" + albumKey(it.name) } }
    val status by Spotify.status.collectAsState()
    val signedIn by Spotify.signedIn.collectAsState()
    val now by Spotify.now.collectAsState()
    val favTick by Spotify.favTick.collectAsState()
    val marked by Spotify.offline.collectAsState()
    val bag by Spotify.bag.collectAsState()
    val bagStatus by Spotify.bagStatus.collectAsState()
    // offline = what you marked by hand + everything in the bag (that playlist is downloaded in Spotify)
    val bagIds = remember(bag) { bag.map { it.id }.toSet() }
    val offline = remember(marked, bagIds) { marked + bagIds }
    var configured by remember { mutableStateOf(Spotify.configured(app)) }
    var filter by remember { mutableStateOf<String?>(null) }
    var shelf by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Album?>(null) }
    // no signal: the wall says so, shows what can still play, and greys out the rest
    val online by produceState(Signal.online(app)) {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: android.net.Network, caps: android.net.NetworkCapabilities) { value = Signal.online(app) }
            override fun onLost(n: android.net.Network) { value = Signal.online(app) }
            override fun onAvailable(n: android.net.Network) { value = Signal.online(app) }
        }
        try { cm?.registerDefaultNetworkCallback(cb) } catch (_: Exception) {}
        awaitDispose { try { cm?.unregisterNetworkCallback(cb) } catch (_: Exception) {} }
    }
    var autoOffline by remember { mutableStateOf(false) }
    LaunchedEffect(online) {
        if (!online && filter == null) { filter = OFFLINE; autoOffline = true }
        if (online && autoOffline) { if (filter == OFFLINE) filter = null; autoOffline = false }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { Spotify.init(app) }
        if (Spotify.signedIn.value && !Spotify.syncedThisLaunch) Spotify.sync(app)
    }
    // keep the now-playing bar honest while the wall is on screen
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, signedIn) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                Spotify.refreshNow(app)
                // the phone's own Spotify is cheap to ask, so follow it closely; the web API less often
                delay(if (SpotifyMedia.controller(app) != null) 2_000 else 10_000)
            }
        }
    }

    fun play(a: Album) { scope.launch { Spotify.play(app, a) } }

    val byArtist = remember(all) { all.groupBy { it.artistId } }
    val stacks = remember(all, favTick) {
        byArtist.values.filter { it.size >= 2 }
            .map { Stack(it[0].artist, it[0].artistId, it, Spotify.favourite(app, it[0].artistId, it) ?: it[0]) }
            .sortedBy { it.artist.lowercase() }
    }
    val artists = remember(all) { byArtist.values.map { it[0].artist to it[0].artistId }.sortedBy { it.first.lowercase() } }
    val shown = remember(all, filter, offline) {
        when (filter) {
            // by artist, then their albums oldest first: what the letter rail jumps through
            null -> all.sortedWith(compareBy<Album>({ sortName(it.artist) }, { it.year }))
            OFFLINE -> all.filter { it.id in offline }.sortedBy { it.name.lowercase() }
            else -> (byArtist[filter] ?: emptyList()).sortedBy { it.year }
        }
    }

    BackHandler(enabled = shelf != null && menu == null) { shelf = null }
    BackHandler(enabled = menu != null) { menu = null }

    val grid = rememberLazyGridState()
    Box(Modifier.fillMaxSize().background(C.Ink)) {
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(6),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.u(), end = 18.u(), top = 52.u(), bottom = 130.u()),
            horizontalArrangement = Arrangement.spacedBy(12.u()),
            verticalArrangement = Arrangement.spacedBy(18.u()),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Header(
                    all.size, if (online) status else "NO SIGNAL · ${offline.size} READY TO PLAY",
                    onSync = { if (signedIn) scope.launch { Spotify.sync(app) } },
                    onSetup = { editing = true },
                )
            }

            if (!configured || !signedIn || editing) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Connect(
                        needsSetup = !configured || editing,
                        canCancel = editing && configured,
                        onSaved = { id, pl, bg ->
                            // a new Client ID means the old login belongs to another app: sign in again
                            if (id.trim() != Spotify.clientId(app)) Spotify.signOut(app)
                            Spotify.saveSetup(app, id, pl, bg)
                            configured = Spotify.configured(app)
                            editing = false
                            if (Spotify.signedIn.value) scope.launch { Spotify.sync(app) }
                        },
                        onEdit = { editing = true },
                        onCancel = { editing = false },
                        onConnect = { Spotify.login(ctx) },
                    )
                }
            }

            // the wallet is always there once Spotify is set up; when empty it says why
            if (configured && signedIn) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Bag(bag, bagStatus, now?.albumId, offline, onPlay = { play(it) }, onHold = { menu = it })
                }
            }

            if (stacks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Label("ARTISTS", "TAP = FAVOURITE · SWIPE = ALL") }
                items(stacks, key = { "s" + it.artistId }, span = { GridItemSpan(3) }) { s ->
                    StackTile(s, s.fav.id in offline, dim = !online && s.albums.none { it.id in offline }, onPlay = { play(s.fav) }, onOpen = { shelf = s.artistId })
                }
            }

            if (all.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF333333)))
                        Box(Modifier.height(10.u()))
                        Label(
                            "ALL ALBUMS",
                            when (filter) { null -> "A—Z BY ARTIST · HOLD THE LETTERS ▶"; OFFLINE -> "${shown.size} PLAY WITH NO SIGNAL"; else -> "BY YEAR" },
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Chips(artists, filter) { filter = it }
                }
                if (filter == OFFLINE && shown.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        T(
                            "Nothing marked yet. Download an album in Spotify, then hold its CD here → MARK OFFLINE.",
                            FArchivo, 12, C.Grey, lines = 3,
                        )
                    }
                }
                items(shown, key = { "a" + it.id }, span = { GridItemSpan(2) }) { a ->
                    AlbumCell(a, now?.albumId == a.id, a.id in offline, dim = !online && a.id !in offline, onPlay = { play(a) }, onHold = { menu = a })
                }
            }
        }

        // letter rail: hold and slide to jump to an artist
        if (filter == null && shelf == null && menu == null && shown.size > 12) {
            // where ALL ALBUMS starts in the grid: header, setup, wallet, artists, label, chips
            val base = 1 +
                (if (!configured || !signedIn || editing) 1 else 0) +
                (if (configured && signedIn) 1 else 0) +
                (if (stacks.isNotEmpty()) 1 + stacks.size else 0) + 2
            val firstAt = remember(shown) {
                val m = LinkedHashMap<Char, Int>()
                shown.forEachIndexed { i, a -> m.getOrPut(letter(a.artist)) { i } }
                m
            }
            LetterRail(
                firstAt.keys.toList(),
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = 70.u(), bottom = 150.u()),
                label = { ch -> firstAt[ch]?.let { shown.getOrNull(it)?.artist } ?: "" },
            ) { ch -> firstAt[ch]?.let { scope.launch { grid.scrollToItem(base + it) } } }
        }

        val open = shelf
        if (open != null) {
            val theirs = (byArtist[open] ?: emptyList()).sortedBy { it.year }
            val fav = stacks.firstOrNull { it.artistId == open }?.fav
            Shelf(
                theirs, fav?.id, now?.albumId, offline,
                onPlay = { play(it) },
                onHold = { menu = it },
                onClose = { shelf = null },
            )
        }

        val held = menu
        if (held != null) {
            val theirs = byArtist[held.artistId] ?: emptyList()
            HoldMenu(
                held,
                isFav = stacks.firstOrNull { it.artistId == held.artistId }?.fav?.id == held.id,
                canFav = theirs.size >= 2,
                isOffline = held.id in offline,
                inBag = held.id in bagIds,
                onPlay = { play(held); menu = null },
                onOpen = { Spotify.openInSpotify(ctx, held.id); menu = null },
                onFav = { Spotify.setFavourite(app, held); menu = null },
                onOffline = { Spotify.toggleOffline(app, held); menu = null },
                onClose = { menu = null },
            )
        }

        NowBar(
            now,
            Modifier.align(Alignment.BottomCenter).padding(start = 12.u(), end = 12.u(), bottom = 24.u()),
            onToggle = { scope.launch { Spotify.toggle(app) } },
            onOpen = { Apps.launch(ctx, Config.SPOTIFY) },
        )
    }
}

@Composable
private fun Header(count: Int, status: String, onSync: () -> Unit, onSetup: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            T("COLLECTION", FAnton, 54, C.Paper, -0.01f, lh = 1f, modifier = Modifier.weight(1f))
            Column(
                // tap: sync again · hold: Spotify setup (Client ID, playlist)
                Modifier.pointerInput(Unit) { detectTapGestures(onTap = { onSync() }, onLongPress = { onSetup() }) }
                    .padding(start = 8.u(), bottom = 6.u()),
                horizontalAlignment = Alignment.End,
            ) {
                T("SG—CD · ↻", FMono, 11, C.Lime)
                T("$count ALBUMS", FMono, 11, C.Lime)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.u()).background(C.Paper))
        if (status.isNotEmpty()) {
            Box(Modifier.height(8.u()))
            T(status, FMono, 10, if (status == "SYNCING") C.Lime else C.Orange, 0.08f)
        }
    }
}

@Composable
private fun Label(left: String, right: String) {
    Row(Modifier.fillMaxWidth()) {
        T(left, FMono, 11, C.Grey, 0.06f, modifier = Modifier.weight(1f))
        T(right, FMono, 11, C.Grey, 0.06f)
    }
}

@Composable
private fun StackTile(s: Stack, favOffline: Boolean, dim: Boolean = false, onPlay: () -> Unit, onOpen: () -> Unit) {
    // one case per album, the favourite in front; the rest fan out behind it
    val behind = s.albums.filter { it.id != s.fav.id }
    val n = behind.size
    val step = if (n == 0) 0f else minOf(6f, 24f / n)
    var dx by remember { mutableStateOf(0f) }
    Column(
        Modifier
            .alpha(if (dim) 0.28f else 1f)
            .pointerInput(s.artistId) {
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = { if (abs(dx) > 40.dp.toPx()) onOpen() },
                    onHorizontalDrag = { ch, d -> ch.consume(); dx += d },
                )
            }
            .pointerInput(s.artistId) { detectTapGestures(onTap = { onPlay() }, onLongPress = { onOpen() }) },
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 24.u(), end = 24.u())) {
            for (i in n downTo 1) {
                CdCase(
                    behind[i - 1],
                    Modifier.fillMaxWidth().offset((step * i).u(), (-step * i).u()).rotate(minOf(i * 1.3f, 9f)),
                )
            }
            CdCase(s.fav, Modifier.fillMaxWidth(), titleSize = 20, offline = favOffline)
        }
        Box(Modifier.height(10.u()))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(s.artist.uppercase(), FArchivo, 14, C.Paper, 0.02f, modifier = Modifier.weight(1f))
            T("${s.albums.size} CDs", FMono, 10, C.Grey, 0.04f)
        }
    }
}

@Composable
private fun Chips(artists: List<Pair<String, String>>, filter: String?, pick: (String?) -> Unit) {
    val list = listOf<Pair<String, String?>>("ALL" to null, "⬇ OFFLINE" to OFFLINE) + artists
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.u())) {
        items(list, key = { it.second ?: "all" }) { (name, id) ->
            val on = filter == id
            Box(
                Modifier.height(44.u())
                    .background(if (on) C.Lime else Color.Transparent, RoundedCornerShape(22.u()))
                    .border(2.u(), if (on) C.Lime else C.Paper, RoundedCornerShape(22.u()))
                    .pointerInput(id) { detectTapGestures(onTap = { pick(id) }) }
                    .padding(horizontal = 16.u()),
                contentAlignment = Alignment.Center,
            ) {
                T(name.uppercase(), FMono, 12, if (on) C.Ink else C.Paper, 0.04f)
            }
        }
    }
}

@Composable
private fun AlbumCell(a: Album, playing: Boolean, offline: Boolean, dim: Boolean = false, onPlay: () -> Unit, onHold: () -> Unit) {
    Column(Modifier.alpha(if (dim) 0.28f else 1f).pointerInput(a.id) { detectTapGestures(onTap = { onPlay() }, onLongPress = { onHold() }) }) {
        CdCase(a, Modifier.fillMaxWidth(), selected = playing, offline = offline)
        Box(Modifier.height(8.u()))
        T(a.name, FArchivo, 11, C.Paper, lines = 2)
        T("${a.artist} · ${a.year}", FMono, 9, C.Grey)
    }
}

@Composable
private fun Shelf(
    albums: List<Album>, favId: String?, playingId: String?, offline: Set<String>,
    onPlay: (Album) -> Unit, onHold: (Album) -> Unit, onClose: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color(0xF00E0E0E))
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
    ) {
        Column(Modifier.align(Alignment.BottomStart).padding(bottom = 130.u())) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.u()), verticalAlignment = Alignment.Bottom) {
                T((albums.firstOrNull()?.artist ?: "").uppercase(), FAnton, 48, C.Lime, lines = 2, lh = 0.95f, modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(44.u()).border(2.u(), C.Paper, CircleShape)
                        .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
                    contentAlignment = Alignment.Center,
                ) { T("✕", FArchivo, 16, C.Paper) }
            }
            Box(Modifier.height(6.u()))
            T("TAP = PLAY · HOLD = MORE", FMono, 10, C.Grey, 0.06f, modifier = Modifier.padding(horizontal = 18.u()))
            Box(Modifier.height(14.u()))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.u()),
                horizontalArrangement = Arrangement.spacedBy(16.u()),
            ) {
                items(albums, key = { it.id }) { a ->
                    Column(
                        Modifier.width(150.u())
                            .pointerInput(a.id) { detectTapGestures(onTap = { onPlay(a) }, onLongPress = { onHold(a) }) },
                    ) {
                        CdCase(a, Modifier.fillMaxWidth(), selected = a.id == playingId, titleSize = 18, offline = a.id in offline)
                        Box(Modifier.height(10.u()))
                        T(a.name, FArchivo, 12, C.Paper, lines = 2)
                        T(if (a.id == favId) "${a.year} · ★ FAVOURITE" else a.year, FMono, 10, if (a.id == favId) C.Lime else C.Grey)
                    }
                }
            }
        }
    }
}

@Composable
private fun Disc(spinning: Boolean, art: ImageBitmap?, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "disc")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "spin")
    Canvas(modifier.rotate(if (spinning) angle else 0f)) {
        val r = size.minDimension / 2
        val c = center
        if (art != null) {
            // the cover printed on the disc, like a picture CD
            val clip = androidx.compose.ui.graphics.Path().apply {
                addOval(androidx.compose.ui.geometry.Rect(c, r))
            }
            clipPath(clip) {
                drawImage(
                    art,
                    dstOffset = androidx.compose.ui.unit.IntOffset((c.x - r).toInt(), (c.y - r).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize((r * 2).toInt(), (r * 2).toInt()),
                )
            }
            // a faint rainbow sheen over the print, so it still reads as a disc
            drawCircle(
                Brush.sweepGradient(
                    listOf(Color(0x00FFFFFF), Color(0x33FFFFFF), Color(0x00FFFFFF), Color(0x26B0E0FF), Color(0x00FFFFFF)),
                ),
                r,
            )
            drawCircle(Color(0x33000000), r, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.04f))
        } else {
            drawCircle(
                Brush.sweepGradient(
                    listOf(Color(0xFFE8E8E8), Color(0xFFA7ADB3), Color(0xFFEEEEFF), Color(0xFF9AA0A6), Color(0xFFE8E8E8)),
                ),
                r,
            )
        }
        // clear hub, then the hole
        drawCircle(Color(0xCCD9D9D9), r * 0.2f)
        drawCircle(C.Ink, r * 0.09f)
    }
}

@Composable
private fun NowBar(now: NowPlaying?, modifier: Modifier, onToggle: () -> Unit, onOpen: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(72.u())
            .background(C.Paper, RoundedCornerShape(14.u()))
            .pointerInput(Unit) { detectTapGestures(onTap = { onOpen() }) }
            .padding(horizontal = 14.u()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ctx = LocalContext.current
        val tick by Spotify.coverTick.collectAsState()
        val id = now?.albumId
        val own by produceState(id?.let { Covers.cached(it) }, id, tick) {
            value = if (id == null) null else Covers.cached(id) ?: withContext(Dispatchers.IO) { Covers.load(ctx, id) }
        }
        Disc(now?.playing == true, own ?: now?.art, Modifier.size(52.u()))
        Box(Modifier.width(12.u()))
        Column(Modifier.weight(1f)) {
            T(
                when {
                    now == null -> "NOTHING PLAYING"
                    now.playing -> "NOW PLAYING"
                    else -> "PAUSED"
                },
                FMono, 10, C.Dim,
            )
            T(now?.title ?: "Pick a CD", FArchivo, 15, C.Ink)
            if (now != null) T(now.artist, FArchivo, 12, Color(0xFF444444))
        }
        if (now != null) {
            Box(
                Modifier.size(44.u()).background(C.Ink, CircleShape)
                    .pointerInput(Unit) { detectTapGestures(onTap = { onToggle() }) },
                contentAlignment = Alignment.Center,
            ) {
                T(if (now.playing) "❚❚" else "▶", FArchivo, 14, C.Lime)
            }
        }
    }
}

/** First run: paste the Client ID and the playlist link, then sign in. */
@Composable
private fun Connect(
    needsSetup: Boolean, canCancel: Boolean,
    onSaved: (String, String, String) -> Unit, onEdit: () -> Unit, onCancel: () -> Unit, onConnect: () -> Unit,
) {
    val ctx = LocalContext.current
    var id by remember { mutableStateOf(Spotify.clientId(ctx)) }
    var pl by remember { mutableStateOf(Spotify.playlist(ctx)) }
    var bg by remember { mutableStateOf(Spotify.bagPlaylist(ctx)) }
    Column(Modifier.fillMaxWidth().background(C.Panel).padding(14.u())) {
        if (needsSetup) {
            T("SPOTIFY SETUP", FAnton, 30, C.Lime)
            Box(Modifier.height(6.u()))
            T("Client ID from developer.spotify.com, and the link to your albums playlist.", FArchivo, 12, C.Paper, lines = 3)
            Box(Modifier.height(12.u()))
            Field("CLIENT ID", id) { id = it }
            Box(Modifier.height(10.u()))
            Field("PLAYLIST LINK", pl) { pl = it }
            Box(Modifier.height(10.u()))
            Field("IN THE BAG PLAYLIST (OPTIONAL)", bg) { bg = it }
            Box(Modifier.height(12.u()))
            Box(
                Modifier.fillMaxWidth().height(48.u()).background(C.Lime)
                    .pointerInput(id, pl, bg) { detectTapGestures(onTap = { onSaved(id, pl, bg) }) },
                contentAlignment = Alignment.Center,
            ) { T("SAVE", FArchivo, 18, C.Ink, 0.04f) }
            if (canCancel) {
                Box(
                    Modifier.fillMaxWidth().height(44.u()).pointerInput(Unit) { detectTapGestures(onTap = { onCancel() }) },
                    contentAlignment = Alignment.Center,
                ) { T("CANCEL", FMono, 12, C.Grey, 0.08f) }
            }
        } else {
            T("CONNECT SPOTIFY", FAnton, 30, C.Lime)
            Box(Modifier.height(6.u()))
            T("Signs in in the browser once, then comes back here.", FArchivo, 12, C.Paper, lines = 2)
            Box(Modifier.height(12.u()))
            Box(
                Modifier.fillMaxWidth().height(48.u()).background(C.Lime)
                    .pointerInput(Unit) { detectTapGestures(onTap = { onConnect() }) },
                contentAlignment = Alignment.Center,
            ) { T("CONNECT", FArchivo, 18, C.Ink, 0.04f) }
            Box(
                Modifier.fillMaxWidth().height(44.u()).pointerInput(Unit) { detectTapGestures(onTap = { onEdit() }) },
                contentAlignment = Alignment.Center,
            ) { T("WRONG CLIENT ID? EDIT SETUP", FMono, 12, C.Grey, 0.08f) }
        }
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    Column {
        T(label, FMono, 10, C.Grey, 0.08f)
        Box(Modifier.height(4.u()))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(fontFamily = FMono, fontSize = 13.us(), color = C.Ink),
            cursorBrush = SolidColor(C.Ink),
            modifier = Modifier.fillMaxWidth().height(44.u()).background(C.Paper).clipToBounds().padding(horizontal = 10.u(), vertical = 12.u()),
        )
    }
}

/** Hold a CD: play, open in Spotify, make it the artist's favourite, mark it as downloaded. */
@Composable
private fun HoldMenu(
    a: Album, isFav: Boolean, canFav: Boolean, isOffline: Boolean, inBag: Boolean,
    onPlay: () -> Unit, onOpen: () -> Unit, onFav: () -> Unit, onOffline: () -> Unit, onClose: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color(0xD90E0E0E))
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(start = 12.u(), end = 12.u(), bottom = 108.u())
                .background(C.Panel)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(14.u()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CdCase(a, Modifier.width(72.u()), offline = isOffline)
                Box(Modifier.width(14.u()))
                Column(Modifier.weight(1f)) {
                    T(a.name, FArchivo, 15, C.Paper, lines = 2)
                    T("${a.artist} · ${a.year}", FMono, 10, C.Grey)
                }
            }
            Box(Modifier.height(12.u()))
            MenuRow("▶  PLAY", C.Lime, onPlay)
            MenuRow("↗  OPEN IN SPOTIFY", C.Paper, onOpen)
            if (canFav) {
                MenuRow(
                    if (isFav) "★  FAVOURITE (FRONT OF THE STACK)" else "☆  MAKE FAVOURITE",
                    if (isFav) C.Lime else C.Paper,
                    if (isFav) onClose else onFav,
                )
            }
            if (inBag) {
                // the bag playlist is downloaded in Spotify, so these are offline by definition
                MenuRow("⬇  OFFLINE · IT'S IN THE BAG", C.Lime, onClose)
            } else {
                MenuRow(if (isOffline) "⬇  MARKED OFFLINE · UNMARK" else "⬇  MARK OFFLINE (DOWNLOADED)", C.Paper, onOffline)
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, color: Color, onTap: () -> Unit) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF333333)))
        Box(
            Modifier.fillMaxWidth().height(52.u()).pointerInput(label) { detectTapGestures(onTap = { onTap() }) },
            contentAlignment = Alignment.CenterStart,
        ) { T(label, FMono, 13, color, 0.04f) }
    }
}

/**
 * IN THE BAG: the rotation playlist as a zip-up CD wallet on top of the wall: nylon body,
 * stitched edge, a zipper along the top, the discs riding in a row.
 */
@Composable
private fun Bag(
    albums: List<Album>, why: String, playingId: String?, offline: Set<String>,
    onPlay: (Album) -> Unit, onHold: (Album) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color(0xFF17171A), RoundedCornerShape(18.u())),
    ) {
        // zipper: teeth along the top edge, pull tab on the right
        Canvas(Modifier.fillMaxWidth().height(14.u())) {
            val tooth = 3.dp.toPx()
            val y = size.height * 0.5f
            drawRect(Color(0xFF0B0B0C), Offset(18.dp.toPx(), y - 3.dp.toPx()), Size(size.width - 36.dp.toPx(), 6.dp.toPx()))
            var x = 20.dp.toPx()
            var up = true
            while (x < size.width - 20.dp.toPx()) {
                drawRect(
                    Color(0xFF8C8C92),
                    Offset(x, if (up) y - 3.dp.toPx() else y),
                    Size(tooth * 0.7f, 3.dp.toPx()),
                )
                x += tooth
                up = !up
            }
            val pull = size.width - 46.dp.toPx()
            drawRoundRect(C.Lime, Offset(pull, y - 5.dp.toPx()), Size(22.dp.toPx(), 10.dp.toPx()), CornerRadius(3.dp.toPx()))
        }
        Box {
            // stitched edge
            Canvas(Modifier.matchParentSize().padding(6.u())) {
                drawRoundRect(
                    Color(0x66C6FF3D),
                    cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            Column(Modifier.padding(top = 10.u(), bottom = 16.u())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.u()), verticalAlignment = Alignment.Bottom) {
                    T("IN THE BAG", FAnton, 30, C.Lime, lh = 1f, modifier = Modifier.weight(1f))
                    T("${albums.size} CDs · ROTATION", FMono, 10, C.Grey, 0.06f)
                }
                Box(Modifier.height(12.u()))
                if (albums.isEmpty()) {
                    T(
                        why.ifEmpty { "EMPTY" }, FMono, 11, if (why == "SYNCING") C.Lime else C.Orange, 0.04f, lines = 3,
                        modifier = Modifier.padding(horizontal = 16.u()),
                    )
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.u()),
                    horizontalArrangement = Arrangement.spacedBy(14.u()),
                ) {
                    items(albums, key = { "b" + it.id }) { a ->
                        Column(
                            Modifier.width(118.u())
                                .pointerInput(a.id) { detectTapGestures(onTap = { onPlay(a) }, onLongPress = { onHold(a) }) },
                        ) {
                            CdCase(a, Modifier.fillMaxWidth(), selected = a.id == playingId, titleSize = 15, offline = a.id in offline)
                            Box(Modifier.height(8.u()))
                            T(a.name, FArchivo, 11, C.Paper, lines = 2)
                            T(a.artist, FMono, 9, C.Grey)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The bag's covers as a row of small squares, for the Spotify tiles on Home and the pinned page.
 * Draws nothing until the bag has synced at least once.
 */
@Composable
fun BagStrip(size: Int, gap: Int, max: Int = 5) {
    val ctx = LocalContext.current
    val bag by Spotify.bag.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Spotify.init(ctx.applicationContext) } }
    Row(horizontalArrangement = Arrangement.spacedBy(gap.u())) {
        for (a in bag.take(max)) {
            Box(Modifier.size(size.u()).border(1.5.dp, C.Ink)) {
                Cover(a, Modifier.fillMaxSize(), titleSize = 6)
            }
        }
    }
}

@Composable
fun bagHasCovers(): Boolean = Spotify.bag.collectAsState().value.isNotEmpty()


/** "The Strokes" files under S, like a record shop. */
private fun sortName(artist: String) = artist.trim().lowercase().removePrefix("the ").removePrefix("los ").removePrefix("las ")
private fun letter(artist: String): Char = sortName(artist).firstOrNull()?.uppercaseChar()?.let { if (it.isLetter()) it else '#' } ?: '#'
/** "Is This It (Remastered)" and "Is This It" are one CD. */
private fun albumKey(name: String) = name.lowercase()
    .replace(Regex("""\s*[(\[][^)\]]*(remaster|deluxe|edition|version|expanded|anniversary|bonus)[^)\]]*[)\]]"""), "")
    .replace(Regex("""\s+-\s+.*(remaster|deluxe|edition|version).*$"""), "")
    .trim()

/**
 * The letters down the right edge. Press anywhere on it and slide: a big letter shows where you are,
 * it ticks on each new one, and the wall jumps to that artist.
 */
@Composable
private fun LetterRail(letters: List<Char>, modifier: Modifier, label: (Char) -> String, jump: (Char) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var active by remember { mutableStateOf<Char?>(null) }
    // where the thumb is on the rail, in px; null when you're not touching it
    var fy by remember { mutableStateOf<Float?>(null) }
    var h by remember { mutableStateOf(1) }
    val n = letters.size.coerceAtLeast(1)
    fun at(y: Float): Char = letters[((y / h) * n).toInt().coerceIn(0, n - 1)]
    fun go(y: Float) {
        fy = y.coerceIn(0f, h.toFloat())
        val ch = at(y)
        if (ch != active) { active = ch; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); jump(ch) }
    }
    // springs, not timers: the card eases out of the rail and settles, and eases back in when you let go
    val shown by animateFloatAsState(
        if (active != null) 1f else 0f,
        if (active != null) spring(dampingRatio = 0.72f, stiffness = 420f) else spring(dampingRatio = 1f, stiffness = 520f),
        label = "rail",
    )
    // the card glides after your thumb instead of snapping to it
    var lastY by remember { mutableStateOf(0f) }
    fy?.let { lastY = it }
    val glideY by animateFloatAsState(lastY, spring(dampingRatio = 0.85f, stiffness = 650f), label = "railY")
    // keep the last letter on the card while it fades away
    var last by remember { mutableStateOf<Char?>(null) }
    active?.let { last = it }
    val lift = 22.u()
    val density = androidx.compose.ui.platform.LocalDensity.current
    Box(modifier.width(34.u())) {
        Column(
            Modifier.fillMaxSize()
                .onSizeChanged { h = it.height.coerceAtLeast(1) }
                .pointerInput(letters) {
                    awaitEachGesture {
                        val d = awaitFirstDown()
                        go(d.position.y)
                        do {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull() ?: break
                            if (!c.pressed) break
                            go(c.position.y); c.consume()
                        } while (true)
                        active = null
                        fy = null
                    }
                },
            verticalArrangement = Arrangement.SpaceEvenly,
            horizontalAlignment = Alignment.End,
        ) {
            letters.forEachIndexed { i, ch ->
                // the letters near your thumb swell and lean out toward it, the rest stay small and quiet
                val cy = (i + 0.5f) * h / n
                val p = fy?.let { (1f - kotlin.math.abs(it - cy) / (h / n * 3.2f)).coerceIn(0f, 1f) } ?: 0f
                val ease = p * p * (3 - 2 * p)
                val color = when {
                    ch == active -> C.Lime
                    active != null -> androidx.compose.ui.graphics.lerp(Color(0xFF5A5A5A), C.Paper, ease)
                    else -> Color(0xFF7A7A7A)
                }
                Box(
                    Modifier.padding(end = 8.u())
                        .graphicsLayer {
                            translationX = -lift.toPx() * ease
                            scaleX = 1f + 0.9f * ease
                            scaleY = 1f + 0.9f * ease
                        },
                ) { T(ch.toString(), FArchivo, 8, color) }
            }
        }
        // the letter and the artist it lands on, floating beside your thumb
        if (shown > 0.01f) {
            val ch = last
            val y = with(density) { (glideY - h / 2f).toDp() }
            Column(
                Modifier.align(Alignment.Center).offset(x = (-118).u(), y = y)
                    .graphicsLayer {
                        val k = shown.coerceIn(0f, 1.2f)
                        alpha = k.coerceIn(0f, 1f)
                        // grows out of the rail: starts small, off to the right, by your thumb
                        translationX = (1f - k) * 70.dp.toPx()
                        scaleX = 0.55f + 0.45f * k
                        scaleY = 0.55f + 0.45f * k
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                    }
                    .width(128.u())
                    .background(Color(0xEB0E0E0E), RoundedCornerShape(18.u()))
                    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(18.u()))
                    .padding(vertical = 14.u(), horizontal = 14.u()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                androidx.compose.animation.AnimatedContent(
                    ch,
                    transitionSpec = {
                        // moving down the alphabet the new letter comes up from below, and the other way round
                        val down = (targetState ?: ' ') > (initialState ?: ' ')
                        (androidx.compose.animation.fadeIn(tween(140)) +
                            androidx.compose.animation.slideInVertically(spring(dampingRatio = 0.8f, stiffness = 700f)) { if (down) it / 3 else -it / 3 })
                            .togetherWith(
                                androidx.compose.animation.fadeOut(tween(90)) +
                                    androidx.compose.animation.slideOutVertically(tween(120)) { if (down) -it / 3 else it / 3 },
                            )
                            .using(androidx.compose.animation.SizeTransform(clip = true))
                    },
                    contentAlignment = Alignment.Center,
                    label = "railLetter",
                ) { c ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        T((c ?: ' ').toString(), FAnton, 72, C.Paper, lh = 1f)
                        Box(Modifier.padding(vertical = 6.u()).width(28.u()).height(1.dp).background(C.Lime))
                        T(c?.let(label)?.uppercase() ?: "", FMono, 9, C.Lime, 0.08f)
                    }
                }
            }
        }
    }
}
