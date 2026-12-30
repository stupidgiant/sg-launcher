package app.stupidgiant.launcher

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LifecycleEventObserver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Process
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** [pkg] is tried first, then [label], then each of [alts] (all matched against app names, case-insensitive). */
/** [more]: other package names to try, for the same kind of app on other brands (Samsung, Xiaomi, Pixel). */
data class AppRef(val label: String, val pkg: String? = null, val alts: List<String> = emptyList(), val more: List<String> = emptyList())
data class AppInfo(val label: String, val pkg: String)

/** One of your homes. [country] is the two-letter code the mobile network reports; [mode] is Google Maps' travel mode. */
class Home(val country: String, val name: String, val address: String, val lat: Double, val lon: Double, val mode: String)

/** How the AMOLED night look is switched on. */
enum class NightMode {
    /** Follow the phone's dark mode (Xiaomi: Settings > Display > Dark mode > Schedule; Samsung: Display > Dark mode > Turn on as scheduled). */
    SYSTEM,
    /** Use the fixed window below. Works with no phone settings at all. */
    TIME,
    ALWAYS,
    NEVER,
}

/** Everything you might want to tweak lives here. */
object Config {
    /** Today: the vault folder's name (found anywhere in storage), the morning buzz, and when the nudge starts. */
    const val VAULT_NAME = "THE VAULT"
    val BUZZ_AT: LocalTime = LocalTime.of(9, 0)
    const val NUDGE_AFTER = 3
    /** REF capture: the vault folder for reference notes, and the long side of the synced image copy. */
    const val REF_DIR = "REF"
    const val REF_PX = 2048

    val NIGHT = NightMode.TIME
    val NIGHT_START: LocalTime = LocalTime.of(20, 0)
    val NIGHT_END: LocalTime = LocalTime.of(7, 0)
    /** Sleep mode: night mode, but warm, dim and plain. Turns on by itself in this window. */
    val SLEEP_START: LocalTime = LocalTime.of(23, 0)
    val SLEEP_END: LocalTime = LocalTime.of(6, 30)

    /** Day 1 of the Everydays. The counter shows days since this date, inclusive (2514 on 2 Dec 2026). */
    val EVERYDAY_START: LocalDate = LocalDate.of(2020, 1, 15)

    /** Folder (as MediaStore sees it) holding the renders. The newest image shows in the render tile. */
    const val EVERYDAYS_PATH = "Pictures/Everydays"

    const val FOCUS_MINUTES = 90

    val CAMERA = AppRef("Camera", "com.android.camera", more = listOf("com.sec.android.app.camera", "com.google.android.GoogleCamera"))
    val SIGNAL = AppRef("Signal", "org.thoughtcrime.securesms")
    /** The messenger on the Home tile. Its unread chats are what the PEOPLE WAITING count shows. */
    val CHAT = AppRef("WhatsApp", "com.whatsapp")
    val CHAT_PKGS = setOf("com.whatsapp", "com.whatsapp.w4b")
    /** Shining 3D scanner app; package unknown, found by name. */
    val EZGO = AppRef("EXStar", null, listOf("EX Star", "Einstar", "EZ GO", "Shining"))
    val CLAUDE = AppRef("Claude", "com.anthropic.claude")
    val MAIL = AppRef("Gmail", "com.google.android.gm", listOf("Email", "Outlook", "Proton Mail", "Mail"))
    /** The reader. Install it from the page (browser menu > Add to Home screen) and the tile opens the app. */
    val STILLWORD = AppRef("Stillword", null, listOf("Fast Reader"))
    /** What "NOW MAKE" opens after the inspiration feeds. Hold it to pick another. */
    val MAKE = AppRef("Nomad Sculpt", "com.stephaneginier.nomad", listOf("Nomad", "Procreate", "Infinite Painter", "Sketchbook", "ibis Paint"))
    const val STILLWORD_URL = "https://stupidgiant.github.io/fast-reader-2000/"
    val CHATGPT = AppRef("ChatGPT", "com.openai.chatgpt")
    val OBSIDIAN = AppRef("Obsidian", "md.obsidian")
    val GALLERY = AppRef("Gallery", "com.miui.gallery", more = listOf("com.sec.android.gallery3d", "com.google.android.apps.photos"))

    // Pinned page (swipe left on Home)
    val SPOTIFY = AppRef("Spotify", "com.spotify.music")
    val MAPS = AppRef("Maps", "com.google.android.apps.maps")
    /** Where "hold Maps" gives directions to: the home in the country you're in. */
    val HOMES = listOf(
        // no bus times for Honduras in Google Maps, so that one goes by road
        Home("hn", "SANTA LUCÍA", "Parque Municipal, Santa Lucía, Francisco Morazán, Honduras", 14.1163, -87.1128, "driving"),
        Home("es", "VALDEBEBAS", "Calle de Jordi Solé Tura, Valdebebas, Madrid", 40.4801, -3.6204, "transit"),
    )
    /** Offline maps: hold the Maps tile and drag right. CoMaps / OsmAnd are tried if Organic Maps isn't installed. */
    val OMAPS = AppRef("Organic Maps", "app.organicmaps", listOf("Organic Maps", "CoMaps", "OsmAnd"), more = listOf("app.comaps", "net.osmand", "net.osmand.plus"))
    val BALATRO = AppRef("Balatro", "com.playstack.balatro.android")
    val DISCORD = AppRef("Discord", "com.discord")
    /** Chess.com's over-the-board clock. */
    val CHESS_CLOCK = AppRef("Chess Clock", "com.chess.clock")
    val CHESS = AppRef("Chess", "com.chess", listOf("Lichess"))
    /** Put your own bank's package or name first if it isn't found. Falls back to the drawer. */
    val BANK = AppRef("Bank", null, listOf("BBVA", "Santander", "CaixaBank", "Revolut", "Wise", "N26", "Ficohsa", "Atlantida", "BAC", "Banpais", "Banco"))
    /** Swipe up on the Bank tile. */
    val PAYPAL = AppRef("PayPal", "com.paypal.android.p2pmobile", listOf("PayPal"))

    /** Tiles on the pinned page (used to know where to go back after swapping one). */
    val PINNED_PAGE = listOf(MAIL, MAPS, OMAPS, BALATRO, CHESS, BANK, PAYPAL)

    /** Everything on Home or the pinned page. The drawer lists only apps NOT in here. */
    val PINNED = listOf(CAMERA, CHAT, EZGO, OBSIDIAN, GALLERY, SPOTIFY, MAIL, MAPS, OMAPS, BALATRO, CHESS, BANK, PAYPAL)

    /**
     * Spotify CD wall. Both can also be pasted in on the wall itself the first time you open it.
     * Client ID: an app you make at developer.spotify.com (redirect URI sglauncher://spotify/callback).
     */
    const val SPOTIFY_CLIENT_ID = ""
    /** The playlist holding all your albums: a share link, a spotify:playlist: URI or the bare ID. */
    const val ALBUMS_PLAYLIST = ""
    /** IN THE BAG: the few albums in rotation right now, shown as a CD wallet on top of the wall. */
    const val BAG_PLAYLIST = "https://open.spotify.com/playlist/1qhEbm32yrOFBJi2QC0Rve"

    /** Daily limits in minutes, by package name. Over the limit turns the row red in Index. */
    val LIMITS_MIN: Map<String, Int> = mapOf(
        "com.instagram.android" to 30,
        "com.google.android.youtube" to 45,
    )
}

/** Small shared UI triggers. */
object Ui {
    val photosTick = mutableIntStateOf(0)
    val homeTick = mutableIntStateOf(0)
    /** Goes up when the Spotify login comes back, to show the CD wall. */
    val albumsTick = mutableIntStateOf(0)
    /** True while the CD wall is the screen showing (kept up to date by Root). */
    @Volatile var onWall = false
    /** When the launcher last went to the background, and whether the CD wall was up then. */
    @Volatile var leftAt = 0L
    @Volatile var leftFromWall = false
    val idsTick = mutableIntStateOf(0)
    /** Which tile is being swapped to another app. */
    val slotTarget = androidx.compose.runtime.mutableStateOf<AppRef?>(null)
    /** Goes up to jump to the launcher's settings from anywhere (search). */
    val goSettings = mutableIntStateOf(0)
    /** Goes up to open Today (the 9:00 notification, the vault tile). */
    val todayTick = mutableIntStateOf(0)

    // ---- the app you open grows out of the tile you tapped
    var root: java.lang.ref.WeakReference<android.view.View>? = null
    private var tap: android.graphics.Rect? = null
    private var tapAt = 0L
    fun tapped(r: android.graphics.Rect?) { tap = r; tapAt = System.currentTimeMillis() }
    fun launchOptions(): android.os.Bundle? {
        val r = tap; val v = root?.get()
        tap = null
        if (r == null || v == null || System.currentTimeMillis() - tapAt > 1500) return null
        return android.app.ActivityOptions.makeClipRevealAnimation(v, r.left, r.top, r.width(), r.height()).toBundle()
    }

    /** 0 = automatic, 1 = force night, 2 = force day, 3 = force sleep. Tap the battery tile to cycle. */
    val nightOverride = mutableIntStateOf(0)
}

/**
 * The current time, refreshed once a minute on the minute, and only while the launcher
 * is on screen. (It also refreshes when you come back to it.)
 */
@Composable
fun rememberNow(): State<LocalDateTime> {
    val owner = LocalLifecycleOwner.current
    return produceState(LocalDateTime.now(), owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = LocalDateTime.now()
                delay(60_000L - (System.currentTimeMillis() % 60_000L))
            }
        }
    }
}

object Apps {
    @Volatile private var cache: List<AppInfo>? = null
    /** Goes up when an app is installed or removed, so lists refresh. */
    val changed = mutableIntStateOf(0)
    private val resolved = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var watching = false

    /** Loading every app label is slow (one IPC per app), so it is done once and kept until an app is installed or removed. */
    @Suppress("DEPRECATION")
    fun list(ctx: Context): List<AppInfo> {
        cache?.let { return it }
        watch(ctx.applicationContext)
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val out = pm.queryIntentActivities(i, 0)
            .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.pkg != ctx.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
        cache = out
        return out
    }

    /** Fills the cache on a background thread so the first tap or search is instant. */
    fun warm(ctx: Context) {
        if (cache != null) return
        val app = ctx.applicationContext
        Thread { list(app); unpinned(app) }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    private fun watch(app: Context) {
        if (watching) return
        watching = true
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(app, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { cache = null; resolved.clear(); changed.intValue++ }
        }, f, ContextCompat.RECEIVER_EXPORTED)
    }

    fun launchPkg(ctx: Context, pkg: String): Boolean {
        if (!Doom.allowed(ctx, pkg)) {
            android.widget.Toast.makeText(ctx, "Daily limit hit. Doomscroll tile > PC unlock.", android.widget.Toast.LENGTH_SHORT).show()
            return true
        }
        if (Pause.applies(ctx, pkg)) { Pause.show(pkg); return true }
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        rideGate(ctx, pkg) { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Ui.launchOptions()) }
        return true
    }

    /** Package name first, then the label, then the alternative names. Remembered after the first lookup. */
    fun forget() { resolved.clear(); changed.intValue++ }

    fun resolve(ctx: Context, ref: AppRef): String? {
        // your own pick for this tile wins
        Slots.get(ctx, ref)?.takeIf { ctx.packageManager.getLaunchIntentForPackage(it) != null }?.let { return it }
        val key = ref.label + "|" + ref.pkg
        resolved[key]?.let { return it }
        (listOfNotNull(ref.pkg) + ref.more).firstOrNull { ctx.packageManager.getLaunchIntentForPackage(it) != null }?.let { resolved[key] = it; return it }
        val all = list(ctx)
        for (name in listOf(ref.label) + ref.alts) {
            all.firstOrNull { it.label.contains(name, ignoreCase = true) }?.let { resolved[key] = it.pkg; return it.pkg }
        }
        return null
    }

    fun launch(ctx: Context, ref: AppRef): Boolean {
        val pkg = resolve(ctx, ref) ?: return false
        return launchPkg(ctx, pkg)
    }

    /** Apps that live in the drawer: everything except what's already pinned. */
    fun unpinned(ctx: Context): List<AppInfo> {
        val all = list(ctx)
        val pinned = Config.PINNED.mapNotNull { resolve(ctx, it) }.toSet()
        return all.filter { it.pkg !in pinned }
    }
}

object Usage {
    fun granted(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** package -> minutes in the foreground since midnight. */
    fun todayMinutes(ctx: Context): Map<String, Int> =
        minutesSince(ctx, LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    /** package -> minutes in the foreground over the last 7 days, today included. */
    fun weekMinutes(ctx: Context): Map<String, Int> =
        minutesSince(ctx, LocalDate.now().minusDays(6).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli())

    /**
     * Counted from the open / close events themselves, like Digital Wellbeing.
     * The aggregated stats work in whole-day buckets, so "today" could pull in time from before midnight.
     */
    fun minutesSince(ctx: Context, start: Long): Map<String, Int> {
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val ms = foreground(start, now, usm.queryEvents(start, now).let { ev ->
            sequence {
                while (ev.hasNextEvent()) {
                    val e = UsageEvents.Event()
                    ev.getNextEvent(e)
                    yield(Ev(e.packageName, e.className ?: "", e.eventType, e.timeStamp))
                }
            }
        })
        return ms.mapValues { (it.value / 60000L).toInt() }.filterValues { it > 0 }
    }

    data class Ev(val pkg: String, val cls: String, val type: Int, val at: Long)

    /** Milliseconds each app had an activity on screen, between start and now. Pure, so it can be tested. */
    fun foreground(start: Long, now: Long, events: Sequence<Ev>): Map<String, Long> {
        val total = HashMap<String, Long>()
        val open = HashMap<String, MutableSet<String>>()   // package -> its activities on screen
        val since = HashMap<String, Long>()                 // package -> when it came on screen
        val seen = HashSet<String>()
        fun add(pkg: String, ms: Long) { if (ms > 0) total[pkg] = (total[pkg] ?: 0L) + ms }
        fun closeAll(at: Long) {
            open.keys.toList().forEach { p -> since.remove(p)?.let { add(p, at - it) } }
            open.clear()
        }
        for (e in events) {
            when (e.type) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    seen += e.pkg
                    val set = open.getOrPut(e.pkg) { mutableSetOf() }
                    if (set.isEmpty()) since[e.pkg] = e.at
                    set += e.cls
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val set = open[e.pkg]
                    when {
                        set != null && set.remove(e.cls) && set.isEmpty() -> { open.remove(e.pkg); since.remove(e.pkg)?.let { add(e.pkg, e.at - it) } }
                        // already on screen at the start: it was there since then
                        e.pkg !in seen && e.type == UsageEvents.Event.ACTIVITY_PAUSED -> add(e.pkg, e.at - start)
                    }
                    seen += e.pkg
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.DEVICE_SHUTDOWN -> closeAll(e.at)
            }
        }
        closeAll(now)
        return total
    }
}

/** Counts chat conversations with an unread notification. Never reads their text. */
class SignalListener : NotificationListenerService() {
    companion object {
        val waiting = MutableStateFlow(0)
        /** Everything the panel shows: live, dismissable notifications, newest first. */
        val items = MutableStateFlow<List<StatusBarNotification>>(emptyList())
        @Volatile var instance: SignalListener? = null

        fun enabled(ctx: Context): Boolean =
            NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

        /**
         * Re-read what's in the system shade right now. If the phone dropped our connection (HyperOS
         * does that while locked), ask Android to hook us back up; the list fills in when it does.
         */
        fun sync(ctx: Context) {
            val i = instance
            if (i != null) i.refresh()
            else if (enabled(ctx)) {
                try { requestRebind(android.content.ComponentName(ctx, SignalListener::class.java)) } catch (_: Exception) {}
            }
        }
    }

    override fun onListenerConnected() { instance = this; refresh() }
    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        try { requestRebind(android.content.ComponentName(this, SignalListener::class.java)) } catch (_: Exception) {}
    }
    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        later()
        if (sbn != null) MsgPop.offer(this, sbn, rankingMap)
    }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { later(); sbn?.let { MsgPop.gone(it.key) } }

    /**
     * Reading the whole list is heavy, and music or downloads post many times a minute. Bursts become
     * one read, and with the screen off there is none: the launcher and lock screen re-read on waking.
     */
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val read = Runnable { refresh() }
    private fun later() {
        if (getSystemService(android.os.PowerManager::class.java)?.isInteractive == false) return
        main.removeCallbacks(read)
        main.postDelayed(read, 250L)
    }

    fun refresh() {
        // a failed read means we've lost the connection: drop the handle so the next sync reconnects
        val active = try { activeNotifications } catch (e: Exception) { null } ?: run { if (instance === this) instance = null; return }
        items.value = active
            .filter {
                (it.packageName != packageName || it.notification.channelId in setOf(Buzz.CHANNEL, HabitBuzz.CHANNEL, Timers.RUN, Timers.RING)) &&
                    (!it.isOngoing || it.packageName == packageName && it.notification.channelId == Timers.RUN) &&
                    (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
            }
            .sortedByDescending { it.postTime }
        waiting.value = active
            .filter {
                it.packageName in Config.CHAT_PKGS &&
                    !it.isOngoing &&
                    (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
            }
            .map { it.notification.shortcutId ?: "${it.tag}:${it.id}" }
            .distinct()
            .size
    }
}

/** Heads-down mode: Do Not Disturb plus a countdown. */
object Focus {
    private fun prefs(c: Context) = c.getSharedPreferences("sg", Context.MODE_PRIVATE)

    fun granted(c: Context) = c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun endAt(c: Context): Long = prefs(c).getLong("focus_end", 0L)

    /** Returns false (and opens the settings page) if Do Not Disturb access is missing. */
    fun start(c: Context, minutes: Int): Boolean {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            c.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        val end = System.currentTimeMillis() + minutes * 60_000L
        prefs(c).edit().putLong("focus_end", end).apply()
        FocusAlarm.set(c, end)
        return true
    }

    fun stop(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        prefs(c).edit().remove("focus_end").apply()
        FocusAlarm.cancel(c)
    }
}

@Composable
fun rememberBattery(): State<Int> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val level = remember { mutableIntStateOf(currentBattery(ctx)) }
    // Listens only while the launcher is on screen; re-reads the level when you come back.
    DisposableEffect(owner) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (l >= 0 && sc > 0) level.intValue = l * 100 / sc
            }
        }
        var registered = false
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_START && !registered) {
                level.intValue = currentBattery(ctx)
                ContextCompat.registerReceiver(ctx, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
                registered = true
            } else if (e == Lifecycle.Event.ON_STOP && registered) {
                ctx.unregisterReceiver(receiver)
                registered = false
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            if (registered) ctx.unregisterReceiver(receiver)
        }
    }
    return level
}

private fun currentBattery(ctx: Context): Int =
    ctx.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

fun photosGranted(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED

/** Newest image in Config.EVERYDAYS_PATH, or null. */
@Composable
fun rememberLatestRender(): State<ImageBitmap?> {
    val ctx = LocalContext.current
    val tick = Ui.photosTick.intValue
    val changed = remember { mutableIntStateOf(0) }
    // A new render saved to the gallery refreshes the tile right away.
    DisposableEffect(ctx) {
        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { changed.intValue++ }
        }
        ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs)
        onDispose { ctx.contentResolver.unregisterContentObserver(obs) }
    }
    return produceState<ImageBitmap?>(null, tick, changed.intValue) {
        value = withContext(Dispatchers.IO) { latestRender(ctx) } ?: value
    }
}

private fun latestRender(ctx: Context): ImageBitmap? {
    if (!photosGranted(ctx)) return null
    return try {
        val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val cursor = ctx.contentResolver.query(
            base,
            arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
            arrayOf("${Config.EVERYDAYS_PATH}%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        ) ?: return null
        cursor.use {
            if (!it.moveToFirst()) return null
            val uri = ContentUris.withAppendedId(base, it.getLong(0))
            ctx.contentResolver.loadThumbnail(uri, Size(720, 720), null).asImageBitmap()
        }
    } catch (e: Exception) {
        null
    }
}

/** True when [t] falls inside the start..end window (which may wrap past midnight). */
fun inWindow(t: java.time.LocalTime, s: java.time.LocalTime, e: java.time.LocalTime): Boolean =
    if (s.isAfter(e)) !t.isBefore(s) || t.isBefore(e) else !t.isBefore(s) && t.isBefore(e)

/** Warm amber, low-contrast greyscale: what sleep mode turns every colour into. */
fun sleepMatrix(): FloatArray {
    val r = 0.62f; val g = 0.40f; val b = 0.20f
    return floatArrayOf(
        0.299f * r, 0.587f * r, 0.114f * r, 0f, 0f,
        0.299f * g, 0.587f * g, 0.114f * g, 0f, 0f,
        0.299f * b, 0.587f * b, 0.114f * b, 0f, 0f,
        0f, 0f, 0f, 1f, 0f,
    )
}
