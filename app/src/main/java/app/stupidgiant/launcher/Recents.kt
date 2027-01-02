package app.stupidgiant.launcher

import android.accessibilityservice.AccessibilityService
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The apps you were just in, newest first, from Android's own usage events. Android gives no app but
 * the phone's own launcher the live previews or the right to close other apps, so these are cards in
 * each app's colour, and CLOSE ALL works the phone's own screen for you (see Clean).
 */
object Recents {
    const val ACTION = "app.stupidgiant.launcher.RECENTS"
    class Item(val pkg: String, val label: String, val at: Long, val icon: ImageBitmap, val color: Color, val kanji: String)

    private const val PREFS = "recents"
    private const val AWAY = "recents_away"
    fun on(c: Context) = c.getSharedPreferences(PREFS, 0).getBoolean("on", true)
    fun set(c: Context, v: Boolean) = c.getSharedPreferences(PREFS, 0).edit().putBoolean("on", v).apply()

    val items = MutableStateFlow<List<Item>>(emptyList())

    private class Face(val label: String, val icon: ImageBitmap, val color: Color, val kanji: String)
    private val faces = HashMap<String, Face?>()
    private val last = HashMap<String, Long>()
    private val away = HashMap<String, Long>()
    private var upTo = 0L
    private var front: String? = null

    /** Only what happened since the last look is read, so it opens at once after the first time. */
    @Synchronized
    fun refresh(c: Context) {
        val app = c.applicationContext
        val now = System.currentTimeMillis()
        // what you put away stays away, also after the launcher itself was restarted
        if (upTo == 0L) app.getSharedPreferences(AWAY, 0).all.forEach { (k, v) -> if (v is Long && now - v < 72 * 3600_000L) away[k] = v }
        val from = if (upTo == 0L) now - 36 * 3600_000L else upTo
        try {
            val ev = app.getSystemService(UsageStatsManager::class.java).queryEvents(from, now)
            val e = UsageEvents.Event()
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
                if (e.packageName == app.packageName) {
                    // our panels lie over an app; only the home screen replaces it
                    if (e.className?.endsWith("MainActivity") == true) front = null
                    continue
                }
                front = e.packageName
                last[e.packageName] = maxOf(last[e.packageName] ?: 0L, e.timeStamp)
            }
            // events can be written a moment late: look back a little next time
            upTo = now - 5_000L
        } catch (_: Exception) {
        }
        val out = ArrayList<Item>()
        for ((pkg, at) in last.entries.sortedByDescending { it.value }) {
            if (out.size >= 15) break
            if (pkg == front || at <= (away[pkg] ?: 0L)) continue
            val f = faces.getOrPut(pkg) { face(app, pkg) } ?: continue
            out += Item(pkg, f.label, at, f.icon, f.color, f.kanji)
        }
        items.value = out
    }

    @Synchronized fun putAway(c: Context, i: Item) {
        away[i.pkg] = System.currentTimeMillis()
        items.value = items.value.filter { it.pkg != i.pkg }
        save(c)
    }

    /** After closing everything: an empty screen, until you open something again. */
    @Synchronized fun clear(c: Context) {
        refresh(c)
        val now = System.currentTimeMillis()
        last.keys.forEach { away[it] = now }
        items.value = emptyList()
        save(c)
    }

    private fun save(c: Context) {
        val old = System.currentTimeMillis() - 72 * 3600_000L
        away.entries.removeAll { it.value < old }
        c.getSharedPreferences(AWAY, 0).edit().clear().apply { away.forEach { (k, v) -> putLong(k, v) } }.apply()
    }

    private fun face(c: Context, pkg: String): Face? {
        val pm = c.packageManager
        if (pm.getLaunchIntentForPackage(pkg) == null) return null
        val home = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).any { it.activityInfo.packageName == pkg }
        if (home && !pkg.contains("settings")) return null
        return try {
            val info = pm.getApplicationInfo(pkg, 0)
            val bmp = pm.getApplicationIcon(info).toBitmap(192, 192)
            Face(pm.getApplicationLabel(info).toString(), bmp.asImageBitmap(), hue(bmp), kanji(info))
        } catch (_: Exception) { null }
    }

    private fun kanji(i: ApplicationInfo) = when (i.category) {
        ApplicationInfo.CATEGORY_GAME -> "遊"
        ApplicationInfo.CATEGORY_AUDIO -> "音"
        ApplicationInfo.CATEGORY_VIDEO -> "映"
        ApplicationInfo.CATEGORY_IMAGE -> "写"
        ApplicationInfo.CATEGORY_SOCIAL -> "話"
        ApplicationInfo.CATEGORY_NEWS -> "報"
        ApplicationInfo.CATEGORY_MAPS -> "図"
        ApplicationInfo.CATEGORY_PRODUCTIVITY -> "仕"
        else -> "応"
    }

    /** The icon's own strongest colour; paper or panel for black-and-white ones. */
    internal fun hue(b: android.graphics.Bitmap): Color {
        val s = android.graphics.Bitmap.createScaledBitmap(b, 24, 24, true)
        val w = FloatArray(12); val r = FloatArray(12); val g = FloatArray(12); val bl = FloatArray(12)
        val hsv = FloatArray(3)
        var seen = 0; var light = 0f
        for (y in 0 until 24) for (x in 0 until 24) {
            val p = s.getPixel(x, y)
            if (p ushr 24 < 128) continue
            android.graphics.Color.colorToHSV(p, hsv)
            seen++; light += hsv[2]
            val k = hsv[1] * hsv[1] * hsv[2]
            if (hsv[1] < 0.25f) continue
            val i = (hsv[0] / 30f).toInt().coerceIn(0, 11)
            w[i] += k
            r[i] += k * android.graphics.Color.red(p); g[i] += k * android.graphics.Color.green(p); bl[i] += k * android.graphics.Color.blue(p)
        }
        val i = w.indices.maxByOrNull { w[it] } ?: 0
        if (seen == 0 || w[i] < seen * 0.04f) return if (seen > 0 && light / seen > 0.5f) C.Paper else C.Panel
        return Color(r[i] / w[i] / 255f, g[i] / w[i] / 255f, bl[i] / w[i] / 255f)
    }

    fun open(c: Context, i: Item) {
        when {
            !Doom.allowed(c, i.pkg) -> Toast.makeText(c, "Daily limit hit. Doomscroll tile > PC unlock.", Toast.LENGTH_SHORT).show()
            !PostPass.enter(c, i.pkg) && Pause.applies(c, i.pkg) -> Pause.bring(c, i.pkg)
            else -> c.packageManager.getLaunchIntentForPackage(i.pkg)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** The phone's own recent apps, the only screen allowed to close them. */
    fun system(c: Context) {
        if (LockService.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS) != true)
            Toast.makeText(c, "Turn on the SG accessibility helper first", Toast.LENGTH_LONG).show()
    }
}

/** Opened by the left bar of the gesture app. Asked for again while it's up: straight to the last app. */
class RecentsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        still(true)
        if (!Recents.on(this)) {
            val app = applicationContext
            finish()
            android.os.Handler(mainLooper).postDelayed({ Recents.system(app) }, 60L)
            return
        }
        enableEdgeToEdge()
        window.attributes = window.attributes.apply { screenBrightness = sleepLight(this@RecentsActivity) }
        setContent {
            BoxWithConstraints(Modifier.fillMaxSize().asleep()) {
                val d = LocalDensity.current
                val u = if (maxWidth > maxHeight) maxHeight.value / 390f else minOf(maxWidth.value / 390f, maxHeight.value / 620f)
                CompositionLocalProvider(LocalU provides u, LocalDensity provides Density(d.density, 1f), LocalNight provides Modes.nightNow(this@RecentsActivity)) {
                    val list by Recents.items.collectAsState()
                    val waiting by SignalListener.items.collectAsState()
                    var ram by remember { mutableStateOf(Ram.now(this@RecentsActivity)) }
                    WhileOn { while (true) { ram = Ram.now(this@RecentsActivity); kotlinx.coroutines.delay(1500) } }
                    RecentsScreen(
                        list, Usage.granted(this@RecentsActivity), ram,
                        unread = { p -> waiting.filter { it.packageName == p }.sumOf { Notifs.count(it) } },
                        onOpen = { go(it) },
                        onAway = { Recents.putAway(this@RecentsActivity, it) },
                        onInfo = { leave { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + it.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                        onClean = { val app = applicationContext; leave { Clean.run(app) } },
                        onSystem = { val app = applicationContext; leave { android.os.Handler(mainLooper).postDelayed({ Recents.system(app) }, 120L) } },
                        onHome = { leave { startActivity(Intent(this@RecentsActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                        onAccess = { leave { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                        onClose = { leave {} },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch(Dispatchers.IO) { Recents.refresh(this@RecentsActivity) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Recents.items.value.firstOrNull()?.let { go(it) }
    }

    private fun go(i: Recents.Item) = leave { Recents.open(this, i) }

    private fun leave(first: () -> Unit) {
        try { first() } catch (_: Exception) {}
        finish()
        still(false)
    }

    // the cards bring their own movement
    private fun still(opening: Boolean) {
        if (Build.VERSION.SDK_INT >= 34) overrideActivityTransition(if (opening) OVERRIDE_TRANSITION_OPEN else OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    override fun onUserLeaveHint() { super.onUserLeaveHint(); finish() }
}

@Composable
private fun Word(t: String, font: FontFamily, size: Int, color: Color, modifier: Modifier = Modifier) = BasicText(
    t, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
    style = TextStyle(fontFamily = font, fontSize = size.us(), color = color),
)

private fun ago(at: Long): String {
    val m = ((System.currentTimeMillis() - at) / 60_000L).coerceAtLeast(0)
    return when { m < 1 -> "JUST NOW"; m < 60 -> "$m MIN AGO"; m < 1440 -> "${m / 60} H AGO"; else -> "YESTERDAY" }
}

/** Newest at the bottom, by the thumb that opened it; older ones climb away. */
@Composable
internal fun RecentsScreen(
    list: List<Recents.Item>, granted: Boolean, ram: Ram, unread: (String) -> Int,
    onOpen: (Recents.Item) -> Unit, onAway: (Recents.Item) -> Unit, onInfo: (Recents.Item) -> Unit,
    onClean: () -> Unit, onSystem: () -> Unit, onHome: () -> Unit, onAccess: () -> Unit, onClose: () -> Unit,
) {
    val show = remember { Animatable(0f) }
    LaunchedEffect(Unit) { show.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 420f)) }
    val base = Modifier.fillMaxSize().graphicsLayer { alpha = show.value.coerceIn(0f, 1f) }.background(Color(0xFF050505))
        .pointerInput(Unit) { detectTapGestures { onClose() } }
    val top: @Composable () -> Unit = {
        RamBar(ram, Modifier.fillMaxWidth().height(50.u()))
        Slot(C.Orange, Modifier.fillMaxWidth().height(66.u()), null) { ink ->
            Box(Modifier.align(Alignment.CenterStart).padding(start = 10.u())) { Txt("RECENTS", FAnton, 54, ink, -0.01f, 1.05f) }
            Column(Modifier.align(Alignment.CenterEnd).padding(end = 10.u()), horizontalAlignment = Alignment.End) {
                Word("最近", FPixel, 20, ink)
                Word("SWIPE = PUT AWAY", FMono, 7, ink)
                Word("HOLD = APP INFO", FMono, 7, ink)
            }
        }
    }
    val cards: @Composable (Modifier) -> Unit = { m ->
        Box(m.clipToBounds().graphicsLayer { translationY = (1f - show.value) * size.height * 0.25f }) {
            when {
                !granted -> Slot(C.Lime, Modifier.align(Alignment.BottomStart).fillMaxWidth().height(110.u()), onAccess) { ink ->
                    Box(Modifier.padding(start = 10.u(), top = 8.u())) { Txt("USAGE ACCESS IS OFF", FAnton, 34, ink) }
                    Word("TAP TO TURN IT ON · 許可", FPixel, 15, ink, Modifier.align(Alignment.BottomStart).padding(10.u()))
                }
                list.isEmpty() -> Word("NOTHING OPEN · 静か", FPixel, 18, C.Dim, Modifier.align(Alignment.Center))
                else -> LazyColumn(Modifier.fillMaxSize(), reverseLayout = true, verticalArrangement = Arrangement.spacedBy(5.u(), Alignment.Bottom)) {
                    item(key = "last") { AppCard(list.first(), true, unread, Modifier.fillMaxWidth().height(154.u()), onOpen, onAway, onInfo) }
                    items(list.drop(1).chunked(2), key = { row -> row.joinToString { it.pkg } }) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.u())) {
                            row.forEach { AppCard(it, false, unread, Modifier.weight(1f).height(108.u()), onOpen, onAway, onInfo) }
                            if (row.size == 1) Box(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
    val keys: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().height(52.u()), horizontalArrangement = Arrangement.spacedBy(5.u())) {
            Slot(C.Paper, Modifier.weight(1f).fillMaxHeight(), onHome) { ink ->
                Box(Modifier.align(Alignment.CenterStart).padding(start = 10.u())) { Txt("HOME", FAnton, 26, ink) }
                Word("ホーム", FPixel, 13, ink, Modifier.align(Alignment.CenterEnd).padding(end = 10.u()))
            }
            Slot(C.Red, Modifier.weight(1.3f).fillMaxHeight(), onClean, onSystem) { ink ->
                Box(Modifier.align(Alignment.CenterStart).padding(start = 10.u())) { Txt("CLOSE ALL", FAnton, 26, ink) }
                Column(Modifier.align(Alignment.CenterEnd).padding(end = 10.u()), horizontalAlignment = Alignment.End) {
                    Word("全終了", FPixel, 13, ink)
                    Word("HOLD = XIAOMI'S", FMono, 7, ink)
                }
            }
        }
    }
    BoxWithConstraints(base) {
        if (maxWidth > maxHeight) Row(
            Modifier.fillMaxSize().padding(start = 40.u(), end = 14.u(), top = 14.u(), bottom = 20.u()), horizontalArrangement = Arrangement.spacedBy(6.u()),
        ) {
            // on its side: the buttons on one half, the cards on the other
            Column(Modifier.weight(0.8f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.u())) { top(); Box(Modifier.weight(1f)); keys() }
            cards(Modifier.weight(1f).fillMaxHeight())
        } else Column(
            Modifier.fillMaxSize().padding(start = 6.u(), end = 6.u(), top = 44.u(), bottom = 26.u()), verticalArrangement = Arrangement.spacedBy(5.u()),
        ) { top(); cards(Modifier.weight(1f).fillMaxWidth()); keys() }
    }
}

/** A solid block by day; black with a coloured outline at night, like the tiles. */
@Composable
private fun Slot(bg: Color, modifier: Modifier, onTap: (() -> Unit)?, onHold: (() -> Unit)? = null, content: @Composable BoxScope.(Color) -> Unit) {
    val night = LocalNight.current
    // dark icon colours need lifting to be readable as lines on black
    val accent = nightAccent(bg).let { if (it.luminance() < 0.2f) androidx.compose.ui.graphics.lerp(it, Color.White, 0.4f) else it }
    val ink = if (night) accent else if (bg.luminance() < 0.2f) C.Paper else C.Ink
    Box(
        modifier.clipToBounds().background(if (night) Color.Black else bg)
            .then(if (night) Modifier.border(2.u(), accent) else Modifier)
            .then(if (onTap != null) Modifier.pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onLongPress = onHold?.let { h -> { _ -> h() } }) } else Modifier),
    ) {
        // the ink is already the night one: don't let Txt translate it a second time
        CompositionLocalProvider(LocalNight provides false) { content(ink) }
    }
}

@Composable
private fun AppCard(
    i: Recents.Item, big: Boolean, unread: (String) -> Int, modifier: Modifier,
    onOpen: (Recents.Item) -> Unit, onAway: (Recents.Item) -> Unit, onInfo: (Recents.Item) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val x = remember(i.pkg) { Animatable(0f) }
    val n = unread(i.pkg)
    Slot(
        i.color,
        modifier.graphicsLayer { translationX = x.value; alpha = 1f - (kotlin.math.abs(x.value) / size.width).coerceIn(0f, 0.8f) }
            .pointerInput(i.pkg) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (kotlin.math.abs(x.value) > size.width * 0.35f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                x.animateTo(if (x.value > 0) size.width * 1.2f else size.width * -1.2f, tween(130)); onAway(i)
                            } else x.animateTo(0f, spring())
                        }
                    },
                ) { c, d -> c.consume(); scope.launch { x.snapTo(x.value + d) } }
            }
            .pointerInput(i.pkg) {
                detectTapGestures(onTap = { onOpen(i) }, onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onInfo(i) })
            },
        null,
    ) { ink ->
        Column(Modifier.padding(start = 10.u(), top = 8.u())) {
            if (big) Word("前のアプリ · LAST APP", FPixel, 14, ink)
            Word(ago(i.at), FMono, 9, ink)
        }
        Row(Modifier.align(Alignment.TopEnd).padding(8.u()), horizontalArrangement = Arrangement.spacedBy(7.u())) {
            if (n > 0) Box(Modifier.background(C.Magenta).padding(horizontal = 6.u(), vertical = 1.u())) { Txt("$n", FAnton, if (big) 24 else 18, C.Ink, 0f, 1.1f) }
            Image(i.icon, null, Modifier.size(if (big) 72.u() else 42.u()))
        }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 10.u(), end = 10.u(), bottom = 6.u()), verticalAlignment = Alignment.Bottom) {
            Word(i.label.uppercase(), FAnton, if (big) 42 else 22, ink, Modifier.weight(1f))
            Word(i.kanji, FPixel, if (big) 30 else 18, ink, Modifier.padding(start = 6.u(), bottom = 5.u()))
        }
    }
}
