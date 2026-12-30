package app.stupidgiant.launcher

import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** One row in the search results. */
class Hit(
    val kind: String, val title: String, val sub: String = "",
    /** Said exactly what to do: goes above everything, whatever the order of the sources. */
    val top: Boolean = false,
    /** Same row, new words (a countdown): keeps a press going while they change. */
    val key: Any? = null,
    /** Does it right here and says so, instead of opening something. */
    val here: ((Context) -> String?)? = null,
    val open: (Context) -> Unit = {},
)

// ---------------------------------------------------------------------------------------------
// Files: a path index of shared storage, built in the background. Needs "All files access".
// ---------------------------------------------------------------------------------------------
object FileIndex {
    @Volatile var paths: Array<String> = emptyArray() // relative to storage root, folders end with "/"
    @Volatile private var builtAt = 0L
    @Volatile private var running = false
    val count = mutableIntStateOf(0)
    val root: File = Environment.getExternalStorageDirectory()

    fun granted() = Environment.isExternalStorageManager()

    fun refresh(force: Boolean = false) {
        if (!granted() || running) return
        if (!force && System.currentTimeMillis() - builtAt < 3 * 60_000L) return
        running = true
        Thread {
            try {
                val out = ArrayList<String>(60_000)
                val stack = ArrayDeque<File>()
                stack.add(root)
                val rootLen = root.path.length + 1
                while (stack.isNotEmpty() && out.size < 400_000) {
                    val dir = stack.removeLast()
                    val kids = dir.listFiles() ?: continue
                    for (f in kids) {
                        val n = f.name
                        if (n.startsWith(".")) continue
                        val rel = f.path.substring(rootLen)
                        if (rel == "Android") continue // app-private data, unreadable anyway
                        if (f.isDirectory) { out.add("$rel/"); stack.add(f) } else out.add(rel)
                    }
                }
                paths = out.toTypedArray()
                count.intValue = out.size
                builtAt = System.currentTimeMillis()
            } catch (_: Throwable) {
            } finally { running = false }
        }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    /** Every word must appear somewhere in the path; name matches rank first. */
    fun search(q: String, limit: Int): List<String> {
        val toks = q.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (toks.isEmpty()) return emptyList()
        val all = paths
        val scored = ArrayList<Pair<Int, String>>()
        for (p in all) {
            var ok = true
            for (t in toks) if (!p.contains(t, ignoreCase = true)) { ok = false; break }
            if (!ok) continue
            val name = p.trimEnd('/').substringAfterLast('/')
            val s = when {
                name.equals(toks[0], true) -> 0
                name.startsWith(toks[0], true) -> 1
                name.contains(toks[0], true) -> 2
                else -> 3
            }
            scored.add(s * 1000 + minOf(p.length, 999) to p)
            if (scored.size >= 6000) break
        }
        return scored.sortedBy { it.first }.take(limit).map { it.second }
    }

    fun open(ctx: Context, rel: String) {
        val isDir = rel.endsWith("/")
        val f = File(root, rel)
        try {
            val i = if (isDir) {
                Intent(Intent.ACTION_VIEW).setDataAndType(
                    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:" + rel.trimEnd('/')),
                    DocumentsContract.Document.MIME_TYPE_DIR,
                )
            } else {
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(ctx, "Nothing can open this", Toast.LENGTH_SHORT).show()
        }
    }
}

// ---------------------------------------------------------------------------------------------
// System settings: a fixed list of pages you can jump straight to.
// ---------------------------------------------------------------------------------------------
private class SettingPage(val title: String, val words: String, val action: String)

private val SETTING_PAGES = listOf(
    SettingPage("Wi-Fi", "wifi wireless internet network", "android.settings.WIFI_SETTINGS"),
    SettingPage("Bluetooth", "bluetooth pair headphones", "android.settings.BLUETOOTH_SETTINGS"),
    SettingPage("Network", "mobile data sim roaming", "android.settings.WIRELESS_SETTINGS"),
    SettingPage("Airplane mode", "flight", "android.settings.AIRPLANE_MODE_SETTINGS"),
    SettingPage("Hotspot", "tethering share internet", "android.settings.TETHER_SETTINGS"),
    SettingPage("VPN", "proxy private network", "android.settings.VPN_SETTINGS"),
    SettingPage("NFC", "tap pay contactless", "android.settings.NFC_SETTINGS"),
    SettingPage("Display", "screen brightness dark mode refresh rate timeout font size night light", "android.settings.DISPLAY_SETTINGS"),
    SettingPage("Sound", "volume ringtone vibration media", "android.settings.SOUND_SETTINGS"),
    SettingPage("Do not disturb", "dnd silent focus quiet", "android.settings.ZEN_MODE_SETTINGS"),
    SettingPage("Battery", "power usage drain charging", "android.intent.action.POWER_USAGE_SUMMARY"),
    SettingPage("Battery saver", "power saving low power", "android.settings.BATTERY_SAVER_SETTINGS"),
    SettingPage("Apps", "applications installed uninstall permissions", "android.settings.APPLICATION_SETTINGS"),
    SettingPage("All apps", "manage applications app info clear cache", "android.settings.MANAGE_ALL_APPLICATIONS_SETTINGS"),
    SettingPage("Default apps", "browser launcher sms phone assistant", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS"),
    SettingPage("Home app", "launcher default home", "android.settings.HOME_SETTINGS"),
    SettingPage("Storage", "space memory free clean", "android.settings.INTERNAL_STORAGE_SETTINGS"),
    SettingPage("Location", "gps", "android.settings.LOCATION_SOURCE_SETTINGS"),
    SettingPage("Security", "lock screen password fingerprint face pin", "android.settings.SECURITY_SETTINGS"),
    SettingPage("Privacy", "permissions camera microphone", "android.settings.PRIVACY_SETTINGS"),
    SettingPage("Accessibility", "talkback magnification contrast", "android.settings.ACCESSIBILITY_SETTINGS"),
    SettingPage("Date and time", "clock timezone time zone", "android.settings.DATE_SETTINGS"),
    SettingPage("Language", "locale region", "android.settings.LOCALE_SETTINGS"),
    SettingPage("Keyboard", "input typing", "android.settings.INPUT_METHOD_SETTINGS"),
    SettingPage("Accounts", "sync google samsung login", "android.settings.SYNC_SETTINGS"),
    SettingPage("Developer options", "debug usb adb", "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"),
    SettingPage("About device", "model version android build serial", "android.settings.DEVICE_INFO_SETTINGS"),
    SettingPage("Cast", "screen mirroring", "android.settings.CAST_SETTINGS"),
    SettingPage("Printing", "printer", "android.settings.PRINT_SETTINGS"),
    SettingPage("Usage access", "screen time stats launcher", "android.settings.USAGE_ACCESS_SETTINGS"),
    SettingPage("Notification access", "listener signal whatsapp count", "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"),
    SettingPage("All files access", "file search storage manager", "android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"),
    SettingPage("Settings", "all system", "android.settings.SETTINGS"),
)

private fun openSetting(ctx: Context, page: SettingPage) {
    try {
        ctx.startActivity(Intent(page.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        try { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }
}

// ---------------------------------------------------------------------------------------------
// A tiny calculator: "12*(3+4)", "2^10", "15% of 80" is not supported, keep it to arithmetic.
// ---------------------------------------------------------------------------------------------
private fun calc(q: String): String? {
    val s = q.replace(" ", "").replace(",", ".").replace("x", "*").replace("×", "*").replace("÷", "/")
    if (s.isEmpty() || !s.any { it in "+-*/^" } || !s.all { it.isDigit() || it in "+-*/^()." }) return null
    var i = 0
    fun peek() = if (i < s.length) s[i] else '\u0000'
    fun expr(): Double {
        fun factor(): Double {
            if (peek() == '-') { i++; return -factor() }
            if (peek() == '(') { i++; val v = expr(); if (peek() == ')') i++; return v }
            val st = i
            while (peek().isDigit() || peek() == '.') i++
            return s.substring(st, i).toDouble()
        }
        fun power(): Double { val b = factor(); return if (peek() == '^') { i++; Math.pow(b, power()) } else b }
        fun term(): Double {
            var v = power()
            while (peek() == '*' || peek() == '/') { val op = s[i++]; val r = power(); v = if (op == '*') v * r else v / r }
            return v
        }
        var v = term()
        while (peek() == '+' || peek() == '-') { val op = s[i++]; val r = term(); v = if (op == '+') v + r else v - r }
        return v
    }
    return try {
        val v = expr()
        if (i != s.length || v.isNaN() || v.isInfinite()) null
        else if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else "%.8f".format(v).trimEnd('0').trimEnd('.')
    } catch (e: Exception) { null }
}

fun openPlay(ctx: Context, q: String) {
    val enc = Uri.encode(q.trim())
    try {
        val uri = if (enc.isEmpty()) "market://" else "market://search?q=$enc&c=apps"
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage("com.android.vending").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$enc&c=apps")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** True when [typed] is one slip away from the start of [word]: a missing, extra, wrong or swapped letter. */
fun typo(typed: String, word: String): Boolean {
    var i = 0
    while (i < typed.length && i < word.length && typed[i] == word[i]) i++
    if (i == 0 || i == typed.length) return false // the first letter has to be right
    val t = typed.substring(i)
    val w = word.substring(i)
    return w.startsWith(t.substring(1)) || // extra letter
        (w.isNotEmpty() && w.drop(1).startsWith(t.drop(1))) || // wrong letter
        w.drop(1).startsWith(t) || // missing letter
        (t.length > 1 && w.length > 1 && t[0] == w[1] && t[1] == w[0] && w.drop(2).startsWith(t.drop(2))) // swapped
}

private fun runSearch(ctx: Context, q: String): List<Hit> {
    val query = q.trim()
    if (query.isEmpty()) return emptyList()
    val out = ArrayList<Hit>()

    calc(query)?.let { r ->
        out.add(Hit("=", r, "$query  ·  tap to copy") { c ->
            val cm = c.getSystemService(android.content.ClipboardManager::class.java)
            cm.setPrimaryClip(android.content.ClipData.newPlainText("result", r))
            Toast.makeText(c, "Copied $r", Toast.LENGTH_SHORT).show()
        })
    }

    // "alarm", "timer 10", "torch": do it straight away
    actionsFor(query).forEach { a -> out.add(Hit("DO", a.title, a.sub, top = a.sure, here = { c -> runAction(c, a) })) }

    // quick conversions: "87k min", "100 usd", "L 500 to eur"
    out.addAll(Convert.hits(ctx, query))

    // ID papers behind the fingerprint
    if (IdVault.matches(low = query.lowercase())) {
        out.add(0, Hit("ID", "PAPERS · PASSPORT · ID", "behind your fingerprint") { _ -> Ui.idsTick.intValue++ })
    }

    // Apps: name starts with the query first, then any word starts with it, then contains it.
    Hidden.init(ctx)
    val hidden = Hidden.set.toSet()
    val apps = Apps.list(ctx).filter { it.pkg !in hidden }
    val low = query.lowercase()
    val appHits = apps.mapNotNull { a ->
        // an app can answer to more than one name ("phone link" is the Link to Windows app)
        val rank = (listOf(a.label) + (APP_NAMES[a.pkg] ?: emptyList())).mapNotNull { name ->
            val l = name.lowercase()
            when {
                l.startsWith(low) -> 0
                l.split(' ', '-', '.').any { it.startsWith(low) } -> 1
                l.contains(low) -> 2
                // initials ("gm" = Google Maps), then one typo ("spotfy")
                low.length >= 2 && l.split(' ', '-', '.').mapNotNull { it.firstOrNull() }.joinToString("").startsWith(low) -> 3
                low.length >= 4 && l.split(' ', '-', '.').any { typo(low, it) } -> 4
                else -> null
            }
        }.minOrNull() ?: return@mapNotNull null
        rank to a
    }.sortedBy { it.first }.take(6)
    appHits.forEach { (_, a) -> out.add(Hit("APP", a.label.uppercase(), a.pkg) { c -> Apps.launchPkg(c, a.pkg) }) }

    if (listOf("set", "sg", "launcher", "perm", "config", "pref").any { low.startsWith(it) || it.startsWith(low) && low.length >= 2 }) {
        out.add(0, Hit("SG", "SG LAUNCHER SETTINGS", "permissions · modes · doomscroll · update") { _ -> Ui.goSettings.intValue++ })
    }
    // inspiration searches: open straight into results (the app if it's installed, else the site); limits still apply
    fun inspire(key: String, kind: String, title: String, url: String) {
        val app = Doom.apps.firstOrNull { it.key == key } ?: return
        out.add(Hit(kind, title, query) { c ->
            if (!Doom.allowedApp(c, app)) {
                Toast.makeText(c, "${app.name.lowercase().replaceFirstChar { it.uppercase() }}: daily limit hit. Doomscroll > PC unlock.", Toast.LENGTH_SHORT).show()
            } else {
                c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url + Uri.encode(query))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        })
    }
    inspire("pin", "PIN", "SEARCH PINTEREST", "https://www.pinterest.com/search/pins/?q=")
    inspire("as", "ART", "SEARCH ARTSTATION", "https://www.artstation.com/search?sort_by=relevance&query=")
    inspire("gac", "MET", "SEARCH ARTS & CULTURE", "https://artsandculture.google.com/search?q=")
    out.add(Hit("PLAY", "FIND '${query.take(20).uppercase()}' ON PLAY STORE", "install it as an app") { c -> openPlay(c, query) })

    // Settings pages
    val toks = low.split(' ').filter { it.isNotEmpty() }
    SETTING_PAGES
        .filter { p -> toks.all { t -> p.title.lowercase().contains(t) || p.words.contains(t) } }
        .take(5)
        .forEach { p -> out.add(Hit("SET", p.title.uppercase(), "system settings") { c -> openSetting(c, p) }) }

    // Files and folders
    if (FileIndex.granted()) {
        FileIndex.search(query, 20).forEach { rel ->
            val isDir = rel.endsWith("/")
            val name = rel.trimEnd('/').substringAfterLast('/')
            val parent = rel.trimEnd('/').substringBeforeLast('/', "")
            out.add(Hit(if (isDir) "DIR" else "FILE", name, "/" + parent) { c -> FileIndex.open(c, rel) })
        }
    } else {
        out.add(Hit("SET", "ALLOW FILE SEARCH", "give All files access, then search files and paths") { c ->
            try {
                c.startActivity(Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                c.startActivity(Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        })
    }

    out.add(Hit("WEB", "SEARCH THE WEB", query) { c ->
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    })
    out.add(Hit("MAP", "FIND ON MAPS", query) { c ->
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(query))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    })
    val order = sourceOrder(ctx)
    return out.sortedBy { if (it.top) -1 else order.indexOf(group(it.kind)) }
}

@Composable
fun SearchScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var q by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current
    val indexed by FileIndex.count

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) FileIndex.refresh() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val view = LocalView.current
    LaunchedEffect(Unit) {
        // keyboard up straight away; retried because the screen is still sliding in on the first frame
        repeat(3) { n ->
            delay(if (n == 0) 30L else 150L)
            try { fr.requestFocus() } catch (_: Exception) {}
            kb?.show()
            (view.context as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.ime()) }
        }
    }

    LaunchedEffect(Unit) { Rates.refresh(ctx) }
    val rates by Rates.tick
    val recent = remember { mutableStateOf(history(ctx)) }
    var last by remember { mutableStateOf(lastAction(ctx)) }
    var results by remember(q) { mutableStateOf(emptyList<Hit>()) }
    LaunchedEffect(q, indexed, rates) {
        delay(60) // wait for the next keystroke before searching
        results = withContext(Dispatchers.Default) { runSearch(ctx, q) }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // nothing typed: just the last search. Tap = put it back in the box, hold = do the same thing again
    // timers that are on sit above it, with what was just done
    var said by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(q) { if (q.isNotBlank()) said = null }
    val tnow = rememberTimerNow()
    val running = Timers.live(tnow).map { t ->
        val up = t.ringing(tnow)
        Hit(
            "TIMER", (if (up) "TIME'S UP" else Timers.clock(t.left(tnow))) + if (t.name.isEmpty()) "" else " · ${t.name.uppercase()}",
            "TAP = STOP  ·  HOLD = +1 MIN", key = "timer${t.id}",
        ) { c -> Timers.stop(c, t.id) }
    }
    val hits = if (q.isBlank()) listOfNotNull(said?.let { Hit("OK", it, "done") }) + running + listOfNotNull(
        last?.let { l -> Hit("LAST", l.q, "TAP = EDIT  ·  HOLD = ${l.kind} · ${l.title.take(24)} AGAIN") { q = l.q } }
            ?: recent.value.firstOrNull()?.let { term -> Hit("LAST", term, "TAP = EDIT") { q = term } },
    ) else results
    fun select(h: Hit) {
        if (q.isNotBlank() && h.kind != "ID") {
            recent.value = (listOf(q.trim()) + recent.value).distinct().take(8)
            save(ctx, "history", org.json.JSONArray(recent.value).toString())
            last = LastAction(q.trim(), h.kind, h.title).also { saveLastAction(ctx, it) }
        }
        val here = h.here
        if (here == null) h.open(ctx) else here(ctx)?.let { said = it; q = "" }
    }
    fun enter() {
        // an empty box: only ever the last search, never a running timer
        if (q.isBlank()) { hits.firstOrNull { it.kind == "LAST" }?.let { select(it) }; return }
        hits.firstOrNull()?.let { select(it); return }
        // Enter came before the results did
        val typed = q
        scope.launch { withContext(Dispatchers.Default) { runSearch(ctx, typed) }.firstOrNull()?.let { if (q == typed) select(it) } }
    }
    fun repeatLast() {
        val l = last ?: return
        scope.launch {
            val again = withContext(Dispatchers.Default) { runSearch(ctx, l.q) }
            val h = again.firstOrNull { it.kind == l.kind && it.title == l.title }
                ?: again.firstOrNull { it.kind == l.kind }
                ?: again.firstOrNull()
            h?.let { x -> val here = x.here; if (here == null) x.open(ctx) else here(ctx)?.let { said = it } }
        }
    }

    Box(Modifier.fillMaxSize()) {
        val compact = LocalCompact.current
        val pane = LocalPaneHeight.current
        val fieldY = if (compact) 52 else 144
        val footerY = if (compact) pane - 64 else 764
        if (compact) Tile(6, 4, 378, 44, C.Cyan, onClick = { go(Screen.Order) }) {
            Abs(l = 8, t = 1) { Txt("FIND", FAnton, 32, C.Ink, 0f, 1.1f) }
            Abs(r = 10, t = 16) { Txt("TAP = RANK SOURCES ▶", FMono, 8, C.Ink, 0.1f) }
        } else Tile(6, 40, 378, 100, C.Cyan, onClick={ go(Screen.Order) }) {
            Abs(l = 8, t = 2) { DecodeTxt("FIND", FAnton, 78, C.Ink, -0.01f, 1.0f) }
            Abs(r = 50, t = 8) { Txt("[ 検索 ]", FPixel, 13, C.Ink) }
            Abs(r = 50, t = 30) { Txt("TAP TO RANK SOURCES", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 50, t = 44) {
                Txt(if (FileIndex.granted()) "${"%,d".format(indexed)} PATHS INDEXED" else "FILES OFF", FMono, 8, C.Ink, 0.1f)
            }
            Abs(r = 6, t = 8) { Stripes(30, 84, C.Cyan, C.Ink, 4) }
        }

        Tile(6, fieldY, 378, 46, C.Paper) {
            BasicTextField(
                value = q,
                onValueChange = { q = it },
                singleLine = true,
                textStyle = TextStyle(fontFamily = FArchivo, fontSize = (20 * LocalU.current).sp, color = ink()),
                cursorBrush = SolidColor(ink()),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { enter() }),
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.u()).focusRequester(fr),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (q.isEmpty()) Txt("[ APP · TIMER 10 · 40 OZ · TODO … ]", FArchivo, 16, C.Ink, 0.04f)
                        inner()
                    }
                },
            )
        }

        // how much of the layout the keyboard covers, in layout units
        val kbUnits = keyboardUnits()
        val keyboardUp = kbUnits > 40f
        val listH = if (compact) footerY - fieldY - 54 else if (keyboardUp) (844f - 194f - kbUnits - 8f).toInt().coerceAtLeast(120) else 566
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(q) { listState.scrollToItem(0) }
        LaunchedEffect(listState.isScrollInProgress) { if (listState.isScrollInProgress && keyboardUp) kb?.hide() }

        Tile(6, fieldY + 50, 378, listH, C.Paper) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 8.u())) {
                itemsIndexed(hits) { _, h ->
                    // white row, the source's colour line down the side and its code on a tag in the same colour
                    val cur by androidx.compose.runtime.rememberUpdatedState(h)
                    val col = if (h.kind == "LAST") C.Ink else sourceColor(group(h.kind))
                    Box(
                        Modifier.fillMaxWidth().height(48.u())
                            .pointerInput(h.key ?: h) {
                                detectTapGestures(
                                    onTap = { if (cur.kind == "TIMER") cur.open(ctx) else if (cur.kind != "OK") select(cur) },
                                    onLongPress = {
                                        if (cur.kind == "LAST") repeatLast()
                                        (cur.key as? String)?.removePrefix("timer")?.toIntOrNull()?.let { Timers.plus(ctx, it) }
                                    },
                                )
                            },
                    ) {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.width(7.u()).height(34.u()).background(col))
                            Box(Modifier.width(52.u()).padding(start = 6.u())) {
                                Box(Modifier.background(col).padding(horizontal = 4.u(), vertical = 2.u())) {
                                    Txt(if (h.kind == "LAST") "↺ LAST" else h.kind, FMono, 8, if (h.kind == "LAST") C.Paper else Color.Black, 0.06f)
                                }
                            }
                            Box(Modifier.weight(1f)) {
                                Abs(l = 0, t = 4) { Txt(h.title.take(32), FArchivo, 17, C.Ink, 0.02f) }
                                Abs(l = 0, t = 27) { Txt(h.sub.take(52), FMono, 8, C.Dim, 0.04f) }
                            }
                        }
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
                    }
                }
            }
        }

        if (!keyboardUp) {
            Tile(6, footerY, 110, 58, C.Paper, onClick = { go(Screen.Home) }) {
                Abs(l = 12, t = 14) { Txt("◀  HOME", FArchivo, 20, C.Ink, 0.04f) }
            }
            Tile(120, footerY, 264, 58, C.Lime, onClick = { openPlay(ctx, q) }) {
                Abs(l = 14, t = 4) { Txt("PLAY STORE", FAnton, 34, C.Ink, 0f, 1.1f) }
                Abs(r = 14, t = 10) { Txt("▶", FArchivo, 22, C.Ink) }
                Abs(l = 14, b = 4) { Txt(if (q.isBlank()) "GET A NEW APP" else "SEARCH FOR '${q.take(18).uppercase()}'", FMono, 8, C.Ink, 0.1f) }
            }
        }
    }
}

/** How much of the 390 x 844 layout the on-screen keyboard covers, in layout units (0 when it's down). */
@Composable
fun keyboardUnits(): Float {
    if (LocalCompact.current) return 0f // safeDrawing already consumed the IME
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imePx = WindowInsets.ime.getBottom(density)
    val navPx = WindowInsets.navigationBars.getBottom(density)
    val u = LocalU.current
    return with(density) { (imePx - navPx).coerceAtLeast(0).toDp().value } / u
}

/** Other names people look an app up by, when its label on the phone is not the name they know it by. */
private val APP_NAMES = mapOf(
    "com.microsoft.appmanager" to listOf("Phone Link", "Microsoft Phone Link", "Your Phone"), // labelled "Link to Windows"
)

/** The last search you acted on, and what you picked, so holding the recent row can do it again. */
class LastAction(val q: String, val kind: String, val title: String)

fun lastAction(c: Context): LastAction? = runCatching {
    val j = org.json.JSONObject(get(c, "lastAction"))
    LastAction(j.getString("q"), j.getString("kind"), j.getString("title"))
}.getOrNull()

fun saveLastAction(c: Context, l: LastAction) =
    save(c, "lastAction", org.json.JSONObject().put("q", l.q).put("kind", l.kind).put("title", l.title).toString())
