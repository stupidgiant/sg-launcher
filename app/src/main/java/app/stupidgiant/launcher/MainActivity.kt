@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.stupidgiant.launcher

import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.input.pointer.PointerEventPass
import android.Manifest
import android.content.Intent
import android.graphics.Color as AColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

private const val REQ_CONFIGURE = 4201

class MainActivity : ComponentActivity() {

    private val photoPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Ui.photosTick.intValue++
    }

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        Place.stamp(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
        )
        // 144 Hz panel: HyperOS keeps third-party apps at 60 unless they ask, so ask for the
        // fastest mode at the current resolution (the LTPO panel still drops low when nothing moves)
        display?.let { d ->
            val cur = d.mode
            d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxByOrNull { it.refreshRate }
                ?.let { best -> window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId } }
        }
        setContent {
            Root(requestPhotos = { photoPermission.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)) })
        }
        if (!handleSpotify(intent) && intent?.action == Buzz.OPEN_TODAY) Ui.todayTick.intValue++
        Buzz.schedule(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // asked once; after that it's in Settings > LOCATION
        val asked = getSharedPreferences("place", MODE_PRIVATE)
        if (!Place.granted(this) && !asked.getBoolean("asked", false)) {
            asked.edit().putBoolean("asked", true).apply()
            locationPermission.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
        }
        Widgets.onPick = { pickWidget(it) }
        Ui.root = java.lang.ref.WeakReference(window.decorView)
        CrashLog.install(this)
        CrashLog.read(this)?.let { if (CrashLog.fresh(this)) android.widget.Toast.makeText(this, "SG crashed last time. Details in Settings > About.", android.widget.Toast.LENGTH_LONG).show() }
        Apps.warm(this)
        FileIndex.refresh()
    }

    /** The browser hands the Spotify login back to us on sglauncher://spotify/callback. */
    private fun handleSpotify(intent: Intent?): Boolean {
        val data = intent?.data
        if (!Spotify.isRedirect(data)) return false
        val app = applicationContext
        Spotify.scope.launch { Spotify.handleRedirect(app, data!!) }
        Ui.albumsTick.intValue++
        return true
    }

    // pressing the Home button while already open brings you back to the home screen
    // ---- widgets: bind, configure, then keep ----
    private var pendingId = -1
    private var pendingInfo: AppWidgetProviderInfo? = null
    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) configureWidget() else cancelWidget()
    }

    private fun pickWidget(info: AppWidgetProviderInfo) {
        Widgets.init(this)
        val id = Widgets.host.allocateAppWidgetId()
        pendingId = id; pendingInfo = info
        if (Widgets.mgr.bindAppWidgetIdIfAllowed(id, info.provider)) configureWidget()
        else bindWidget.launch(
            Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
        )
    }

    private fun configureWidget() {
        if (pendingInfo?.configure != null) {
            try {
                Widgets.host.startAppWidgetConfigureActivityForResult(this, pendingId, 0, REQ_CONFIGURE, null)
                return
            } catch (_: Exception) {}
        }
        Widgets.add(this, pendingId); pendingId = -1
    }

    private fun cancelWidget() {
        if (pendingId != -1) try { Widgets.host.deleteAppWidgetId(pendingId) } catch (_: Exception) {}
        pendingId = -1
    }

    @Deprecated("needed for the widget configure screen")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIGURE) {
            if (resultCode == RESULT_OK) { Widgets.add(this, pendingId); pendingId = -1 } else cancelWidget()
        }
    }

    private var stoppedSinceResume = false

    override fun onResume() {
        super.onResume()
        SignalListener.sync(this)
        stoppedSinceResume = false
        Backup.start(this)
        EverydayCounter.refresh(this)
        // an emergency unlock lasts one visit: back on the launcher, it locks again
        Doom.unlocked = null
        if (Pause.pkg.value == null) Pause.passed = null
        Doom.tick.intValue++
        Place.stamp(this)
    }

    override fun onStart() {
        super.onStart()
        VaultWatch.start(this)
        Widgets.init(this)
        try { Widgets.host.startListening() } catch (_: Exception) {}
        // Samsung likes to unplug the notification listener after updates or in battery saving;
        // asking for a re-bind keeps the WhatsApp count alive
        if (SignalListener.enabled(this)) {
            try { android.service.notification.NotificationListenerService.requestRebind(android.content.ComponentName(this, SignalListener::class.java)) } catch (_: Exception) {}
        }
    }

    override fun onStop() {
        super.onStop()
        VaultWatch.stop()
        Ui.leftAt = System.currentTimeMillis()
        Ui.leftFromWall = Ui.onWall
        stoppedSinceResume = true
        try { Widgets.host.stopListening() } catch (_: Exception) {}
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // onStop only runs when the launcher really left the screen, not for a Home press on top of it
        val wentAway = !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) || stoppedSinceResume
        when {
            handleSpotify(intent) -> Unit
            intent.action == Buzz.OPEN_TODAY -> Ui.todayTick.intValue++
            intent.action == Pause.ACTION -> intent.getStringExtra("pkg")?.let { Pause.show(it) }
            intent.action == Spotify.OPEN_WALL -> Ui.albumsTick.intValue++
            // Home from another app you opened off the CD wall (Spotify, mostly) lands back on the wall;
            // Home again, or Home while you're looking at the launcher, goes to the home screen as usual
            wentAway && Ui.leftFromWall && System.currentTimeMillis() - Ui.leftAt < 30 * 60_000L -> {
                Ui.leftFromWall = false
                Ui.albumsTick.intValue++
            }
            else -> Ui.homeTick.intValue++
        }
    }
}

@Composable
fun Root(requestPhotos: () -> Unit) {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf(Screen.Home) }

    BackHandler(enabled = screen != Screen.Home) {
        screen = when (screen) {
            Screen.WidgetPick -> Screen.Widgets
            Screen.Rides -> Screen.Home2
            Screen.Order -> Screen.Search
            Screen.Journal, Screen.Spend -> { hubTab.intValue = LOG_TAB; Screen.Today }
            else -> Screen.Home
        }
    }
    LaunchedEffect(Ui.homeTick.intValue) { screen = Screen.Home }
    SideEffect { Ui.onWall = screen == Screen.Albums }
    LaunchedEffect(Pause.tick.intValue) { if (Pause.tick.intValue > 0 && Pause.pkg.value != null) screen = Screen.Pause }
    LaunchedEffect(Ui.goSettings.intValue) { if (Ui.goSettings.intValue > 0) screen = Screen.Setup }
    LaunchedEffect(Widgets.addedTick.intValue) { if (Widgets.addedTick.intValue > 0) screen = Screen.Widgets }
    LaunchedEffect(Ui.todayTick.intValue) { if (Ui.todayTick.intValue > 0) { hubTab.intValue = 0; screen = Screen.Today } }
    LaunchedEffect(Ui.albumsTick.intValue) { if (Ui.albumsTick.intValue > 0) screen = Screen.Albums }
    LaunchedEffect(Ui.idsTick.intValue) { if (Ui.idsTick.intValue > 0) screen = Screen.Ids }
    LaunchedEffect(Unit) { if (!photosGranted(ctx) || !TodayRender.videosGranted(ctx)) requestPhotos() }

    // New Year's Eve: the year in review comes up by itself, once
    val life = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(life) {
        life.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { YearReview.eve(ctx) }
    }

    val pager = rememberPagerState(initialPage = 1) { PAGES.size }
    var last by remember { mutableStateOf(screen) }
    LaunchedEffect(screen) {
        val i = PAGES.indexOf(screen)
        if (i >= 0 && pager.currentPage != i) {
            // between pages: glide; coming back from an app or another screen: just be there
            if (last in PAGES) pager.animateScrollToPage(i, animationSpec = tween(420, easing = Emph)) else pager.scrollToPage(i)
        }
        last = screen
    }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(pager.settledPage) {
        val p = PAGES[pager.settledPage]
        if (screen in PAGES && screen != p) {
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            screen = p
        }
    }

    val now by rememberNow()
    val system = isSystemInDarkTheme()
    val auto = when (Config.NIGHT) {
        NightMode.ALWAYS -> true
        NightMode.NEVER -> false
        NightMode.SYSTEM -> system
        NightMode.TIME -> {
            val t = now.toLocalTime()
            val s = Modes.nightStart.value
            val e = Modes.nightEnd.value
            if (s.isAfter(e)) !t.isBefore(s) || t.isBefore(e) else !t.isBefore(s) && t.isBefore(e)
        }
    }
    Modes.load(ctx)
    val sleep = Modes.sleepNow(now.toLocalTime())
    val night = sleep || when (Ui.nightOverride.intValue) { 1 -> true; 2 -> false; else -> auto }

    // sleep: our own window goes very dim (no permission needed, the rest of the phone is untouched)
    val act = ctx as? android.app.Activity
    LaunchedEffect(sleep) {
        act?.window?.let { w ->
            val lp = w.attributes
            lp.screenBrightness = if (sleep) 0.04f else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            w.attributes = lp
        }
    }
    val sleepFx = remember {
        android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(sleepMatrix()))
            .asComposeRenderEffect()
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(if (night) Color.Black else C.Ink)) {
        // fit the 390x844 design inside any screen (phone fills it, tablet gets black side bars).
        // The design keeps 18 units free at the bottom for a gesture pill. Xiaomi (HyperOS) forces the
        // three-button bar on any launcher that isn't its own, and that bar is taller: then the tiles
        // (which end at 826) are fitted above it instead of sliding under the buttons.
        val compact = shortPane(maxWidth.value, maxHeight.value)
        BoxWithConstraints(if (compact) Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing) else Modifier.fillMaxSize()) {
            if (maxWidth.value < 1f || maxHeight.value < 1f) return@BoxWithConstraints
            val navDp = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp().value }
            val full = minOf(maxWidth.value / 390f, maxHeight.value / 844f)
            val u = if (compact) paneScale(maxWidth.value) else if (navDp > 18f * full) minOf(full, maxWidth.value / 390f, (maxHeight.value - navDp) / 826f) else full
            // taller phones (Xiaomi 15 is 1200 x 2670, a bit taller than the design): the width fills, so keep the
            // mosaic pinned under the status bar and let the spare height sit at the bottom, by the nav buttons
            val spareH = maxHeight.value - 844f * u > 2f && maxWidth.value / 390f <= maxHeight.value / 844f
            // ignore the phone's font-size setting: the layout is drawn to exact sizes, and a bigger
            // system font was blowing up the clock, the battery and the other numbers
            val d = LocalDensity.current
            val scroll = rememberScrollState()
            val adaptive = screen == Screen.Drawer || screen == Screen.Search
            val height = if (compact && adaptive) paneHeight(maxHeight.value, u) else 844
            LaunchedEffect(screen, compact) { scroll.scrollTo(0) }
            CompositionLocalProvider(LocalPaneHeight provides height, LocalCompact provides compact, LocalU provides u, LocalNight provides night, LocalSleep provides sleep, LocalDensity provides Density(d.density, 1f)) {
                Column(
                    Modifier.align(if (compact || u < full || spareH) Alignment.TopCenter else Alignment.Center)
                        .width((390 * u).dp)
                        .then(if (compact) Modifier.verticalScroll(scroll) else Modifier)
                ) {
                    if (compact && screen in PAGES) PaneBar(
                        onApps = { screen = Screen.Drawer },
                        onFind = { screen = Screen.Search },
                    )
                    Box(
                        Modifier.requiredSize((390 * u).dp, (height * u).dp)
                            .graphicsLayer { renderEffect = if (sleep) sleepFx else null },
                    ) {
                        val gestures = if (compact) Modifier.fillMaxSize() else Modifier.fillMaxSize()
                            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { LockService.lock(ctx) }) }
                            .twoFingers(Unit) { screen = Screen.Search }
                            .vertical(onUp = { screen = Screen.Drawer }, onDown = { left -> screen = if (left) Screen.Inbox else Screen.Panel })
                        AnimatedContent(
                            targetState = if (screen in PAGES) Screen.Home else screen,
                            modifier = Modifier.fillMaxSize(),
                            label = "screen",
                            transitionSpec = {
                                val i = initialState
                                val t = targetState
                                when {
                                    t == Screen.Drawer || t == Screen.Search || t == Screen.Panel || t == Screen.Inbox ->
                                        (slideInVertically(tween(420, easing = Emph)) { if (t == Screen.Drawer) it * 770 / 844 else -it } + fadeIn(tween(260))) togetherWith
                                            (fadeOut(tween(220)) + scaleOut(tween(420, easing = Emph), targetScale = 0.97f))
                                    i == Screen.Drawer || i == Screen.Search || i == Screen.Panel || i == Screen.Inbox ->
                                        (fadeIn(tween(260)) + scaleIn(tween(420, easing = Emph), initialScale = 0.97f)) togetherWith
                                            (slideOutVertically(tween(360, easing = Emph)) { if (i == Screen.Drawer) it * 770 / 844 else -it } + fadeOut(tween(240)))
                                    t == Screen.Home ->
                                        (fadeIn(tween(260)) + slideInHorizontally(tween(420, easing = Emph)) { -it / 12 }) togetherWith
                                            (fadeOut(tween(200)) + slideOutHorizontally(tween(420, easing = Emph)) { it / 8 })
                                    else ->
                                        (fadeIn(tween(260)) + scaleIn(tween(420, easing = Emph), initialScale = 0.95f)) togetherWith fadeOut(tween(180))
                                }
                            },
                        ) { s ->
                            when (s) {
                                // the three side-by-side pages: they follow your finger
                                Screen.Home -> HorizontalPager(
                                    state = pager,
                                    modifier = Modifier.fillMaxSize(),
                                    beyondViewportPageCount = 1,
                                    key = { it },
                                ) { p ->
                                    val progress = { 1f - kotlin.math.abs((pager.currentPage - p) + pager.currentPageOffsetFraction).coerceIn(0f, 1f) }
                                    CompositionLocalProvider(LocalPage provides progress) {
                                        when (p) {
                                            0 -> Box(Modifier.fillMaxSize()) { HubScreen { screen = it } }
                                            1 -> Box(gestures) { HomeScreen { screen = it } }
                                            else -> Box(gestures) { Home2Screen { screen = it } }
                                        }
                                    }
                                }
                                Screen.Rides, Screen.Spend -> SpendScreen(s == Screen.Rides) { screen = it }
                                Screen.Journal -> JournalScreen { screen = it }
                                Screen.Order -> OrderScreen { screen = it }
                                Screen.Drawer -> DrawerScreen { screen = it }
                                Screen.Search -> SearchScreen { screen = it }
                                Screen.Index -> IndexScreen { screen = it }
                                Screen.Focus -> FocusScreen { screen = it }
                                Screen.Setup -> SettingsScreen({ screen = it }, requestPhotos)
                                Screen.Albums -> AlbumsScreen { screen = it }
                                Screen.Panel -> PanelScreen { screen = it }
                                Screen.Inbox -> InboxScreen { screen = it }
                                Screen.WidgetPick -> WidgetPickScreen { screen = it }
                                Screen.SlotPick -> SlotPickScreen { screen = it }
                                Screen.Mode -> ModeScreen { screen = it }
                                Screen.Doom -> DoomScreen { screen = it }
                                Screen.Inspire -> InspireScreen { screen = it }
                                Screen.Pause -> PauseScreen { screen = it }
                                Screen.Widgets -> WidgetsScreen { screen = it }
                                Screen.Ids -> IdsScreen { screen = it }
                                else -> Unit
                            }
                        }
                        if (!compact && screen in PAGES) PageSeams({ pager.currentPage + pager.currentPageOffsetFraction }, PAGE_COLORS)
                        if (!compact) TransitionOverlay(if (screen in PAGES) Screen.Home else screen)
                        RideGateOverlay()
                        HabitPartyOverlay()
                        YearOverlay()
                        SgStatusBar(!compact)
                    }
                }
            }
        }
    }
}

private val PAGES = listOf(Screen.Today, Screen.Home, Screen.Home2)
private val PAGE_COLORS = listOf(C.Lime, C.Orange, C.Cyan)

/** Two fingers down at once, anywhere on Home: opens search. Watches without consuming, so taps and swipes are unaffected. */
private fun Modifier.twoFingers(key: Any, onTwo: () -> Unit): Modifier =
    pointerInput(key) {
        awaitPointerEventScope {
            var fired = false
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                val down = e.changes.count { it.pressed }
                if (down >= 2 && !fired) { fired = true; onTwo() }
                // once two fingers landed, swallow the rest of the gesture so the tile under
                // the first finger never sees its tap (no app opens by accident)
                if (fired) e.changes.forEach { it.consume() }
                if (down == 0) fired = false
            }
        }
    }

/** One finger, up or down only; left and right belong to the pages. */
/** [onDown] gets true when the swipe started on the left half of the screen. */
private fun Modifier.vertical(onUp: () -> Unit, onDown: (Boolean) -> Unit): Modifier =
    pointerInput(Unit) {
        var dy = 0f
        var left = true
        val min = 70.dp.toPx()
        detectVerticalDragGestures(
            onDragStart = { o -> dy = 0f; left = o.x < size.width / 2f },
            onVerticalDrag = { change, d -> change.consume(); dy += d },
            onDragEnd = { if (-dy > min) onUp() else if (dy > min) onDown(left) },
        )
    }
