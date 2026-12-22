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
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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

private object Sys {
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
    fun maxBrightness(c: Context): Int = try {
        val pm = c.getSystemService(Context.POWER_SERVICE)
        (pm.javaClass.getMethod("getMaximumScreenBrightnessSetting").invoke(pm) as Int).coerceAtLeast(1)
    } catch (_: Exception) {
        val id = c.resources.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
        if (id != 0) c.resources.getInteger(id).coerceAtLeast(1) else 255
    }

    fun brightness(c: Context): Float =
        (Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128).toFloat() / maxBrightness(c)).coerceIn(0f, 1f)

    fun setBrightness(c: Context, f: Float) {
        if (!canWrite(c)) return
        val cr = c.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (f.coerceIn(0.01f, 1f) * maxBrightness(c)).roundToInt())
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

private object Notifs {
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
private val MSG_PKGS = setOf(
    "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
    "org.thoughtcrime.securesms", "com.google.android.apps.messaging", "com.android.mms", "com.samsung.android.messaging",
    "com.facebook.orca", "com.instagram.android", "com.discord", "com.Slack", "com.google.android.apps.dynamite", "jp.naver.line.android",
)

private fun isMessage(sbn: StatusBarNotification): Boolean =
    sbn.packageName in MSG_PKGS || sbn.notification.category == Notification.CATEGORY_MESSAGE ||
        sbn.notification.extras.containsKey(Notification.EXTRA_MESSAGES)

/** Panels put away by swiping up on their bottom bar, tapping it, or back. */
@Composable
private fun PanelFrame(go: (Screen) -> Unit, cyber: Boolean = false, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    BackHandler { go(Screen.Home) }
    Box(Modifier.fillMaxSize().background(if (cyber) Color(0xFF0A0C0F) else Color(0xFF050505)).then(if (cyber) Modifier.scan(Color(0x08FF5B4F)) else Modifier)) {
        LazyColumn(
            Modifier.fillMaxSize().imePadding(),
            contentPadding = PaddingValues(start = 12.u(), end = 12.u(), top = 46.u(), bottom = 110.u()),
            verticalArrangement = Arrangement.spacedBy(10.u()),
            content = content,
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(70.u())
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2050505))))
                .tap { go(Screen.Home) }
                .pointerInput(Unit) {
                    var dy = 0f
                    detectVerticalDragGestures(onDragStart = { dy = 0f }, onDragEnd = { if (dy < -40f) go(Screen.Home) }) { c, d -> c.consume(); dy += d }
                },
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.width(64.u()).height(if (cyber) 3.u() else 5.u()).background(if (cyber) Color(0xFFFF5B4F) else Color(0xFF3A3A3A), RoundedCornerShape(50))) }
    }
}

/** Swipe down on the right half of Home: the settings deck, every tile its own label. */
@Composable
fun PanelScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    var st by remember { mutableStateOf(read(app)) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { Sys.watchTorch(app) }
    LaunchedEffect(tick) { while (true) { st = read(app); delay(1200) } }
    fun poke() { st = read(app); tick++ }
    PanelFrame(go) {
        item { Deck(st, onChange = { poke() }) }
        item { TileGrid(st, onChange = { poke() }) }
    }
}

/* ------------------------------------------------------------------ cyberpunk inbox ---- */

// Night City palette: UI red, holo cyan, warning yellow, on near-black with scanlines
private val CpBg = Color(0xFF0A0C0F)
private val CpPanel = Color(0xFF111317)
private val CpRed = Color(0xFFFF5B4F)
private val CpRedDim = Color(0xFF5A1F1C)
private val CpCyan = Color(0xFF5EF6FF)
private val CpYellow = Color(0xFFFCEE0A)
private val CpText = Color(0xFFE8ECEE)
private val CpMute = Color(0xFF8A9499)
val FRaj = FontFamily(
    androidx.compose.ui.text.font.Font(R.font.rajdhani_semibold, androidx.compose.ui.text.font.FontWeight.SemiBold),
    androidx.compose.ui.text.font.Font(R.font.rajdhani_bold, androidx.compose.ui.text.font.FontWeight.Bold),
)

/** Cut corners top-right and bottom-left: the shape of every Cyberpunk panel. */
@Composable
private fun cut(n: Int = 14) = androidx.compose.foundation.shape.CutCornerShape(topEnd = n.u(), bottomStart = n.u())

/** Faint red scanlines over a surface. */
private fun Modifier.scan(color: Color = Color(0x0FFF5B4F)) = this.then(
    Modifier.drawBehind {
        val step = 3.dp.toPx()
        var y = 0f
        while (y < size.height) { drawLine(color, Offset(0f, y), Offset(size.width, y), 1f); y += step }
    },
)

/** Bold Rajdhani, uppercase, with a cyan ghost pushed off to the side: the glitch title. */
@Composable
private fun Glitch(text: String, size: Int, color: Color = CpRed, modifier: Modifier = Modifier) {
    Box(modifier) {
        P(text, FRaj, size, CpCyan.copy(alpha = 0.55f), 0.02f, lh = 1f, modifier = Modifier.offset(x = (-2).dp, y = 1.dp))
        P(text, FRaj, size, color, 0.02f, lh = 1f)
    }
}

/** A tiny label tag: filled red, black text, like the HUD's item tags. */
@Composable
private fun Tag(text: String, bg: Color = CpRed, ink: Color = CpBg) {
    Box(Modifier.background(bg, androidx.compose.foundation.shape.CutCornerShape(bottomEnd = 6.u())).padding(start = 7.u(), end = 10.u(), top = 1.u(), bottom = 1.u())) {
        P(text, FRaj, 11, ink, 0.1f)
    }
}

/**
 * Swipe down on the left: every message from every app as Night City data cards (open one for
 * the thread, reply, mark read, snooze), then everything else.
 */
@Composable
fun InboxScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val items by SignalListener.items.collectAsState()
    val snoozed by Notifs.snoozed.collectAsState()
    val msgs = items.filter { isMessage(it) }
    val rest = items.filter { !isMessage(it) }
    var thread by remember { mutableStateOf<String?>(null) }
    // keep in step with the real shade while the panel is open
    LaunchedEffect(Unit) { while (true) { SignalListener.sync(app); delay(2000) } }

    Box(Modifier.fillMaxSize()) {
        PanelFrame(go, cyber = true) {
            item { Players() }
            item {
                Column(Modifier.fillMaxWidth().padding(top = 4.u())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        P("◢ SG//NET", FRaj, 11, CpCyan, 0.16f)
                        Box(Modifier.padding(horizontal = 8.u()).weight(1f).height(1.dp).background(CpRedDim))
                        P("INBOX_", FRaj, 11, CpRed, 0.16f)
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Glitch("MESSAGES", 48)
                        Box(Modifier.weight(1f))
                        Box(Modifier.padding(bottom = 8.u()).background(CpYellow, androidx.compose.foundation.shape.CutCornerShape(topEnd = 8.u())).padding(horizontal = 8.u())) {
                            P(msgs.size.toString().padStart(2, '0'), FRaj, 22, CpBg)
                        }
                    }
                }
            }
            if (!SignalListener.enabled(app)) {
                item {
                    Box(Modifier.tap { Sys.open(app, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) {
                        Board(CpYellow) {
                            P("NOTIFICATION ACCESS: OFFLINE", FRaj, 18, CpYellow)
                            P("Tap to jack the launcher in", FRaj, 13, CpMute)
                        }
                    }
                }
            } else if (msgs.isEmpty()) {
                item {
                    Board(CpRedDim) {
                        P("NO INCOMING TRANSMISSIONS", FRaj, 18, CpMute)
                        P("CHANNEL QUIET · 静か", FRaj, 12, CpRedDim)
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
                    Row(Modifier.fillMaxWidth().padding(top = 16.u(), bottom = 2.u()), verticalAlignment = Alignment.CenterVertically) {
                        Glitch("FEED", 26, CpText)
                        Box(Modifier.width(8.u()))
                        P("// SYSTEM + APPS", FRaj, 11, CpCyan, 0.12f)
                        Box(Modifier.weight(1f))
                        val clearable = rest.filter { it.isClearable }
                        if (clearable.isNotEmpty()) Chip("PURGE ✕", false, CpRed) { clearable.forEach { Notifs.dismiss(it) } }
                    }
                }
            }
            items(rest, key = { it.key }) { sbn -> NotifCard(sbn) }
            val later = snoozed.filter { it.until > System.currentTimeMillis() }
            if (later.isNotEmpty()) {
                item { P("// SNOOZED", FRaj, 14, CpCyan, 0.12f, modifier = Modifier.padding(top = 12.u())) }
                items(later, key = { "z" + it.title + it.until }) { z ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.u())) {
                        P("${Notifs.app(app, z.pkg).uppercase()} · ${z.title}", FRaj, 13, CpMute, modifier = Modifier.weight(1f))
                        P("BACK " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(z.until)), FRaj, 13, CpYellow)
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

private fun kanji(pkg: String) = when {
    pkg.startsWith("com.whatsapp") -> "話"
    pkg.contains("telegram") || pkg.contains("challegram") -> "電"
    pkg.contains("instagram") -> "写"
    pkg.contains("securesms") -> "信"
    pkg.contains("messaging") || pkg.contains("mms") -> "文"
    pkg.contains("discord") -> "声"
    else -> "知"
}

@Composable
private fun MsgTile(sbn: StatusBarNotification, modifier: Modifier, onOpen: () -> Unit) {
    val c = LocalContext.current
    val accent = Notifs.accent(sbn.packageName)
    val app = remember(sbn.packageName) { Notifs.app(c, sbn.packageName) }
    val title = Notifs.title(sbn)
    val lines = Notifs.lines(sbn)
    val count = Notifs.count(sbn)
    val avatar = rememberAvatar(sbn)
    val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(sbn.postTime))
    val shape = cut()
    Column(
        modifier.height(180.u()).clip(shape).background(CpPanel).scan()
            .border(1.dp, CpRed.copy(alpha = 0.55f), shape)
            .tap(sbn.key) { onOpen() },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tag(app.uppercase())
            Box(Modifier.weight(1f))
            P(time, FRaj, 12, CpCyan, 0.06f, modifier = Modifier.padding(end = 16.u()))
        }
        Row(Modifier.padding(start = 10.u(), end = 10.u(), top = 10.u()), verticalAlignment = Alignment.Top) {
            if (avatar != null) {
                Image(
                    avatar, null,
                    Modifier.size(36.u()).clip(androidx.compose.foundation.shape.CutCornerShape(topStart = 8.u()))
                        .border(1.dp, CpCyan, androidx.compose.foundation.shape.CutCornerShape(topStart = 8.u())),
                    contentScale = ContentScale.Crop,
                )
                Box(Modifier.width(8.u()))
            }
            P(title.ifBlank { app }.uppercase(), FRaj, 19, CpText, 0.02f, lines = 2, lh = 1f, modifier = Modifier.weight(1f))
        }
        Box(Modifier.height(6.u()))
        P(lines.lastOrNull() ?: "", FRaj, 14, CpMute, lines = 3, lh = 1.15f, modifier = Modifier.padding(horizontal = 10.u()))
        Box(Modifier.weight(1f))
        Row(Modifier.padding(start = 10.u(), end = 10.u(), bottom = 9.u()), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.size(6.u()).background(accent))
            Box(Modifier.width(5.u()))
            P(kanji(sbn.packageName), FPixel, 16, CpRed, lh = 1f)
            Box(Modifier.weight(1f))
            if (count > 1) Tag("$count NEW", CpYellow)
        }
    }
}

/** The opened conversation, styled like the game's phone: red header, boxed messages, a reply line. */
@Composable
private fun Thread(sbn: StatusBarNotification, onClose: () -> Unit) {
    val c = LocalContext.current
    val app = remember(sbn.packageName) { Notifs.app(c, sbn.packageName) }
    val title = Notifs.title(sbn)
    val msgs = Notifs.thread(sbn)
    val reply = remember(sbn.key, sbn.postTime) { Notifs.replyAction(sbn) }
    val read = remember(sbn.key, sbn.postTime) { Notifs.readAction(sbn) }
    val avatar = rememberAvatar(sbn)
    var text by remember { mutableStateOf("") }
    var snooze by remember { mutableStateOf(false) }
    fun send(t: String) { if (t.isNotBlank() && Notifs.reply(c, sbn, t.trim())) { text = ""; onClose() } }
    val rise = remember { Animatable(1f) }
    LaunchedEffect(Unit) { rise.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 420f)) }
    val shape = cut(18)

    Box(Modifier.fillMaxSize().background(Color(0xFF000000).copy(alpha = 0.85f * (1f - rise.value))).tap { onClose() }.imePadding()) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .graphicsLayer { translationY = rise.value * size.height * 1.1f }
                .padding(start = 10.u(), end = 10.u(), bottom = 24.u())
                .clip(shape).background(CpBg).scan()
                .border(1.dp, CpRed, shape)
                .tap { },
        ) {
            // header bar: contact on red
            Row(Modifier.fillMaxWidth().background(CpRed).padding(horizontal = 14.u(), vertical = 10.u()), verticalAlignment = Alignment.CenterVertically) {
                if (avatar != null) {
                    Image(avatar, null, Modifier.size(40.u()).clip(androidx.compose.foundation.shape.CutCornerShape(topStart = 9.u())), contentScale = ContentScale.Crop)
                    Box(Modifier.width(10.u()))
                }
                Column(Modifier.weight(1f)) {
                    P("◢ ${app.uppercase()} // LINK ESTABLISHED", FRaj, 10, CpBg.copy(alpha = 0.75f), 0.12f)
                    P(title.ifBlank { app }.uppercase(), FRaj, 24, CpBg, 0.02f, lh = 1f)
                }
                P(kanji(sbn.packageName), FPixel, 28, CpBg)
            }
            // the thread
            Column(
                Modifier.fillMaxWidth().heightIn(max = 300.u())
                    .verticalScroll(rememberScrollState(Int.MAX_VALUE)).padding(14.u()),
                verticalArrangement = Arrangement.spacedBy(8.u()),
            ) {
                msgs.takeLast(8).forEach { (who, body, at) ->
                    Column(
                        Modifier.fillMaxWidth(0.9f)
                            .border(1.dp, CpRedDim, androidx.compose.foundation.shape.CutCornerShape(topEnd = 10.u()))
                            .background(CpPanel, androidx.compose.foundation.shape.CutCornerShape(topEnd = 10.u()))
                            .padding(horizontal = 10.u(), vertical = 7.u()),
                    ) {
                        Row {
                            P((who.ifBlank { title }).uppercase(), FRaj, 11, CpRed, 0.08f, modifier = Modifier.weight(1f))
                            P(at, FRaj, 11, CpCyan)
                        }
                        P(body, FRaj, 17, CpText, lines = 8, lh = 1.2f)
                    }
                }
            }
            Column(Modifier.padding(start = 14.u(), end = 14.u(), bottom = 14.u())) {
                if (reply != null) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.u())) {
                        items(QUICK) { q -> Chip(q, false, CpCyan) { send(q) } }
                    }
                    Box(Modifier.height(8.u()))
                    val field = androidx.compose.foundation.shape.CutCornerShape(topEnd = 10.u(), bottomStart = 10.u())
                    Row(
                        Modifier.fillMaxWidth().background(CpPanel, field)
                            .border(1.dp, if (text.isBlank()) CpYellow.copy(alpha = 0.5f) else CpYellow, field)
                            .padding(start = 12.u(), end = 6.u(), top = 6.u(), bottom = 6.u()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        P("›", FRaj, 20, CpYellow)
                        Box(Modifier.width(8.u()))
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (text.isEmpty()) P("REPLY TO ${title.uppercase().take(18)}_", FRaj, 15, CpMute.copy(alpha = 0.6f))
                            BasicTextField(
                                text, { text = it },
                                textStyle = TextStyle(fontFamily = FRaj, fontSize = 17.us(), color = CpText),
                                cursorBrush = SolidColor(CpYellow), maxLines = 4, modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Box(
                            Modifier.size(40.u()).background(if (text.isBlank()) CpRedDim else CpYellow, androidx.compose.foundation.shape.CutCornerShape(topEnd = 8.u()))
                                .tap("send") { send(text) },
                            contentAlignment = Alignment.Center,
                        ) { P("▶", FArchivo, 14, CpBg) }
                    }
                    Box(Modifier.height(10.u()))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.u())) {
                    Chip("✓ MARK READ", true, CpRed) { if (read != null) Notifs.act(c, read) else Notifs.dismiss(sbn); onClose() }
                    Chip("↗ OPEN", false, CpRed) { Notifs.open(c, sbn); onClose() }
                    Chip("Zz", snooze, CpYellow) { snooze = !snooze }
                    if (sbn.isClearable) Chip("✕", false, CpRed) { Notifs.dismiss(sbn); onClose() }
                }
                AnimatedVisibility(snooze, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    LazyRow(Modifier.padding(top = 8.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                        items(SNOOZE) { (label, code) -> Chip(label, false, CpYellow) { Notifs.snooze(sbn, snoozeMs(code)); onClose() } }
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

/* ---- settings deck ---- */

@Composable
private fun Deck(st: SysState, onChange: () -> Unit) {
    val c = LocalContext.current
    Row(Modifier.fillMaxWidth().height(354.u()), horizontalArrangement = Arrangement.spacedBy(10.u())) {
        Column(Modifier.weight(2.1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.u())) {
            NavyBoard(st, Modifier.fillMaxWidth().height(176.u()), onChange)
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.u())) {
                CreamLabel(st, Modifier.weight(1f).fillMaxHeight(), onChange)
                HudDial(st, Modifier.weight(1f).fillMaxHeight(), onChange)
            }
        }
        // reads the live state: the tap handler outlives the screen it was made with
        PosterTorch(st, Modifier.weight(1f).fillMaxHeight()) { Sys.torch(c, !Sys.torchOn); onChange() }
    }
}

/** CBRPNK board: the radios. */
@Composable
private fun NavyBoard(st: SysState, modifier: Modifier, onChange: () -> Unit) {
    val c = LocalContext.current
    Column(modifier.clip(RoundedCornerShape(18.u())).background(Navy).padding(14.u())) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Top) {
                    P("SG—SYS", FAnton, 36, Color(0xFFE9E9EE), 0.02f, lh = 1f)
                    Box(Modifier.padding(start = 3.u(), top = 4.u()).size(7.u()).background(Poster, CircleShape))
                }
                P("RADIOS // LINKS // ON YOUR TERMS. THE PHONE ANSWERS TO STUPIDGIANT.", FMono, 6, Poster, 0.04f, lines = 2, modifier = Modifier.padding(top = 4.u(), end = 6.u()))
            }
            // the big arrow: all of Android's settings
            Canvas(Modifier.size(44.u()).tap { Sys.open(c, Settings.ACTION_SETTINGS) }) {
                val w = size.width
                val t = w * 0.26f
                val p = Path().apply {
                    moveTo(w * 0.18f, 0f); lineTo(w, 0f); lineTo(w, w * 0.82f); lineTo(w - t, w * 0.82f)
                    lineTo(w - t, t * 1.4f); lineTo(t * 0.75f, w); lineTo(0f, w - t * 0.75f); lineTo(w - t * 1.4f, t)
                    lineTo(w * 0.18f, t); close()
                }
                drawPath(p, Color(0xFFD9D9DE))
            }
        }
        Box(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Radio("WI-FI", st.wifi, if (st.link == "WIFI") "LINKED" else if (st.wifi) "ON" else "OFF") {
                Sys.open(c, Settings.Panel.ACTION_WIFI); onChange()
            }
            Radio("BLUETOOTH", st.bt, if (st.bt) "ON" else "OFF") { Sys.open(c, Settings.ACTION_BLUETOOTH_SETTINGS); onChange() }
            Radio("DATA", st.link == "CELL", st.link) { Sys.open(c, Settings.Panel.ACTION_INTERNET_CONNECTIVITY); onChange() }
        }
        Box(Modifier.padding(vertical = 8.u()).fillMaxWidth().height(1.dp).background(Color(0x44FFFFFF)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            P("#${Build.MODEL.uppercase().replace(" ", "")}", FMono, 9, Color(0xFFBFC0CC), 0.04f, modifier = Modifier.weight(1f))
            P("SYS ▸ ${Build.VERSION.RELEASE}", FMono, 7, Color(0xFF8D8FA3), 0.06f)
        }
    }
}

@Composable
private fun Radio(name: String, on: Boolean, state: String, onTap: () -> Unit) {
    Column(Modifier.tap(name) { onTap() }) {
        P(name, FArchivo, 10, Color(0xFFE9E9EE), 0.04f)
        Box(Modifier.height(5.u()))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // the pill from the reference: outline with a sliding knob
            Box(
                Modifier.width(30.u()).height(13.u()).border(1.5.dp, if (on) Color(0xFFE9E9EE) else Color(0x66E9E9EE), RoundedCornerShape(50)).padding(2.u()),
                contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
            ) { Box(Modifier.width(13.u()).fillMaxHeight().background(if (on) Poster else Color(0x66E9E9EE), RoundedCornerShape(50))) }
            Box(Modifier.width(5.u()))
            P(state, FMono, 8, if (on) Poster else Color(0xFF8D8FA3), 0.06f)
        }
    }
}

/** RAD sticker: ringer and Do Not Disturb. */
@Composable
private fun CreamLabel(st: SysState, modifier: Modifier, onChange: () -> Unit) {
    val c = LocalContext.current
    val (mode, kanji) = when (st.ringer) {
        AudioManager.RINGER_MODE_SILENT -> "SILENT" to "静音"
        AudioManager.RINGER_MODE_VIBRATE -> "VIBRATE" to "振動"
        else -> "RING" to "通常"
    }
    Column(modifier.clip(RoundedCornerShape(18.u())).background(Cream).tap { Sys.cycleRinger(c); onChange() }) {
        Row(Modifier.padding(start = 10.u(), end = 10.u(), top = 10.u()), verticalAlignment = Alignment.CenterVertically) {
            P("MODE", FArchivo, 17, Screen0, modifier = Modifier.weight(1f))
            P(kanji, FPixel, 15, Screen0)
        }
        Box(Modifier.padding(top = 6.u()).fillMaxWidth(0.82f).background(Screen0).padding(start = 10.u(), top = 3.u(), bottom = 3.u())) {
            P(mode, FArchivo, 13, Cream, 0.06f)
        }
        Column(Modifier.padding(horizontal = 10.u(), vertical = 6.u())) {
            Row(
                Modifier.tap("dnd") { Sys.toggleDnd(c); onChange() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                P("DND:", FMono, 8, Screen0)
                Box(Modifier.width(4.u()))
                P(if (st.dnd) "ON ●" else "OFF ○", FMono, 8, if (st.dnd) Poster else Screen0)
            }
            P("Part No: SG-${Build.VERSION.SDK_INT}", FMono, 7, Color(0xFF3B3326))
        }
        Box(Modifier.weight(1f))
        Box(Modifier.padding(start = 10.u(), bottom = 10.u())) { Barcode(80, 16, Screen0) }
    }
}

/** HUD dial: drag up/down for brightness, along the ruler for volume, tap AUTO. */
@Composable
private fun HudDial(st: SysState, modifier: Modifier, onChange: () -> Unit) {
    val c = LocalContext.current
    var bright by remember { mutableFloatStateOf(st.bright) }
    var vol by remember { mutableFloatStateOf(st.vol) }
    var dragging by remember { mutableStateOf(false) }
    if (!dragging) { bright = st.bright; vol = st.vol }
    val ink = Color(0xFF1C1C1C)
    Column(modifier.clip(RoundedCornerShape(18.u())).background(Hud).padding(8.u())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.border(1.dp, ink).padding(horizontal = 3.u())) { P("${(bright * 100).roundToInt()}".padStart(3, '0'), FMono, 8, ink) }
            Box(Modifier.weight(1f))
            Box(
                Modifier.border(1.dp, ink).background(if (st.auto) ink else Color.Transparent)
                    .tap("auto") { Sys.toggleAuto(c); onChange() }.padding(horizontal = 3.u()),
            ) { P("AUTO", FMono, 8, if (st.auto) Hud else ink) }
        }
        // the dial
        Canvas(
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 4.u())
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { if (!Sys.canWrite(c)) Sys.askWrite(c) else dragging = true },
                        onDragEnd = { dragging = false; onChange() },
                        onDragCancel = { dragging = false },
                    ) { ch, d ->
                        if (!dragging) return@detectDragGestures
                        ch.consume()
                        bright = (bright - d.y / (size.height * 1.4f)).coerceIn(0.01f, 1f)
                        Sys.setBrightness(c, bright)
                    }
                },
        ) {
            val r = size.minDimension * 0.42f
            val ctr = center
            drawCircle(ink, r, ctr, style = Stroke(1.5.dp.toPx()))
            // brightness arc around the dial
            drawArc(
                ink, 135f, 270f * bright, false,
                Offset(ctr.x - r - 5.dp.toPx(), ctr.y - r - 5.dp.toPx()), Size((r + 5.dp.toPx()) * 2, (r + 5.dp.toPx()) * 2),
                style = Stroke(3.dp.toPx(), cap = StrokeCap.Butt),
            )
            val k = r * 0.22f
            drawCircle(ink, k * 0.5f, ctr, style = Stroke(1.5.dp.toPx()))
            drawLine(ink, Offset(ctr.x - k * 1.4f, ctr.y), Offset(ctr.x - k * 0.5f, ctr.y), 1.5.dp.toPx())
            drawLine(ink, Offset(ctr.x + k * 0.5f, ctr.y), Offset(ctr.x + k * 1.4f, ctr.y), 1.5.dp.toPx())
            drawLine(ink, Offset(ctr.x, ctr.y - k * 1.4f), Offset(ctr.x, ctr.y - k * 0.5f), 1.5.dp.toPx())
        }
        P("BRT ▲▼   VOL ◀▶", FMono, 6, ink, 0.04f, modifier = Modifier.align(Alignment.CenterHorizontally))
        // the ruler: media volume
        Canvas(
            Modifier.fillMaxWidth().height(20.u())
                .pointerInput(Unit) {
                    detectTapGestures { p -> vol = (p.x / size.width).coerceIn(0f, 1f); Sys.setVolume(c, vol); onChange() }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = true },
                        onDragEnd = { dragging = false; onChange() },
                    ) { ch, _ ->
                        ch.consume()
                        vol = (ch.position.x / size.width).coerceIn(0f, 1f)
                        Sys.setVolume(c, vol)
                    }
                },
        ) {
            val n = 20
            for (i in 0..n) {
                val x = size.width * i / n
                val tall = i % 5 == 0
                drawLine(ink, Offset(x, size.height), Offset(x, size.height * if (tall) 0.35f else 0.6f), 1.dp.toPx())
            }
            val x = size.width * vol
            drawRect(ink, Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height * 0.55f))
        }
    }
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
        modifier.clip(RoundedCornerShape(18.u())).background(Color(0xFF2A1408))
            .tap { onTap() }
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
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(fill).background(Poster))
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

/**
 * Time left, from the phone's own estimate: "4H20 LEFT" while running down, "FULL 35M" on the
 * charger. Null if the phone doesn't share one.
 */
private fun batteryLeft(c: Context, @Suppress("UNUSED_PARAMETER") st: SysState): String? = try {
    val bm = c.getSystemService(android.os.BatteryManager::class.java)
    fun fmt(ms: Long): String { val m = ms / 60_000; return if (m >= 60) "${m / 60}H${(m % 60).toString().padStart(2, '0')}" else "${m}M" }
    if (bm.isCharging) {
        val t = bm.computeChargeTimeRemaining()
        if (t > 0) "FULL ${fmt(t)}" else "CHARGING"
    } else {
        val d = c.getSystemService(android.os.PowerManager::class.java).batteryDischargePrediction
        d?.toMillis()?.takeIf { it > 0 }?.let { "${fmt(it)} LEFT" }
    }
} catch (_: Exception) { null }

/** One designed square for the grid. */
@Composable
private fun SysTile(bg: Color, modifier: Modifier, onTap: () -> Unit, onLong: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(18.u())).background(bg).tap(bg, onLong) { onTap() }) { content() }
}

/** The rest of the switches, each one its own little label in the deck's style. */
@Composable
private fun TileGrid(st: SysState, onChange: () -> Unit) {
    val c = LocalContext.current
    val battery by rememberBattery()
    val gap = 10.u()
    val hudInk = Color(0xFF1C1C1C)
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            // ROTATE: HUD grey, a turning arrow
            SysTile(Hud, Modifier.weight(1f), { Sys.toggleRotate(c); onChange() }) {
                Column(Modifier.padding(10.u())) {
                    Row { P("ROT", FMono, 9, hudInk, 0.1f, modifier = Modifier.weight(1f)); P(if (st.rotate) "AUTO" else "LOCK", FMono, 9, hudInk) }
                    Canvas(Modifier.fillMaxWidth().weight(1f).padding(8.u())) {
                        val r = size.minDimension / 2.6f
                        drawArc(hudInk, -60f, 300f, false, Offset(center.x - r, center.y - r), Size(r * 2, r * 2), style = Stroke(3.dp.toPx()))
                        val tip = Offset(center.x + r * 0.5f, center.y - r * 0.87f)
                        drawLine(hudInk, tip, Offset(tip.x - 9.dp.toPx(), tip.y - 4.dp.toPx()), 3.dp.toPx())
                        drawLine(hudInk, tip, Offset(tip.x - 3.dp.toPx(), tip.y + 9.dp.toPx()), 3.dp.toPx())
                        if (!st.rotate) drawRect(hudInk, Offset(center.x - 5.dp.toPx(), center.y - 4.dp.toPx()), Size(10.dp.toPx(), 8.dp.toPx()))
                    }
                    P("AUTO-ROTATE", FMono, 7, hudInk, 0.06f)
                }
            }
            // NFC: cream sticker with the black band and tap waves
            SysTile(Cream, Modifier.weight(1f), { Sys.open(c, Settings.Panel.ACTION_NFC) }) {
                Column(Modifier.padding(top = 10.u())) {
                    P("NFC", FArchivo, 20, Screen0, modifier = Modifier.padding(horizontal = 10.u()))
                    Box(Modifier.padding(top = 4.u()).fillMaxWidth(0.8f).background(Screen0).padding(start = 10.u(), top = 2.u(), bottom = 2.u())) {
                        P("TAP-559", FArchivo, 10, Cream, 0.06f)
                    }
                    Canvas(Modifier.fillMaxWidth().weight(1f).padding(10.u())) {
                        for (i in 1..3) {
                            val r = size.minDimension * 0.16f * i
                            drawArc(Screen0, -45f, 90f, false, Offset(size.width * 0.25f - r, center.y - r), Size(r * 2, r * 2), style = Stroke(2.dp.toPx()))
                        }
                    }
                }
            }
            // HOTSPOT: navy, orange radio rings
            SysTile(Navy, Modifier.weight(1f), { Sys.open(c, "android.settings.TETHER_SETTINGS") }) {
                Column(Modifier.padding(10.u())) {
                    Row(verticalAlignment = Alignment.Top) {
                        P("HOTSPOT", FAnton, 15, Color(0xFFE9E9EE), lh = 1f, modifier = Modifier.weight(1f))
                        Box(Modifier.padding(top = 2.u()).size(5.u()).background(Poster, CircleShape))
                    }
                    Canvas(Modifier.fillMaxWidth().weight(1f)) {
                        drawCircle(Poster, 3.dp.toPx(), center)
                        for (i in 1..3) drawCircle(Poster.copy(alpha = 1f - i * 0.25f), size.minDimension * 0.13f * i, center, style = Stroke(1.5.dp.toPx()))
                    }
                    P("SHARE ▸ LINK", FMono, 7, Color(0xFF8D8FA3), 0.06f)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            // PLANE: poster orange, 飛行 big
            SysTile(Poster, Modifier.weight(1f), { Sys.open(c, Settings.ACTION_AIRPLANE_MODE_SETTINGS) }) {
                Column(Modifier.padding(10.u())) {
                    P("air", FArchivo, 18, Screen0, lh = 1f)
                    Box(Modifier.weight(1f))
                    P("飛行", FPixel, 30, Screen0, lh = 1f)
                    P("MODE C50-01", FMono, 7, Screen0, 0.06f)
                }
            }
            // GPS: LED board, crosshair on a grid
            SysTile(Screen0, Modifier.weight(1f).dotGrid(Color(0xFF1C1C1C)), { Sys.open(c, Settings.ACTION_LOCATION_SOURCE_SETTINGS) }) {
                Column(Modifier.padding(10.u())) {
                    Row { P("GPS", FPixel, 14, Led, modifier = Modifier.weight(1f)); P("位置", FPixel, 12, Led) }
                    Canvas(Modifier.fillMaxWidth().weight(1f).padding(6.u())) {
                        val r = size.minDimension / 2.4f
                        drawCircle(Led, r, center, style = Stroke(1.5.dp.toPx()))
                        drawLine(Led, Offset(center.x - r * 1.3f, center.y), Offset(center.x + r * 1.3f, center.y), 1.dp.toPx())
                        drawLine(Led, Offset(center.x, center.y - r * 1.3f), Offset(center.x, center.y + r * 1.3f), 1.dp.toPx())
                        drawCircle(Led, 3.dp.toPx(), center)
                    }
                    P("LAT/LON ▸ SET", FPixel, 9, Color(0xFF6B5420))
                }
            }
            // BATTERY: cream with a big number and cell bars
            SysTile(Color(0xFFDCD9CF), Modifier.weight(1f), { Sys.open(c, Intent.ACTION_POWER_USAGE_SUMMARY) }) {
                Column(Modifier.padding(10.u())) {
                    val left = batteryLeft(c, st)
                    Row { P("BATT", FMono, 9, Screen0, 0.1f, modifier = Modifier.weight(1f)); left?.let { P(it, FMono, 9, Screen0, 0.04f) } }
                    Row(verticalAlignment = Alignment.Bottom) {
                        P("$battery", FAnton, 34, Screen0, lh = 1f)
                        P("%", FMono, 11, Screen0, modifier = Modifier.padding(bottom = 4.u()))
                    }
                    Box(Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(2.u())) {
                        for (i in 0 until 8) {
                            Box(Modifier.weight(1f).height(10.u()).background(if (battery > i * 12.5f) Screen0 else Color(0x33000000)))
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            // SOUND: HUD grey with a level meter
            SysTile(Color(0xFF6F6F6C), Modifier.weight(1f), { Sys.open(c, Settings.ACTION_SOUND_SETTINGS) }) {
                Column(Modifier.padding(10.u())) {
                    P("SOUND", FAnton, 15, Screen0, lh = 1f)
                    Box(Modifier.weight(1f))
                    Row(Modifier.height(34.u()), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.u())) {
                        for (i in 0 until 7) {
                            val on = st.vol > i / 7f
                            Box(Modifier.weight(1f).fillMaxHeight((i + 2) / 9f).background(if (on) Screen0 else Color(0x33000000)))
                        }
                    }
                    P("VOL ${(st.vol * 100).roundToInt()}", FMono, 7, Screen0, 0.06f, modifier = Modifier.padding(top = 3.u()))
                }
            }
            // APPS: navy grid of squares
            SysTile(Color(0xFF15182E), Modifier.weight(1f), { Sys.open(c, Settings.ACTION_APPLICATION_SETTINGS) }) {
                Column(Modifier.padding(10.u())) {
                    P("APPS", FAnton, 15, Color(0xFFE9E9EE), lh = 1f)
                    Box(Modifier.weight(1f))
                    for (r in 0 until 3) {
                        Row(Modifier.padding(top = 3.u()), horizontalArrangement = Arrangement.spacedBy(3.u())) {
                            for (q in 0 until 4) Box(Modifier.size(9.u()).background(if (r == 1 && q == 2) Poster else Color(0x55E9E9EE)))
                        }
                    }
                }
            }
            // SHADE: the phone's own panel, black with a big down arrow
            // tap: the phone's own shade · hold: switch our panels replacing it on/off
            var swap by remember { mutableStateOf(ShadeSwap.on(c)) }
            SysTile(
                Color(0xFF111111), Modifier.weight(1f).border(1.dp, Color(0xFF2A2A2A), RoundedCornerShape(18.u())),
                { Shade.open(c) }, { swap = !swap; ShadeSwap.set(c, swap) },
            ) {
                Column(Modifier.padding(10.u())) {
                    P("HYPEROS", FMono, 8, C.Grey, 0.1f)
                    Box(Modifier.weight(1f))
                    P("↓", FAnton, 40, C.Paper, lh = 1f)
                    P(if (swap) "SG SHADE · ON" else "SG SHADE · OFF", FMono, 7, if (swap) C.Lime else C.Grey, 0.06f)
                }
            }
        }
    }
}

/* ---- notification boards ---- */

/** A Night City data card: dark, scanlines, cut corners, a coloured edge on the left. */
@Composable
private fun Board(accent: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val shape = cut(12)
    Box(modifier.fillMaxWidth().clip(shape).background(CpPanel).scan().border(1.dp, CpRedDim, shape)) {
        Box(Modifier.matchParentSize().drawBehind { drawRect(accent, Offset.Zero, Size(3.dp.toPx(), size.height)) })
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
    val accent = Notifs.accent(sbn.packageName)
    val app = remember(sbn.packageName) { Notifs.app(c, sbn.packageName) }
    val title = Notifs.title(sbn)
    val lines = Notifs.lines(sbn)
    val reply = remember(sbn.key, sbn.postTime) { Notifs.replyAction(sbn) }
    val extras = remember(sbn.key, sbn.postTime) { Notifs.extraActions(sbn) }
    val avatar = rememberAvatar(sbn)
    var open by remember { mutableStateOf<String?>(null) } // "reply" | "snooze"
    var text by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf<String?>(null) }
    val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(sbn.postTime))

    fun send(t: String) {
        if (t.isBlank()) return
        if (Notifs.reply(c, sbn, t.trim())) { sent = t.trim(); text = ""; open = null }
    }

    Board(accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.u()).background(accent))
            Box(Modifier.width(7.u()))
            P(app.uppercase(), FRaj, 12, CpCyan, 0.12f, modifier = Modifier.weight(1f))
            P(time, FRaj, 12, CpMute)
        }
        Box(Modifier.height(4.u()))
        Row(Modifier.fillMaxWidth().tap(sbn.key) { Notifs.open(c, sbn) }, verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                if (title.isNotBlank()) P(title.uppercase(), FRaj, 20, CpText, 0.02f, lh = 1.05f)
                lines.forEach { l -> P(l, FRaj, 15, CpMute, lines = if (lines.size == 1) 4 else 2, lh = 1.2f) }
                sent?.let { P("› YOU: $it", FRaj, 14, CpYellow, lines = 2) }
            }
            if (avatar != null) {
                Box(Modifier.width(10.u()))
                Image(avatar, null, Modifier.size(38.u()).clip(androidx.compose.foundation.shape.CutCornerShape(topStart = 8.u())), contentScale = ContentScale.Crop)
            }
        }
        Box(Modifier.height(10.u()))
        Row(horizontalArrangement = Arrangement.spacedBy(6.u()), verticalAlignment = Alignment.CenterVertically) {
            if (reply != null) Chip("↩ REPLY", open == "reply", CpRed) { open = if (open == "reply") null else "reply" }
            extras.forEach { a -> Chip(a.title.toString().uppercase().take(14), false, CpRed) { Notifs.act(c, a) } }
            Chip("Zz", open == "snooze", CpYellow) { open = if (open == "snooze") null else "snooze" }
            if (sbn.isClearable) Chip("✕", false, CpRed) { Notifs.dismiss(sbn) }
        }
        AnimatedVisibility(open == "reply", enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(top = 10.u())) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.u())) {
                    items(QUICK) { q -> Chip(q, false, CpCyan) { send(q) } }
                }
                Box(Modifier.height(8.u()))
                val field = androidx.compose.foundation.shape.CutCornerShape(topEnd = 10.u(), bottomStart = 10.u())
                Row(
                    Modifier.fillMaxWidth().background(CpBg, field).border(1.dp, CpYellow.copy(alpha = 0.6f), field)
                        .padding(start = 12.u(), end = 6.u(), top = 6.u(), bottom = 6.u()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) P("TYPE A REPLY_", FRaj, 15, CpMute.copy(alpha = 0.6f))
                        BasicTextField(
                            text, { text = it },
                            textStyle = TextStyle(fontFamily = FRaj, fontSize = 17.us(), color = CpText),
                            cursorBrush = SolidColor(CpYellow), maxLines = 4, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Box(
                        Modifier.size(36.u()).background(if (text.isBlank()) CpRedDim else CpYellow, androidx.compose.foundation.shape.CutCornerShape(topEnd = 8.u()))
                            .tap("send") { send(text) },
                        contentAlignment = Alignment.Center,
                    ) { P("▶", FArchivo, 13, CpBg) }
                }
            }
        }
        AnimatedVisibility(open == "snooze", enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            LazyRow(Modifier.padding(top = 10.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                items(SNOOZE) { (label, code) -> Chip(label, false, CpYellow) { Notifs.snooze(sbn, snoozeMs(code)) } }
            }
        }
    }
}

/** HUD button: cut corner, thin outline; filled when it's the live one. */
@Composable
private fun Chip(label: String, on: Boolean, accent: Color, onTap: () -> Unit) {
    val shape = androidx.compose.foundation.shape.CutCornerShape(topEnd = 7.u(), bottomStart = 7.u())
    Box(
        Modifier.background(if (on) accent else CpBg, shape)
            .border(1.dp, if (on) accent else accent.copy(alpha = 0.6f), shape)
            .tap(label) { onTap() }
            .padding(horizontal = 12.u(), vertical = 6.u()),
    ) { P(label, FRaj, 13, if (on) CpBg else accent, 0.06f) }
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
    LaunchedEffect(Unit) { while (true) { delay(1000); list = sessions(c); tick++ } }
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
    val accent = CpRed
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
        Modifier.fillMaxWidth().clip(cut(16)).background(CpPanel).scan()
            .border(1.dp, CpRed.copy(alpha = 0.6f), cut(16))
            .tap(pkg) { try { mc.sessionActivity?.send() } catch (_: Exception) {} }
            .padding(12.u()),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.size(84.u()).clip(androidx.compose.foundation.shape.CutCornerShape(topStart = 12.u())).background(CpBg)) {
                if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else P("♪", FAnton, 34, accent, modifier = Modifier.align(Alignment.Center))
            }
            Box(Modifier.width(12.u()))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.u()).background(CpCyan))
                    Box(Modifier.width(6.u()))
                    P((if (playing) "NOW PLAYING // " else "PAUSED // ") + app.uppercase(), FRaj, 11, CpCyan, 0.1f)
                }
                Box(Modifier.height(4.u()))
                P(title.uppercase(), FRaj, 21, CpText, 0.02f, lines = 2, lh = 1f)
                P(artist, FRaj, 13, CpMute)
                if (album.isNotBlank() && !yt) {
                    // Spotify: the album name opens the album
                    P(
                        "◉ $album" + if (spotify) "  ↗" else "", FRaj, 12, if (spotify) CpCyan else CpMute,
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
                Box(Modifier.fillMaxWidth().height(3.u()).background(CpRedDim))
                Box(Modifier.fillMaxWidth((pos.toFloat() / dur).coerceIn(0f, 1f)).height(3.u()).background(accent))
            }
            Row {
                P(t(pos), FRaj, 11, CpCyan, modifier = Modifier.weight(1f))
                P(t(dur), FRaj, 11, CpMute)
            }
        }
        Box(Modifier.height(8.u()))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (spotify && like != null) {
                Box(
                    Modifier.size(44.u()).border(1.dp, if (isLiked) CpYellow else CpRedDim, androidx.compose.foundation.shape.CutCornerShape(topEnd = 10.u()))
                        .tap("like") { mc.transportControls.sendCustomAction(like, null); likedNow = !isLiked },
                    contentAlignment = Alignment.Center,
                ) { P(if (isLiked) "♥" else "♡", FArchivo, 18, if (isLiked) CpYellow else CpText) }
            } else if (yt) {
                Box(
                    Modifier.height(44.u()).border(1.dp, CpCyan, androidx.compose.foundation.shape.CutCornerShape(topEnd = 10.u(), bottomStart = 10.u())).tap("pop") { popOut(c, mc) }.padding(horizontal = 12.u()),
                    contentAlignment = Alignment.Center,
                ) { P("⧉ POP OUT", FRaj, 15, CpCyan, 0.06f) }
            } else Box(Modifier.size(44.u()))
            Box(Modifier.weight(1f))
            Ctrl("⏮") { mc.transportControls.skipToPrevious() }
            Box(Modifier.width(10.u()))
            Box(
                Modifier.size(56.u()).background(accent, androidx.compose.foundation.shape.CutCornerShape(topEnd = 14.u(), bottomStart = 14.u())).tap("pp$playing") {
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
        Modifier.size(44.u()).border(1.dp, CpRedDim, androidx.compose.foundation.shape.CutCornerShape(topEnd = 10.u(), bottomStart = 10.u())).tap(glyph) { onTap() },
        contentAlignment = Alignment.Center,
    ) { P(glyph, FArchivo, 16, CpText) }
}
