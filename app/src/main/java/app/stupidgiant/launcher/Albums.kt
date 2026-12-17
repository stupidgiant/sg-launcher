package app.stupidgiant.launcher

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.animation.core.Animatable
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
    isNew: Boolean = false,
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
                if (isNew) {
                    NewSticker(
                        w * 0.3f,
                        Modifier.align(Alignment.TopEnd).padding(end = w * 0.05f, top = w * 0.05f),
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
 * The NEW sticker a shop slaps on the shrink-wrap: a lime dot, slightly crooked. Sized from the
 * case, so it reads the same on a small grid CD and a big NEW IN one.
 */
@Composable
private fun NewSticker(width: Dp, modifier: Modifier = Modifier) {
    val d = LocalDensity.current
    fun sp(f: Float) = with(d) { (width * f).toSp() }
    Box(
        modifier.size(width).rotate(-14f).background(C.Lime, CircleShape).border(width * 0.035f, C.Ink, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BasicText("NEW", style = TextStyle(fontFamily = FAnton, fontSize = sp(0.34f), lineHeight = sp(0.36f), color = C.Ink), maxLines = 1)
            BasicText("IN", style = TextStyle(fontFamily = FMono, fontSize = sp(0.13f), lineHeight = sp(0.15f), color = C.Ink, letterSpacing = 0.12.em), maxLines = 1)
        }
    }
}

/** Anything added to the collection playlist in the last month wears the NEW sticker. */
private const val NEW_DAYS = 30L

private fun addedAt(a: Album): Long = try { java.time.Instant.parse(a.added).toEpochMilli() } catch (_: Exception) { 0L }
private fun isNew(a: Album): Boolean = addedAt(a) > System.currentTimeMillis() - NEW_DAYS * 86_400_000L

/** "TODAY", "3D AGO", or the date, like the sticker a shop puts on the case. */
private fun addedLabel(a: Album): String {
    val t = addedAt(a)
    if (t == 0L) return ""
    val days = ((System.currentTimeMillis() - t) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "TODAY"
        days < 7 -> "${days}D AGO"
        else -> java.time.format.DateTimeFormatter.ofPattern("dd.MM.yy")
            .format(java.time.Instant.ofEpochMilli(t).atZone(java.time.ZoneId.systemDefault()))
    }
}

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
    val bag by Spotify.bag.collectAsState()
    val bagStatus by Spotify.bagStatus.collectAsState()
    var configured by remember { mutableStateOf(Spotify.configured(app)) }
    var shelf by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<Album?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var newest by rememberSaveable { mutableStateOf(false) }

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
    val artists = remember(all, favTick) {
        byArtist.values.map { list ->
            val mine = list.sortedBy { it.year }
            Stack(mine[0].artist, mine[0].artistId, mine, Spotify.favourite(app, mine[0].artistId, mine) ?: mine.last())
        }.sortedBy { sortName(it.artist) }
    }
    val newIds = remember(all) { all.filter { isNew(it) }.map { it.id }.toSet() }
    // the latest additions to the collection, newest first
    val fresh = remember(all) { all.filter { addedAt(it) > 0 }.sortedByDescending { addedAt(it) }.take(12) }
    val q = query.trim()
    val searching = q.isNotEmpty()
    val albumsShown = remember(all, q, newest) {
        val hit = if (q.isEmpty()) all else all.filter { it.name.contains(q, true) || it.artist.contains(q, true) }
        if (newest) hit.sortedByDescending { addedAt(it) }
        else hit.sortedWith(compareBy<Album>({ sortName(it.artist) }, { it.year }))
    }
    val artistsShown = remember(artists, q) {
        if (q.isEmpty()) artists else artists.filter { s -> s.artist.contains(q, true) || s.albums.any { it.name.contains(q, true) } }
    }
    val playingArtist = remember(now, all) { all.firstOrNull { it.id == now?.albumId }?.artistId }

    val pager = rememberPagerState { 2 }
    var signH by remember { mutableFloatStateOf(0f) }
    var hide by remember { mutableFloatStateOf(0f) }
    val fold = remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): Offset {
                if (available.y == 0f) return Offset.Zero
                val old = hide
                hide = (hide - available.y).coerceIn(0f, signH)
                return Offset(0f, old - hide)
            }
        }
    }
    BackHandler(enabled = menu != null) { menu = null }
    BackHandler(enabled = shelf != null && menu == null) { shelf = null }
    BackHandler(enabled = searching && shelf == null && menu == null) { query = "" }

    Box(Modifier.fillMaxSize().background(C.Ink)) {
        Column(Modifier.fillMaxSize().nestedScroll(fold)) {
            Top(
                hide = hide, onSignHeight = { signH = it },
                albums = all.size, artists = artists.size, status = status,
                query = query, onQuery = { query = it },
                page = pager.currentPage + pager.currentPageOffsetFraction,
                onTab = { scope.launch { pager.animateScrollToPage(it) } },
                onSync = { if (signedIn) scope.launch { Spotify.sync(app) } },
                onSetup = { editing = true },
            )
            if (!configured || !signedIn || editing) {
                Box(Modifier.padding(horizontal = 18.u(), vertical = 10.u())) {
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
            HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = 1) { page ->
                if (page == 0) {
                    AlbumsPage(
                        albumsShown, searching, fresh, newIds, bag, bagStatus,
                        showBag = configured && signedIn, newest = newest, onNewest = { newest = it },
                        playingId = now?.albumId, onPlay = { play(it) }, onHold = { menu = it },
                    )
                } else {
                    ArtistsPage(
                        artistsShown, searching, playingArtist,
                        onOpen = { shelf = it.artistId },
                        onPlay = { play(it.fav) },
                    )
                }
            }
        }

        val open = shelf
        if (open != null) {
            val s = artists.firstOrNull { it.artistId == open }
            Shelf(
                s?.albums ?: emptyList(), s?.takeIf { it.albums.size >= 2 }?.fav?.id, now?.albumId, newIds,
                onPlay = { play(it) },
                onHold = { menu = it },
                onClose = { shelf = null },
            )
        }

        val held = menu
        if (held != null) {
            val s = artists.firstOrNull { it.artistId == held.artistId }
            HoldMenu(
                held,
                isFav = s?.fav?.id == held.id,
                canFav = (s?.albums?.size ?: 0) >= 2,
                onPlay = { play(held); menu = null },
                onOpen = { Spotify.openInSpotify(ctx, held.id); menu = null },
                onFav = { Spotify.setFavourite(app, held); menu = null },
                onArtist = { shelf = held.artistId; menu = null },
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

/** The shop sign: whose crates these are, how many CDs, search, and the two tabs. */
@Composable
private fun Top(
    albums: Int, artists: Int, status: String, query: String, onQuery: (String) -> Unit,
    page: Float, onTab: (Int) -> Unit, onSync: () -> Unit, onSetup: () -> Unit,
    hide: Float = 0f, onSignHeight: (Float) -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(start = 18.u(), end = 18.u(), top = 44.u())) {
      // the sign folds away as you scroll down the crates (search and tabs stay), and comes back when you scroll up
      Column(
        Modifier.fillMaxWidth().clipToBounds()
            .layout { m, c ->
                val p = m.measure(c.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
                onSignHeight(p.height.toFloat())
                val shown = (p.height - hide.toInt()).coerceIn(0, p.height)
                layout(p.width, shown) { p.placeRelative(0, shown - p.height) }
            }
            .graphicsLayer { alpha = 1f - (hide / 180.dp.toPx()).coerceIn(0f, 1f) },
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("STUPIDGIANT · PRIVATE STOCK", FMono, 9, C.Grey, 0.16f, modifier = Modifier.weight(1f))
            Box(
                // tap: sync again · hold: Spotify setup (Client ID, playlists)
                Modifier.pointerInput(Unit) { detectTapGestures(onTap = { onSync() }, onLongPress = { onSetup() }) }
                    .border(1.dp, Color(0x55C6FF3D), RoundedCornerShape(50))
                    .padding(horizontal = 10.u(), vertical = 4.u()),
            ) { T("SG—CD ↻", FMono, 10, C.Lime, 0.08f) }
        }
        Box(Modifier.height(6.u()))
        Box(Modifier.fillMaxWidth()) {
            Column {
                T("THE", FAnton, 20, C.Lime, 0.06f, lh = 1f)
                T("COLLECTION", FAnton, 62, C.Paper, -0.01f, lh = 0.92f)
            }
            // price-tag sticker slapped on the corner of the sign
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = 2.u()).rotate(9f)
                    .background(C.Lime, RoundedCornerShape(8.u()))
                    .padding(horizontal = 10.u(), vertical = 5.u()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                T("$albums", FAnton, 28, C.Ink, lh = 1f)
                T("CDs", FMono, 9, C.Ink, 0.14f)
            }
        }
        Box(Modifier.height(6.u()))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Barcode(90, 10, Color(0xFF555555))
            Box(Modifier.width(10.u()))
            T(
                status.ifEmpty { "SG-${albums.toString().padStart(4, '0')} · 私の音楽" },
                FMono, 9, if (status.isEmpty()) Color(0xFF666666) else if (status == "SYNCING") C.Lime else C.Orange, 0.08f,
            )
        }
        Box(Modifier.height(14.u()))
      }
        SearchField(query, onQuery, albums)
        Box(Modifier.height(14.u()))
        Tabs(page, albums, artists, onTab)
    }
}

@Composable
private fun SearchField(q: String, onChange: (String) -> Unit, count: Int) {
    val shape = RoundedCornerShape(14.u())
    Row(
        Modifier.fillMaxWidth().height(46.u())
            .background(Color(0xFF161616), shape)
            .border(1.dp, if (q.isNotEmpty()) C.Lime else Color(0x22FFFFFF), shape)
            .padding(horizontal = 14.u()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T("⌕", FArchivo, 18, if (q.isEmpty()) Color(0xFF777777) else C.Lime)
        Box(Modifier.width(10.u()))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (q.isEmpty()) T("DIG THROUGH $count CDs", FMono, 12, Color(0xFF666666), 0.08f)
            BasicTextField(
                q, onChange,
                singleLine = true,
                textStyle = TextStyle(fontFamily = FArchivo, fontSize = 15.us(), color = C.Paper),
                cursorBrush = SolidColor(C.Lime),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (q.isNotEmpty()) {
            Box(
                Modifier.size(30.u()).pointerInput(Unit) { detectTapGestures(onTap = { onChange("") }) },
                contentAlignment = Alignment.Center,
            ) { T("✕", FArchivo, 14, C.Paper) }
        }
    }
}

/** ALBUMS | ARTISTS, with a lime bar that slides along under your swipe. */
@Composable
private fun Tabs(page: Float, albums: Int, artists: Int, onTab: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val half = maxWidth / 2
        Row(Modifier.fillMaxWidth()) {
            listOf("ALBUMS" to albums, "ARTISTS" to artists).forEachIndexed { i, (name, n) ->
                val on = 1f - abs(page - i).coerceIn(0f, 1f)
                Row(
                    Modifier.weight(1f).pointerInput(i) { detectTapGestures(onTap = { onTab(i) }) }.padding(bottom = 9.u()),
                    verticalAlignment = Alignment.Top,
                ) {
                    T(name, FAnton, 32, androidx.compose.ui.graphics.lerp(Color(0xFF4A4A4A), C.Paper, on), lh = 1f)
                    Box(Modifier.width(5.u()))
                    T("$n", FMono, 10, androidx.compose.ui.graphics.lerp(Color(0xFF4A4A4A), C.Lime, on), modifier = Modifier.padding(top = 3.u()))
                }
            }
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.dp).background(Color(0xFF2E2E2E)))
        Box(Modifier.align(Alignment.BottomStart).offset(x = half * page).width(half - 12.u()).height(3.u()).background(C.Lime))
    }
}

@Composable
private fun AlbumsPage(
    shown: List<Album>, searching: Boolean, fresh: List<Album>, newIds: Set<String>,
    bag: List<Album>, bagStatus: String, showBag: Boolean, newest: Boolean, onNewest: (Boolean) -> Unit,
    playingId: String?, onPlay: (Album) -> Unit, onHold: (Album) -> Unit,
) {
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val showFresh = !searching && fresh.isNotEmpty()
    val showBagRow = !searching && showBag
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.u(), end = 18.u(), top = 16.u(), bottom = 130.u()),
            horizontalArrangement = Arrangement.spacedBy(12.u()),
            verticalArrangement = Arrangement.spacedBy(18.u()),
        ) {
            if (showFresh) item(span = { GridItemSpan(maxLineSpan) }) { NewIn(fresh, playingId, onPlay, onHold) }
            if (showBagRow) item(span = { GridItemSpan(maxLineSpan) }) { Bag(bag, bagStatus, playingId, newIds, onPlay, onHold) }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(top = 4.u()), verticalAlignment = Alignment.CenterVertically) {
                    T(if (searching) "${shown.size} FOUND" else "EVERY CD", FAnton, 22, C.Paper, lh = 1f, modifier = Modifier.weight(1f))
                    Pill("A—Z", !newest) { onNewest(false) }
                    Box(Modifier.width(6.u()))
                    Pill("NEWEST", newest) { onNewest(true) }
                }
            }
            if (searching && shown.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { T("NOTHING IN THE CRATES FOR THAT.", FMono, 11, C.Grey, 0.06f) }
            }
            items(shown, key = { "a" + it.id }) { a ->
                AlbumCell(a, playingId == a.id, a.id in newIds, onPlay = { onPlay(a) }, onHold = { onHold(a) })
            }
        }
        // letter rail: hold and slide to jump to an artist
        if (!newest && !searching && shown.size > 12) {
            val base = (if (showFresh) 1 else 0) + (if (showBagRow) 1 else 0) + 1
            val firstAt = remember(shown) {
                val m = LinkedHashMap<Char, Int>()
                shown.forEachIndexed { i, a -> m.getOrPut(letter(a.artist)) { i } }
                m
            }
            LetterRail(
                firstAt.keys.toList(),
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = 20.u(), bottom = 130.u()),
                label = { ch -> firstAt[ch]?.let { shown.getOrNull(it)?.artist } ?: "" },
            ) { ch -> firstAt[ch]?.let { scope.launch { grid.scrollToItem(base + it) } } }
        }
    }
}

@Composable
private fun Pill(label: String, on: Boolean, onTap: () -> Unit) {
    Box(
        Modifier.background(if (on) C.Paper else Color.Transparent, RoundedCornerShape(50))
            .border(1.dp, if (on) C.Paper else Color(0x44FFFFFF), RoundedCornerShape(50))
            .pointerInput(label) { detectTapGestures(onTap = { onTap() }) }
            .padding(horizontal = 11.u(), vertical = 5.u()),
    ) { T(label, FMono, 10, if (on) C.Ink else C.Grey, 0.08f) }
}

/** NEW IN: the latest additions, big, newest first. */
@Composable
private fun NewIn(albums: List<Album>, playingId: String?, onPlay: (Album) -> Unit, onHold: (Album) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            T("NEW IN", FAnton, 30, C.Paper, lh = 1f)
            Box(Modifier.width(8.u()))
            T("新着", FPixel, 13, C.Lime, modifier = Modifier.padding(bottom = 3.u()))
            Box(Modifier.weight(1f))
            T("LATEST ADDITIONS", FMono, 9, C.Grey, 0.1f, modifier = Modifier.padding(bottom = 4.u()))
        }
        Box(Modifier.height(12.u()))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.u())) {
            items(albums, key = { "n" + it.id }) { a ->
                Column(
                    Modifier.width(138.u())
                        .pointerInput(a.id) { detectTapGestures(onTap = { onPlay(a) }, onLongPress = { onHold(a) }) },
                ) {
                    CdCase(a, Modifier.fillMaxWidth(), selected = a.id == playingId, titleSize = 16, isNew = isNew(a))
                    Box(Modifier.height(9.u()))
                    T(a.name, FArchivo, 12, C.Paper)
                    T(listOf(a.artist, addedLabel(a)).filter { it.isNotEmpty() }.joinToString(" · "), FMono, 9, C.Grey)
                }
            }
        }
        Box(Modifier.height(6.u()))
    }
}

@Composable
private fun AlbumCell(a: Album, playing: Boolean, isNew: Boolean, onPlay: () -> Unit, onHold: () -> Unit) {
    Column(Modifier.pointerInput(a.id) { detectTapGestures(onTap = { onPlay() }, onLongPress = { onHold() }) }) {
        CdCase(a, Modifier.fillMaxWidth(), selected = playing, isNew = isNew)
        Box(Modifier.height(8.u()))
        T(a.name, FArchivo, 11, if (playing) C.Lime else C.Paper, lines = 2)
        T("${a.artist} · ${a.year}", FMono, 9, C.Grey)
    }
}

/** ARTISTS: crate dividers per letter, each artist a row with their CDs fanned out on the right. */
@Composable
private fun ArtistsPage(
    artists: List<Stack>, searching: Boolean, playingArtist: String?,
    onOpen: (Stack) -> Unit, onPlay: (Stack) -> Unit,
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // a divider card (the letter) before the first artist of every letter
    val rows: List<Any> = remember(artists) {
        val out = ArrayList<Any>()
        var last: Char? = null
        for (s in artists) {
            val ch = letter(s.artist)
            if (ch != last) { out.add(ch); last = ch }
            out.add(s)
        }
        out
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.u(), end = 40.u(), top = 4.u(), bottom = 130.u()),
        ) {
            if (searching && artists.isEmpty()) {
                item { T("NO ARTIST BY THAT NAME IN HERE.", FMono, 11, C.Grey, 0.06f, modifier = Modifier.padding(top = 16.u())) }
            }
            items(rows, key = { if (it is Char) "d$it" else "r" + (it as Stack).artistId }) { r ->
                if (r is Char) CrateDivider(r)
                else {
                    val s = r as Stack
                    ArtistRow(s, s.artistId == playingArtist, onOpen = { onOpen(s) }, onPlay = { onPlay(s) })
                }
            }
        }
        if (!searching && artists.size > 10) {
            val at = remember(rows) {
                val m = LinkedHashMap<Char, Int>()
                rows.forEachIndexed { i, r -> if (r is Char) m[r] = i }
                m
            }
            LetterRail(
                at.keys.toList(),
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(top = 20.u(), bottom = 130.u()),
                label = { ch -> at[ch]?.let { (rows.getOrNull(it + 1) as? Stack)?.artist } ?: "" },
            ) { ch -> at[ch]?.let { scope.launch { list.scrollToItem(it) } } }
        }
    }
}

/** The plastic divider in a record-shop bin: a lime tab with the letter, on a lime edge. */
@Composable
private fun CrateDivider(ch: Char) {
    Row(Modifier.fillMaxWidth().padding(top = 22.u(), bottom = 4.u()), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.background(C.Lime, RoundedCornerShape(topStart = 8.u(), topEnd = 8.u()))
                .padding(start = 12.u(), end = 12.u(), top = 2.u()),
        ) { T(ch.toString(), FAnton, 34, C.Ink, lh = 1.05f) }
        Box(Modifier.weight(1f).height(3.u()).background(C.Lime))
    }
}

@Composable
private fun ArtistRow(s: Stack, playing: Boolean, onOpen: () -> Unit, onPlay: () -> Unit) {
    val years = s.albums.mapNotNull { it.year.toIntOrNull() }
    val span = when {
        years.isEmpty() -> ""
        years.min() == years.max() -> " · ${years.min()}"
        else -> " · ${years.min()}—${years.max()}"
    }
    Column {
        Row(
            Modifier.fillMaxWidth().height(92.u())
                // tap: their shelf · hold: put their favourite on
                .pointerInput(s.artistId) { detectTapGestures(onTap = { onOpen() }, onLongPress = { onPlay() }) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                T(s.artist.uppercase(), FAnton, 28, if (playing) C.Lime else C.Paper, lh = 1f)
                Box(Modifier.height(5.u()))
                T(
                    (if (playing) "♪ ON NOW · " else "") + "${s.albums.size} ${if (s.albums.size == 1) "CD" else "CDs"}$span",
                    FMono, 10, if (playing) C.Lime else C.Grey, 0.06f,
                )
            }
            // their CDs fanned out, the favourite in front
            val fan = (listOf(s.fav) + s.albums.filter { it.id != s.fav.id }).take(4)
            Box(Modifier.width(118.u()).height(72.u())) {
                fan.withIndex().reversed().forEach { (k, a) ->
                    Box(
                        Modifier.align(Alignment.CenterEnd).offset(x = (-k * 17).u()).rotate(-k * 5f)
                            .size(64.u()).background(Color(0xFF111111))
                            .border(1.dp, Color(0x33FFFFFF)),
                    ) { Cover(a, Modifier.fillMaxSize(), titleSize = 8) }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF222222)))
    }
}

@Composable
private fun Shelf(
    albums: List<Album>, favId: String?, playingId: String?, newIds: Set<String>,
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
                        CdCase(a, Modifier.fillMaxWidth(), selected = a.id == playingId, titleSize = 18, isNew = a.id in newIds)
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
    val ctx = LocalContext.current
    val tick by Spotify.coverTick.collectAsState()
    val id = now?.albumId
    val own by produceState(id?.let { Covers.cached(it) }, id, tick) {
        value = if (id == null) null else Covers.cached(id) ?: withContext(Dispatchers.IO) { Covers.load(ctx, id) }
    }
    val art = own ?: now?.art
    // just a CD spinning in the corner; tap it and it opens into the bar, tap the CD in the bar to fold it back
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomEnd) {
        androidx.compose.animation.AnimatedContent(
            open,
            transitionSpec = {
                (androidx.compose.animation.fadeIn(tween(160)) + androidx.compose.animation.scaleIn(spring(dampingRatio = 0.8f, stiffness = 600f), initialScale = 0.85f))
                    .togetherWith(androidx.compose.animation.fadeOut(tween(110)))
                    .using(androidx.compose.animation.SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.85f, stiffness = 520f) })
            },
            contentAlignment = Alignment.BottomEnd,
            label = "nowbar",
        ) { isOpen ->
            if (!isOpen) {
                Box(
                    Modifier.padding(end = 4.u(), bottom = 2.u()).size(78.u())
                        .shadow(14.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                        .pointerInput(Unit) { detectTapGestures(onTap = { open = true }) },
                ) { Disc(now?.playing == true, art, Modifier.fillMaxSize()) }
            } else {
                Row(
                    Modifier.fillMaxWidth().height(76.u())
                        .background(C.Paper, RoundedCornerShape(38.u()))
                        .pointerInput(Unit) { detectTapGestures(onTap = { onOpen() }) }
                        .padding(start = 6.u(), end = 14.u()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(64.u()).pointerInput(Unit) { detectTapGestures(onTap = { open = false }) },
                    ) { Disc(now?.playing == true, art, Modifier.fillMaxSize()) }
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
                            Modifier.size(46.u()).background(C.Ink, CircleShape)
                                .pointerInput(Unit) { detectTapGestures(onTap = { onToggle() }) },
                            contentAlignment = Alignment.Center,
                        ) { T(if (now.playing) "❚❚" else "▶", FArchivo, 14, C.Lime) }
                    }
                }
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
    a: Album, isFav: Boolean, canFav: Boolean,
    onPlay: () -> Unit, onOpen: () -> Unit, onFav: () -> Unit, onArtist: () -> Unit, onClose: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize().background(Color(0xD90E0E0E))
            .pointerInput(Unit) { detectTapGestures(onTap = { onClose() }) },
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(start = 12.u(), end = 12.u(), bottom = 108.u())
                .background(C.Panel, RoundedCornerShape(18.u()))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(14.u()),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CdCase(a, Modifier.width(84.u()), isNew = isNew(a))
                Box(Modifier.width(14.u()))
                Column(Modifier.weight(1f)) {
                    T(a.name, FAnton, 22, C.Paper, lines = 2, lh = 1f)
                    Box(Modifier.height(4.u()))
                    T("${a.artist} · ${a.year}", FMono, 10, C.Grey)
                    addedLabel(a).takeIf { it.isNotEmpty() }?.let { T("ADDED TO THE COLLECTION · $it", FMono, 9, C.Lime, 0.06f) }
                }
            }
            Box(Modifier.height(12.u()))
            MenuRow("▶  PLAY", C.Lime, onPlay)
            MenuRow("☰  ALL ${a.artist.uppercase()}", C.Paper, onArtist)
            MenuRow("↗  OPEN IN SPOTIFY", C.Paper, onOpen)
            if (canFav) {
                MenuRow(
                    if (isFav) "★  FAVOURITE (FRONT OF THE STACK)" else "☆  MAKE FAVOURITE",
                    if (isFav) C.Lime else C.Paper,
                    if (isFav) onClose else onFav,
                )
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
    albums: List<Album>, why: String, playingId: String?, newIds: Set<String>,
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
                            CdCase(a, Modifier.fillMaxWidth(), selected = a.id == playingId, titleSize = 15, isNew = a.id in newIds)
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
    // quick to come out, so the letter is there the moment you touch the rail
    val shown by animateFloatAsState(
        if (active != null) 1f else 0f,
        if (active != null) spring(dampingRatio = 0.8f, stiffness = 1100f) else spring(dampingRatio = 1f, stiffness = 700f),
        label = "rail",
    )
    // the card glides after your thumb instead of snapping to it
    var lastY by remember { mutableStateOf(0f) }
    fy?.let { lastY = it }
    val glideY by animateFloatAsState(lastY, spring(dampingRatio = 0.9f, stiffness = 900f), label = "railY")
    // keep the last letter on the card while it goes away
    var last by remember { mutableStateOf<Char?>(null) }
    active?.let { last = it }
    // a small pop each time you land on a new letter, so you feel which one you're on
    val bump = remember { Animatable(1f) }
    LaunchedEffect(active) {
        if (active != null) { bump.snapTo(1.14f); bump.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 900f)) }
    }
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
                Modifier.align(Alignment.Center).offset(x = (-112).u(), y = y)
                    .graphicsLayer {
                        val k = shown.coerceIn(0f, 1.1f)
                        alpha = k.coerceIn(0f, 1f)
                        translationX = (1f - k) * 36.dp.toPx()
                        scaleX = (0.8f + 0.2f * k) * bump.value
                        scaleY = (0.8f + 0.2f * k) * bump.value
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0.5f)
                    }
                    .width(116.u())
                    .background(C.Lime, RoundedCornerShape(20.u()))
                    .padding(top = 6.u(), bottom = 12.u(), start = 10.u(), end = 10.u()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                T((ch ?: ' ').toString(), FAnton, 96, C.Ink, lh = 1f)
                Box(Modifier.padding(bottom = 6.u()).width(30.u()).height(2.u()).background(C.Ink))
                T(ch?.let(label)?.uppercase() ?: "", FMono, 9, C.Ink, 0.06f)
            }
        }
    }
}
