package app.stupidgiant.launcher

import android.app.Activity
import androidx.compose.foundation.background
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
 * At night the phone's own white status bar is hidden while SG is on screen and this one, in orange,
 * takes its place: time, chats waiting, battery. Swipe down from the top edge as usual for notifications
 * (the real bar slides in for a moment). Only inside the launcher: other apps keep the system bar.
 */
@Composable
fun NightStatusBar(on: Boolean) {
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
    val o = C.Orange
    Box(Modifier.offset(0.u(), 8.u()).width(390.u()).height(24.u())) {
        Abs(l = 16, t = 3) { Txt(now.format(DateTimeFormatter.ofPattern("HH:mm")), FAnton, 17, o, 0.02f, 1.1f) }
        Abs(l = 64, t = 8) { Txt(now.format(DateTimeFormatter.ofPattern("EEE dd", Locale.ENGLISH)).uppercase(), FMono, 8, o, 0.12f) }
        if (waiting > 0) Abs(l = 124, t = 8) { Txt("● $waiting WAITING", FMono, 8, o, 0.12f) }
        // battery: a little cell that empties
        Abs(r = 16, t = 7) {
            Box(Modifier.size(26.u(), 11.u()).background(o.copy(alpha = 0.25f))) {
                Box(Modifier.fillMaxWidth((battery.coerceIn(0, 100) / 100f)).height(11.u()).background(o))
            }
        }
        Abs(r = 47, t = 8) { Txt("$battery%", FMono, 8, o, 0.08f) }
    }
}
