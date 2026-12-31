package app.stupidgiant.launcher

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.aspectRatio
import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.StatusBarNotification
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// the label/HUD palette from the reference: navy board, cream sticker, HUD grey, poster orange
private val Navy = Color(0xFF232849)
private val Cream = Color(0xFFEEDDBF)
private val Hud = Color(0xFF8E8E8B)
private val Poster = Color(0xFFFF5A1F)
private val Led = Color(0xFFFFB627)
private val Screen0 = Color(0xFF090909)

@Composable
private fun P(
    text: String, font: FontFamily, size: Int, color: Color, spacing: Float = 0f,
    lines: Int = 1, lh: Float = 1.15f, modifier: Modifier = Modifier,
) {
    BasicText(
        text, modifier,
        style = TextStyle(fontFamily = font, fontSize = size.us(), color = color, letterSpacing = spacing.em, lineHeight = size.us() * lh),
        maxLines = lines, overflow = TextOverflow.Ellipsis,
    )
}

private fun Modifier.tap(key: Any = Unit, onLong: (() -> Unit)? = null, on: () -> Unit) =
    pointerInput(key) { detectTapGestures(onTap = { on() }, onLongPress = onLong?.let { l -> { l() } }) }

/* ------------------------------------------------------------------ system bits ---- */

internal object Sys {
    fun open(c: Context, action: String, pkgUri: Boolean = false) {
        try {
            val i = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (pkgUri) i.data = Uri.parse("package:${c.packageName}")
            c.startActivity(i)
        } catch (_: Exception) {
            c.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun wifi(c: Context) = try { c.getSystemService(WifiManager::class.java).isWifiEnabled } catch (_: Exception) { false }
    fun bt(c: Context) = try {
        c.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.isEnabled == true
    } catch (_: Exception) { false }

    /** What the phone is actually online through right now. */
    fun link(c: Context): String {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return "NONE"
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "NONE"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELL"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "LINK"
        }
    }

    fun canWrite(c: Context) = Settings.System.canWrite(c)
    fun askWrite(c: Context) = open(c, Settings.ACTION_MANAGE_WRITE_SETTINGS, pkgUri = true)

    /** The phone's own brightness ceiling (Xiaomi goes far past 255). */
    fun maxBrightness(c: Context): Int {
        // Android's own scale is 0..255. Only go higher if the phone itself stores a bigger number,
        // never because of one we wrote (that is how the slider got stuck on bright before).
        val prefs = c.getSharedPreferences("sys_panel", 0)
        val cur = Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 0)
        if (!prefs.contains("bright_ours")) prefs.edit().putInt("bright_ours", cur).apply()
        val ours = prefs.getInt("bright_ours", cur)
        var seen = prefs.getInt("bright_max", 255)
        if (cur > seen && cur != ours) { seen = cur; prefs.edit().putInt("bright_max", cur).apply() }
        var m = 255
        while (seen > m) m = m * 2 + 1
        return m
    }

    fun brightness(c: Context): Float =
        (Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128).toFloat() / maxBrightness(c)).coerceIn(0f, 1f)

    fun setBrightness(c: Context, f: Float) {
        if (!canWrite(c)) return
        val cr = c.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val v = (f.coerceIn(0.01f, 1f) * maxBrightness(c)).roundToInt().coerceAtLeast(1)
        c.getSharedPreferences("sys_panel", 0).edit().putInt("bright_ours", v).apply()
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, v)
    }

    fun autoBrightness(c: Context) =
        Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    fun toggleAuto(c: Context) {
        if (!canWrite(c)) { askWrite(c); return }
        Settings.System.putInt(
            c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
            if (autoBrightness(c)) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
        )
    }

    fun rotate(c: Context) = Settings.System.getInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    fun toggleRotate(c: Context) {
        if (!canWrite(c)) { askWrite(c); return }
        Settings.System.putInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (rotate(c)) 0 else 1)
    }

    fun volume(c: Context): Float {
        val am = c.getSystemService(AudioManager::class.java)
        return am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    }

    fun setVolume(c: Context, f: Float) {
        val am = c.getSystemService(AudioManager::class.java)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (f.coerceIn(0f, 1f) * am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).roundToInt(), 0)
    }

    fun ringer(c: Context) = c.getSystemService(AudioManager::class.java).ringerMode

    /** RING → VIBRATE → SILENT → RING. Silent needs Do Not Disturb access on modern Android. */
    fun cycleRinger(c: Context) {
        val am = c.getSystemService(AudioManager::class.java)
        val next = when (am.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        try { am.ringerMode = next } catch (_: SecurityException) { open(c, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }
    }

    fun dnd(c: Context) = c.getSystemService(NotificationManager::class.java).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL

    fun toggleDnd(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) { open(c, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); return }
        nm.setInterruptionFilter(if (dnd(c)) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
    }

    private fun flashId(cm: CameraManager): String? = cm.cameraIdList.firstOrNull {
        cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    }

    /** How many brightness steps the flash has (1 = just on/off; Android 13+ can dim it). */
    fun torchMax(c: Context): Int = try {
        val cm = c.getSystemService(CameraManager::class.java)
        val id = flashId(cm)
        if (id == null || Build.VERSION.SDK_INT < 33) 1
        else cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
    } catch (_: Exception) { 1 }

    fun torch(c: Context, on: Boolean) {
        try {
            val cm = c.getSystemService(CameraManager::class.java)
            val id = flashId(cm) ?: return
            val max = torchMax(c)
            if (on && max > 1 && Build.VERSION.SDK_INT >= 33) cm.turnOnTorchWithStrengthLevel(id, (torchLevel * max).roundToInt().coerceIn(1, max))
            else cm.setTorchMode(id, on)
            // remember it now: the system's callback comes a moment later, and the next tap must know it's on
            torchOn = on
        } catch (_: Exception) {
        }
    }

    /** Set the flash brightness (0..1) and turn it on at that level. */
    fun torchStrength(c: Context, f: Float) {
        torchLevel = f.coerceIn(0.05f, 1f)
        torch(c, true)
    }

    @Volatile var torchOn = false
    @Volatile var torchLevel = 1f
    private var watching = false
    fun watchTorch(c: Context) {
        if (watching) return
        watching = true
        try {
            c.getSystemService(CameraManager::class.java).registerTorchCallback(
                object : CameraManager.TorchCallback() {
                    override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torchOn = enabled }
                },
                android.os.Handler(android.os.Looper.getMainLooper()),
            )
        } catch (_: Exception) {
        }
    }
}

/** Live readout of the phone's switches, polled while the panel is open. */
private class SysState(
    val wifi: Boolean, val bt: Boolean, val link: String, val dnd: Boolean, val ringer: Int,
    val bright: Float, val auto: Boolean, val vol: Float, val torch: Boolean, val rotate: Boolean,
)

private fun read(c: Context) = SysState(
    Sys.wifi(c), Sys.bt(c), Sys.link(c), Sys.dnd(c), Sys.ringer(c),
    Sys.brightness(c), Sys.autoBrightness(c), Sys.volume(c), Sys.torchOn, Sys.rotate(c),
)

/* ------------------------------------------------------------------ notifications ---- */

internal object Notifs {
    fun dismiss(sbn: StatusBarNotification) { try { SignalListener.instance?.cancelNotification(sbn.key) } catch (_: Exception) {} }

    fun snooze(sbn: StatusBarNotification, ms: Long) {
        try { SignalListener.instance?.snoozeNotification(sbn.key, ms) } catch (_: Exception) {}
        snoozed.value = (snoozed.value + Snoozed(title(sbn), sbn.packageName, System.currentTimeMillis() + ms))
            .filter { it.until > System.currentTimeMillis() }
    }

    data class Snoozed(val title: String, val pkg: String, val until: Long)
    val snoozed = kotlinx.coroutines.flow.MutableStateFlow<List<Snoozed>>(emptyList())

    private fun send(c: Context, pi: PendingIntent, fill: Intent? = null) {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                val o = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                pi.send(c, 0, fill, null, null, null, o.toBundle())
            } else {
                pi.send(c, 0, fill)
            }
        } catch (_: Exception) {
        }
    }

    fun open(c: Context, sbn: StatusBarNotification) {
        PanelWindow.away()
        val pi = sbn.notification.contentIntent
        if (pi != null) send(c, pi)
        else c.packageManager.getLaunchIntentForPackage(sbn.packageName)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        if (sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) dismiss(sbn)
    }

    fun replyAction(sbn: StatusBarNotification): Notification.Action? =
        sbn.notification.actions?.firstOrNull { a -> a.remoteInputs?.any { it.allowFreeFormInput } == true }

    fun reply(c: Context, sbn: StatusBarNotification, text: String): Boolean {
        val a = replyAction(sbn) ?: return false
        val inputs = a.remoteInputs ?: return false
        val fill = Intent()
        val b = Bundle()
        inputs.forEach { b.putCharSequence(it.resultKey, text) }
        RemoteInput.addResultsToIntent(inputs, fill, b)
        send(c, a.actionIntent, fill)
        return true
    }

    /** The other buttons the app put on it (Mark as read, Archive, Like…). */
    fun extraActions(sbn: StatusBarNotification): List<Notification.Action> =
        sbn.notification.actions?.filter { a -> a.remoteInputs.isNullOrEmpty() && a.actionIntent != null }?.take(2) ?: emptyList()

    fun act(c: Context, a: Notification.Action) = send(c, a.actionIntent)

    /** The app's own "mark as read" button, if it has one. */
    fun readAction(sbn: StatusBarNotification): Notification.Action? = sbn.notification.actions?.firstOrNull { a ->
        a.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ ||
            a.title?.toString()?.lowercase()?.let { "read" in it || "leíd" in it || "leid" in it || "lu" == it } == true
    }

    private fun style(sbn: StatusBarNotification) =
        try { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(sbn.notification) } catch (_: Exception) { null }

    /** A conversation, not just any notification of a chat app (likes, "backing up"). */
    fun isChat(sbn: StatusBarNotification): Boolean =
        (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
            (style(sbn)?.messages?.isNotEmpty() == true || sbn.notification.category == Notification.CATEGORY_MESSAGE)

    /** What tells the newest message from the one before, and whether you wrote it yourself. */
    fun last(sbn: StatusBarNotification): Pair<String, Boolean> {
        val m = style(sbn)?.messages?.lastOrNull() ?: return lines(sbn).lastOrNull().orEmpty() to false
        return "${m.timestamp}|${m.text}" to (m.person == null)
    }

    /** How many messages are waiting in it. */
    fun count(sbn: StatusBarNotification): Int = style(sbn)?.messages?.size ?: 1

    /** The whole conversation it carries: who, what, when. */
    fun thread(sbn: StatusBarNotification): List<Triple<String, String, String>> {
        val fmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        val st = style(sbn)
        val m = st?.messages
        if (!m.isNullOrEmpty()) {
            return m.map { Triple(it.person?.name?.toString() ?: "", (it.text ?: "").toString(), fmt.format(java.util.Date(it.timestamp))) }
        }
        return lines(sbn).map { Triple("", it, fmt.format(java.util.Date(sbn.postTime))) }
    }

    fun title(sbn: StatusBarNotification): String {
        val e = sbn.notification.extras
        return (e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: e.getCharSequence(Notification.EXTRA_TITLE) ?: "").toString()
    }

    /** The last few lines: chat messages if it's a conversation, else the text. */
    fun lines(sbn: StatusBarNotification): List<String> {
        val style = try { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(sbn.notification) } catch (_: Exception) { null }
        val msgs = style?.messages
        if (!msgs.isNullOrEmpty()) {
            val group = style.isGroupConversation
            return msgs.takeLast(3).map { m ->
                val who = m.person?.name?.toString()
                (if (group && !who.isNullOrBlank()) "$who: " else "") + (m.text ?: "")
            }
        }
        val e = sbn.notification.extras
        val t = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT) ?: "").toString()
        return if (t.isBlank()) emptyList() else listOf(t)
    }

    fun app(c: Context, pkg: String): String = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg.substringAfterLast('.') }

    fun accent(pkg: String): Color = when {
        pkg.contains("whatsapp") -> C.Lime
        pkg.contains("telegram") -> C.Cyan
        pkg.contains("instagram") -> C.Magenta
        pkg.contains("gm") || pkg.contains("mail") -> C.Red
        pkg.contains("signal") -> Color(0xFF5B8CFF)
        else -> listOf(Led, Poster, C.Cyan, C.Purple, C.Lime)[abs(pkg.hashCode()) % 5]
    }
}

/* ------------------------------------------------------------------ the panel ---- */

/** Chat apps whose notifications are conversations, even when they don't say so. */
internal val MSG_PKGS = setOf(
    "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
    "org.thoughtcrime.securesms", "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging",
    "com.facebook.orca", "com.instagram.android", "com.discord", "com.Slack", "com.google.android.apps.dynamite", "jp.naver.line.android",
)

/** The reply sheet on its own, over another app (from the message pop-up). */
@Composable
internal fun ThreadOver(key: String, onClose: () -> Unit) {
    val items by SignalListener.items.collectAsState()
    val open = items.firstOrNull { it.key == key }
    DisposableEffect(Unit) { MsgPop.quiet = true; onDispose { MsgPop.quiet = false } }
    // not in the list yet, or answered from somewhere else
    LaunchedEffect(open == null) { if (open == null) { delay(1200); onClose() } }
    BackHandler { onClose() }
    if (open != null) Thread(open, focus = true, onClose = onClose)
}

private fun isMessage(sbn: StatusBarNotification): Boolean =
    sbn.packageName in MSG_PKGS || sbn.notification.category == Notification.CATEGORY_MESSAGE ||
        sbn.notification.extras.containsKey(Notification.EXTRA_MESSAGES)

/** Panels put away by swiping up on their bottom bar, tapping it, or back. */
@Composable
private fun PanelFrame(go: (Screen) -> Unit, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    // drops down when it opens, lifts away when it closes; hanging over an app, the window does that
    val rope = LocalRope.current
    val wide = LocalWide.current
    val scope = rememberCoroutineScope()
    val show = remember { Animatable(if (rope != null) 1f else 0f) }
    LaunchedEffect(Unit) { show.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 360f)) }
    fun close() { if (rope != null) go(Screen.Home) else scope.launch { show.animateTo(0f, tween(170)); go(Screen.Home) } }
    BackHandler { close() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = show.value.coerceIn(0f, 1f) }.background(Color(0xFF050505))) {
        LazyColumn(
            Modifier.fillMaxSize().imePadding().graphicsLayer { translationY = (1f - show.value) * -size.height * 0.3f },
            contentPadding = PaddingValues(start = 12.u(), end = 12.u(), top = (if (wide) 14 else 46).u(), bottom = (if (wide) 60 else 110).u()),
            verticalArrangement = Arrangement.spacedBy(10.u()),
            content = content,
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height((if (wide) 44 else 70).u())
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2050505))))
                .tap { close() }
                .pointerInput(Unit) {
                    var dy = 0f
                    detectVerticalDragGestures(onDragStart = { dy = 0f }, onDragEnd = { if (rope != null) rope.let() else if (dy < -40f) close() }) { c, d -> c.consume(); dy += d; rope?.nudge(d) }
                },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.width(64.u()).height(5.u()).background(Color(0xFF3A3A3A), RoundedCornerShape(50))) }
    }
}

/**
 * Swipe down on the left half of Home: every message from every app as tiles (open one to read
 * the thread, reply, mark read, snooze), then the rest of the notifications as LED boards.
 */
@Composable
fun InboxScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val items by SignalListener.items.collectAsState()
    val snoozed by Notifs.snoozed.collectAsState()
    DisposableEffect(Unit) { MsgPop.quiet = true; onDispose { MsgPop.quiet = false } }
    val msgs = items.filter { isMessage(it) }
    val rest = items.filter { !isMessage(it) }
    var thread by remember { mutableStateOf<String?>(null) }
    // keep in step with the real shade while the panel is open
    WhileOn { while (true) { SignalListener.sync(app); delay(2000) } }

    Box(Modifier.fillMaxSize()) {
        PanelFrame(go) {
            item { Players() }
            item {
                Row(Modifier.fillMaxWidth().padding(bottom = 2.u()), verticalAlignment = Alignment.Bottom) {
                    P("MESSAGES", FAnton, 40, C.Paper, 0.01f, lh = 1f)
                    Box(Modifier.width(8.u()))
                    P("受信", FPixel, 14, Led, modifier = Modifier.padding(bottom = 6.u()))
                    Box(Modifier.weight(1f))
                    P(msgs.size.toString().padStart(2, '0'), FPixel, 26, Led)
                }
            }
            if (!SignalListener.enabled(app)) {
                item {
                    Box(Modifier.tap { Sys.open(app, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) {
                        Board(Led) {
                            P("NOTIFICATION ACCESS IS OFF", FPixel, 16, Led)
                            P("Tap to let the launcher read them", FPixel, 12, C.Grey)
                        }
                    }
                }
            } else if (msgs.isEmpty()) {
                item {
                    Board(Color(0xFF2A2A2A)) {
                        P("NO MESSAGES", FPixel, 22, Color(0xFF555555))
                        P("NOBODY'S WRITING · 静か", FPixel, 12, Color(0xFF3A3A3A))
                    }
                }
            }
            items(msgs.chunked(2), key = { row -> row.joinToString { it.key } }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.u())) {
                    row.forEach { sbn -> MsgTile(sbn, Modifier.weight(1f)) { thread = sbn.key } }
                    if (row.size == 1) Box(Modifier.weight(1f))
                }
            }
            if (rest.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 16.u(), bottom = 2.u()), verticalAlignment = Alignment.Bottom) {
                        P("EVERYTHING ELSE", FPixel, 20, Led, 0.04f)
                        Box(Modifier.weight(1f))
                        val clearable = rest.filter { it.isClearable }
                        if (clearable.isNotEmpty()) {
                            Box(
                                Modifier.border(1.dp, Color(0xFF3A3A3A), RoundedCornerShape(50))
                                    .tap { clearable.forEach { Notifs.dismiss(it) } }
                                    .padding(horizontal = 12.u(), vertical = 5.u()),
                            ) { P("CLEAR ✕", FMono, 10, C.Grey, 0.08f) }
                        }
                    }
                }
            }
            items(rest, key = { it.key }) { sbn -> NotifCard(sbn) }
            val later = snoozed.filter { it.until > System.currentTimeMillis() }
            if (later.isNotEmpty()) {
                item { P("SNOOZED", FPixel, 16, Color(0xFF666666), modifier = Modifier.padding(top = 12.u())) }
                items(later, key = { "z" + it.title + it.until }) { z ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.u())) {
                        P("${Notifs.app(app, z.pkg).uppercase()} · ${z.title}", FPixel, 12, Color(0xFF777777), modifier = Modifier.weight(1f))
                        P("BACK " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(z.until)), FPixel, 12, Led)
                    }
                }
            }
        }
        val open = msgs.firstOrNull { it.key == thread }
        // replied, read or cleared: it's gone, so the sheet goes too
        LaunchedEffect(open == null) { if (open == null) thread = null }
        if (open != null) {
            BackHandler { thread = null }
            Thread(open) { thread = null }
        }
    }
}

/* ---- message tiles ---- */

/** Each chat app gets its own sticker, in the deck's palette. */
private class Skin(val bg: Color, val ink: Color, val band: Color, val bandInk: Color, val kanji: String, val dots: Boolean = false)

/** At night: black, with the app's colour in the lines and the lettering. */
@Composable
private fun skinNow(pkg: String): Skin {
    val k = skin(pkg)
    if (!LocalNight.current) return k
    val hue = lineOf(if (k.bg == Cream || k.bg == Poster || k.bg == Hud) k.bg else k.band)
    return Skin(Color.Black, hue, Color.Black, hue, k.kanji, k.dots)
}

private fun skin(pkg: String): Skin = when {
    pkg.startsWith("com.whatsapp") -> Skin(Cream, Screen0, Screen0, Cream, "話")
    pkg.contains("telegram") || pkg.contains("challegram") -> Skin(Navy, Color(0xFFE9E9EE), C.Cyan, Screen0, "電")
    pkg.contains("instagram") -> Skin(Poster, Screen0, Screen0, Poster, "写")
    pkg.contains("securesms") -> Skin(Hud, Screen0, Screen0, Hud, "信")
    pkg.contains("messaging") || pkg.contains("mms") -> Skin(Screen0, Led, Led, Screen0, "文", dots = true)
    pkg.contains("orca") -> Skin(Color(0xFF1B1035), Color(0xFFE6DDFF), C.Purple, C.Paper, "伝")
    else -> Skin(Screen0, Notifs.accent(pkg), Notifs.accent(pkg), Screen0, "知", dots = true)
}

@Composable
private fun MsgTile(sbn: StatusBarNotification, modifier: Modifier, onOpen: () -> Unit) {
    val c = LocalContext.current
    val k = skinNow(sbn.packageName)
    val app = remember(sbn.packageName) { Notifs.app(c, sbn.packageName) }
    val title = Notifs.title(sbn)
    val lines = Notifs.lines(sbn)
    val count = Notifs.count(sbn)
    val avatar = rememberAvatar(sbn)
    val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(sbn.postTime))
    Column(
        modifier.height(176.u()).clip(RoundedCornerShape(18.u())).background(k.bg)
            .then(if (LocalNight.current) Modifier.border(1.5f.u(), k.ink, RoundedCornerShape(18.u())) else Modifier)
            .then(if (k.dots) Modifier.dotGrid() else Modifier)
            .tap(sbn.key) { onOpen() },
    ) {
        // the black band with the app's name, like INTERNAL-559 on the sticker
        Row(Modifier.padding(top = 12.u()), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.background(k.band).padding(start = 10.u(), end = 8.u(), top = 2.u(), bottom = 2.u())) {
                P(app.uppercase(), FArchivo, 11, k.bandInk, 0.06f)
            }
            Box(Modifier.weight(1f))
            P(time, FMono, 9, k.ink, modifier = Modifier.padding(end = 10.u()))
        }
        Row(Modifier.padding(start = 10.u(), end = 10.u(), top = 10.u()), verticalAlignment = Alignment.Top) {
            if (avatar != null) {
                Image(avatar, null, Modifier.size(34.u()).clip(CircleShape).border(1.5.dp, k.ink, CircleShape), contentScale = ContentScale.Crop)
                Box(Modifier.width(8.u()))
            }
            P(title.ifBlank { app }, FPixel, 17, k.ink, lines = 2, lh = 1.05f, modifier = Modifier.weight(1f))
        }
        Box(Modifier.height(6.u()))
        P(lines.lastOrNull() ?: "", FPixel, 12, k.ink.copy(alpha = 0.78f), lines = 3, lh = 1.2f, modifier = Modifier.padding(horizontal = 10.u()))
        Box(Modifier.weight(1f))
        Row(Modifier.padding(start = 10.u(), end = 10.u(), bottom = 10.u()), verticalAlignment = Alignment.Bottom) {
            P(k.kanji, FPixel, 22, k.ink, lh = 1f)
            Box(Modifier.weight(1f))
            if (count > 1) {
                Box(Modifier.border(1.5.dp, k.ink, RoundedCornerShape(50)).padding(horizontal = 7.u(), vertical = 1.u())) {
                    P("×$count", FMono, 10, k.ink)
                }
            }
        }
    }
}

/** The opened conversation: whole thread, quick replies, a reply box, and the buttons. */
@Composable
private fun Thread(sbn: StatusBarNotification, focus: Boolean = false, onClose: () -> Unit) {
    val c = LocalContext.current
    val k = skinNow(sbn.packageName)
    val accent = if (k.bg == Screen0 || LocalNight.current) k.ink else k.bg
    val app = remember(sbn.packageName) { Notifs.app(c, sbn.packageName) }
    val title = Notifs.title(sbn)
    val msgs = Notifs.thread(sbn)
    val reply = remember(sbn.key, sbn.postTime) { Notifs.replyAction(sbn) }
    val read = remember(sbn.key, sbn.postTime) { Notifs.readAction(sbn) }
    val avatar = rememberAvatar(sbn)
    var text by remember { mutableStateOf("") }
    var snooze by remember { mutableStateOf(false) }
    fun send(t: String) { if (t.isNotBlank() && Notifs.reply(c, sbn, t.trim())) { text = ""; onClose() } }
    // slides up from the bottom when it opens
    val rise = remember { Animatable(1f) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        rise.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 420f))
        if (focus && reply != null) runCatching { field.requestFocus() }
    }

    // imePadding: the sheet rides up on top of the keyboard instead of hiding behind it
    val typing = LocalTyping.current
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xE6000000).copy(alpha = 0.9f * (1f - rise.value))).tap { onClose() }.imePadding()) {
        // phone on its side with the keyboard up: only who it is and the box to type in
        val tight = maxHeight < 330.u()
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .graphicsLayer { translationY = rise.value * size.height * 1.1f }
                .padding(start = 10.u(), end = 10.u(), bottom = (if (tight) 6 else 24).u())
                .clip(RoundedCornerShape(22.u())).background(Screen0)
                .border(1.dp, Color(0xFF262626), RoundedCornerShape(22.u()))
                .tap { },
        ) {
            // header in the app's sticker colours
            Row(
                Modifier.fillMaxWidth().background(k.bg).padding((if (tight) 8 else 14).u()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (avatar != null) {
                    Image(avatar, null, Modifier.size(44.u()).clip(CircleShape), contentScale = ContentScale.Crop)
                    Box(Modifier.width(10.u()))
                }
                Column(Modifier.weight(1f)) {
                    Box(Modifier.background(k.band).padding(horizontal = 6.u(), vertical = 1.u())) { P(app.uppercase(), FArchivo, 10, k.bandInk, 0.06f) }
                    Box(Modifier.height(4.u()))
                    P(title.ifBlank { app }, FPixel, 22, k.ink, lh = 1.05f)
                }
                P(k.kanji, FPixel, 30, k.ink)
            }
            // the thread: scrolls inside if it's long, so the reply box always fits above the keyboard
            if (!tight) Column(
                Modifier.fillMaxWidth().heightIn(max = 300.u()).dotGrid()
                    .verticalScroll(rememberScrollState(Int.MAX_VALUE)).padding(14.u()),
            ) {
                msgs.takeLast(8).forEach { (who, body, at) ->
                    Row(Modifier.padding(vertical = 3.u())) {
                        P(at, FMono, 9, Color(0xFF555555), modifier = Modifier.width(38.u()).padding(top = 3.u()))
                        Column(Modifier.weight(1f)) {
                            if (who.isNotBlank()) P(who.uppercase(), FPixel, 10, accent, 0.06f)
                            P(body, FPixel, 15, Color(0xFFDADADA), lines = 6, lh = 1.25f)
                        }
                    }
                }
            }
            Column(Modifier.padding(start = 14.u(), end = 14.u(), top = (if (tight) 8 else 0).u(), bottom = (if (tight) 8 else 14).u())) {
                if (reply != null) {
                    if (!tight) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.u())) {
                        items(QUICK) { q -> Chip(q, false, accent) { send(q) } }
                    }
                    Box(Modifier.height(8.u()))
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFF151515), RoundedCornerShape(14.u()))
                            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(14.u()))
                            .padding(start = 12.u(), end = 6.u(), top = 6.u(), bottom = 6.u()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) P("REPLY TO ${title.uppercase().take(18)}…", FPixel, 13, Color(0xFF555555))
                            BasicTextField(
                                text, { text = it },
                                textStyle = TextStyle(fontFamily = FPixel, fontSize = 15.us(), color = C.Paper),
                                cursorBrush = SolidColor(accent), maxLines = 4, modifier = Modifier.fillMaxWidth().focusRequester(field),
                            )
                            if (typing != null) Box(Modifier.matchParentSize().tap { typing(sbn.key) })
                        }
                        Box(
                            Modifier.size(38.u()).background(if (text.isBlank()) Color(0xFF2A2A2A) else accent, CircleShape).tap("send") { send(text) },
                            contentAlignment = Alignment.Center,
                        ) { P("▸", FArchivo, 16, Screen0) }
                    }
                    Box(Modifier.height(10.u()))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.u())) {
                    Chip("✓ MARK READ", false, accent) { if (read != null) Notifs.act(c, read) else Notifs.dismiss(sbn); onClose() }
                    Chip("↗ OPEN", false, accent) { Notifs.open(c, sbn); onClose() }
                    Chip("Zz", snooze, Led) { snooze = !snooze }
                    if (sbn.isClearable) Chip("✕", false, accent) { Notifs.dismiss(sbn); onClose() }
                }
                AnimatedVisibility(snooze, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    LazyRow(Modifier.padding(top = 8.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                        items(SNOOZE) { (label, code) -> Chip(label, false, Led) { Notifs.snooze(sbn, snoozeMs(code)); onClose() } }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberAvatar(sbn: StatusBarNotification): androidx.compose.ui.graphics.ImageBitmap? {
    val c = LocalContext.current
    return remember(sbn.key, sbn.postTime) {
        try { sbn.notification.getLargeIcon()?.loadDrawable(c)?.toBitmap(96, 96)?.asImageBitmap() } catch (_: Exception) { null }
    }
}

/** Faint LED dot grid behind a board or tile. */
private fun Modifier.dotGrid(color: Color = Color(0xFF141414)) = this.then(
    Modifier.drawBehind {
        val step = 4.dp.toPx()
        var y = step / 2
        while (y < size.height) {
            var x = step / 2
            while (x < size.width) { drawCircle(color, 0.7.dp.toPx(), Offset(x, y)); x += step }
            y += step
        }
    },
)

/**
 * Time left, from the phone's own estimate: "4H20 LEFT" while running down, "FULL 35M" on the
 * charger. Null if the phone doesn't share one.
 */
private fun batteryLeft(c: Context, @Suppress("UNUSED_PARAMETER") st: SysState): String? = try {
    val bm = c.getSystemService(android.os.BatteryManager::class.java)
    fun fmt(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "${m / 60}H${(m % 60).toString().padStart(2, '0')}" else "${m}M" }
    val ch = Charge.now.value
    if (ch != null || bm.isCharging) {
        if (ch?.full == true) "FULL" else ch?.left?.let { "FULL IN $it" } ?: "CHARGING"
    } else {
        val d = c.getSystemService(android.os.PowerManager::class.java).batteryDischargePrediction
        d?.toMillis()?.takeIf { it > 0 }?.let { "${fmt(it)} LEFT" }
    }
} catch (_: Exception) { null }

/** Fades and drops in, a beat after the one before it. */
@Composable
private fun Appear(i: Int, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { delay(i * 45L); a.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 380f)) }
    Box(Modifier.graphicsLayer { alpha = a.value; translationY = (1f - a.value) * -36.dp.toPx() }) { content() }
}

/** A launcher tile: flat colour, square-ish corners, Anton title, mono caption. */
@Composable
private fun LTile(
    bg: Color, modifier: Modifier, onTap: () -> Unit, onLong: (() -> Unit)? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    // one detector for the tile's whole life, always calling the newest action: the panel refreshes
    // every second or so, and restarting the detector then would cancel a hold halfway
    val tapNow by androidx.compose.runtime.rememberUpdatedState(onTap)
    val holdNow by androidx.compose.runtime.rememberUpdatedState(onLong)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        modifier.face(bg).pointerInput(Unit) {
            detectTapGestures(
                onTap = { tapNow() },
                onLongPress = {
                    holdNow?.let { h -> haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); h() }
                },
            )
        },
        content = content,
    )
}

/** Runs [block] only while this is really on screen: stops when the phone locks, starts again when it's back. */
@Composable
internal fun WhileOn(key: Any? = Unit, block: suspend () -> Unit) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(owner, key) { owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { block() } }
}

/** The colours these switches wear everywhere: blue Bluetooth, green signal, yellow light… */
private object K {
    val Wifi = C.Cyan
    val Bt = Color(0xFF1F5BFF)
    val Data = Color(0xFF1FD655)
    val Sun = Color(0xFFFFD60A)
    val Pin = Color(0xFFFF3B30)
}

private fun dark(bg: Color) = bg == C.Panel || bg == C.Ink || bg == Screen0

/** A tile's colour as a line on black: deep blue and purple lifted, paper toned down. */
private fun lineOf(bg: Color): Color = when {
    dark(bg) -> Color(0xFF8E8E88)
    bg == Cream -> Color(0xFFC9C3AC)
    else -> nightAccent(bg).let { if (it.luminance() < 0.2f) lerp(it, Color.White, 0.35f) else it }
}

/** Text on a tile: black or paper by day, the tile's own colour at night. */
@Composable
private fun inkOn(bg: Color) = when {
    LocalNight.current -> lineOf(bg)
    dark(bg) || bg == C.Purple || bg == K.Bt -> C.Paper
    else -> C.Ink
}

/** The tile's face: filled by day; at night black with an outline, grey when it's switched off. */
@Composable
private fun Modifier.face(bg: Color, radius: Int = 6): Modifier {
    val shape = RoundedCornerShape(radius.u())
    return if (!LocalNight.current) clip(shape).background(bg)
    else clip(shape).background(Color.Black).border(1.5f.u(), if (dark(bg)) Color(0xFF34342F) else lineOf(bg), shape)
}

/** Swipe down on the right half: the switches, the launcher's own colours. */
@Composable
fun PanelScreen(start: String? = null, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    var st by remember { mutableStateOf(read(app)) }
    var tick by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf(start) } // wifi | bt | data | out
    LaunchedEffect(Unit) { Sys.watchTorch(app) }
    WhileOn(tick) { while (true) { st = read(app); delay(1200) } }
    fun poke() { st = read(app); tick++ }
    Box(Modifier.fillMaxSize()) {
        PanelFrame(go) {
            item { Appear(0) { Deck(st, onChange = { poke() }) { sheet = it } } }
            item { Appear(1) { TileGrid(st, onChange = { poke() }) { sheet = it } } }
        }
        val s = sheet
        if (s != null) {
            BackHandler { sheet = null }
            Sheet(onClose = { sheet = null }) {
                when {
                    s.startsWith("wifi|") -> PasswordSheet(s.substringAfter('|')) { sheet = "wifi" }
                    s == "wifi" -> WifiSheet(st)
                    s == "bt" -> BtSheet { sheet = it }
                    s == "pair" -> PairSheet { sheet = "bt" }
                    s == "data" -> DataSheet()
                    else -> OutputSheet()
                }
            }
        }
    }
}

/* ---- settings deck ---- */

/** Mosaic on the left, the tall light on the right. */
@Composable
private fun Deck(st: SysState, onChange: () -> Unit, onSheet: (String) -> Unit) {
    val c = LocalContext.current
    val ssid = remember(st) { Links.ssid(c) }
    val bt = remember(st) { Links.btConnected(c) }
    val carrier = remember { Links.carrier(c) }
    Row(Modifier.fillMaxWidth().height(372.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
        Column(Modifier.weight(2.1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.u())) {
            WifiTile(st, ssid, Modifier.fillMaxWidth().height(112.u()), { onSheet("wifi") }) { onSheet("wifi") }
            Row(Modifier.fillMaxWidth().height(104.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                LinkTile("BLUETOOTH", "ブルートゥース", "bt", K.Bt, st.bt, if (!st.bt) "OFF" else bt ?: "ON",
                    Modifier.weight(1f), { onSheet("bt") }) { onSheet("bt") }
                val cell = st.link == "CELL"
                LinkTile("DATA", "通信", "data", K.Data, cell, carrier.ifBlank { if (cell) "MOBILE" else "IDLE" },
                    Modifier.weight(1f), { onSheet("data") }) { onSheet("data") }
            }
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                ModeTile(st, Modifier.weight(1f).fillMaxHeight(), onChange)
                BrightDial(st, Modifier.weight(1f).fillMaxHeight(), onChange)
            }
        }
        // reads the live state: the tap handler outlives the screen it was made with
        PosterTorch(st, Modifier.weight(1f).fillMaxHeight()) { onChange() }
    }
}

/** The big one: the network's name, over waves that run across the tile. */
@Composable
private fun WifiTile(st: SysState, ssid: String?, modifier: Modifier, onTap: () -> Unit, onLong: () -> Unit) {
    val bg = if (st.wifi) K.Wifi else C.Panel
    val ink = inkOn(bg)
    LTile(bg, modifier, onTap, onLong) {
        SgIcon("wifi", 70, if (st.wifi) ink else K.Wifi, Modifier.align(Alignment.BottomEnd).padding(end = 10.u(), bottom = 4.u()))
        Column(Modifier.fillMaxSize().padding(10.u())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                P("WI-FI", FAnton, 34, ink, lh = 1f)
                P("無線", FPixel, 18, ink, modifier = Modifier.padding(start = 8.u()))
                Box(Modifier.weight(1f))
                P("NETWORKS ▸", FMono, 7, ink.copy(alpha = 0.7f), 0.08f)
            }
            Box(Modifier.weight(1f))
            val name = when { st.link == "WIFI" -> ssid ?: "CONNECTED"; st.wifi -> "SEARCHING"; else -> "OFF" }
            Box(Modifier.background(ink).padding(horizontal = 6.u(), vertical = 2.u())) { P(name.uppercase().take(18), FMono, 10, if (LocalNight.current) Color.Black else bg, 0.04f) }
        }
    }
}

@Composable
private fun LinkTile(name: String, jp: String, icon: String, color: Color, on: Boolean, state: String, modifier: Modifier, onTap: () -> Unit, onLong: () -> Unit) {
    val bg = if (on) color else C.Panel
    val ink = inkOn(bg)
    LTile(bg, modifier.fillMaxHeight(), onTap, onLong) {
        Column(Modifier.fillMaxSize().padding(9.u())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SgIcon(icon, 30, if (on) ink else if (LocalNight.current) lineOf(color) else color)
                Box(Modifier.weight(1f))
                P(jp, FPixel, if (jp.length > 3) 10 else 18, ink)
            }
            Box(Modifier.weight(1f))
            P(name, FAnton, 24, ink, lh = 1f)
            P(state.uppercase(), FMono, 8, ink.copy(alpha = 0.85f), 0.04f, modifier = Modifier.padding(top = 3.u()))
        }
    }
}

/** Ringer on paper; the strip along the bottom is Do Not Disturb. */
@Composable
private fun ModeTile(st: SysState, modifier: Modifier, onChange: () -> Unit) {
    val c = LocalContext.current
    val (mode, kanji) = when (st.ringer) {
        AudioManager.RINGER_MODE_SILENT -> "SILENT" to "静音"
        AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE" to "振動"
        else -> "RING" to "通常"
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.u())) {
        LTile(C.Paper, Modifier.fillMaxWidth().weight(1f), { Sys.cycleRinger(c); onChange() }) {
            Column(Modifier.fillMaxSize().padding(9.u())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SgIcon(when (mode) { "RING" -> "ring"; "VIBRATE" -> "vibrate"; else -> "silent" }, 30, inkOn(C.Paper))
                    Box(Modifier.weight(1f))
                    P(kanji, FPixel, 20, C.Red, lh = 1f)
                }
                Box(Modifier.weight(1f))
                P(mode, FAnton, 28, inkOn(C.Paper), lh = 1f)
            }
        }
        LTile(if (st.dnd) C.Purple else C.Panel, Modifier.fillMaxWidth().height(38.u()), { Sys.toggleDnd(c); onChange() }) {
            Row(Modifier.fillMaxSize().padding(horizontal = 9.u()), verticalAlignment = Alignment.CenterVertically) {
                val ink = inkOn(if (st.dnd) C.Purple else C.Panel)
                SgIcon("moon", 18, if (st.dnd) ink else if (LocalNight.current) lineOf(C.Purple) else C.Purple)
                Box(Modifier.width(6.u()))
                P(if (st.dnd) "DND ON" else "DND OFF", FAnton, 15, ink, modifier = Modifier.weight(1f))
                P("停止", FPixel, 14, ink)
            }
        }
    }
}

/** Brightness: drag up or down anywhere on it, tap AUTO. */
@Composable
private fun BrightDial(st: SysState, modifier: Modifier, onChange: () -> Unit) {
    val c = LocalContext.current
    var bright by remember { mutableFloatStateOf(st.bright) }
    var dragging by remember { mutableStateOf(false) }
    if (!dragging) bright = st.bright
    Column(
        modifier.face(C.Panel)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { if (!Sys.canWrite(c)) Sys.askWrite(c) else dragging = true },
                    onDragEnd = { dragging = false; onChange() },
                    onDragCancel = { dragging = false },
                ) { ch, dy ->
                    if (!dragging) return@detectVerticalDragGestures
                    ch.consume()
                    bright = (bright - dy / (size.height * 1.4f)).coerceIn(0.01f, 1f)
                    Sys.setBrightness(c, bright)
                }
            }
            .padding(9.u()),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SgIcon("sun", 22, K.Sun)
            P("輝度", FPixel, 14, K.Sun, modifier = Modifier.weight(1f).padding(start = 5.u()))
            Box(
                Modifier.background(if (st.auto) K.Sun else Color.Transparent).border(1.dp, K.Sun)
                    .tap("auto") { Sys.toggleAuto(c); onChange() }.padding(horizontal = 5.u(), vertical = 2.u()),
            ) { P("AUTO", FMono, 8, if (st.auto) C.Ink else K.Sun) }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension * 0.44f
                // forty ticks round the dial, lit up to the level
                for (i in 0..39) {
                    val a = Math.toRadians(135.0 + 270.0 * i / 39)
                    val on = i / 39f <= bright
                    val dir = Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
                    drawLine(if (on) K.Sun else C.Dim, center + dir * (r * 0.78f), center + dir * r, 2.dp.toPx())
                }
            }
            P("${(bright * 100).roundToInt()}", FAnton, 26, C.Paper, lh = 1f)
        }
        P("BRIGHT ▲▼", FMono, 7, C.Grey, 0.06f)
    }
}

/** Under the deck: sound and battery wide, then the small jumps. */
@Composable
private fun TileGrid(st: SysState, onChange: () -> Unit, onSheet: (String) -> Unit) {
    val c = LocalContext.current
    val battery by rememberBattery()
    rememberCharge()
    var pop by remember { mutableStateOf(VolumePop.on(c)) }
    var swap by remember { mutableStateOf(ShadeSwap.on(c)) }
    val now = remember(st) { Audio.current(c) }
    val out = now.name
    val away = now.kind != "PHONE"
    Column(verticalArrangement = Arrangement.spacedBy(6.u())) {
        Row(Modifier.fillMaxWidth().height(104.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
            // tap: where the sound goes · hold: our volume pop-up on/off
            LTile(C.Magenta, Modifier.weight(1f).fillMaxHeight(), { onSheet("out") }, { pop = !pop; VolumePop.set(c, pop) }) {
                SgIcon(if (away) "phones" else "speaker", 40, inkOn(C.Magenta), Modifier.align(Alignment.TopEnd).padding(top = 8.u(), end = 8.u()))
                Column(Modifier.fillMaxSize().padding(9.u())) {
                    P("音声出力", FPixel, 14, inkOn(C.Magenta))
                    Box(Modifier.weight(1f))
                    P(out.uppercase(), FAnton, 22, inkOn(C.Magenta), lh = 1f)
                    P("VOL ${(st.vol * 100).roundToInt()} · POP-UP ${if (pop) "ON" else "OFF"}", FMono, 7, inkOn(C.Magenta), 0.04f, modifier = Modifier.padding(top = 3.u()))
                }
            }
            val bg = if (battery <= 15) C.Red else C.Lime
            LTile(bg, Modifier.weight(1f).fillMaxHeight(), { Sys.open(c, Intent.ACTION_POWER_USAGE_SUMMARY) }) {
                Column(Modifier.fillMaxSize().padding(9.u())) {
                    Row(verticalAlignment = Alignment.CenterVertically) { SgIcon("battery", 26, inkOn(bg)); P("電池", FPixel, 14, inkOn(bg), modifier = Modifier.weight(1f).padding(start = 3.u())); batteryLeft(c, st)?.let { P(it, FMono, 9, inkOn(bg), 0.04f) } }
                    Box(Modifier.weight(1f))
                    P("$battery%", FAnton, 34, inkOn(bg), lh = 1f)
                    Row(Modifier.padding(top = 4.u()), horizontalArrangement = Arrangement.spacedBy(2.u())) {
                        for (i in 0 until 10) Box(Modifier.weight(1f).height(8.u()).background(if (battery > i * 10) inkOn(bg) else if (LocalNight.current) Color(0xFF2A2A28) else Color(0x33000000)))
                    }
                }
            }
        }
        val sw = remember(st) { Switches(c) }
        val all = listOf(
            Jump("ROTATE", "回転", "rotate", C.Paper, st.rotate, { Sys.toggleRotate(c); onChange() }),
            Jump("HOTSPOT", "共有", "hotspot", K.Data, sw.hotspot, { Flip.go(c, "hotspot") }, { Sys.open(c, "android.settings.TETHER_SETTINGS") }),
            Jump("NFC", "決済", "nfc", C.Cyan, sw.nfc, { Flip.go(c, "nfc") }),
            Jump("PLANE", "飛行", "plane", C.Orange, sw.plane, { Flip.go(c, "plane") }),
            Jump("GPS", "位置", "pin", K.Pin, sw.gps, { Flip.go(c, "gps") }),
            Jump("APPS", "一覧", "apps", C.Purple, true, { Sys.open(c, Settings.ACTION_APPLICATION_SETTINGS) }),
            Jump("SHADE", "通知", "shade", C.Lime, swap, { Shade.open(c) }, { swap = !swap; ShadeSwap.set(c, swap) }),
            Jump("SETTINGS", "設定", "gear", C.Grey, true, { Sys.open(c, Settings.ACTION_SETTINGS) }),
        )
        all.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.u())) {
                row.forEach { s ->
                    // on: the whole tile in its colour · off: dark, with just the symbol coloured
                    val bg = if (s.on) s.color else C.Panel
                    val ink = inkOn(bg)
                    LTile(bg, Modifier.weight(1f).aspectRatio(1f), s.tap, s.hold) {
                        Column(Modifier.fillMaxSize().padding(8.u())) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                SgIcon(s.icon, 26, if (s.on) ink else if (LocalNight.current) lineOf(s.color) else s.color)
                                Box(Modifier.weight(1f))
                                P(s.jp, FPixel, 14, ink)
                            }
                            Box(Modifier.weight(1f))
                            P(s.name, FAnton, 16, ink, lh = 1f)
                        }
                    }
                }
            }
        }
    }
}

private class Jump(
    val name: String, val jp: String, val icon: String, val color: Color, val on: Boolean,
    val tap: () -> Unit, val hold: (() -> Unit)? = null,
)

/** The switches Android lets an app see but not flip. */
private class Switches(c: Context) {
    val plane = Settings.Global.getInt(c.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    val gps = runCatching { c.getSystemService(android.location.LocationManager::class.java).isLocationEnabled }.getOrDefault(false)
    val nfc = runCatching { android.nfc.NfcAdapter.getDefaultAdapter(c)?.isEnabled == true }.getOrDefault(false)
    // not public; reads as off if the phone hides it
    val hotspot = runCatching {
        val w = c.getSystemService(WifiManager::class.java)
        w.javaClass.getMethod("isWifiApEnabled").invoke(w) as Boolean
    }.getOrDefault(false)
}

/** The wave poster: the torch. Lit orange when on. */
@Composable
private fun PosterTorch(st: SysState, modifier: Modifier, onTap: () -> Unit) {
    val c = LocalContext.current
    val dims = remember { Sys.torchMax(c) > 1 }
    var level by remember { mutableFloatStateOf(Sys.torchLevel) }
    var held by remember { mutableStateOf(false) }
    val on = st.torch || held
    // the orange fills the card from the bottom up to the strength, like a slider
    val fill by androidx.compose.animation.core.animateFloatAsState(
        if (on) (if (dims) level else 1f) else 0f, spring(dampingRatio = 0.9f, stiffness = 900f), label = "torch",
    )
    val ink = if (on) Color(0xFFFFE9DC) else Poster
    Box(
        modifier.clip(RoundedCornerShape(6.u())).background(if (LocalNight.current) Color.Black else Color(0xFF2A1408))
            .then(if (LocalNight.current) Modifier.border(1.5f.u(), Poster, RoundedCornerShape(6.u())) else Modifier)
            // tap: straight to 100%, tap again: off
            .tap {
                if (Sys.torchOn) Sys.torch(c, false)
                else { level = 1f; Sys.torchLevel = 1f; Sys.torch(c, true) }
                onTap()
            }
            // drag anywhere on it: up = brighter, all the way down = off
            .pointerInput(dims) {
                detectVerticalDragGestures(
                    onDragStart = { held = true },
                    onDragEnd = { held = false },
                    onDragCancel = { held = false },
                ) { ch, _ ->
                    ch.consume()
                    val f = 1f - ch.position.y / size.height
                    if (f < 0.06f) {
                        if (Sys.torchOn) Sys.torch(c, false)
                        held = false
                    } else {
                        level = f.coerceIn(0.06f, 1f)
                        if (dims) Sys.torchStrength(c, level) else if (!Sys.torchOn) Sys.torch(c, true)
                        held = true
                    }
                }
            },
    ) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(fill).background(if (LocalNight.current) Poster.copy(alpha = 0.45f) else Poster))
        Column(Modifier.fillMaxSize().padding(10.u())) {
            P("light", FArchivo, 26, ink, -0.02f, lh = 1f)
            P(
                if (on) (if (dims) "ON ● ${(level * 100).roundToInt()}%" else "TORCH ● ON") else "TORCH ○ OFF",
                FMono, 7, ink, 0.06f, modifier = Modifier.padding(top = 4.u()),
            )
            P(if (dims) "SLIDE ▲▼" else "TAP ●", FMono, 6, ink.copy(alpha = 0.7f), 0.08f, modifier = Modifier.padding(top = 2.u()))
            Box(Modifier.weight(1f))
            P("懐", FPixel, 44, ink, lh = 1f)
            P("中", FPixel, 44, ink, lh = 1f)
            P("電", FPixel, 44, ink, lh = 1f)
            P("灯", FPixel, 44, ink, lh = 1f)
        }
    }
}

/* ---- the hold sheets ---- */

@Composable
private fun Sheet(onClose: () -> Unit, content: @Composable () -> Unit) {
    val rise = remember { Animatable(1f) }
    LaunchedEffect(Unit) { rise.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 420f)) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.75f * (1f - rise.value))).tap { onClose() }) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .graphicsLayer { translationY = rise.value * size.height * 1.1f }
                .padding(start = 8.u(), end = 8.u(), bottom = 20.u())
                .clip(RoundedCornerShape(10.u())).background(C.Ink)
                .border(1.dp, C.Panel, RoundedCornerShape(10.u()))
                .heightIn(max = 560.u())
                .imePadding()
                .tap { }
                .verticalScroll(rememberScrollState())
                .padding(14.u()),
        ) { content() }
    }
}

@Composable
private fun SheetHead(title: String, jp: String, accent: Color, sub: String) {
    Row(verticalAlignment = Alignment.Bottom) {
        P(title, FAnton, 34, accent, lh = 1f)
        P(jp, FPixel, 16, accent, modifier = Modifier.padding(start = 8.u(), bottom = 4.u()))
        Box(Modifier.weight(1f))
        P(sub, FMono, 9, C.Grey, 0.08f, modifier = Modifier.padding(bottom = 4.u()))
    }
    Box(Modifier.padding(vertical = 10.u()).fillMaxWidth().height(2.u()).background(accent))
}

@Composable
private fun Row2(left: String, right: String, accent: Color, strong: Boolean = false, onTap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().face(if (strong) accent else C.Panel).tap(left + right) { onTap() }
            .padding(horizontal = 12.u(), vertical = 11.u()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        P(left, FArchivo, 15, if (strong) inkOn(accent) else if (LocalNight.current) Color(0xFFD6D6CF) else C.Paper, modifier = Modifier.weight(1f))
        P(right, FMono, 9, if (strong) inkOn(accent) else C.Grey, 0.06f)
    }
    Box(Modifier.height(6.u()))
}

@Composable
private fun SheetButton(label: String, bg: Color, modifier: Modifier = Modifier, onTap: () -> Unit) {
    Box(
        modifier.face(bg).tap(label) { onTap() }.padding(vertical = 12.u()),
        contentAlignment = Alignment.Center,
    ) { P(label, FAnton, 16, inkOn(bg)) }
}

@Composable
private fun WifiSheet(st: SysState) {
    val c = LocalContext.current
    var granted by remember { mutableStateOf(Links.hasLocation(c)) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted = it }
    var nets by remember { mutableStateOf(Links.scan(c)) }
    LaunchedEffect(granted) { if (granted) { Links.startScan(c); repeat(6) { delay(1500); nets = Links.scan(c) } } }
    val here = Links.ssid(c)
    SheetHead("WI-FI", "無線", K.Wifi, if (st.wifi) "ON · ${nets.size} NEARBY" else "OFF")
    if (!granted) {
        P("Android only shows network names to apps with location access.", FArchivo, 13, C.Grey, lines = 3)
        Box(Modifier.height(8.u()))
        SheetButton("ALLOW · SEE NETWORKS", K.Wifi, Modifier.fillMaxWidth()) { ask.launch(android.Manifest.permission.ACCESS_FINE_LOCATION) }
    } else {
        nets.forEach { n ->
            val me = n.ssid == here
            Row2(n.ssid, (if (me) "CONNECTED · " else "") + "▂▄▆█".take(n.bars) + (if (n.locked) " 🔒" else ""), K.Wifi, me) {
                if (!me) { if (LockService.instance != null) Robot.join(c, n.ssid) else Sys.open(c, Settings.Panel.ACTION_WIFI) }
            }
        }
        if (nets.isEmpty()) P("SCANNING… (NEEDS WI-FI AND LOCATION ON)", FMono, 10, C.Grey, 0.04f, lines = 2)
    }
    Box(Modifier.height(8.u()))
    Row(horizontalArrangement = Arrangement.spacedBy(8.u())) {
        SheetButton(if (st.wifi) "TURN OFF" else "TURN ON", K.Wifi, Modifier.weight(1f)) { Flip.go(c, "wifi") }
        // the QR share of the password lives in the network's own page
        SheetButton("SHARE PASSWORD", C.Panel, Modifier.weight(1f)) { Sys.open(c, Settings.ACTION_WIFI_SETTINGS) }
    }
}

/** A network we haven't been on: its password, typed here. It goes to the phone and is kept nowhere. */
@Composable
private fun PasswordSheet(ssid: String, back: () -> Unit) {
    val c = LocalContext.current
    var pass by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(350); runCatching { focus.requestFocus() } }
    fun send() { if (pass.length >= 8) Robot.join(c, ssid, pass) }
    SheetHead("PASSWORD", "暗号", K.Wifi, ssid.uppercase().take(22))
    BasicTextField(
        pass, { pass = it.replace("\n", "") },
        Modifier.fillMaxWidth().focusRequester(focus).face(C.Panel).padding(14.u()),
        singleLine = true,
        textStyle = TextStyle(fontFamily = FMono, fontSize = 18.us(), color = K.Wifi),
        cursorBrush = SolidColor(K.Wifi),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false, keyboardType = androidx.compose.ui.text.input.KeyboardType.Password, imeAction = androidx.compose.ui.text.input.ImeAction.Go),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { send() }),
    )
    Box(Modifier.height(8.u()))
    Row(horizontalArrangement = Arrangement.spacedBy(8.u())) {
        SheetButton("BACK", C.Panel, Modifier.weight(1f)) { back() }
        SheetButton(if (pass.length < 8) "8 LETTERS OR MORE" else "JOIN", K.Wifi, Modifier.weight(2f)) { send() }
    }
}

@Composable
private fun BtSheet(go: (String) -> Unit) {
    val c = LocalContext.current
    val rope = LocalRope.current
    var granted by remember { mutableStateOf(Links.hasBt(c)) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted = it }
    var devs by remember(granted) { mutableStateOf(Links.bonded(c)) }
    var on by remember { mutableStateOf(Sys.bt(c)) }
    WhileOn(granted) { while (granted) { delay(2000); devs = Links.bonded(c); on = Sys.bt(c) } }
    SheetHead("BLUETOOTH", "接続", K.Bt, if (on) "${devs.count { it.connected }} CONNECTED" else "OFF")
    if (!granted && Build.VERSION.SDK_INT >= 31) {
        P("Let the launcher see your paired devices.", FArchivo, 13, C.Grey)
        Box(Modifier.height(8.u()))
        SheetButton("ALLOW · SEE DEVICES", K.Bt, Modifier.fillMaxWidth()) { ask.launch(android.Manifest.permission.BLUETOOTH_CONNECT) }
    } else {
        devs.sortedByDescending { it.connected }.forEach { d ->
            Row2(d.name, (d.battery?.let { "$it% · " } ?: "") + if (d.connected) "ON · TAP = LET GO" else "TAP = CONNECT", K.Bt, d.connected) {
                if (LockService.instance != null) Robot.device(c, d.name, !d.connected) else Sys.open(c, Settings.ACTION_BLUETOOTH_SETTINGS)
            }
        }
        if (devs.isEmpty()) P("NO PAIRED DEVICES", FMono, 10, C.Grey, 0.08f)
    }
    Box(Modifier.height(8.u()))
    Row(horizontalArrangement = Arrangement.spacedBy(8.u())) {
        SheetButton(if (on) "TURN OFF" else "TURN ON", K.Bt, Modifier.weight(1f)) { Flip.go(c, "bt") }
        SheetButton("PAIR NEW", C.Panel, Modifier.weight(1f)) {
            // the layer over other apps can't ask for permissions; the screen can
            if (rope != null && !Bt.canScan(c)) { ShadeActivity.open(c, false, "pair"); rope.close() } else go("pair")
        }
        SheetButton("SOUND OUT", C.Panel, Modifier.weight(1f)) { go("out") }
    }
}

@Composable
private fun PairSheet(back: () -> Unit) {
    val c = LocalContext.current
    var can by remember { mutableStateOf(Bt.canScan(c)) }
    var round by remember { mutableIntStateOf(0) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { can = it }
    DisposableEffect(can, round) { if (can) Bt.look(c); onDispose { Bt.stop(c) } }
    val found = Bt.found.value
    SheetHead("PAIR NEW", "探索", K.Bt, if (can) "${found.size} FOUND" else "")
    if (!can) {
        P("Let the launcher look for devices nearby.", FArchivo, 13, C.Grey)
        Box(Modifier.height(8.u()))
        SheetButton("ALLOW · LOOK AROUND", K.Bt, Modifier.fillMaxWidth()) { ask.launch(android.Manifest.permission.BLUETOOTH_SCAN) }
    } else {
        found.forEach { f -> Row2(f.name, f.state, K.Bt, f.state.startsWith("PAIRED")) { f.device?.let { Bt.pair(c, it) } } }
        if (found.isEmpty()) P("LOOKING… PUT IT IN PAIRING MODE", FMono, 10, C.Grey, 0.04f, lines = 2)
    }
    Box(Modifier.height(8.u()))
    Row(horizontalArrangement = Arrangement.spacedBy(8.u())) {
        SheetButton("BACK", C.Panel, Modifier.weight(1f)) { back() }
        if (can) SheetButton("LOOK AGAIN", K.Bt, Modifier.weight(1f)) { round++ }
    }
}

@Composable
private fun DataSheet() {
    val c = LocalContext.current
    var on by remember { mutableStateOf(Flip.all.getValue("data").on(c)) }
    var hot by remember { mutableStateOf(Flip.all.getValue("hotspot").on(c)) }
    WhileOn { while (true) { delay(1500); on = Flip.all.getValue("data").on(c); hot = Flip.all.getValue("hotspot").on(c) } }
    val used by androidx.compose.runtime.produceState<String?>(null) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Links.monthData(c) } }
    SheetHead("DATA", "通信", K.Data, Links.carrier(c).uppercase().ifBlank { "MOBILE" })
    Row2("Mobile data", when (on) { true -> "ON · TAP = OFF"; false -> "OFF · TAP = ON"; null -> "TAP = FLIP" }, K.Data, on == true) { Flip.go(c, "data") }
    Row2("Hotspot", when (hot) { true -> "ON · TAP = OFF"; false -> "OFF · TAP = ON"; null -> "TAP = FLIP" }, K.Data, hot == true) { Flip.go(c, "hotspot") }
    Row2("Used this month", used ?: "—", K.Data) { Sys.open(c, "android.settings.DATA_USAGE_SETTINGS") }
    Box(Modifier.height(8.u()))
    P("THE PHONE'S OWN PAGES", FMono, 8, C.Grey, 0.08f)
    Box(Modifier.height(6.u()))
    Row(horizontalArrangement = Arrangement.spacedBy(8.u())) {
        SheetButton("HOTSPOT NAME · QR", C.Panel, Modifier.weight(1f)) { Sys.open(c, "android.settings.TETHER_SETTINGS") }
        SheetButton("SIM · ROAMING", C.Panel, Modifier.weight(1f)) { Sys.open(c, Settings.ACTION_DATA_ROAMING_SETTINGS) }
    }
}

@Composable
private fun OutputSheet() {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val rope = LocalRope.current
    var outs by remember { mutableStateOf(Audio.outputs(c)) }
    var now by remember { mutableStateOf(Audio.current(c)) }
    var away by remember { mutableStateOf(Audio.asleep(c)) }
    var ours by remember { mutableStateOf(Route.able(c)) }
    var going by remember { mutableStateOf<String?>(null) }
    WhileOn { while (true) { delay(1200); outs = Audio.outputs(c); now = Audio.current(c); away = Audio.asleep(c); if (!ours) ours = Route.able(c) } }
    SheetHead("SOUND OUT", "音声出力", C.Magenta, "${outs.size} AVAILABLE")
    outs.forEach { o ->
        val me = Audio.isAt(now, o)
        Row2(o.name, if (me) "PLAYING HERE ●" else if (going == o.name) "MOVING…" else o.kind, C.Magenta, me) {
            if (!Audio.isAt(Audio.current(c), o) && going == null) scope.launch {
                going = o.name
                val there = Route.move(c, o)
                now = Audio.current(c)
                going = null
                if (!there) { if (LockService.instance != null) Robot.sound(c, o) else Audio.openSwitcher(c) }
            }
        }
    }
    // paired but not here: connecting it brings the sound along
    away.forEach { n -> Row2(n, "TAP = CONNECT", C.Magenta) { if (LockService.instance != null) Robot.device(c, n, true) else Sys.open(c, Settings.ACTION_BLUETOOTH_SETTINGS) } }
    if (!ours && Build.VERSION.SDK_INT >= 35) {
        Box(Modifier.height(8.u()))
        SheetButton("MAKE IT INSTANT · ONE TIME", C.Magenta, Modifier.fillMaxWidth()) {
            rope?.close()
            try { c.startActivity(Intent(c, SoundPermit::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
        }
        Box(Modifier.height(6.u()))
        P("Android only lets a watch's app move sound. It asks to link one of your paired devices to SG as a \"watch\", then to allow \"Change media output\".", FArchivo, 12, C.Grey, lines = 4)
    }
    Box(Modifier.height(8.u()))
    SheetButton("THE PHONE'S LIST", C.Panel, Modifier.fillMaxWidth()) { Audio.openSwitcher(c) }
}

/* ---- what the sheets read ---- */

internal object Links {
    class Net(val ssid: String, val bars: Int, val locked: Boolean)
    class Dev(val name: String, val connected: Boolean, val battery: Int?)
    /** Only for the pictures in the tests. */
    internal var demo: List<Dev>? = null

    fun hasLocation(c: Context) = androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
    fun hasBt(c: Context) = Build.VERSION.SDK_INT < 31 ||
        androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    fun ssid(c: Context): String? = try {
        val s = c.getSystemService(WifiManager::class.java).connectionInfo?.ssid?.trim('"')
        s?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
    } catch (_: Exception) { null }

    @Suppress("DEPRECATION")
    fun startScan(c: Context) { try { c.getSystemService(WifiManager::class.java).startScan() } catch (_: Exception) {} }

    fun scan(c: Context): List<Net> = try {
        if (!hasLocation(c)) emptyList()
        else c.getSystemService(WifiManager::class.java).scanResults
            .filter { !it.SSID.isNullOrBlank() }
            .groupBy { it.SSID }.map { (k, v) -> v.maxBy { it.level }.let { r ->
                Net(k, WifiManager.calculateSignalLevel(r.level, 4) + 1, r.capabilities.contains("WPA") || r.capabilities.contains("WEP") || r.capabilities.contains("SAE"))
            } }
            .sortedByDescending { it.bars }.take(14)
    } catch (_: Exception) { emptyList() }

    fun carrier(c: Context): String = try {
        c.getSystemService(android.telephony.TelephonyManager::class.java)?.networkOperatorName ?: ""
    } catch (_: Exception) { "" }

    @android.annotation.SuppressLint("MissingPermission")
    fun bonded(c: Context): List<Dev> = demo ?: try {
        val playing = Audio.outputs(c).filter { it.kind == "BLUETOOTH" }.map { it.name }
        if (!hasBt(c)) emptyList()
        else c.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter?.bondedDevices?.map { d ->
            // Android has no public "is it connected"; if the hidden one is blocked, anything we can play sound on counts
            val connected = runCatching { d.javaClass.getMethod("isConnected").invoke(d) as Boolean }.getOrDefault(false) ||
                playing.any { it.equals(d.name, true) }
            val battery = runCatching { (d.javaClass.getMethod("getBatteryLevel").invoke(d) as Int).takeIf { it in 0..100 } }.getOrNull()
            Dev(d.name ?: d.address, connected, battery)
        } ?: emptyList()
    } catch (_: Exception) { emptyList() }

    /** Mobile data since the 1st, from the phone's own books (needs usage access, which INDEX already has). */
    @Suppress("DEPRECATION")
    fun monthData(c: Context): String? = try {
        val from = java.time.LocalDate.now().withDayOfMonth(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val b = c.getSystemService(android.app.usage.NetworkStatsManager::class.java).querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, from, System.currentTimeMillis())
        val mb = (b.rxBytes + b.txBytes) / 1e6
        if (mb >= 1000) "%.1f GB".format(java.util.Locale.US, mb / 1000) else "${mb.roundToInt()} MB"
    } catch (_: Exception) { null }

    fun btConnected(c: Context): String? = bonded(c).firstOrNull { it.connected }?.name
}

internal object Audio {
    class Out(val name: String, val kind: String, val type: Int)
    internal var demo: List<Out>? = null

    fun isAt(now: Out, o: Out) = now.kind == o.kind && (o.kind == "PHONE" || now.name.equals(o.name, true))

    /** Paired speakers and headphones that aren't connected. */
    fun asleep(c: Context): List<String> {
        val here = Links.bonded(c).filter { it.connected }.map { it.name.lowercase() } + outputs(c).map { it.name.lowercase() }
        val all = Links.demo?.map { it.name } ?: if (Links.hasBt(c)) Bt.bonded(c).filter { Bt.sounds(it) }.map { Bt.name(it) } else emptyList()
        return all.filter { it.lowercase() !in here }
    }

    private fun kind(t: Int) = when (t) {
        android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "PHONE"
        android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, android.media.AudioDeviceInfo.TYPE_BLE_HEADSET, android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLUETOOTH"
        android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES, android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET -> "WIRED"
        android.media.AudioDeviceInfo.TYPE_USB_HEADSET, android.media.AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
        android.media.AudioDeviceInfo.TYPE_HDMI -> "HDMI"
        else -> ""
    }

    fun outputs(c: Context): List<Out> = demo ?: try {
        c.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .mapNotNull { d ->
                val k = kind(d.type)
                if (k.isEmpty() || d.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) null
                else Out(if (k == "PHONE") "Phone speaker" else d.productName?.toString()?.ifBlank { k } ?: k, k, d.type)
            }
            .distinctBy { it.name + it.kind }
    } catch (_: Exception) { emptyList() }

    /** Where media really comes out right now, asked of the audio system itself (Android 13+). */
    fun current(c: Context): Out = demo?.first() ?: try {
        val real = if (Build.VERSION.SDK_INT >= 33) {
            c.getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(
                android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build(),
            ).firstOrNull()?.let { d ->
                val k = kind(d.type).ifEmpty { "OTHER" }
                Out(if (k == "PHONE") "Phone speaker" else d.productName?.toString()?.ifBlank { k } ?: k, k, d.type)
            }
        } else null
        real ?: guess(c)
    } catch (_: Exception) { Out("Phone speaker", "PHONE", 0) }

    private fun guess(c: Context): Out {
        val r = c.getSystemService(android.media.MediaRouter::class.java).getSelectedRoute(android.media.MediaRouter.ROUTE_TYPE_LIVE_AUDIO)
        val bt = r.deviceType == android.media.MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH
        val wired = outputs(c).firstOrNull { it.kind == "WIRED" || it.kind == "USB" }
        return if (bt) Out(r.name?.toString() ?: "Bluetooth", "BLUETOOTH", 0) else wired ?: Out("Phone speaker", "PHONE", 0)
    }

    /**
     * The phone's own output picker. Xiaomi swapped Android's for its MiPlay screen, which lives in one of
     * these places depending on the version; other phones get Android's; Bluetooth settings if all else fails.
     */
    fun openSwitcher(c: Context) {
        if (listOf("xiaomi", "redmi", "poco").any { it in Build.MANUFACTURER.lowercase() }) {
            for ((pkg, cls) in listOf(
                "miui.systemui.plugin" to "miui.systemui.miplay.MiPlayDetailActivity",
                "com.miui.systemui" to "com.miui.systemui.miplay.MiPlayDetailActivity",
                "com.android.systemui" to "miui.systemui.miplay.MiPlayDetailActivity",
            )) {
                try { c.startActivity(Intent().setClassName(pkg, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: Exception) {}
            }
        }
        val shown = Build.VERSION.SDK_INT >= 34 &&
            try { android.media.MediaRouter2.getInstance(c).showSystemOutputSwitcher() } catch (_: Exception) { false }
        if (!shown) Sys.open(c, Settings.ACTION_BLUETOOTH_SETTINGS)
    }
}

/* ---- notification boards ---- */

/** A dark LED board: dot grid behind, an accent edge on the left. */
@Composable
private fun Board(accent: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(16.u())).background(Screen0)) {
        Canvas(Modifier.matchParentSize()) {
            val step = 4.dp.toPx()
            var y = step / 2
            while (y < size.height) {
                var x = step / 2
                while (x < size.width) { drawCircle(Color(0xFF141414), 0.7.dp.toPx(), Offset(x, y)); x += step }
                y += step
            }
            drawRect(accent, Offset.Zero, Size(3.dp.toPx(), size.height))
        }
        Column(Modifier.padding(start = 16.u(), end = 14.u(), top = 12.u(), bottom = 12.u())) { content() }
    }
}

private val QUICK = listOf("👍", "OK", "On my way", "Later!", "Call you soon")
private val SNOOZE = listOf("15M" to 15L, "1H" to 60L, "3H" to 180L, "TONIGHT" to -1L, "TOMORROW" to -2L)

private fun snoozeMs(code: Long): Long {
    if (code > 0) return code * 60_000L
    val cal = java.util.Calendar.getInstance()
    if (code == -1L) {
        cal.set(java.util.Calendar.HOUR_OF_DAY, 21); cal.set(java.util.Calendar.MINUTE, 0)
        if (cal.timeInMillis < System.currentTimeMillis()) cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    } else {
        cal.add(java.util.Calendar.DAY_OF_YEAR, 1); cal.set(java.util.Calendar.HOUR_OF_DAY, 9); cal.set(java.util.Calendar.MINUTE, 0)
    }
    return (cal.timeInMillis - System.currentTimeMillis()).coerceAtLeast(60_000L)
}

@Composable
private fun NotifCard(sbn: StatusBarNotification) {
    val c = LocalContext.current
    val typing = LocalTyping.current
    val scope = rememberCoroutineScope()
    val accent = Notifs.accent(sbn.packageName)
    val app = remember(sbn.packageName) { Notifs.app(c, sbn.packageName) }
    val title = Notifs.title(sbn)
    val lines = Notifs.lines(sbn)
    val reply = remember(sbn.key, sbn.postTime) { Notifs.replyAction(sbn) }
    val extras = remember(sbn.key, sbn.postTime) { Notifs.extraActions(sbn) }
    val avatar = remember(sbn.key, sbn.postTime) {
        try { sbn.notification.getLargeIcon()?.loadDrawable(c)?.toBitmap(96, 96)?.asImageBitmap() } catch (_: Exception) { null }
    }
    var open by remember { mutableStateOf<String?>(null) } // "reply" | "snooze"
    var text by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf<String?>(null) }
    val dx = remember { Animatable(0f) }
    val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(sbn.postTime))

    fun send(t: String) {
        if (t.isBlank()) return
        if (Notifs.reply(c, sbn, t.trim())) { sent = t.trim(); text = ""; open = null }
    }

    Box(Modifier.fillMaxWidth()) {
        Board(accent) {
            // header: LED app tag + time
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.u()).background(accent, RoundedCornerShape(1.u())))
                Box(Modifier.width(7.u()))
                P(app.uppercase(), FPixel, 12, accent, 0.08f, modifier = Modifier.weight(1f))
                P(time, FPixel, 12, Color(0xFF666666))
            }
            Box(Modifier.height(6.u()))
            Row(Modifier.fillMaxWidth().tap(sbn.key) { Notifs.open(c, sbn) }, verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    if (title.isNotBlank()) P(title, FPixel, 21, C.Paper, lh = 1.1f)
                    lines.forEach { l -> P(l, FPixel, 14, Color(0xFFC9C9C9), lines = if (lines.size == 1) 4 else 2, lh = 1.25f) }
                    sent?.let { P("↳ YOU: $it", FPixel, 13, accent, lines = 2) }
                }
                if (avatar != null) {
                    Box(Modifier.width(10.u()))
                    Image(avatar, null, Modifier.size(38.u()).clip(CircleShape), contentScale = ContentScale.Crop)
                }
            }
            Box(Modifier.height(10.u()))
            // action chips
            Row(horizontalArrangement = Arrangement.spacedBy(6.u()), verticalAlignment = Alignment.CenterVertically) {
                if (reply != null) Chip("↩ REPLY", open == "reply", accent) { open = if (open == "reply") null else "reply" }
                extras.forEach { a -> Chip(a.title.toString().uppercase().take(14), false, accent) { Notifs.act(c, a) } }
                Chip("Zz", open == "snooze", accent) { open = if (open == "snooze") null else "snooze" }
                if (sbn.isClearable) Chip("✕", false, accent) { Notifs.dismiss(sbn) }
            }
            AnimatedVisibility(open == "reply", enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column(Modifier.padding(top = 10.u())) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.u())) {
                        items(QUICK) { q -> Chip(q, false, accent) { send(q) } }
                    }
                    Box(Modifier.height(8.u()))
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFF151515), RoundedCornerShape(12.u()))
                            .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(12.u()))
                            .padding(start = 12.u(), end = 6.u(), top = 6.u(), bottom = 6.u()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) P("TYPE A REPLY…", FPixel, 13, Color(0xFF555555))
                            BasicTextField(
                                text, { text = it },
                                textStyle = TextStyle(fontFamily = FPixel, fontSize = 15.us(), color = C.Paper),
                                cursorBrush = SolidColor(accent),
                                maxLines = 4,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (typing != null) Box(Modifier.matchParentSize().tap { typing(sbn.key) })
                        }
                        Box(
                            Modifier.size(36.u()).background(if (text.isBlank()) Color(0xFF2A2A2A) else accent, CircleShape)
                                .tap("send") { send(text) },
                            contentAlignment = Alignment.Center,
                        ) { P("▸", FArchivo, 16, Screen0) }
                    }
                }
            }
            AnimatedVisibility(open == "snooze", enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                LazyRow(Modifier.padding(top = 10.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                    items(SNOOZE) { (label, code) -> Chip(label, false, Led) { Notifs.snooze(sbn, snoozeMs(code)) } }
                }
            }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, accent: Color, onTap: () -> Unit) {
    Box(
        Modifier.background(if (on) accent else Color(0xFF161616), RoundedCornerShape(50))
            .border(1.dp, if (on) accent else Color(0xFF2E2E2E), RoundedCornerShape(50))
            .tap(label) { onTap() }
            .padding(horizontal = 11.u(), vertical = 6.u()),
    ) { P(label, FPixel, 12, if (on) Screen0 else Color(0xFFD0D0D0), 0.04f) }
}

/* ---- the player: whatever's playing (Spotify, YouTube…) ---- */

private fun sessions(c: Context): List<android.media.session.MediaController> {
    if (!SignalListener.enabled(c)) return emptyList()
    return try {
        c.getSystemService(android.media.session.MediaSessionManager::class.java)
            .getActiveSessions(android.content.ComponentName(c, SignalListener::class.java))
            .filter { it.metadata != null && it.playbackState != null && it.playbackState?.state != android.media.session.PlaybackState.STATE_NONE }
            .distinctBy { it.packageName }
    } catch (_: Exception) { emptyList() }
}

/** The app that's making sound right now. */
internal fun playingApp(c: Context): String? = sessions(c).let { l ->
    (l.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING } ?: l.firstOrNull())?.packageName
}

private fun isYoutube(pkg: String) = pkg == "com.google.android.youtube" || pkg.contains("revanced") || pkg == "com.google.android.apps.youtube.music"

/** Spotify's own heart in its media session ("Add to Liked Songs" / "Remove…"). */
private fun likeAction(mc: android.media.session.MediaController): android.media.session.PlaybackState.CustomAction? =
    mc.playbackState?.customActions?.firstOrNull { a ->
        val n = ((a.name?.toString() ?: "") + " " + a.action).lowercase()
        listOf("like", "heart", "favorite", "favourite", "save", "gusta", "añadir", "add to").any { it in n } && "shuffle" !in n && "repeat" !in n
    }

private fun liked(a: android.media.session.PlaybackState.CustomAction): Boolean {
    val n = ((a.name?.toString() ?: "") + " " + a.action).lowercase()
    return listOf("remove", "unlike", "quitar", "eliminar", "saved", "liked_").any { it in n }
}

/** Bring the video app up, then press Home for you, so it drops into its floating window. */
private fun popOut(c: Context, mc: android.media.session.MediaController) {
    PanelWindow.away()
    try {
        val pi = mc.sessionActivity
        if (pi != null) {
            if (Build.VERSION.SDK_INT >= 34) {
                pi.send(c, 0, null, null, null, null, ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle())
            } else pi.send()
        } else c.packageManager.getLaunchIntentForPackage(mc.packageName)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    } catch (_: Exception) {
    }
    val svc = LockService.instance
    if (svc == null) {
        android.widget.Toast.makeText(c, "Press Home now to pop it out", android.widget.Toast.LENGTH_SHORT).show()
        return
    }
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
        svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
    }, 1100)
}

/** Open the album that's playing in Spotify: straight to it if it's in the collection, else search it. */
private fun openAlbum(c: Context, album: String, artist: String) {
    val hit = Spotify.albums.value.firstOrNull { it.name.equals(album, true) && artist.contains(it.artist, true) }
        ?: Spotify.albums.value.firstOrNull { it.name.equals(album, true) }
    if (hit != null) { Spotify.openInSpotify(c, hit.id); return }
    try {
        c.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode("$album $artist")))
                .setPackage("com.spotify.music").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (_: Exception) {
    }
}

@Composable
private fun Players() {
    val c = LocalContext.current
    var list by remember { mutableStateOf(sessions(c)) }
    var tick by remember { mutableIntStateOf(0) }
    WhileOn { while (true) { delay(1000); list = sessions(c); tick++ } }
    Column(verticalArrangement = Arrangement.spacedBy(10.u())) {
        list.forEach { PlayerCard(it, tick) }
    }
}

@Composable
private fun PlayerCard(mc: android.media.session.MediaController, tick: Int) {
    val c = LocalContext.current
    val md = mc.metadata ?: return
    val ps = mc.playbackState
    val pkg = mc.packageName
    val spotify = pkg == "com.spotify.music"
    val yt = isYoutube(pkg)
    val accent = when { spotify -> C.Lime; yt -> C.Red; else -> Notifs.accent(pkg) }
    val title = md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: ""
    val artist = md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
        ?: md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
    val album = md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM) ?: ""
    val art = remember(title, album) {
        (md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART))?.asImageBitmap()
    }
    val playing = ps?.state == android.media.session.PlaybackState.STATE_PLAYING
    val dur = md.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)
    // where it is now: the last reported position, moved on by the time since
    val pos = ps?.let {
        val p = it.position + if (playing) ((android.os.SystemClock.elapsedRealtime() - it.lastPositionUpdateTime) * it.playbackSpeed).toLong() else 0L
        p.coerceIn(0L, if (dur > 0) dur else Long.MAX_VALUE)
    } ?: 0L
    val like = likeAction(mc)
    var likedNow by remember(title) { mutableStateOf<Boolean?>(null) }
    val isLiked = likedNow ?: like?.let { liked(it) } ?: false
    val app = remember(pkg) { Notifs.app(c, pkg) }
    fun t(ms: Long) = "%d:%02d".format(ms / 60_000, (ms / 1000) % 60)
    tick.hashCode() // redraw every second for the progress bar

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.u())).background(Screen0).dotGrid()
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(18.u()))
            .tap(pkg) { PanelWindow.away(); try { mc.sessionActivity?.send() } catch (_: Exception) {} }
            .padding(12.u()),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(84.u()).clip(RoundedCornerShape(10.u())).background(Color(0xFF1A1A1A))) {
                if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else P("♪", FAnton, 34, accent, modifier = Modifier.align(Alignment.Center))
            }
            Box(Modifier.width(12.u()))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.u()).background(accent, RoundedCornerShape(1.u())))
                    Box(Modifier.width(6.u()))
                    P((if (playing) "NOW PLAYING · " else "PAUSED · ") + app.uppercase(), FPixel, 11, accent, 0.06f)
                }
                Box(Modifier.height(4.u()))
                P(title, FPixel, 19, C.Paper, lines = 2, lh = 1.05f)
                P(artist, FPixel, 13, Color(0xFFBBBBBB))
                if (album.isNotBlank() && !yt) {
                    // Spotify: the album name opens the album
                    P(
                        "◉ $album" + if (spotify) "  ↗" else "", FPixel, 12, if (spotify) accent else Color(0xFF888888),
                        modifier = if (spotify) Modifier.padding(top = 2.u()).tap("al$album") { openAlbum(c, album, artist) } else Modifier.padding(top = 2.u()),
                    )
                }
            }
        }
        // progress: tap along it to jump
        if (dur > 0) {
            Box(Modifier.height(12.u()))
            Box(
                Modifier.fillMaxWidth().height(14.u())
                    .pointerInput(dur) { detectTapGestures { p -> mc.transportControls.seekTo((p.x / size.width * dur).toLong()) } },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(3.u()).background(Color(0xFF2A2A2A), RoundedCornerShape(50)))
                Box(Modifier.fillMaxWidth((pos.toFloat() / dur).coerceIn(0f, 1f)).height(3.u()).background(accent, RoundedCornerShape(50)))
            }
            Row {
                P(t(pos), FMono, 8, Color(0xFF666666), modifier = Modifier.weight(1f))
                P(t(dur), FMono, 8, Color(0xFF666666))
            }
        }
        Box(Modifier.height(8.u()))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (spotify && like != null) {
                Box(
                    Modifier.size(44.u()).border(1.5.dp, if (isLiked) accent else Color(0xFF333333), CircleShape)
                        .tap("like") { mc.transportControls.sendCustomAction(like, null); likedNow = !isLiked },
                    contentAlignment = Alignment.Center,
                ) { P(if (isLiked) "♥" else "♡", FArchivo, 18, if (isLiked) accent else C.Paper) }
            } else if (yt) {
                Box(
                    Modifier.height(44.u()).border(1.5.dp, accent, RoundedCornerShape(50)).tap("pop") { popOut(c, mc) }.padding(horizontal = 12.u()),
                    contentAlignment = Alignment.Center,
                ) { P("⧉ POP OUT", FPixel, 13, accent, 0.04f) }
            } else Box(Modifier.size(44.u()))
            Box(Modifier.weight(1f))
            Ctrl("⏮") { mc.transportControls.skipToPrevious() }
            Box(Modifier.width(10.u()))
            Box(
                Modifier.size(56.u()).background(accent, CircleShape).tap("pp$playing") {
                    if (playing) mc.transportControls.pause() else mc.transportControls.play()
                },
                contentAlignment = Alignment.Center,
            ) { P(if (playing) "❚❚" else "▶", FArchivo, 18, Screen0) }
            Box(Modifier.width(10.u()))
            Ctrl("⏭") { mc.transportControls.skipToNext() }
        }
    }
}

@Composable
private fun Ctrl(glyph: String, onTap: () -> Unit) {
    Box(
        Modifier.size(44.u()).border(1.5.dp, Color(0xFF333333), CircleShape).tap(glyph) { onTap() },
        contentAlignment = Alignment.Center,
    ) { P(glyph, FArchivo, 16, C.Paper) }
}
