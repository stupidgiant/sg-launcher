package app.stupidgiant.launcher

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Quick conversions typed straight into search (two fingers on Home):
 *   time      "87k min", "87,000 minutes", "1450 h in days", "3 months to hours", "90 días"
 *   currency  "100 usd", "50€", "L 500", "2.5k lempiras to eur", "usd" (= 1 dollar)
 * Every result row copies its number on tap.
 */
object Convert {

    // ---- numbers -------------------------------------------------------------------------

    private const val NUM = """(\d[\d.,]*)\s*(k|m(?![a-z]))?"""

    /** "87,000" "87.000" "1.5" "1,5" "2.5k" → a double. Commas/dots followed by exactly 3 digits are thousands. */
    private fun number(raw: String, suffix: String?): Double? {
        var s = raw.trim()
        // thousands marks ("0.125" stays a decimal)
        if (!s.startsWith("0.") && !s.startsWith("0,")) s = s.replace(Regex("""[.,](?=\d{3}(\D|$))"""), "\u0000")
        s = s.replace("\u0000", "").replace(',', '.')
        if (s.count { it == '.' } > 1) return null
        val v = s.toDoubleOrNull() ?: return null
        return when (suffix?.lowercase()) { "k" -> v * 1_000; "m" -> v * 1_000_000; else -> v }
    }

    private val fmt = DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale.US))
    private fun nice(v: Double): String = when {
        v == 0.0 -> "0"
        kotlin.math.abs(v) >= 100 -> DecimalFormat("#,##0.#", DecimalFormatSymbols(Locale.US)).format(v)
        kotlin.math.abs(v) >= 0.01 -> fmt.format(v)
        else -> "%.4f".format(Locale.US, v)
    }

    private fun copyHit(kind: String, title: String, sub: String, copy: String) = Hit(kind, title, sub) { c ->
        val cm = c.getSystemService(android.content.ClipboardManager::class.java)
        cm.setPrimaryClip(android.content.ClipData.newPlainText("result", copy))
        Toast.makeText(c, "Copied $copy", Toast.LENGTH_SHORT).show()
    }

    // ---- time ----------------------------------------------------------------------------

    private class TUnit(val short: String, val long: String, val sec: Double, val words: List<String>)

    private const val DAY = 86_400.0
    private val TIME = listOf(
        TUnit("s", "SECONDS", 1.0, listOf("s", "sec", "secs", "second", "seconds", "seg", "segs", "segundo", "segundos")),
        TUnit("min", "MINUTES", 60.0, listOf("min", "mins", "minute", "minutes", "minuto", "minutos")),
        TUnit("h", "HOURS", 3_600.0, listOf("h", "hr", "hrs", "hour", "hours", "hora", "horas")),
        TUnit("d", "DAYS", DAY, listOf("d", "day", "days", "dia", "dias", "día", "días")),
        TUnit("wk", "WEEKS", DAY * 7, listOf("w", "wk", "wks", "week", "weeks", "semana", "semanas")),
        // calendar averages: a month is 30.44 days, a year 365.24
        TUnit("mo", "MONTHS", DAY * 30.436875, listOf("mo", "mos", "month", "months", "mes", "meses")),
        TUnit("yr", "YEARS", DAY * 365.2425, listOf("y", "yr", "yrs", "year", "years", "año", "años", "ano", "anos")),
    )
    private fun timeUnit(w: String?) = w?.lowercase()?.let { x -> TIME.firstOrNull { x in it.words } }

    private val timeRx = Regex("""^$NUM\s*([a-zñí]+)(?:\s*(?:to|in|into|en|a|->|=|>)\s*([a-zñí]+))?$""", RegexOption.IGNORE_CASE)

    /** 87,000 min → "60 D 10 H" */
    private fun breakdown(sec: Double): String {
        var s = Math.round(sec)
        val parts = ArrayList<String>()
        val y = s / 31_556_952; if (y > 0) { parts += "$y Y"; s -= y * 31_556_952 }
        val d = s / 86_400; if (d > 0) { parts += "$d D"; s -= d * 86_400 }
        val h = s / 3_600; if (h > 0) { parts += "$h H"; s -= h * 3_600 }
        val m = s / 60; if (m > 0) { parts += "$m MIN"; s -= m * 60 }
        if (s > 0 && parts.size < 3) parts += "$s S"
        return parts.take(3).joinToString(" ").ifEmpty { "0 S" }
    }

    fun time(q: String): List<Hit> {
        val m = timeRx.find(q.trim()) ?: return emptyList()
        val v = number(m.groupValues[1], m.groupValues[2].ifEmpty { null }) ?: return emptyList()
        val from = timeUnit(m.groupValues[3]) ?: return emptyList()
        val to = m.groupValues[4].ifEmpty { null }?.let { timeUnit(it) ?: return emptyList() }
        val sec = v * from.sec
        val src = "${nice(v)} ${from.short}"
        val out = ArrayList<Hit>()
        if (to != null) {
            val r = sec / to.sec
            out += copyHit("TIME", "${nice(r)} ${to.long}", "$src  ·  tap to copy", nice(r))
        }
        if (sec >= 60) out += copyHit("TIME", breakdown(sec), "$src  ·  as days, hours, minutes", breakdown(sec).lowercase())
        TIME.filter { it != from && it != to }
            .map { it to sec / it.sec }
            .filter { (_, r) -> r >= 0.01 && r < 1e12 }
            .forEach { (u, r) -> out += copyHit("TIME", "${nice(r)} ${u.long}", "$src  ·  tap to copy", nice(r)) }
        return out
    }

    // ---- currency ------------------------------------------------------------------------

    class Cur(val code: String, val sign: String, val words: List<String>)
    /** Names and symbols people actually type. Any other ISO code the rates know ("100 isk") works too. */
    val CUR = listOf(
        Cur("USD", "$", listOf("$", "usd", "us$", "dollar", "dollars", "dolar", "dolares", "dólar", "dólares", "dls")),
        Cur("EUR", "€", listOf("€", "eur", "euro", "euros")),
        Cur("HNL", "L", listOf("l", "lps", "lp", "hnl", "lempira", "lempiras")),
        Cur("PLN", "zł", listOf("zł", "zl", "pln", "zloty", "zlotys", "złoty", "złotych", "zlotych", "esloti", "eslotis")),
        Cur("GBP", "£", listOf("£", "gbp", "pound", "pounds", "libra", "libras", "quid")),
        Cur("CHF", "CHF", listOf("chf", "franc", "francs", "franco", "francos")),
        Cur("CZK", "Kč", listOf("kč", "kc", "czk", "koruna", "korun", "corona checa")),
        Cur("HUF", "Ft", listOf("huf", "forint", "forints", "forintos")),
        Cur("SEK", "kr", listOf("sek", "krona", "kronor")),
        Cur("NOK", "kr", listOf("nok", "krone", "kroner")),
        Cur("DKK", "kr", listOf("dkk")),
        Cur("ISK", "kr", listOf("isk")),
        Cur("RON", "lei", listOf("ron", "lei", "leu")),
        Cur("TRY", "₺", listOf("₺", "try", "lira", "liras")),
        Cur("JPY", "¥", listOf("¥", "jpy", "yen", "yenes")),
        Cur("CNY", "¥", listOf("cny", "rmb", "yuan")),
        Cur("KRW", "₩", listOf("₩", "krw", "won")),
        Cur("THB", "฿", listOf("฿", "thb", "baht")),
        Cur("MXN", "MX$", listOf("mxn", "peso mexicano", "pesos mexicanos", "mx$")),
        Cur("GTQ", "Q", listOf("gtq", "quetzal", "quetzales")),
        Cur("NIO", "C$", listOf("nio", "cordoba", "córdoba", "cordobas", "córdobas")),
        Cur("CRC", "₡", listOf("₡", "crc", "colon", "colón", "colones")),
        Cur("COP", "COL$", listOf("cop")),
        Cur("BRL", "R$", listOf("r$", "brl", "real", "reais")),
        Cur("CAD", "CA$", listOf("cad", "ca$")),
        Cur("AUD", "A$", listOf("aud", "a$")),
        Cur("MAD", "DH", listOf("mad", "dirham", "dirhams")),
    )

    /** A word to a currency code: a known name or symbol, else any 3-letter code the rates have. */
    fun code(w: String?, rates: Rates.Snapshot): String? {
        val x = w?.trim()?.lowercase() ?: return null
        CUR.firstOrNull { x in it.words }?.let { return it.code }
        return x.uppercase().takeIf { it.length == 3 && rates.has(it) }
    }
    private fun sign(code: String) = CUR.firstOrNull { it.code == code }?.sign ?: code

    private const val CW = """(\$|€|£|¥|₩|฿|₺|₡|us\$|r\$|[\p{L}]+)"""
    private const val TO = """(?:\s*(?:to|in|into|en|a|->|=|>)\s*$CW)?"""
    private val curAfter = Regex("""^$NUM\s*$CW$TO$""", RegexOption.IGNORE_CASE)
    private val curBefore = Regex("""^$CW\s*$NUM$TO$""", RegexOption.IGNORE_CASE)
    private val curBare = Regex("""^$CW$TO$""", RegexOption.IGNORE_CASE)

    fun money(ctx: Context, q: String): List<Hit> {
        val s = q.trim()
        val r = Rates.get(ctx)
        var amount: Double? = null; var from: String? = null; var to: String? = null
        curAfter.find(s)?.let { m ->
            amount = number(m.groupValues[1], m.groupValues[2].ifEmpty { null }); from = code(m.groupValues[3], r)
            to = m.groupValues[4].ifEmpty { null }?.let { code(it, r) ?: return emptyList() }
        } ?: curBefore.find(s)?.let { m ->
            from = code(m.groupValues[1], r); amount = number(m.groupValues[2], m.groupValues[3].ifEmpty { null })
            to = m.groupValues[4].ifEmpty { null }?.let { code(it, r) ?: return emptyList() }
        } ?: curBare.find(s)?.let { m ->
            // just "usd" or "zloty to euros": one of it. A lone "l" or "$" is too easy to hit by accident.
            if (m.groupValues[1].length < 3) return emptyList()
            from = code(m.groupValues[1], r); amount = 1.0
            to = m.groupValues[2].ifEmpty { null }?.let { code(it, r) ?: return emptyList() }
        }
        val a = amount ?: return emptyList()
        val f = from ?: return emptyList()
        val stamp = r.label()
        // no target typed: where you are (the network's country), then euros, dollars, lempiras
        val targets = (if (to != null) listOf(to!!) else listOfNotNull(Rates.local(ctx), "EUR", "USD", "HNL"))
            .distinct().filter { it != f && r.has(it) }
        return targets.map { t ->
            val v = r.convert(a, f, t)
            val one = r.convert(1.0, f, t)
            val shown = "%,.2f".format(Locale.US, v)
            copyHit("FX", "${sign(t)} $shown", "${nice(a)} $f · 1 $f = ${nice(one)} $t · $stamp", "%.2f".format(Locale.US, v))
        }
    }

    fun hits(ctx: Context, q: String): List<Hit> = time(q) + money(ctx, q)
}

/**
 * Every currency per 1 USD, fetched at most every 6 hours and kept on the phone, so it works offline
 * with the last rates it saw (the row says how old they are).
 */
object Rates {
    class Snapshot(private val table: Map<String, Double>, val at: Long, val seed: Boolean) {
        fun has(code: String) = code == "USD" || table.containsKey(code)
        fun perUsd(code: String) = if (code == "USD") 1.0 else table[code] ?: Double.NaN
        fun convert(v: Double, from: String, to: String) = v / perUsd(from) * perUsd(to)
        fun label(): String {
            if (seed) return "ROUGH RATE · GO ONLINE ONCE"
            val d = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
            val days = (System.currentTimeMillis() - at) / 86_400_000L
            return (if (days >= 2) "OLD · " else "") + d.format(DateTimeFormatter.ofPattern("dd MMM HH:mm", Locale.US)).uppercase()
        }
    }

    // Only used before the first successful fetch: rough late-2026 rates per 1 USD.
    private val SEED_RATES = mapOf(
        "EUR" to 0.89, "HNL" to 27.0, "PLN" to 3.8, "GBP" to 0.76, "CHF" to 0.82, "CZK" to 22.5, "HUF" to 360.0,
        "SEK" to 10.0, "NOK" to 10.7, "DKK" to 6.65, "ISK" to 125.0, "RON" to 4.45, "BGN" to 1.74, "TRY" to 41.0,
        "JPY" to 150.0, "CNY" to 7.2, "KRW" to 1400.0, "THB" to 33.0, "MXN" to 18.5, "GTQ" to 7.7, "NIO" to 36.7,
        "CRC" to 505.0, "COP" to 4000.0, "BRL" to 5.4, "ARS" to 1400.0, "CAD" to 1.38, "AUD" to 1.52, "MAD" to 9.1,
    )

    val tick = mutableIntStateOf(0)
    @Volatile private var running = false

    fun get(ctx: Context): Snapshot {
        val p = ctx.getSharedPreferences("rates", Context.MODE_PRIVATE)
        val at = p.getLong("at", 0L)
        if (at == 0L) return Snapshot(SEED_RATES, 0L, seed = true)
        val all = HashMap(SEED_RATES)
        // older builds only kept these two
        p.getFloat("eur", 0f).toDouble().takeIf { it > 0 }?.let { all["EUR"] = it }
        p.getFloat("hnl", 0f).toDouble().takeIf { it > 0 }?.let { all["HNL"] = it }
        p.getString("all", null)?.let { js ->
            runCatching { JSONObject(js).let { o -> o.keys().forEach { k -> all[k] = o.getDouble(k) } } }
        }
        return Snapshot(all, at, seed = false)
    }

    /** The currency of the country the phone's network is in (works offline too), if it isn't obvious. */
    fun local(ctx: Context): String? = runCatching {
        val tm = ctx.getSystemService(android.telephony.TelephonyManager::class.java)
        val cc = tm.networkCountryIso.ifEmpty { tm.simCountryIso }.uppercase()
        java.util.Currency.getInstance(Locale("", cc)).currencyCode
    }.getOrNull()

    /** Background refresh; bumps [tick] when new rates arrive so open search results redraw. */
    fun refresh(ctx: Context) {
        val p = ctx.getSharedPreferences("rates", Context.MODE_PRIVATE)
        val fresh = System.currentTimeMillis() - p.getLong("at", 0L) < 6 * 3_600_000L
        if (running || (fresh && p.contains("all"))) return
        running = true
        val app = ctx.applicationContext
        Thread {
            try {
                val got = fetchErApi() ?: fetchFawaz()
                if (got != null && got.isNotEmpty()) {
                    val o = JSONObject(); got.forEach { (k, v) -> o.put(k, v) }
                    app.getSharedPreferences("rates", Context.MODE_PRIVATE).edit()
                        .putString("all", o.toString())
                        .putLong("at", System.currentTimeMillis()).apply()
                    tick.intValue++
                }
            } catch (_: Throwable) {
            } finally { running = false }
        }.apply { priority = Thread.MIN_PRIORITY; start() }
    }

    private fun get(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "SG-Launcher")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    // free, no key, ~160 currencies
    private fun fetchErApi(): Map<String, Double>? = try {
        val r = JSONObject(get("https://open.er-api.com/v6/latest/USD")).getJSONObject("rates")
        r.keys().asSequence().associateWith { r.getDouble(it) }
    } catch (_: Exception) { null }

    // backup source, served from a CDN (lowercase codes, crypto included: keep 3-letter ones)
    private fun fetchFawaz(): Map<String, Double>? = try {
        val r = JSONObject(get("https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.json")).getJSONObject("usd")
        r.keys().asSequence().filter { it.length == 3 }.associate { it.uppercase() to r.getDouble(it) }
    } catch (_: Exception) { null }
}
