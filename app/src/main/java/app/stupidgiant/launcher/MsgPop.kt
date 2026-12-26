package app.stupidgiant.launcher

import android.app.KeyguardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.launch

/**
 * Our own pop-up for new messages, over whatever app you're in: who, what, REPLY and READ.
 * It lies where the phone's own pop-up would drop down. Quiet on the lock screen, in Do Not Disturb,
 * for muted chats, in the camera, and while that chat app itself is open.
 */
object MsgPop {
    class Card(
        val key: String, val pkg: String, val app: String, val who: String, val text: String,
        val time: String, val avatar: ImageBitmap?, val canReply: Boolean,
    )

    private const val PREFS = "msg_pop"
    fun on(c: Context) = c.getSharedPreferences(PREFS, 0).getBoolean("on", true)
    fun set(c: Context, v: Boolean) { c.getSharedPreferences(PREFS, 0).edit().putBoolean("on", v).apply(); if (!v) drop() }

    /** Our Messages panel or a reply sheet is up: it already shows the message. */
    @Volatile var quiet = false

    private const val STAY = 6500L
    private val handler = Handler(Looper.getMainLooper())
    private val seen = LinkedHashMap<String, String>()
    private val card = mutableStateOf<Card?>(null)
    /** Goes up with each message, to slide in again and restart the clock. */
    private val turn = mutableIntStateOf(0)
    private val leaving = mutableStateOf(false)
    private var view: View? = null
    private var owner: WindowOwner? = null
    private val hide = Runnable { leaving.value = true }

    fun offer(l: NotificationListenerService, sbn: StatusBarNotification, map: NotificationListenerService.RankingMap?) {
        try {
            if (!on(l) || sbn.isOngoing || !Notifs.isChat(sbn)) return
            // chat apps re-post the same notification all the time: only a new last message counts
            val (mark, mine) = Notifs.last(sbn)
            if (seen.put(sbn.key, mark) == mark) return
            while (seen.size > 60) seen.remove(seen.keys.first())
            if (mine || quiet) return
            val svc = LockService.instance ?: return
            if (l.getSystemService(PowerManager::class.java)?.isInteractive == false) return
            if (l.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return
            val front = svc.frontApp
            if (front == sbn.packageName || front != null && "camera" in front) return
            if (map != null) {
                val r = NotificationListenerService.Ranking()
                // muted chats come in on a quiet channel; Do Not Disturb decides the rest
                if (map.getRanking(sbn.key, r) && (r.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT || !r.matchesInterruptionFilter())) return
            }
            val app = Notifs.app(l, sbn.packageName)
            show(svc, Card(
                sbn.key, sbn.packageName, app, Notifs.title(sbn).ifBlank { app }, Notifs.lines(sbn).lastOrNull().orEmpty(),
                java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(sbn.postTime)),
                try { sbn.notification.getLargeIcon()?.loadDrawable(l)?.toBitmap(144, 144)?.asImageBitmap() } catch (_: Exception) { null },
                Notifs.replyAction(sbn) != null,
            ))
        } catch (_: Exception) {
        }
    }

    /** Read or cleared somewhere else: no reason to keep it up. */
    fun gone(key: String) { if (card.value?.key == key) leaving.value = true }

    private fun find(key: String) = SignalListener.instance?.let { i ->
        try { i.getActiveNotifications(arrayOf(key))?.firstOrNull() } catch (_: Exception) { null }
    }

    private fun show(svc: LockService, c: Card) {
        card.value = c
        leaving.value = false
        turn.intValue++
        stay()
        if (view != null) return
        val dm = svc.resources.displayMetrics
        val width = minOf(dm.widthPixels, (430 * dm.density).toInt())
        val u = width / dm.density / 390f
        val sb = svc.resources.getIdentifier("status_bar_height", "dimen", "android")
        val top = if (dm.widthPixels > dm.heightPixels) (6 * dm.density).toInt() else if (sb != 0) svc.resources.getDimensionPixelSize(sb) else (28 * dm.density).toInt()
        val o = WindowOwner()
        val v = ComposeView(svc).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            setContent {
                val now = card.value ?: return@setContent
                CompositionLocalProvider(LocalU provides u, LocalNight provides Modes.nightNow(svc), LocalDensity provides Density(LocalDensity.current.density, 1f)) {
                    Slide(turn.intValue, leaving.value, { drop() }, { if (it) handler.removeCallbacks(hide) else stay() }) {
                        MsgPopCard(
                            now,
                            onOpen = { find(now.key)?.let { Notifs.open(svc, it) }; leaving.value = true },
                            onReply = { ShadeActivity.reply(svc, now.key); leaving.value = true },
                            onRead = { find(now.key)?.let { s -> Notifs.readAction(s)?.let { Notifs.act(svc, it) } ?: Notifs.dismiss(s) }; leaving.value = true },
                        )
                    }
                }
            }
        }
        val lp = WindowManager.LayoutParams(
            width, (MSG_POP_H * u * dm.density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = top }
        o.start()
        try { svc.getSystemService(WindowManager::class.java).addView(v, lp); view = v; owner = o } catch (_: Exception) { o.stop() }
    }

    private fun stay() { handler.removeCallbacks(hide); handler.postDelayed(hide, STAY) }

    fun drop() {
        handler.removeCallbacks(hide)
        val v = view ?: return
        view = null
        try { v.context.getSystemService(WindowManager::class.java).removeViewImmediate(v) } catch (_: Exception) {}
        owner?.stop(); owner = null
        card.value = null
    }
}

/** What Compose needs from an activity, for a window that has none. */
internal class WindowOwner(back: () -> Unit = {}) : LifecycleOwner, SavedStateRegistryOwner, androidx.activity.OnBackPressedDispatcherOwner {
    override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher { back() }
    private val reg = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    fun start() { saved.performRestore(null); reg.currentState = Lifecycle.State.RESUMED }
    /** Out of sight: loops and animations inside stop until it's back. */
    fun rest(on: Boolean) { reg.currentState = if (on) Lifecycle.State.CREATED else Lifecycle.State.RESUMED }
    fun stop() { reg.currentState = Lifecycle.State.DESTROYED }
}

internal const val MSG_POP_H = 156

/** Drops in from the top, follows the finger, and leaves up or to the side. */
@Composable
private fun Slide(turn: Int, leaving: Boolean, onGone: () -> Unit, onTouch: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val y = remember { Animatable(-1.1f) }
    val x = remember { Animatable(0f) }
    var since by remember { mutableStateOf(0L) }
    LaunchedEffect(turn) {
        since = SystemClock.uptimeMillis()
        x.snapTo(0f)
        y.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 420f))
    }
    LaunchedEffect(leaving) { if (leaving) { y.animateTo(-1.1f, tween(170)); onGone() } }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    // it can land under a finger that was already on its way somewhere else
                    val early = SystemClock.uptimeMillis() - since < 450
                    if (early) d.consume()
                    onTouch(true)
                    do {
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        if (early) e.changes.forEach { it.consume() }
                    } while (e.changes.any { it.pressed })
                    onTouch(false)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        scope.launch {
                            when {
                                y.value < -0.18f -> { y.animateTo(-1.1f, tween(130)); onGone() }
                                kotlin.math.abs(x.value) > 0.28f -> { x.animateTo(if (x.value > 0) 1.1f else -1.1f, tween(140)); onGone() }
                                else -> { launch { x.animateTo(0f, spring()) }; y.animateTo(0f, spring()) }
                            }
                        }
                    },
                ) { c, d ->
                    c.consume()
                    scope.launch {
                        x.snapTo(x.value + d.x / size.width)
                        y.snapTo((y.value + d.y / size.height).coerceAtMost(0.04f))
                    }
                }
            }
            .graphicsLayer { translationY = y.value * size.height; translationX = x.value * size.width },
    ) { content() }
}

private fun popColor(pkg: String): Color = when {
    pkg.startsWith("com.whatsapp") -> C.Lime
    pkg.contains("telegram") || pkg.contains("challegram") -> C.Cyan
    pkg.contains("instagram") -> C.Magenta
    pkg.contains("discord") -> Color(0xFF8E7BFF)
    pkg.contains("securesms") -> Color(0xFF5B8CFF)
    pkg.contains("gm") || pkg.contains("mail") -> C.Red
    else -> C.Orange
}

@Composable
private fun Words(t: String, font: FontFamily, size: Int, color: Color, modifier: Modifier = Modifier, lines: Int = 1, lh: Float = 1.2f, spacing: Float = 0f) = BasicText(
    t, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis,
    style = TextStyle(fontFamily = font, fontSize = size.us(), color = color, lineHeight = size.us() * lh, letterSpacing = spacing.em),
)

@Composable
internal fun MsgPopCard(c: MsgPop.Card, onOpen: () -> Unit, onReply: () -> Unit, onRead: () -> Unit) {
    val night = LocalNight.current
    val hue = popColor(c.pkg)
    val block = if (night) Color.Black else hue
    val onBlock = if (night) hue else C.Ink
    Row(
        Modifier.fillMaxSize().padding(horizontal = 6.u(), vertical = 3.u())
            .background(if (night) Color.Black else C.Ink).border(2.u(), hue)
            .pointerInput(c.key) { detectTapGestures { onOpen() } },
    ) {
        // the app's colour, with their face or their first letter
        Box(Modifier.width(76.u()).fillMaxHeight().clipToBounds().background(block).drawBehind {
            // hazard stripes along the bottom, like the tiles
            val s = 7f * density; var x = -s
            while (x < size.width) { drawLine(onBlock, Offset(x, size.height), Offset(x + s, size.height - s), strokeWidth = s * 0.45f); x += s }
        }) {
            Column(Modifier.fillMaxSize().padding(top = 14.u()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.u())) {
                if (c.avatar != null) Image(c.avatar, null, Modifier.size(54.u()).clip(CircleShape).border(2.u(), onBlock, CircleShape), contentScale = ContentScale.Crop)
                else Box(Modifier.size(54.u()).border(2.u(), onBlock, CircleShape), contentAlignment = Alignment.Center) {
                    Txt(c.who.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·", FAnton, 30, onBlock)
                }
                Words("新着", FPixel, 18, onBlock)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 10.u(), end = 10.u(), top = 9.u(), bottom = 9.u())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Words(c.app.uppercase(), FArchivo, 11, hue, Modifier.weight(1f), spacing = 0.06f)
                Words(c.time, FMono, 10, C.Grey)
            }
            Words(c.who, FArchivo, 20, C.Paper, Modifier.padding(top = 1.u()))
            Words(c.text, FPixel, 14, Color(0xFFD6D6CF), Modifier.weight(1f).padding(top = 2.u()), lines = 2)
            Row(Modifier.fillMaxWidth().height(36.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                if (c.canReply) Key("REPLY", "返信", hue, true, Modifier.weight(1.4f), onReply)
                Key("READ", "既読", hue, false, Modifier.weight(1f), onRead)
            }
        }
    }
}

@Composable
private fun Key(label: String, jp: String, hue: Color, solid: Boolean, modifier: Modifier, on: () -> Unit) {
    val ink = if (!solid) hue else if (hue.luminance() < 0.12f) C.Paper else C.Ink
    Row(
        modifier.fillMaxHeight().then(if (solid) Modifier.background(hue) else Modifier.border(2.u(), hue))
            .pointerInput(label) { detectTapGestures { on() } }.padding(horizontal = 10.u()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Words(label, FArchivo, 15, ink)
        Words(jp, FPixel, 13, ink)
    }
}
