package app.stupidgiant.launcher

import androidx.compose.ui.focus.focusRequester
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** One doomscroll app. [defLimit] in minutes a day; -1 = no limit (art only). */
/** [web] is the site to open; [hosts] are the addresses that count as this app in a browser. */
class DoomApp(val key: String, val ref: AppRef, val name: String, val kanji: String, val defLimit: Int, val web: String, val hosts: List<String>, val inspire: Boolean = false)

/**
 * The doomscroll apps, their daily limits, and the emergency unlock.
 * Usage comes from Android's own screen-time numbers (needs Usage access).
 * Limits are enforced by the launcher, and, with the SG accessibility helper on,
 * by sending you Home if you open one of these some other way.
 */
object Doom {
    val apps = listOf(
        DoomApp("ig", AppRef("Instagram", "com.instagram.android"), "INSTAGRAM", "写真", 30, "https://www.instagram.com/", listOf("instagram.com")),
        DoomApp("rd", AppRef("Reddit", "com.reddit.frontpage"), "REDDIT", "掲示板", 45, "https://www.reddit.com/", listOf("reddit.com", "redd.it")),
        DoomApp("pin", AppRef("Pinterest", "com.pinterest"), "PINTEREST", "収集", 45, "https://www.pinterest.com/", listOf("pinterest.", "pin.it"), inspire = true),
        DoomApp("as", AppRef("ArtStation", "com.artstation.mobile", listOf("Art Station")), "ARTSTATION", "画廊", 60, "https://www.artstation.com/", listOf("artstation.com"), inspire = true),
        DoomApp("gac", AppRef("Arts & Culture", "com.google.android.apps.cultural", listOf("Arts and Culture")), "ARTS & CULTURE", "名画", -1, "https://artsandculture.google.com/", listOf("artsandculture.google.com"), inspire = true),
    )
    private val STEPS = listOf(15, 30, 45, 60, 90)

    /** Key of the one app you've unlocked with your PC (app and website). Cleared as soon as you're back on the launcher. */
    @Volatile var unlocked: String? = null
    val tick = mutableIntStateOf(0)

    private fun p(c: Context) = c.getSharedPreferences("doom", Context.MODE_PRIVATE)

    fun limit(c: Context, a: DoomApp) = p(c).getInt("limit_" + a.key, a.defLimit)

    fun nextLimit(c: Context, a: DoomApp) {
        val cur = limit(c, a)
        val n = STEPS.firstOrNull { it > cur } ?: STEPS.first()
        p(c).edit().putInt("limit_" + a.key, n).apply()
        tick.intValue++
    }

    fun pkg(c: Context, a: DoomApp): String? = Apps.resolve(c, a.ref)

    // A reassigned tile must never put WhatsApp calls under a scrolling limit.
    fun appFor(c: Context, pkg: String): DoomApp? =
        if (pkg in Config.CHAT_PKGS) null else apps.firstOrNull { pkg(c, it) == pkg }

    @Volatile private var cache: Pair<Long, Map<String, Int>>? = null

    /** minutes used today per package (cached for 20 s). */
    fun used(c: Context): Map<String, Int> {
        if (!Usage.granted(c)) return emptyMap()
        cache?.let { if (System.currentTimeMillis() - it.first < 20_000L) return it.second }
        val m = try { Usage.todayMinutes(c) } catch (_: Exception) { emptyMap() }
        cache = System.currentTimeMillis() to m
        return m
    }

    fun forgetUsage() { cache = null }

    // ---- time on the website version counts toward the same limit
    private fun webKey(a: DoomApp) = "web_" + a.key + "_" + java.time.LocalDate.now()
    fun webMinutes(c: Context, a: DoomApp) = p(c).getLong(webKey(a), 0L) / 60
    fun addWeb(c: Context, a: DoomApp, seconds: Long) {
        val k = webKey(a)
        p(c).edit().putLong(k, p(c).getLong(k, 0L) + seconds).apply()
    }
    fun forHost(text: String): DoomApp? {
        val t = text.lowercase()
        return apps.firstOrNull { a -> a.hosts.any { t.contains(it) } }
    }
    fun openWeb(c: Context, a: DoomApp) {
        val pk = pkg(c, a)
        if (!a.inspire && a.defLimit > 0 && Pause.passed != pk && Pause.passed != a.key && Pause.late(c)) { Pause.show(pk ?: a.key); return }
        c.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(a.web)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Minutes today: the app plus its website. */
    fun minutes(c: Context, a: DoomApp, used: Map<String, Int> = used(c)): Int =
        (pkg(c, a)?.let { used[it] } ?: 0) + webMinutes(c, a).toInt()

    fun over(c: Context, a: DoomApp, used: Map<String, Int> = used(c)): Boolean {
        val l = limit(c, a)
        return l > 0 && minutes(c, a, used) >= l
    }

    /** May this app (or its website) be used right now? */
    fun allowedApp(c: Context, a: DoomApp): Boolean {
        if (unlocked == a.key || a.key == "ig" && PostPass.active(c)) return true
        forgetUsage()
        return !over(c, a)
    }

    /** May this package be opened right now? */
    fun allowed(c: Context, pkg: String): Boolean {
        val a = appFor(c, pkg) ?: return true
        return allowedApp(c, a) || pkg == PostPass.PKG && PostPass.waiting(c)
    }

    // ---------- emergency unlock: the phone shows a challenge, your PC turns it into a code ----------
    fun secret(c: Context): String {
        p(c).getString("secret", null)?.let { return it }
        val abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val r = SecureRandom()
        val s = (1..16).map { abc[r.nextInt(abc.length)] }.joinToString("")
        p(c).edit().putString("secret", s).apply()
        return s
    }

    fun challenge(): String {
        val abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val r = SecureRandom()
        return (1..6).map { abc[r.nextInt(abc.length)] }.joinToString("")
    }

    /** Same maths as tools/unlock.html: HMAC-SHA256(key, challenge) -> 6 digits. */
    fun code(secret: String, challenge: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(), "HmacSHA256"))
        val h = mac.doFinal(challenge.toByteArray())
        val n = ((h[0].toInt() and 0x7f) shl 24) or ((h[1].toInt() and 0xff) shl 16) or ((h[2].toInt() and 0xff) shl 8) or (h[3].toInt() and 0xff)
        return "%06d".format(n % 1_000_000)
    }
}

private fun pretty(key: String) = key.chunked(4).joinToString("-")

@Composable
internal fun rememberDoomUsage(): Map<String, Int> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val t = Doom.tick.intValue
    val v by produceState(emptyMap<String, Int>(), owner, t) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                Doom.forgetUsage()
                value = withContext(Dispatchers.IO) { Doom.used(ctx) }
                delay(30_000L)
            }
        }
    }
    return v
}

/** The pinned-page tile: black and white, one bar per app filling toward its limit. */
@Composable
fun DoomTile(x: Int, y: Int, w: Int, h: Int, go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val used = rememberDoomUsage()
    val limited = Doom.apps.filter { it.defLimit > 0 }
    Tile(x, y, w, h, C.Ink, border = 2, borderColor = C.Paper, onClick = { go(Screen.Doom) }) {
        Abs(l = 6, t = 6) { VTxt("DOOMSCROLL", FAnton, 42, C.Paper, 0f, 0.95f) }
        Abs(l = 8, b = 6) { Txt("無限", FPixel, 11, C.Paper) }
        // the bars
        val barH = h - 44
        limited.forEachIndexed { i, a ->
            val pk = Doom.pkg(ctx, a)
            val lim = Doom.limit(ctx, a)
            val f = if (lim <= 0) 0f else (Doom.minutes(ctx, a, used).toFloat() / lim).coerceIn(0f, 1f)
            val sf = sweep(f)
            val bx = w - 14 - (limited.size - 1 - i) * 12
            Box(Modifier.offset((bx - 1).u(), 10.u()).size(9.u(), barH.u()).background(C.Dim))
            Box(Modifier.offset((bx - 1).u(), (10 + barH * (1 - f)).u()).size(9.u(), (barH * f).u()).background(if (f >= 1f) C.Grey else C.Paper))
            Abs(l = bx, b = 8) { Txt(a.name.take(1), FMono, 7, C.Paper) }
        }
    }
}

@Composable
fun DoomScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val used = rememberDoomUsage()
    val t = Doom.tick.intValue
    var unlockFor by remember { mutableStateOf<DoomApp?>(null) }
    var showKey by remember { mutableStateOf(false) }
    val granted = remember(t) { Usage.granted(ctx) }
    val total = Doom.apps.sumOf { a -> Doom.minutes(ctx, a, used) }

    // tap: the app (or the website if the app isn't installed); double-tap: always the website
    fun open(a: DoomApp, web: Boolean = false) {
        if (Doom.over(ctx, a, used) && Doom.unlocked != a.key && !(a.key == "ig" && !web && (PostPass.active(ctx) || PostPass.waiting(ctx)))) { unlockFor = a; return }
        val pk = Doom.pkg(ctx, a)
        if (pk == null || web) Doom.openWeb(ctx, a) else Apps.launchPkg(ctx, pk)
    }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Ink, border = 2, borderColor = C.Paper, onLongClick = { showKey = !showKey }) {
            Abs(l = 8, t = 2) { DecodeTxt("DOOMSCROLL", FAnton, 58, C.Paper, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ 無限 ]", FPixel, 13, C.Paper) }
            Abs(l = 10, b = 8) {
                Txt(
                    if (!granted) "USAGE ACCESS OFF · LIMITS CAN'T COUNT" else if (showKey) "PC KEY  ${pretty(Doom.secret(ctx))}" else "TODAY ${total} MIN · RESETS 00:00 · HOLD = PC KEY",
                    FMono, 8, if (!granted) C.Red else C.Paper, 0.1f,
                )
            }
        }

        Doom.apps.filter { !it.inspire }.forEachIndexed { i, a ->
            val y = 144 + i * 116
            val pk = Doom.pkg(ctx, a)
            val lim = Doom.limit(ctx, a)
            val min = Doom.minutes(ctx, a, used)
            val f = if (lim > 0) (min.toFloat() / lim).coerceIn(0f, 1f) else 0f
            val sf = sweep(f)
            val full = lim > 0 && f >= 1f
            val unlocked = Doom.unlocked == a.key
            Tile(6, y, 378, 112, C.Ink, border = 2, borderColor = if (full) C.Dim else C.Paper, onClick = { open(a) }, onDoubleClick = { open(a, web = true) },
                onLongClick = { if (!full) Doom.nextLimit(ctx, a) else Toast.makeText(ctx, "Limit already hit. It resets at midnight.", Toast.LENGTH_SHORT).show() }) {
                // the fill: grows left to right as today's minutes pile up
                if (lim > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(sf).background(if (full) C.Panel else Color.White.copy(alpha = 0.13f)))
                if (full) Stripes(378, 112, Color.Transparent, C.Panel, 10)
                val fg = if (full) C.Dim else C.Paper
                Abs(l = 10, t = 2) { Txt(a.name, FAnton, 46, fg, 0f, 1.1f) }
                Abs(r = 10, t = 8) { Txt(a.kanji, FPixel, 13, fg) }
                Abs(l = 12, b = 26) {
                    Txt(
                        when {
                            lim <= 0 -> "${min} MIN TODAY · NO LIMIT · ART ONLY"
                            unlocked -> "UNLOCKED UNTIL YOU COME BACK"
                            full -> "LIMIT HIT · TAP FOR PC UNLOCK"
                            pk == null -> "${lim - min} MIN LEFT · OPENS THE WEBSITE"
                            else -> "${lim - min} MIN LEFT · 2×TAP = WEB · HOLD = LIMIT"
                        },
                        FMono, 8, if (full) C.Grey else C.Paper, 0.1f,
                    )
                }
                Abs(r = 10, b = 6) { RollTxt(if (lim > 0) "%02d/%02d".format(min, lim) else "∞", FAnton, 30, fg, 0f, 1.1f) }
                // the bar
                if (lim > 0) {
                    Box(Modifier.align(Alignment.BottomStart).padding(start = 12.u(), bottom = 10.u()).size(220.u(), 8.u()).background(C.Dim)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(sf).background(if (full) C.Grey else C.Paper))
                    }
                }
            }
        }

        Tile(6, 380, 378, 140, C.Lime, onClick = { go(Screen.Inspire) }) {
            Abs(l = 10, t = 0) { Txt("OR INSPIRE ▶", FAnton, 60, C.Ink, 0f, 1.1f) }
            Abs(l = 12, b = 26) { Txt("PINTEREST · ARTSTATION · ARTS & CULTURE", FMono, 8, C.Ink, 0.1f) }
            Abs(l = 12, b = 10) { Txt("PAINTING OF THE DAY · THEN GO MAKE SOMETHING", FMono, 8, C.Ink, 0.1f) }
        }

        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home2) }) {
            Abs(l = 14, t = 14) { Txt("◀  BACK", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 20) { Txt("LIMITS ARE FOR ME, BY ME", FMono, 8, C.Ink, 0.1f) }
        }

        unlockFor?.let { a -> UnlockPanel(a) { unlockFor = null } }
    }
}

@Composable
internal fun UnlockPanel(a: DoomApp, close: () -> Unit) {
    val ctx = LocalContext.current
    val ch = remember(a) { Doom.challenge() }
    var code by remember { mutableStateOf("") }
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    val kb = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { delay(150); try { fr.requestFocus() } catch (_: Exception) {}; kb?.show() }
    LaunchedEffect(code) {
        if (code.length == 6) {
            if (code == Doom.code(Doom.secret(ctx), ch)) {
                val pk = Doom.pkg(ctx, a)
                Doom.unlocked = a.key
                close()
                if (pk != null) Apps.launchPkg(ctx, pk) else Doom.openWeb(ctx, a)
            } else {
                Toast.makeText(ctx, "Wrong code", Toast.LENGTH_SHORT).show()
                code = ""
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)).pointerInput(Unit) { detectTapGestures { close() } })
    // the panel swallows its own taps (only tapping the dark area outside closes it)
    Tile(6, 90, 378, 300, C.Paper, onClick = { try { fr.requestFocus() } catch (_: Exception) {}; kb?.show() }) {
        Abs(l = 12, t = 8) { Txt("EMERGENCY", FAnton, 50, C.Ink, 0f, 1.1f) }
        Abs(r = 12, t = 14) { Txt(a.name, FMono, 9, C.Ink, 0.1f) }
        Abs(l = 12, t = 74) { Txt("ON YOUR PC: OPEN UNLOCK.HTML, TYPE THIS", FMono, 8, C.Ink, 0.08f) }
        Abs(l = 12, t = 92) { Txt(ch, FAnton, 64, C.Ink, 0.12f, 1.1f) }
        Abs(l = 12, t = 180) { Txt("THEN ENTER THE 6 DIGITS IT GIVES YOU", FMono, 8, C.Ink, 0.08f) }
        Abs(l = 12, t = 200) {
            BasicTextField(
                value = code,
                onValueChange = { v -> code = v.filter { it.isDigit() }.take(6) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                textStyle = TextStyle(fontFamily = FAnton, fontSize = (54 * LocalU.current).sp, color = ink(), letterSpacing = (8 * LocalU.current).sp),
                cursorBrush = SolidColor(ink()),
                modifier = Modifier.size(354.u(), 80.u()).focusRequester(fr),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (code.isEmpty()) Txt("— — — — — —", FAnton, 40, C.Dim, 0.1f)
                        inner()
                    }
                },
            )
        }
        Abs(r = 12, b = 8) { Txt("OPENS ONCE · LOCKS AGAIN WHEN YOU'RE BACK", FMono, 7, C.Ink, 0.08f) }
    }
}
