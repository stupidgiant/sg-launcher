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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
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
        /** Somebody is calling: the app's own buttons, and it stays until it stops ringing. */
        val call: List<String> = emptyList(),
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
            if (!on(l)) return
            val n = sbn.notification
            val call = n.category == android.app.Notification.CATEGORY_CALL && n.fullScreenIntent != null && !n.actions.isNullOrEmpty()
            // answered or given up: the ringing card goes
            if (!call && card.value?.let { it.key == sbn.key && it.call.isNotEmpty() } == true) leaving.value = true
            if (!call && (sbn.isOngoing || !Notifs.isChat(sbn))) return
            // chat apps re-post the same notification all the time: only a new last message counts
            val (mark, mine) = if (call) "call|${n.`when`}" to false else Notifs.last(sbn)
            if (call && card.value?.key == sbn.key) return
            if (!call && seen.put(sbn.key, mark) == mark) return
            while (seen.size > 60) seen.remove(seen.keys.first())
            if (mine || quiet && !call) return
            val svc = LockService.instance ?: return
            if (l.getSystemService(PowerManager::class.java)?.isInteractive == false) return
            if (l.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return
            val front = svc.frontApp
            if (front == sbn.packageName && !call || front != null && "camera" in front) return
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
                !call && Notifs.replyAction(sbn) != null,
                if (call) n.actions.take(2).map { it.title?.toString().orEmpty() } else emptyList(),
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
        if (c.call.isEmpty()) stay() else handler.removeCallbacks(hide)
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
                    Box(Modifier.asleep()) { Slide(turn.intValue, leaving.value, { drop() }, { if (it || now.call.isNotEmpty()) handler.removeCallbacks(hide) else stay() }) {
                        MsgPopCard(
                            now,
                            onOpen = { find(now.key)?.let { Notifs.open(svc, it) }; leaving.value = true },
                            onReply = { ShadeActivity.reply(svc, now.key); leaving.value = true },
                            onRead = { find(now.key)?.let { s -> Notifs.readAction(s)?.let { Notifs.act(svc, it) } ?: Notifs.dismiss(s) }; leaving.value = true },
                            onAct = { i -> find(now.key)?.notification?.actions?.getOrNull(i)?.let { Notifs.act(svc, it) }; leaving.value = true },
                        )
                    } }
                }
            }
        }
        val lp = WindowManager.LayoutParams(
            width, (MSG_POP_H * u * dm.density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.END; y = top }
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

/** Shoots in from the right edge with a glitch, follows the finger, and leaves the way it came. */
@Composable
private fun Slide(turn: Int, leaving: Boolean, onGone: () -> Unit, onTouch: (Boolean) -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val y = remember { Animatable(0f) }
    val x = remember { Animatable(1.1f) }
    val noise = remember { Animatable(1f) }
    var since by remember { mutableStateOf(0L) }
    LaunchedEffect(turn) {
        since = SystemClock.uptimeMillis()
        y.snapTo(0f); noise.snapTo(1f)
        launch { noise.animateTo(0f, tween(520, easing = androidx.compose.animation.core.LinearEasing)) }
        // a second message while it's up gives it a kick instead of the whole trip
        if (x.value < 0.5f) x.snapTo(0.12f)
        x.animateTo(0f, spring(dampingRatio = 0.68f, stiffness = 520f))
    }
    LaunchedEffect(leaving) {
        if (leaving) { launch { noise.animateTo(1f, tween(120)) }; x.animateTo(1.1f, tween(200, easing = androidx.compose.animation.core.FastOutLinearInEasing)); onGone() }
    }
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
            .graphicsLayer { translationY = y.value * size.height; translationX = x.value * size.width }
            .glitch { noise.value },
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

/** The yellow for calls and for apps without a colour of their own. */
internal val Neon = Color(0xFFFCE300)
private val Hot = Color(0xFFFF2A4D)
private val Ice = Color(0xFF35F0FF)

/** Slices of the picture jump sideways, with red and blue left behind. 0 = clean. */
internal fun Modifier.glitch(k: () -> Float): Modifier = drawWithCache {
  // drawn once, then cut up: the card itself isn't drawn again for every slice
  val shot = obtainGraphicsLayer()
  onDrawWithContent {
    val g = k()
    if (g <= 0.02f) { drawContent(); return@onDrawWithContent }
    shot.record { this@onDrawWithContent.drawContent() }
    val beat = (g * 13).toInt()
    val n = 9
    for (i in 0 until n) {
        // the same jump for a few frames, then another: jerky, not wavy
        val r = java.util.Random(beat * 31L + i).let { it.nextInt(); it.nextFloat() }
        val dx = if (r > 0.45f) (r - 0.72f) * size.width * 0.34f * g else 0f
        val top = size.height * i / n; val h = size.height / n
        clipRect(0f, top, size.width, top + h) { translate(dx, 0f) { drawLayer(shot) } }
        if (r > 0.62f) {
            drawRect(Hot, Offset(size.width * (r - 0.6f), top + h * 0.2f), Size(size.width * 0.42f * g, h * 0.16f), alpha = 0.9f)
            drawRect(Ice, Offset(size.width * (1.1f - r), top + h * 0.7f), Size(size.width * 0.3f * g, h * 0.1f), alpha = 0.9f)
        }
    }
  }
}

/** A plate with two corners cut off. */
private fun cut(tl: Float, br: Float) = androidx.compose.foundation.shape.GenericShape { s, _ ->
    moveTo(tl, 0f); lineTo(s.width, 0f); lineTo(s.width, s.height - br); lineTo(s.width - br, s.height); lineTo(0f, s.height); lineTo(0f, tl); close()
}

@Composable
internal fun MsgPopCard(c: MsgPop.Card, onOpen: () -> Unit, onReply: () -> Unit, onRead: () -> Unit, onAct: (Int) -> Unit = {}) {
    val calling = c.call.isNotEmpty()
    // at night the solid strip and button become lines too; a call stays loud
    val soft = LocalNight.current && !calling
    val hue = if (calling) Neon else popColor(c.pkg)
    val d = androidx.compose.ui.platform.LocalDensity.current.density
    val u = LocalU.current * d
    val plate = remember(u) { cut(16 * u, 22 * u) }
    val face = remember(u) { cut(10 * u, 10 * u) }
    // always dark, so night mode has nothing to translate
    CompositionLocalProvider(LocalNight provides false) {
        Box(
            Modifier.fillMaxSize().padding(start = 14.u(), top = 3.u(), bottom = 3.u())
                .clip(plate).background(Color(0xFF0C0608)).drawBehind {
                    // its own colour glowing in from the edge, and scan lines over it
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(hue.copy(alpha = 0.30f), Color.Transparent), endX = size.width * 0.8f))
                    var y = 0f; while (y < size.height) { drawRect(Color.Black.copy(alpha = 0.28f), Offset(0f, y), Size(size.width, 1.2f * u)); y += 3.4f * u }
                }
                .border(1.6f.u(), hue, plate)
                .pointerInput(c.key) { detectTapGestures { onOpen() } },
        ) {
            // the header is a solid strip with a slanted end
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(24.u())) {
                val w = size.width * 0.66f
                val p = androidx.compose.ui.graphics.Path().apply { moveTo(0f, 0f); lineTo(w, 0f); lineTo(w - size.height, size.height); lineTo(0f, size.height); close() }
                drawPath(p, hue, alpha = if (soft) 0.16f else 1f)
                for (i in 0 until 4) {
                    val x = w + (6 + i * 9) * u
                    drawLine(hue, Offset(x, 0f), Offset(x - size.height, size.height), strokeWidth = 3f * u, alpha = 1f - i * 0.24f)
                }
            }
            Row(Modifier.fillMaxWidth().height(24.u()).padding(start = 18.u(), end = 12.u()), verticalAlignment = Alignment.CenterVertically) {
                Words(if (calling) "着信" else "新着", FPixel, 14, if (soft) hue else C.Ink)
                Words((if (calling) "INCOMING CALL" else "NEW MESSAGE") + " // " + c.app.uppercase(), FArchivo, 10, if (soft) hue else C.Ink, Modifier.width(196.u()).padding(start = 8.u()), spacing = 0.04f)
                Box(Modifier.weight(1f))
                Words(c.time, FMono, 11, hue)
            }
            Row(Modifier.fillMaxSize().padding(top = 32.u(), start = 12.u(), end = 14.u(), bottom = 10.u())) {
                Box(Modifier.size(56.u()).clip(face).background(hue.copy(alpha = 0.18f)).border(1.6f.u(), hue, face), contentAlignment = Alignment.Center) {
                    if (c.avatar != null) Image(c.avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Words(c.who.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·", FAnton, 30, hue)
                }
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 11.u())) {
                    Words(c.who, FArchivo, 20, hue)
                    Words(c.text, FPixel, 14, C.Paper, Modifier.weight(1f).padding(top = 1.u()), lines = 2)
                    Row(Modifier.fillMaxWidth().height(34.u()).padding(end = 12.u()), horizontalArrangement = Arrangement.spacedBy(6.u())) {
                        if (calling) c.call.forEachIndexed { i, t -> Key(t.uppercase(), "", if (i == 0 && c.call.size > 1) Hot else C.Lime, true, Modifier.weight(1f)) { onAct(i) } }
                        else {
                            if (c.canReply) Key("REPLY", "返信", hue, !soft, Modifier.weight(1.4f), onReply)
                            Key("READ", "既読", hue, false, Modifier.weight(1f), onRead)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Key(label: String, jp: String, hue: Color, solid: Boolean, modifier: Modifier, on: () -> Unit) {
    val ink = if (!solid) hue else if (hue.luminance() < 0.12f) C.Paper else C.Ink
    val u = LocalU.current * androidx.compose.ui.platform.LocalDensity.current.density
    val shape = remember(u) { cut(0f, 9 * u) }
    Row(
        modifier.fillMaxHeight().clip(shape).then(if (solid) Modifier.background(hue) else Modifier.border(1.6f.u(), hue, shape))
            .pointerInput(label) { detectTapGestures { on() } }.padding(horizontal = 10.u()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Words(label, FArchivo, 14, ink)
        Words(jp, FPixel, 13, ink)
    }
}
