package app.stupidgiant.launcher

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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

private const val REQ_CONFIGURE = 4201

class MainActivity : ComponentActivity() {

    private val photoPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        Ui.photosTick.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AColor.TRANSPARENT),
        )
        setContent {
            Root(requestPhotos = { photoPermission.launch(Manifest.permission.READ_MEDIA_IMAGES) })
        }
        handleSpotify(intent)
        Widgets.onPick = { pickWidget(it) }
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

    override fun onStart() {
        super.onStart()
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
        try { Widgets.host.stopListening() } catch (_: Exception) {}
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!handleSpotify(intent)) Ui.homeTick.intValue++
    }
}

@Composable
fun Root(requestPhotos: () -> Unit) {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf(Screen.Home) }

    BackHandler(enabled = screen != Screen.Home) { screen = if (screen == Screen.WidgetPick) Screen.Widgets else Screen.Home }
    LaunchedEffect(Ui.homeTick.intValue) { screen = Screen.Home }
    LaunchedEffect(Widgets.addedTick.intValue) { if (Widgets.addedTick.intValue > 0) screen = Screen.Widgets }
    LaunchedEffect(Ui.albumsTick.intValue) { if (Ui.albumsTick.intValue > 0) screen = Screen.Albums }
    LaunchedEffect(Unit) { if (!photosGranted(ctx)) requestPhotos() }

    val now by rememberNow()
    val system = isSystemInDarkTheme()
    val auto = when (Config.NIGHT) {
        NightMode.ALWAYS -> true
        NightMode.NEVER -> false
        NightMode.SYSTEM -> system
        NightMode.TIME -> {
            val t = now.toLocalTime()
            val s = Config.NIGHT_START
            val e = Config.NIGHT_END
            if (s.isAfter(e)) !t.isBefore(s) || t.isBefore(e) else !t.isBefore(s) && t.isBefore(e)
        }
    }
    val night = when (Ui.nightOverride.intValue) { 1 -> true; 2 -> false; else -> auto }

    BoxWithConstraints(Modifier.fillMaxSize().background(if (night) Color.Black else C.Ink)) {
        // fit the 390x844 design inside any screen (phone fills it, tablet gets black side bars)
        val u = minOf(maxWidth.value / 390f, maxHeight.value / 844f)
        // ignore the phone's font-size setting: the layout is drawn to exact sizes, and a bigger
        // system font was blowing up the clock, the battery and the other numbers
        val d = LocalDensity.current
        CompositionLocalProvider(LocalU provides u, LocalNight provides night, LocalDensity provides Density(d.density, 1f)) {
            Box(Modifier.align(Alignment.Center).requiredSize((390 * u).dp, (844 * u).dp)) {
                val swipes = Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { LockService.lock(ctx) }) }
                    .twoFingers(screen) { screen = Screen.Search }
                    .swipes(
                        screen,
                        onLeft = { if (screen == Screen.Home) screen = Screen.Home2 },
                        onRight = { if (screen == Screen.Home2) screen = Screen.Home else if (screen == Screen.Home) screen = Screen.Widgets },
                        onUp = { screen = Screen.Drawer },
                        onDown = { Shade.open(ctx) },
                    )
                AnimatedContent(
                    targetState = screen,
                    modifier = Modifier.fillMaxSize(),
                    label = "screen",
                    transitionSpec = {
                        val pages = setOf(Screen.Widgets, Screen.Home, Screen.Home2)
                        val i = initialState
                        val t = targetState
                        val fast = tween<Float>(180)
                        when {
                            i in pages && t in pages ->
                                fadeIn(tween(1)) togetherWith
                                    (slideOutHorizontally(tween(220)) { if (t.ordinal > i.ordinal) -it / 5 else it / 5 } + fadeOut(tween(160)))
                            t == Screen.Drawer ->
                                (slideInVertically(tween(360)) { it / 2 } + fadeIn(tween(240))) togetherWith fadeOut(tween(200))
                            i == Screen.Drawer ->
                                fadeIn(tween(240)) togetherWith (slideOutVertically(tween(300)) { it / 2 } + fadeOut(tween(220)))
                            else ->
                                (fadeIn(tween(220)) + scaleIn(tween(260), initialScale = 0.95f)) togetherWith fadeOut(tween(140))
                        }
                    },
                ) { s ->
                    when (s) {
                        Screen.Home -> Box(swipes) { HomeScreen { screen = it } }
                        Screen.Home2 -> Box(swipes) { Home2Screen { screen = it } }
                        Screen.Drawer -> DrawerScreen { screen = it }
                        Screen.Search -> SearchScreen { screen = it }
                        Screen.Index -> IndexScreen { screen = it }
                        Screen.Focus -> FocusScreen { screen = it }
                        Screen.Setup -> SetupScreen({ screen = it }, requestPhotos)
                        Screen.Albums -> AlbumsScreen { screen = it }
                        Screen.Widgets -> Box(
                            Modifier.fillMaxSize().swipes(screen, onLeft = { screen = Screen.Home }, onRight = {}, onUp = {}),
                        ) { WidgetsScreen { screen = it } }
                        Screen.WidgetPick -> WidgetPickScreen { screen = it }
                        Screen.SlotPick -> SlotPickScreen { screen = it }
                    }
                }
            }
        }
    }
}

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

/** One finger: left / right / up swipes. Taps and long-presses on the tiles still work. */
private fun Modifier.swipes(key: Any, onLeft: () -> Unit, onRight: () -> Unit, onUp: () -> Unit, onDown: () -> Unit = {}): Modifier =
    pointerInput(key) {
        var dx = 0f
        var dy = 0f
        val min = 70.dp.toPx()
        detectDragGestures(
            onDragStart = { dx = 0f; dy = 0f },
            onDrag = { change, d -> change.consume(); dx += d.x; dy += d.y },
            onDragEnd = {
                when {
                    -dy > min && -dy > kotlin.math.abs(dx) -> onUp()
                    dy > min && dy > kotlin.math.abs(dx) -> onDown()
                    -dx > min && -dx > kotlin.math.abs(dy) -> onLeft()
                    dx > min && dx > kotlin.math.abs(dy) -> onRight()
                }
            },
        )
    }
