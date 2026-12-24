package app.stupidgiant.launcher

import android.content.Context
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import org.json.JSONObject

private val rides = mapOf("com.ubercab" to "Uber", "com.cabify.rider" to "Cabify")

data class Expense(
    val id: String,
    val date: LocalDate,
    val ride: Boolean,
    val label: String,
    val amount: Long,
    /** Came in from a BAC card email, not typed in. */
    val card: Boolean = false,
) {
    /** When it was logged, read off the id ("bill/<millis>"). */
    val time: java.time.LocalTime?
        get() = id.removePrefix("bill/").toLongOrNull()
            ?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withSecond(0).withNano(0) }
}

internal fun monday(day: LocalDate) = day.minusDays(day.dayOfWeek.value - 1L)

internal fun money(n: Long) = BigDecimal.valueOf(n, 2).toPlainString()

internal fun cents(s: String): Long? =
    if (s.matches(Regex("[0-9]{1,8}([.,][0-9]{1,2})?")))
        BigDecimal(s.replace(',', '.')).movePointRight(2).longValueExact()
    else null

/** Spending and rides, typed in by hand, kept in the launcher's private storage. */
object Ledger {
    val revision = mutableIntStateOf(0)

    /** The form on the SPEND / RIDES screen: a new entry, an edit, or the weekly cap. */
    class Draft(val ride: Boolean, val old: Expense? = null, val cap: Boolean = false)
    val draft = mutableStateOf<Draft?>(null)

    /** Uber or Cabify was tapped with a cap set: log an estimate before it opens. */
    class Gate(val name: String, val open: () -> Unit)
    val gate = mutableStateOf<Gate?>(null)

    /** Set from the LOG tab's RECEIPT button: SPEND opens the camera as soon as it shows. */
    val scanNow = mutableStateOf(false)

    /** Everything logged: the month notes in THE VAULT's Spending folder, plus anything still on the phone. */
    fun entries(c: Context): List<Expense> {
        val root = Vault.root(c)
        if (root != null) migrate(c, root)
        val phone = personal(c).all
            .filterKeys { it.startsWith("bill/") }
            .mapNotNull { (key, v) ->
                runCatching {
                    val j = JSONObject(v.toString())
                    Expense(key, LocalDate.parse(j.getString("date")), j.getBoolean("ride"), j.getString("label"), j.getLong("amount"), j.optBoolean("card"))
                }.getOrNull()
            }
        val vault = root?.let { SpendNotes.all(it) }.orEmpty()
        return (vault + phone).distinctBy { it.id }
            .sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.id })
    }

    // entries typed before the vault was reachable move into their month note, then leave the phone
    private fun migrate(c: Context, root: java.io.File) {
        val bills = personal(c).all.filterKeys { it.startsWith("bill/") }
        if (bills.isEmpty()) return
        val e = personal(c).edit()
        bills.forEach { (key, v) ->
            runCatching {
                val j = JSONObject(v.toString())
                SpendNotes.upsert(root, Expense(key, LocalDate.parse(j.getString("date")), j.getBoolean("ride"), j.getString("label"), j.getLong("amount"), j.optBoolean("card")))
                e.remove(key)
            }
        }
        e.apply()
    }

    fun limit(c: Context) = get(c, "rideLimit").toLongOrNull() ?: 0L

    fun thisWeek(list: List<Expense>, today: LocalDate = LocalDate.now()) = list.filter { monday(it.date) == monday(today) }

    fun ridesThisWeek(c: Context) = thisWeek(entries(c)).filter { it.ride }.sumOf { it.amount }

    fun put(c: Context, ride: Boolean, label: String, amount: Long, old: Expense? = null): String {
        val id = old?.id ?: "bill/${System.currentTimeMillis()}"
        val e = Expense(id, old?.date ?: LocalDate.now(), ride, label.trim().ifEmpty { if (ride) "Ride" else "Expense" }, amount, old?.card ?: false)
        store(c, e)
        return id
    }

    /** Writes one entry to its month note (or the phone when the vault can't be reached). */
    private fun store(c: Context, e: Expense) {
        val root = Vault.root(c)
        if (root == null || runCatching { SpendNotes.upsert(root, e) }.isFailure) {
            val j = JSONObject().put("date", e.date.toString()).put("ride", e.ride).put("amount", e.amount).put("label", e.label).put("card", e.card)
            save(c, e.id, j.toString())
        } else personal(c).edit().remove(e.id).apply()
        revision.intValue++
    }

    /**
     * A card movement from BAC. If you already logged it by hand (a ride estimate from the gate in the
     * last 12 hours, or an expense of the same amount that day), that row takes the card's amount and
     * keeps your words instead of a second row appearing. Returns false if it was already there.
     */
    fun putCard(c: Context, t: Bank.Txn, id: String): Boolean {
        val all = entries(c)
        if (all.any { it.id == id }) return false
        val (label, amount) = Bank.toEntry(c, t) ?: return false
        val zone = java.time.ZoneId.systemDefault()
        val date = t.at.atZone(zone).toLocalDate()
        val ride = Bank.ride(t.merchant) != null
        val atMs = t.at.toEpochMilli()
        val twin = all.filter { !it.card && it.ride == ride }.firstOrNull { h ->
            val hMs = h.id.removePrefix("bill/").toLongOrNull()
            if (ride) hMs != null && atMs - hMs in -30 * 60_000L..12 * 3_600_000L
            else h.date == date && h.amount == amount
        }
        if (twin != null) remove(c, twin)
        store(c, Expense(id, date, ride, twin?.label ?: label, amount, card = true))
        return true
    }

    fun remove(c: Context, e: Expense) {
        personal(c).edit().remove(e.id).apply()
        Vault.root(c)?.let { runCatching { SpendNotes.delete(it, e) } }
        revision.intValue++
    }

    fun setCap(c: Context, n: Long) {
        save(c, "rideLimit", n.toString())
        revision.intValue++
    }
}

fun rideGate(c: Context, pkg: String, open: () -> Unit) {
    val name = rides[pkg]
    if (name == null || Ledger.limit(c) == 0L) open() else Ledger.gate.value = Ledger.Gate(name, open)
}

private val DM = DateTimeFormatter.ofPattern("dd.MM", Locale.ENGLISH)
private val EXPENSE_CHIPS = listOf("FOOD", "GROCERIES", "METRO", "COFFEE", "STUFF")
private val RIDE_CHIPS = listOf("UBER", "CABIFY", "TAXI")

// ---- SPEND / RIDES ------------------------------------------------------------

@Composable
fun SpendScreen(ridesOnly: Boolean, go: (Screen) -> Unit) {
    val c = LocalContext.current
    val rev = Ledger.revision.intValue
    val today = LocalDate.now()
    val all = remember(rev, ridesOnly) { Ledger.entries(c).filter { !ridesOnly || it.ride } }
    val week = Ledger.thisWeek(all, today)
    val rideWeek = remember(rev) { Ledger.ridesThisWeek(c) }
    val cap = remember(rev) { Ledger.limit(c) }
    var draft by Ledger.draft
    val color = if (ridesOnly) C.Cyan else C.Orange
    BackHandler(enabled = draft != null) { draft = null }
    // new BAC card emails, if the feed is set up (at most every 10 minutes; nothing happens offline)
    LaunchedEffect(Unit) { Bank.sync(c) }

    // receipt: photo → read on the phone → added in euros → photo deleted → its row opens so you can fix it
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var photo by remember { mutableStateOf<java.io.File?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = photo ?: return@rememberLauncherForActivityResult
        if (!ok) { f.delete(); return@rememberLauncherForActivityResult }
        reading = true
        scope.launch {
            val found = Receipt.read(c, f)
            val e = found?.let { Receipt.add(c, it) }
            reading = false
            if (e != null) draft = Ledger.Draft(false, e)
            else android.widget.Toast.makeText(c, "Couldn't find a total. Add it by hand.", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    fun scanReceipt() {
        val f = Receipt.photoFile(c)
        photo = f
        runCatching { camera.launch(androidx.core.content.FileProvider.getUriForFile(c, c.packageName + ".files", f)) }
    }
    LaunchedEffect(Ledger.scanNow.value) { if (Ledger.scanNow.value) { Ledger.scanNow.value = false; scanReceipt() } }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, color) {
            Abs(l = 8, t = 2) { DecodeTxt(if (ridesOnly) "RIDES" else "SPEND", FAnton, 78, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt(if (ridesOnly) "[ 乗車 ]" else "[ 支出 ]", FPixel, 13, C.Ink) }
            Abs(r = 10, t = 30) { Txt(if (ridesOnly) "UBER · CABIFY · EUR" else if (Bank.configured(c)) "BY HAND + BAC · EUR" else "BY HAND · EUR", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 10, t = 44) { Txt("THE VAULT · SPENDING", FMono, 8, C.Ink, 0.1f) }
            Abs(l = 10, b = 6) { Txt("WEEK OF ${monday(today).format(DM)} · ${week.size} ${if (week.size == 1) "ENTRY" else "ENTRIES"}", FMono, 8, C.Ink, 0.1f) }
        }

        val d = draft
        if (d != null) Form(d, color, rideWeek, cap) { draft = null } else {

        // the week, then the cap
        Tile(6, 144, 186, 96, C.Ink, border = 2, borderColor = C.Dim) {
            Abs(l = 10, t = 8) { Txt(if (ridesOnly) "RIDES THIS WEEK" else "THIS WEEK", FMono, 8, C.Grey, 0.12f) }
            Abs(l = 8, b = 2) { Txt("€" + money(week.sumOf { it.amount }), FAnton, 44, C.Paper, 0f, 1.1f) }
        }
        CapTile(196, 144, 188, 96, rideWeek, cap) { draft = Ledger.Draft(ride = true, cap = true) }

        var y = 244
        if (ridesOnly) {
            rides.entries.forEachIndexed { i, (pkg, name) ->
                Tile(if (i == 0) 6 else 196, y, if (i == 0) 186 else 188, 64, if (i == 0) C.Paper else C.Purple, onClick = {
                    if (!Apps.launchPkg(c, pkg)) openPlay(c, name)
                }) {
                    Abs(l = 10, t = 4) { Txt(name.uppercase(), FAnton, 34, if (i == 0) C.Ink else C.Paper, 0f, 1.1f) }
                    Abs(r = 10, t = 10) { Txt("▶", FArchivo, 18, if (i == 0) C.Ink else C.Paper) }
                    Abs(l = 10, b = 6) { Txt(if (cap > 0) "LOGS AN ESTIMATE FIRST" else "OPENS STRAIGHT", FMono, 7, if (i == 0) C.Dim else C.Paper, 0.1f) }
                }
            }
            y += 68
        }

        Tile(6, y, 378, 700 - y, C.Paper) {
            if (all.isEmpty()) {
                Abs(l = 14, t = 14) { Txt("NOTHING LOGGED", FAnton, 40, C.Ink, 0f, 1.1f) }
                Abs(l = 14, t = 70) { Txt(if (ridesOnly) "+ RIDE   a fare you already paid" else "+ EXPENSE  anything you paid for", FMono, 9, C.Dim, 0.06f) }
                Abs(l = 14, t = 86) { Txt("TAP A ROW TO FIX THE AMOUNT OR REMOVE IT", FMono, 9, C.Dim, 0.06f) }
            }
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 6.u())) {
                var lastWeek: LocalDate? = null
                all.forEach { e ->
                    val m = monday(e.date)
                    if (m != lastWeek) {
                        lastWeek = m
                        val total = all.filter { monday(it.date) == m }.sumOf { it.amount }
                        item(key = "w$m") { WeekRule(if (m == monday(today)) "THIS WEEK" else "WEEK OF ${m.format(DM)}", "€" + money(total)) }
                    }
                    item(key = e.id) { EntryRow(e) { draft = Ledger.Draft(e.ride, e) } }
                }
            }
        }

        if (ridesOnly) {
            Tile(6, 704, 378, 56, C.Cyan, onClick = { draft = Ledger.Draft(ride = true) }) {
                Abs(l = 10, t = 6) { Txt("+ RIDE", FAnton, 30, C.Ink, 0f, 1.1f) }
                Abs(r = 12, t = 20) { Txt("ONE YOU ALREADY TOOK", FMono, 8, C.Ink, 0.1f) }
            }
        } else {
            Tile(6, 704, 134, 56, C.Lime, onClick = { draft = Ledger.Draft(ride = false) }) {
                Abs(l = 10, t = 8) { Txt("+ EXPENSE", FAnton, 26, C.Ink, 0f, 1.1f) }
            }
            Tile(144, 704, 96, 56, C.Cyan, onClick = { draft = Ledger.Draft(ride = true) }) {
                Abs(l = 10, t = 8) { Txt("+ RIDE", FAnton, 26, C.Ink, 0f, 1.1f) }
            }
            Tile(244, 704, 140, 56, if (reading) C.Paper else C.Magenta, onClick = { if (!reading) scanReceipt() }) {
                Abs(l = 10, t = 4) { Txt(if (reading) "READING…" else "RECEIPT", FAnton, 26, C.Ink, 0f, 1.1f) }
                Abs(l = 10, b = 5) { Txt(if (reading) "ON THE PHONE" else "PHOTO → SPEND", FMono, 7, C.Ink, 0.1f) }
                Abs(r = 8, t = 6) { Txt("領収", FPixel, 10, C.Ink) }
            }
        }

        Tile(6, 764, 186, 58, C.Paper, onClick = {
            if (ridesOnly) go(Screen.Home2) else { hubTab.intValue = LOG_TAB; go(Screen.Today) }
        }) {
            Abs(l = 12, t = 14) { Txt(if (ridesOnly) "◀  PAGE 02" else "◀  LOG", FArchivo, 20, C.Ink, 0.04f) }
        }
        Tile(196, 764, 188, 58, C.Ink, border = 2, borderColor = C.Dim, onClick = { go(if (ridesOnly) Screen.Spend else Screen.Rides) }) {
            Abs(l = 12, t = 4) { Txt(if (ridesOnly) "SPEND" else "RIDES", FAnton, 38, C.Paper, 0f, 1.1f) }
            Abs(r = 12, t = 20) { Txt("▶", FArchivo, 18, C.Paper) }
        }
        }
    }
}

/** How much of the weekly ride cap is left, as a number and a bar that fills up. */
@Composable
fun CapTile(x: Int, y: Int, w: Int, h: Int, spent: Long, cap: Long, onClick: () -> Unit) {
    val over = cap > 0 && spent >= cap
    Tile(x, y, w, h, if (over) C.Red else C.Paper, onClick = onClick) {
        Abs(l = 10, t = 8) { Txt(if (cap == 0L) "RIDE CAP · TAP TO SET" else "RIDE CAP · €${money(cap)}", FMono, 8, C.Ink, 0.12f) }
        Abs(l = 8, t = 18) {
            Txt(
                when {
                    cap == 0L -> "OFF"
                    over -> "SPENT"
                    else -> "€" + money(cap - spent)
                },
                FAnton, 40, C.Ink, 0f, 1.1f,
            )
        }
        if (cap > 0) {
            Abs(l = 10, b = 22) { Txt(if (over) "RESETS MONDAY" else "LEFT · RESETS MONDAY", FMono, 7, C.Ink, 0.1f) }
            Box(Modifier.align(Alignment.BottomStart).padding(start = 10.u(), end = 10.u(), bottom = 10.u()).fillMaxWidth().height(8.u()).border(1.u(), ink())) {
                Box(Modifier.fillMaxHeight().fillMaxWidth((spent.toFloat() / cap).coerceIn(0f, 1f)).background(ink()))
            }
        }
    }
}

@Composable
private fun WeekRule(left: String, right: String) {
    Box(Modifier.fillMaxWidth().height(34.u())) {
        Abs(l = 0, t = 10) { Txt(left, FAnton, 18, C.Ink, 0f, 1.0f) }
        Abs(r = 0, t = 12) { Txt(right, FMono, 10, C.Ink, 0.08f) }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.u()).background(ink()))
    }
}

@Composable
private fun EntryRow(e: Expense, onTap: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(52.u()).pointerInput(e.id) { detectTapGestures { onTap() } }) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.u()).height(34.u()).background(if (e.ride) C.Cyan else C.Orange))
            Box(Modifier.width(54.u()).height(52.u())) {
                Abs(l = 8, t = 9) { Txt(e.date.format(DM), FMono, 10, C.Ink, 0.04f) }
                Abs(l = 8, t = 27) { Txt(e.date.dayOfWeek.name.take(3), FMono, 8, C.Dim, 0.1f) }
            }
            Box(Modifier.weight(1f).height(52.u())) {
                Abs(l = 0, t = 6) { Txt(e.label.uppercase().take(18), FArchivo, 17, C.Ink, 0.02f) }
                Abs(l = 0, t = 30) {
                    val at = e.time?.format(DateTimeFormatter.ofPattern("HH:mm"))?.let { "$it · " }.orEmpty()
                    Txt(at + (if (e.card) "CARD · " else "") + if (e.ride) "RIDE · TAP TO FIX" else "TAP TO FIX", FMono, 7, C.Dim, 0.1f)
                }
            }
            Txt("€" + money(e.amount), FAnton, 26, C.Ink, 0f, 1.1f)
        }
        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
    }
}

/** The add / edit / cap form, drawn in tiles like the PAPERS form. */
@Composable
private fun Form(d: Ledger.Draft, color: Color, rideWeek: Long, cap: Long, close: () -> Unit) {
    val c = LocalContext.current
    val old = d.old
    var label by remember(d) { mutableStateOf(old?.label?.uppercase() ?: "") }
    var amount by remember(d) { mutableStateOf(old?.let { money(it.amount) } ?: if (d.cap && cap > 0) money(cap) else "") }
    var err by remember(d) { mutableStateOf<String?>(null) }
    var armed by remember(d) { mutableStateOf(false) }
    val labelFocus = remember { FocusRequester() }
    val amountFocus = remember { FocusRequester() }
    LaunchedEffect(d) {
        delay(120)
        runCatching { if (d.cap || old != null) amountFocus.requestFocus() else labelFocus.requestFocus() }
    }

    fun submit() {
        val n = cents(amount.trim())
        if (n == null || (!d.cap && n == 0L)) { err = "AN AMOUNT LIKE 12.50"; return }
        if (d.cap) Ledger.setCap(c, n) else Ledger.put(c, d.ride, label, n, old)
        close()
    }

    val title = when {
        d.cap -> "WEEKLY RIDE CAP · 0 TURNS IT OFF"
        old != null -> if (d.ride) "FIX THIS RIDE" else "FIX THIS EXPENSE"
        d.ride -> "NEW RIDE"
        else -> "NEW EXPENSE"
    }
    val h = if (d.cap) 200 else 286
    Tile(6, 144, 378, h, C.Paper) {
        Abs(l = 12, t = 8) { Txt(title, FMono, 9, C.Dim, 0.1f) }
        var y = 26
        if (!d.cap) {
            Field(12, y, 354, label, { label = it.uppercase(); err = null }, if (d.ride) "UBER · CABIFY · TAXI" else "WHAT WAS IT", KeyboardType.Text, labelFocus)
            Row(Modifier.offset(12.u(), (y + 54).u())) {
                (if (d.ride) RIDE_CHIPS else EXPENSE_CHIPS).forEach { w ->
                    Box(Modifier.padding(end = 6.u()).background(if (label == w) color else C.Ink).pointerInput(w) { detectTapGestures { label = w } }) {
                        Box(Modifier.padding(horizontal = 7.u(), vertical = 4.u())) { Txt(w, FMono, 9, if (label == w) Color.Black else C.Paper, 0.08f) }
                    }
                }
            }
            y += 90
        }
        Field(12, y, 354, amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }; err = null }, "€ 0.00", KeyboardType.Decimal, amountFocus, big = true)
        if (err != null) Abs(l = 12, t = y + 62) { Txt(err!!, FMono, 9, C.Red, 0.1f) }
        val by = y + 80
        Box(Modifier.offset(12.u(), by.u()).size(170.u(), 56.u()).background(C.Lime).pointerInput(label, amount) { detectTapGestures { submit() } }) {
            Abs(l = 12, t = 4) { Txt("SAVE", FAnton, 38, Color.Black, 0f, 1.1f) }
        }
        Box(Modifier.offset(190.u(), by.u()).size(176.u(), 56.u()).background(C.Ink).pointerInput(Unit) { detectTapGestures { close() } }) {
            Abs(l = 12, t = 4) { Txt("CANCEL", FAnton, 38, C.Paper, 0f, 1.1f) }
        }
    }
    if (old != null) {
        Tile(6, 144 + h + 4, 378, 56, if (armed) C.Red else C.Ink, border = if (armed) 0 else 2, borderColor = C.Red, onClick = {
            if (armed) { Ledger.remove(c, old); close() } else armed = true
        }) {
            Abs(l = 10, t = 6) { Txt(if (armed) "TAP AGAIN" else "REMOVE", FAnton, 30, if (armed) C.Ink else C.Red, 0f, 1.1f) }
            Abs(r = 12, t = 20) { Txt("€${money(old.amount)} · ${old.date.format(DM)}", FMono, 8, if (armed) C.Ink else C.Grey, 0.1f) }
        }
    }
    if (d.cap) Tile(6, 144 + h + 4, 378, 42, C.Ink, border = 2, borderColor = C.Dim) {
        Abs(l = 12, t = 14) { Txt("THIS WEEK SO FAR: €${money(rideWeek)} · UBER + CABIFY FROM SG ONLY", FMono, 7, C.Grey, 0.06f) }
    }
}

@Composable
private fun Field(
    x: Int, y: Int, w: Int, v: String, set: (String) -> Unit, hint: String,
    type: KeyboardType, focus: FocusRequester, big: Boolean = false,
) {
    val h = if (big) 56 else 46
    Box(Modifier.offset(x.u(), y.u()).size(w.u(), h.u()).background(Color.White)) {
        BasicTextField(
            value = v,
            onValueChange = set,
            singleLine = true,
            textStyle = TextStyle(fontFamily = if (big) FAnton else FArchivo, fontSize = ((if (big) 30 else 19) * LocalU.current).sp, color = C.Ink),
            cursorBrush = SolidColor(C.Ink),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = type,
            ),
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = (if (big) 8 else 11).u()).focusRequester(focus),
            decorationBox = { inner -> Box { if (v.isEmpty()) Txt(hint, if (big) FAnton else FArchivo, if (big) 30 else 15, C.Grey, 0.03f, 1.1f); inner() } },
        )
    }
}

// ---- the gate in front of Uber and Cabify -------------------------------------

@Composable
fun RideGateOverlay() {
    val g = Ledger.gate.value ?: return
    val c = LocalContext.current
    val rev = Ledger.revision.intValue
    val spent = remember(rev, g) { Ledger.ridesThisWeek(c) }
    val cap = remember(rev, g) { Ledger.limit(c) }
    val left = cap - spent
    var amount by remember(g) { mutableStateOf("") }
    var err by remember(g) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    fun close() { Ledger.gate.value = null }
    BackHandler { close() }
    LaunchedEffect(g) { if (left > 0) { delay(150); runCatching { focus.requestFocus() } } }

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.82f)).pointerInput(Unit) { detectTapGestures { } })

    Tile(6, 40, 378, 100, C.Cyan) {
        Abs(l = 8, t = 2) { DecodeTxt(g.name.uppercase(), FAnton, 78, C.Ink, -0.01f, 1.0f) }
        Abs(r = 10, t = 8) { Txt("[ 乗車 ]", FPixel, 13, C.Ink) }
        Abs(r = 10, t = 30) { Txt("WEEKLY CAP €${money(cap)}", FMono, 8, C.Ink, 0.1f) }
        Abs(l = 10, b = 6) { Txt("€${money(spent)} SPENT SINCE MONDAY", FMono, 8, C.Ink, 0.1f) }
    }

    if (left > 0) {
        Tile(6, 144, 378, 120, C.Paper) {
            Abs(l = 12, t = 8) { Txt("ESTIMATE · FIX IT LATER IN RIDES", FMono, 9, C.Dim, 0.1f) }
            Abs(r = 12, t = 8) { Txt("€${money(left)} LEFT", FMono, 9, C.Ink, 0.1f) }
            Field(12, 26, 354, amount, { amount = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }; err = null }, "€ 0.00", KeyboardType.Decimal, focus, big = true)
            Row(Modifier.offset(12.u(), 90.u())) {
                listOf(500L, 1000L, 1500L, 2000L).filter { it <= left }.forEach { n ->
                    Box(Modifier.padding(end = 6.u()).background(C.Ink).pointerInput(n) { detectTapGestures { amount = money(n); err = null } }) {
                        Box(Modifier.padding(horizontal = 8.u(), vertical = 3.u())) { Txt("€${n / 100}", FMono, 9, C.Paper, 0.08f) }
                    }
                }
            }
            if (err != null) Abs(r = 12, b = 10) { Txt(err!!, FMono, 9, C.Red, 0.1f) }
        }
        Tile(6, 268, 240, 64, C.Lime, onClick = {
            val n = cents(amount.trim())
            when {
                n == null || n == 0L -> err = "AN AMOUNT LIKE 12.50"
                n > left -> err = "OVER WHAT'S LEFT"
                else -> { Ledger.put(c, true, g.name, n); close(); g.open() }
            }
        }) {
            Abs(l = 10, t = 4) { Txt("LOG + GO", FAnton, 40, C.Ink, 0f, 1.1f) }
            Abs(r = 10, t = 12) { Txt("▶", FArchivo, 20, C.Ink) }
        }
        Tile(250, 268, 134, 64, C.Ink, border = 2, borderColor = C.Red, onClick = { close(); g.open() }) {
            Abs(l = 10, t = 6) { Txt("SOS", FAnton, 30, C.Red, 0f, 1.1f) }
            Abs(l = 10, b = 6) { Txt("OPENS · NO LOG", FMono, 7, C.Grey, 0.1f) }
        }
    } else {
        Tile(6, 144, 378, 120, C.Ink, border = 2, borderColor = C.Red) {
            Abs(l = 12, t = 4) { Txt("CAP HIT", FAnton, 72, C.Red, 0f, 1.1f) }
            Abs(l = 14, b = 10) { Txt("RESETS MONDAY · ADD THE FARE AFTER IF YOU GO", FMono, 8, C.Grey, 0.08f) }
            Abs(r = 12, t = 12) { Stripes(60, 70, C.Ink, C.Red, 6) }
        }
        Tile(6, 268, 378, 64, C.Red, onClick = { close(); g.open() }) {
            Abs(l = 10, t = 4) { Txt("EMERGENCY", FAnton, 40, C.Ink, 0f, 1.1f) }
            Abs(r = 12, t = 24) { Txt("OPENS ONCE", FMono, 8, C.Ink, 0.1f) }
        }
    }
    Tile(6, 336, 378, 58, C.Paper, onClick = { close() }) {
        Abs(l = 14, t = 14) { Txt("✕  NOT NOW", FArchivo, 20, C.Ink, 0.04f) }
    }
}
