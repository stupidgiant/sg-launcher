package app.stupidgiant.launcher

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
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
fun CdCase(album: Album?, modifier: Modifier = Modifier, selected: Boolean = false, titleSize: Int = 13) {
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

private data class Stack(val artist: String, val artistId: String, val albums: List<Album>, val fav: Album)

@Composable
fun AlbumsScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val all by Spotify.albums.collectAsState()
    val status by Spotify.status.collectAsState()
    val signedIn by Spotify.signedIn.collectAsState()
    val now by Spotify.now.collectAsState()
    val favTick by Spotify.favTick.collectAsState()
    var configured by remember { mutableStateOf(Spotify.configured(app)) }
    var filter by remember { mutableStateOf<String?>(null) }
    var shelf by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }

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
                delay(10_000)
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
    val shown = remember(all, filter) {
        if (filter == null) all.sortedBy { it.name.lowercase() }
        else (byArtist[filter] ?: emptyList()).sortedBy { it.year }
    }

    BackHandler(enabled = shelf != null) { shelf = null }

    Box(Modifier.fillMaxSize().background(C.Ink)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(6),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 18.u(), end = 18.u(), top = 52.u(), bottom = 130.u()),
            horizontalArrangement = Arrangement.spacedBy(12.u()),
            verticalArrangement = Arrangement.spacedBy(18.u()),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Header(
                    all.size, status,
                    onSync = { if (signedIn) scope.launch { Spotify.sync(app) } },
                    onSetup = { editing = true },
                )
            }

            if (!configured || !signedIn || editing) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Connect(
                        needsSetup = !configured || editing,
                        canCancel = editing && configured,
                        onSaved = { id, pl ->
                            // a new Client ID means the old login belongs to another app: sign in again
                            if (id.trim() != Spotify.clientId(app)) Spotify.signOut(app)
                            Spotify.saveSetup(app, id, pl)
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

            if (stacks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { Label("ARTISTS", "TAP = FAVOURITE · SWIPE = ALL") }
                items(stacks, key = { "s" + it.artistId }, span = { GridItemSpan(3) }) { s ->
                    StackTile(s, onPlay = { play(s.fav) }, onOpen = { shelf = s.artistId })
                }
            }

            if (all.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF333333)))
                        Box(Modifier.height(10.u()))
                        Label("ALL ALBUMS", if (filter == null) "A—Z" else "BY YEAR")
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Chips(artists, filter) { filter = it }
                }
                items(shown, key = { "a" + it.id }, span = { GridItemSpan(2) }) { a ->
                    AlbumCell(a, now?.albumId == a.id, onPlay = { play(a) }, onHold = { Spotify.openInSpotify(ctx, a.id) })
                }
            }
        }

        val open = shelf
        if (open != null) {
            val theirs = (byArtist[open] ?: emptyList()).sortedBy { it.year }
            val fav = stacks.firstOrNull { it.artistId == open }?.fav
            Shelf(
                theirs, fav?.id, now?.albumId,
                onPlay = { play(it) },
                onFav = { Spotify.setFavourite(app, it) },
                onClose = { shelf = null },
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
private fun StackTile(s: Stack, onPlay: () -> Unit, onOpen: () -> Unit) {
    val others = s.albums.filter { it.id != s.fav.id }
    var dx by remember { mutableStateOf(0f) }
    Column(
        Modifier
            .pointerInput(s.artistId) {
                detectHorizontalDragGestures(
                    onDragStart = { dx = 0f },
                    onDragEnd = { if (abs(dx) > 40.dp.toPx()) onOpen() },
                    onHorizontalDrag = { ch, d -> ch.consume(); dx += d },
                )
            }
            .pointerInput(s.artistId) { detectTapGestures(onTap = { onPlay() }, onLongPress = { onOpen() }) },
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 12.u(), end = 12.u())) {
            CdCase(others.getOrNull(1), Modifier.fillMaxWidth().offset(12.u(), (-12).u()).rotate(4f))
            CdCase(others.getOrNull(0), Modifier.fillMaxWidth().offset(6.u(), (-6).u()).rotate(2f))
            CdCase(s.fav, Modifier.fillMaxWidth(), titleSize = 20)
            Box(
                Modifier.align(Alignment.BottomEnd).offset(10.u(), 6.u())
                    .height(44.u()).background(C.Lime, RoundedCornerShape(22.u()))
                    .pointerInput(s.artistId) { detectTapGestures(onTap = { onOpen() }) }
                    .padding(horizontal = 12.u()),
                contentAlignment = Alignment.Center,
            ) {
                T("+${s.albums.size - 1}", FArchivo, 15, C.Ink)
            }
        }
        Box(Modifier.height(10.u()))
        T(s.artist.uppercase(), FArchivo, 14, C.Paper, 0.02f)
    }
}

@Composable
private fun Chips(artists: List<Pair<String, String>>, filter: String?, pick: (String?) -> Unit) {
    val list = listOf<Pair<String, String?>>("ALL" to null) + artists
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
private fun AlbumCell(a: Album, playing: Boolean, onPlay: () -> Unit, onHold: () -> Unit) {
    Column(Modifier.pointerInput(a.id) { detectTapGestures(onTap = { onPlay() }, onLongPress = { onHold() }) }) {
        CdCase(a, Modifier.fillMaxWidth(), selected = playing)
        Box(Modifier.height(8.u()))
        T(a.name, FArchivo, 11, C.Paper, lines = 2)
        T("${a.artist} · ${a.year}", FMono, 9, C.Grey)
    }
}

@Composable
private fun Shelf(
    albums: List<Album>, favId: String?, playingId: String?,
    onPlay: (Album) -> Unit, onFav: (Album) -> Unit, onClose: () -> Unit,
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
            T("TAP = PLAY · HOLD = MAKE FAVOURITE", FMono, 10, C.Grey, 0.06f, modifier = Modifier.padding(horizontal = 18.u()))
            Box(Modifier.height(14.u()))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.u()),
                horizontalArrangement = Arrangement.spacedBy(16.u()),
            ) {
                items(albums, key = { it.id }) { a ->
                    Column(
                        Modifier.width(150.u())
                            .pointerInput(a.id) { detectTapGestures(onTap = { onPlay(a) }, onLongPress = { onFav(a) }) },
                    ) {
                        CdCase(a, Modifier.fillMaxWidth(), selected = a.id == playingId, titleSize = 18)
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
private fun Disc(spinning: Boolean, modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "disc")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "spin")
    Canvas(modifier.rotate(if (spinning) angle else 0f)) {
        val r = size.minDimension / 2
        drawCircle(
            Brush.sweepGradient(
                listOf(Color(0xFFE8E8E8), Color(0xFFA7ADB3), Color(0xFFEEEEFF), Color(0xFF9AA0A6), Color(0xFFE8E8E8)),
            ),
            r,
        )
        drawCircle(Color(0xFFD9D9D9), r * 0.16f)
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
        Disc(now?.playing == true, Modifier.size(48.u()))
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
    onSaved: (String, String) -> Unit, onEdit: () -> Unit, onCancel: () -> Unit, onConnect: () -> Unit,
) {
    val ctx = LocalContext.current
    var id by remember { mutableStateOf(Spotify.clientId(ctx)) }
    var pl by remember { mutableStateOf(Spotify.playlist(ctx)) }
    Column(Modifier.fillMaxWidth().background(C.Panel).padding(14.u())) {
        if (needsSetup) {
            T("SPOTIFY SETUP", FAnton, 30, C.Lime)
            Box(Modifier.height(6.u()))
            T("Client ID from developer.spotify.com, and the link to your albums playlist.", FArchivo, 12, C.Paper, lines = 3)
            Box(Modifier.height(12.u()))
            Field("CLIENT ID", id) { id = it }
            Box(Modifier.height(10.u()))
            Field("PLAYLIST LINK", pl) { pl = it }
            Box(Modifier.height(12.u()))
            Box(
                Modifier.fillMaxWidth().height(48.u()).background(C.Lime)
                    .pointerInput(id, pl) { detectTapGestures(onTap = { onSaved(id, pl) }) },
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
