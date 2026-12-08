package app.stupidgiant.launcher

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * SG's own status bar, drawn while the launcher is on screen (other apps keep the system one):
 * the time in 24 h, the date, chats waiting and battery, each in a little tile like the Home mosaic.
 * By day they're the mosaic's colours; at night they go black with coloured outlines, like the tiles.
 * Swipe down from the top edge for notifications as usual (the real bar slides in for a moment).
 */
@Composable
fun SgStatusBar(on: Boolean) {
    val view = LocalView.current
    val ctx = LocalContext.current
    DisposableEffect(on) {
        val w = (ctx as? Activity)?.window
        if (w != null) {
            val c = WindowCompat.getInsetsController(w, view)
            if (on) {
                c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                c.hide(WindowInsetsCompat.Type.statusBars())
            } else c.show(WindowInsetsCompat.Type.statusBars())
        }
        onDispose { }
    }
    if (!on) return

    val now by rememberNow()
    val battery by rememberBattery()
    val waiting by SignalListener.waiting.collectAsState()
    val y = 9
    val h = 24
    Block(C.Lime, Modifier.offset(6.u(), y.u()).size(62.u(), h.u()), contentAlignment = Alignment.Center) {
        Txt(now.format(DateTimeFormatter.ofPattern("HH:mm")), FAnton, 17, C.Ink, 0.02f, 1.1f)
    }
    Block(C.Paper, Modifier.offset(71.u(), y.u()).size(64.u(), h.u()), contentAlignment = Alignment.Center) {
        Txt(now.format(DateTimeFormatter.ofPattern("EEE dd", Locale.ENGLISH)).uppercase(), FMono, 9, C.Ink, 0.1f)
    }
    if (waiting > 0) Block(C.Magenta, Modifier.offset(138.u(), y.u()).size(96.u(), h.u()), contentAlignment = Alignment.Center) {
        Txt("● $waiting WAITING", FMono, 9, C.Ink, 0.08f)
    }
    Block(if (battery <= 15) C.Red else C.Cyan, Modifier.offset(306.u(), y.u()).size(78.u(), h.u())) {
        Abs(l = 8, t = 6) { Txt("$battery%", FMono, 9, C.Ink, 0.06f) }
        // a little cell that empties
        val inkC = ink()
        Abs(r = 8, t = 7) {
            Box(Modifier.size(24.u(), 10.u()).border(1.u(), inkC)) {
                Box(Modifier.fillMaxWidth(battery.coerceIn(0, 100) / 100f).height(10.u()).background(inkC))
            }
        }
    }
}
