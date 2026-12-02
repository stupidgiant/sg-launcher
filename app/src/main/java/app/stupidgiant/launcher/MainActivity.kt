package app.stupidgiant.launcher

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
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!handleSpotify(intent)) Ui.homeTick.intValue++
    }
}

@Composable
fun Root(requestPhotos: () -> Unit) {
    val ctx = LocalContext.current
    var screen by remember { mutableStateOf(Screen.Home) }

    BackHandler(enabled = screen != Screen.Home) { screen = Screen.Home }
    LaunchedEffect(Ui.homeTick.intValue) { screen = Screen.Home }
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
        CompositionLocalProvider(LocalU provides u, LocalNight provides night) {
            Box(Modifier.align(Alignment.Center).requiredSize((390 * u).dp, (844 * u).dp)) {
                val swipes = Modifier.fillMaxSize().swipes(
                    screen,
                    onLeft = { if (screen == Screen.Home) screen = Screen.Home2 },
                    onRight = { if (screen == Screen.Home2) screen = Screen.Home },
                    onUp = { screen = Screen.Drawer },
                    onDown = { screen = Screen.Search },
                )
                when (screen) {
                    Screen.Home -> Box(swipes) { HomeScreen { screen = it } }
                    Screen.Home2 -> Box(swipes) { Home2Screen { screen = it } }
                    Screen.Drawer -> DrawerScreen { screen = it }
                    Screen.Search -> SearchScreen { screen = it }
                    Screen.Index -> IndexScreen { screen = it }
                    Screen.Focus -> FocusScreen { screen = it }
                    Screen.Setup -> SetupScreen({ screen = it }, requestPhotos)
                    Screen.Albums -> AlbumsScreen { screen = it }
                }
            }
        }
    }
}

/** One finger: left / right / up swipes. Taps and long-presses on the tiles still work. */
private fun Modifier.swipes(key: Any, onLeft: () -> Unit, onRight: () -> Unit, onUp: () -> Unit, onDown: () -> Unit): Modifier =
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
