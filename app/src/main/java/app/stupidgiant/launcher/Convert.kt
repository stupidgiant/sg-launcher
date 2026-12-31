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
 *   units     "40 oz" (pounds, grams), "5'11", "180 c to f", "2 tazas en ml", "oz to lb"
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

    fun hits(ctx: Context, q: String): List<Hit> {
        val u = units(q)
        val m = money(ctx, q)
        // "500 l" is lempiras before it's litres; "5 libras" is a weight before it's sterling
        return time(q) + if (Regex("""\d\s*l$""", RegexOption.IGNORE_CASE).containsMatchIn(q.trim())) m + u else u + m
    }

    // ---- weight, length, volume, temperature... --------------------------------------------

    /** [size] in the kind's base unit; [show]: what to turn it into when no target was typed. */
    private class U(val kind: String, val short: String, val long: String, val size: Double, val show: String, val words: List<String>)

    private fun u(kind: String, short: String, long: String, size: Double, show: String, words: String) = U(kind, short, long, size, show, words.split(","))

    private val UNITS = listOf(
        u("weight", "oz", "OUNCES", 28.349523125, "lb,g,kg", "oz,ounce,ounces,onza,onzas"),
        u("weight", "lb", "POUNDS", 453.59237, "kg,oz,g", "lb,lbs,pound,pounds,libra,libras,#"),
        u("weight", "g", "GRAMS", 1.0, "oz,lb,kg", "g,gr,grs,gram,grams,gramo,gramos"),
        u("weight", "kg", "KILOS", 1000.0, "lb,oz,g", "kg,kgs,kilo,kilos,kilogram,kilograms,kilogramo,kilogramos"),
        u("weight", "mg", "MILLIGRAMS", 0.001, "g,oz", "mg,milligram,milligrams,miligramo,miligramos"),
        u("weight", "t", "TONNES", 1_000_000.0, "kg,lb", "t,ton,tons,tonne,tonnes,tonelada,toneladas"),
        u("weight", "qq", "QUINTALES", 45_359.237, "lb,kg", "qq,quintal,quintales"),
        u("length", "mm", "MILLIMETRES", 0.001, "cm,in", "mm,milimetro,milimetros,milímetro,milímetros,millimeter,millimeters"),
        u("length", "cm", "CENTIMETRES", 0.01, "in,ft,m", "cm,cms,centimetro,centimetros,centímetro,centímetros,centimeter,centimeters"),
        u("length", "m", "METRES", 1.0, "ft,in,cm", "m,mt,mts,meter,meters,metre,metres,metro,metros"),
        u("length", "km", "KILOMETRES", 1000.0, "mi,m", "km,kms,kilometer,kilometers,kilometre,kilometres,kilometro,kilometros,kilómetro,kilómetros"),
        u("length", "in", "INCHES", 0.0254, "cm,ft,mm", "in,inch,inches,pulgada,pulgadas,pulg"),
        u("length", "ft", "FEET", 0.3048, "m,cm,in", "ft,foot,feet,pie,pies"),
        u("length", "yd", "YARDS", 0.9144, "m,ft", "yd,yds,yard,yards,yarda,yardas"),
        u("length", "mi", "MILES", 1609.344, "km", "mi,mile,miles,milla,millas"),
        u("volume", "ml", "MILLILITRES", 1.0, "fl oz,cup,L", "ml,mililitro,mililitros,cc"),
        u("volume", "L", "LITRES", 1000.0, "gal,fl oz,cup", "l,lt,lts,liter,liters,litre,litres,litro,litros"),
        u("volume", "fl oz", "FLUID OUNCES", 29.5735295625, "ml,cup", "fl oz,floz,oz,ounce,ounces,onza,onzas"),
        u("volume", "cup", "CUPS", 236.5882365, "ml,fl oz,tbsp", "cup,cups,taza,tazas"),
        u("volume", "tbsp", "TABLESPOONS", 14.78676478125, "ml,tsp", "tbsp,tablespoon,tablespoons,cucharada,cucharadas"),
        u("volume", "tsp", "TEASPOONS", 4.92892159375, "ml,tbsp", "tsp,teaspoon,teaspoons,cucharadita,cucharaditas"),
        u("volume", "pt", "PINTS", 473.176473, "ml,cup", "pt,pint,pints,pinta,pintas"),
        u("volume", "gal", "GALLONS", 3785.411784, "L,cup", "gal,gallon,gallons,galon,galones,galón"),
        u("area", "m²", "SQUARE METRES", 1.0, "ft²,vara²", "m2,m²,sqm"),
        u("area", "ft²", "SQUARE FEET", 0.09290304, "m²", "ft2,ft²,sqft"),
        u("area", "vara²", "SQUARE VARAS", 0.69722596, "m²", "v2,v²,vara2,varas2,vara²,varas²"),
        u("area", "ha", "HECTARES", 10_000.0, "acre,m²", "ha,hectare,hectares,hectarea,hectareas,hectárea,hectáreas"),
        u("area", "acre", "ACRES", 4046.8564224, "ha,m²", "acre,acres"),
        u("speed", "km/h", "KM/H", 1.0, "mph", "km/h,kmh,kph"),
        u("speed", "mph", "MPH", 1.609344, "km/h", "mph,mi/h"),
        u("data", "MB", "MEGABYTES", 1.0, "GB", "mb,megas,megabytes"),
        u("data", "GB", "GIGABYTES", 1000.0, "MB,TB", "gb,gigas,gigabytes"),
        u("data", "TB", "TERABYTES", 1_000_000.0, "GB", "tb,teras,terabytes"),
        u("temp", "°C", "CELSIUS", 0.0, "°F", "c,°c,celsius,centigrados,centígrados"),
        u("temp", "°F", "FAHRENHEIT", 0.0, "°C", "f,°f,fahrenheit"),
    )
    private const val UW = """([a-zñíóéá°²#/]+2?|fl\.?\s?oz)"""
    private const val UN = """(-?\d[\d.,]*)"""
    private const val UTO = """(?:\s*(?:\b(?:to|in|into|en|a)\b|->|=|>)\s*$UW)"""
    private val unitRx = Regex("""^$UN\s*$UW(?:\s*(?:and\s+|y\s+)?(\d[\d.,]*)\s*([a-zñ]+)??)?$UTO?$""", RegexOption.IGNORE_CASE)
    private val unitBare = Regex("""^$UW$UTO$""", RegexOption.IGNORE_CASE)

    private fun named(w: String): List<U> { val x = w.lowercase().replace(Regex("""^fl\.?\s?oz$"""), "fl oz"); return UNITS.filter { x in it.words } }

    /** "1.250" is one and a quarter here (that's how they're written in Honduras); "1,250" is a thousand. */
    private fun measure(s: String): Double? {
        val t = s.trim().trimEnd('.', ',')
        return (if (Regex("""-?\d{1,3}(,\d{3})+(\.\d+)?""").matches(t)) t.replace(",", "") else t.replace(',', '.')).toDoubleOrNull()
    }

    /** "2 LB 8 OZ", "5 FT 11 IN" */
    private fun split(big: Double, per: Int, a: String, b: String): String? {
        val whole = Math.floor(big + 1e-9)
        val rest = Math.round((big - whole) * per * 10) / 10.0
        return if (whole < 1 || rest < 0.1 || rest >= per) null else "${nice(whole)} $a ${nice(rest)} $b"
    }

    /** "40 oz to lb", "5 libras", "5'11", "6 lb 4 oz to kg", "oz to lb", "180 c". */
    fun units(query: String): List<Hit> {
        val q = query.trim().replace(Regex("""(\d)\s*(?:''|"|”)"""), "$1 in").replace(Regex("""(\d)\s*['’]"""), "$1 ft ").trim()
        val m = unitRx.find(q)
        val bare = if (m == null) unitBare.find(q) ?: return emptyList() else null
        val v = if (m != null) measure(m.groupValues[1]) ?: return emptyList() else 1.0
        val froms = named(m?.groupValues?.get(2) ?: bare!!.groupValues[1])
        val target = (m?.groupValues?.get(5) ?: bare!!.groupValues[2]).ifEmpty { null }
        val tos = target?.let { named(it) }
        val more = m?.groupValues?.get(3)?.ifEmpty { null }?.let { measure(it) ?: return emptyList() }
        val moreIn = m?.groupValues?.get(4)?.ifEmpty { null }
        val out = ArrayList<Hit>()
        for (f in froms) {
            var base = v * f.size
            var src = "${nice(v)} ${f.short}"
            if (more != null) {
                // "5 ft 11" can only mean inches, "6 lb 4" ounces
                val small = if (moreIn != null) named(moreIn).firstOrNull { it.kind == f.kind && it.size < f.size }
                else when (f.short) { "ft" -> named("in")[0]; "lb" -> named("oz")[0]; else -> null }
                if (small == null) continue
                base += more * small.size
                src += " ${nice(more)} ${small.short}"
            }
            val targets = if (tos != null) tos.filter { it.kind == f.kind && it !== f }
            // ounces are a weight first, but a drink in ounces is millilitres
            else if (f !== froms[0]) UNITS.filter { it.kind == f.kind && it.short == "ml" }
            else f.show.split(",").map { s -> UNITS.first { it.kind == f.kind && it.short == s } }
            for (t in targets) {
                val r = if (f.kind != "temp") base / t.size else if (t.short == "°F") v * 9 / 5 + 32 else (v - 32) * 5 / 9
                if (f.kind != "temp" && tos == null && (Math.abs(r) < 0.01 || Math.abs(r) >= 1e9)) continue
                val also = when (t.short) { "lb" -> split(r, 16, "LB", "OZ"); "ft" -> split(r, 12, "FT", "IN"); else -> null }
                val liquid = if (froms.size > 1 && f.kind == "volume") " (liquid)" else ""
                out += copyHit("UNIT", "${nice(r)} ${t.long}", listOfNotNull("$src$liquid", also?.let { "= $it" }, "tap to copy").joinToString("  ·  "), nice(r).replace(",", ""))
            }
        }
        return out
    }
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
