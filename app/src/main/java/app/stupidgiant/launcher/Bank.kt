package app.stupidgiant.launcher

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * BAC Honduras sends one email per card movement ("BAC Credomatic Informa"). A small Google Apps
 * Script in the Gmail account that gets them (tools/bac-feed.gs) hands those emails out as JSON;
 * this reads them, keeps the approved ones and puts them in SPEND (THE VAULT's Spending notes),
 * in euros, marked as card. Declined ones are skipped. Each email is only ever added once, so
 * removing an entry on the phone keeps it removed.
 */
object Bank {
    /** One movement, read off an email. [at] is when it happened. */
    data class Txn(
        val card: String,
        val merchant: String,
        val amount: Double,
        val currency: String,
        val at: Instant,
        val kind: String,
        val status: String,
    ) {
        val approved get() = status.lowercase(Locale.ROOT).startsWith("aprobad")
    }

    /** The time printed in the emails is Honduras time. */
    val HN: ZoneId = ZoneId.of("America/Tegucigalpa")
    private val STAMP = DateTimeFormatter.ofPattern("yyyy/MM/dd-HH:mm:ss")
    private val CARD = Regex("""\b(MASTERCARD|VISA|AMEX|AMERICAN EXPRESS)\s+(\d{4})\b""")
    private val MONEY = Regex("""^([A-Z]{3}|L\.?|\$|US\$|€)\s*([\d.,]+)$""")
    private val TIME = Regex("""\d{4}/\d{2}/\d{2}-\d{2}:\d{2}:\d{2}""")

    val revision = mutableIntStateOf(0)
    private val busy = AtomicBoolean(false)
    private const val EVERY_MS = 10 * 60_000L
    private const val SEEN_MAX = 800

    // ---- reading one email (pure, so it's tested) ------------------------------------------

    /** "24.22" "46" "1,250.00" "1.250,00" → 24.22 / 46.0 / 1250.0 / 1250.0 */
    fun number(s: String): Double? {
        val t = s.trim()
        val lastDot = t.lastIndexOf('.'); val lastComma = t.lastIndexOf(',')
        val clean = when {
            lastDot >= 0 && lastComma >= 0 ->
                if (lastDot > lastComma) t.replace(",", "") else t.replace(".", "").replace(',', '.')
            lastComma >= 0 -> if (t.length - lastComma - 1 == 3) t.replace(",", "") else t.replace(',', '.')
            else -> t
        }
        return clean.toDoubleOrNull()
    }

    private fun currency(sign: String) = when (sign.trimEnd('.')) {
        "L" -> "HNL"
        "$", "US$" -> "USD"
        "€" -> "EUR"
        else -> sign
    }

    /** The plain-text body of a BAC notification → the movement, or null if it isn't one. */
    fun parse(body: String): Txn? {
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        fun after(label: String, n: Int = 1): String? {
            val i = lines.indexOfFirst { it.equals(label, ignoreCase = true) }
            return if (i < 0) null else lines.getOrNull(i + n)
        }
        val card = CARD.find(body)?.let { m ->
            val brand = if (m.groupValues[1].startsWith("AM")) "AMEX" else m.groupValues[1]
            "$brand ${m.groupValues[2]}"
        } ?: if (body.contains("Débito", ignoreCase = true) || body.contains("Debito", ignoreCase = true)) "DEBIT" else "CARD"

        // "Comercio / Monto" are headers; the merchant then the amount follow them
        val mi = lines.indexOfFirst { it.equals("Monto", ignoreCase = true) }
        if (mi < 0) return null
        val merchant = lines.getOrNull(mi + 1) ?: return null
        val money = lines.drop(mi + 2).take(3).firstNotNullOfOrNull { MONEY.find(it) } ?: return null
        val amount = number(money.groupValues[2]) ?: return null

        val stamp = lines.firstNotNullOfOrNull { TIME.find(it)?.value } ?: return null
        val at = runCatching { LocalDateTime.parse(stamp, STAMP).atZone(HN).toInstant() }.getOrNull() ?: return null

        // "Tipo de compra / Estado" are headers; the kind then the status follow
        val si = lines.indexOfFirst { it.equals("Estado", ignoreCase = true) }
        val kind = if (si >= 0) lines.getOrNull(si + 1).orEmpty() else ""
        val status = if (si >= 0) lines.getOrNull(si + 2).orEmpty() else ""
        return Txn(card, merchant, amount, currency(money.groupValues[1]), at, kind, status)
    }

    /** Uber and friends land as rides, with a short name. */
    fun ride(merchant: String): String? {
        val m = merchant.uppercase(Locale.ROOT)
        return when {
            "UBER" in m && "EATS" !in m -> "Uber"
            "CABIFY" in m -> "Cabify"
            "BOLT" in m && "FOOD" !in m -> "Bolt"
            "FREENOW" in m || "FREE NOW" in m -> "FreeNow"
            else -> null
        }
    }

    /** A stable id for an email: the moment it happened, plus a few ms from the email id so two in one second don't clash. */
    fun idFor(emailId: String, at: Instant) = "bill/${at.toEpochMilli() + Math.floorMod(emailId.hashCode(), 1000)}"

    // ---- settings -------------------------------------------------------------------------

    fun url(c: Context) = get(c, "bacUrl")
    fun configured(c: Context) = url(c).startsWith("https://")

    /** Google's test link: only works in the browser of whoever wrote the script. */
    fun isTest(u: String) = u.trim().let { it.startsWith("https://script.google.com/") && it.substringBefore('?').trimEnd('/').endsWith("/dev") }

    /**
     * The link to use, from what was copied and the one saved before. Google's own "Copy" gives the
     * /exec link without the key, so then the key of the saved link carries over.
     */
    fun link(copied: String, saved: String): String? {
        val t = copied.trim()
        if (!t.startsWith("https://script.google.com/") || isTest(t) || t.any { it.isWhitespace() }) return null
        if ("key=" in t) return t
        val key = Regex("[?&]key=([^&]+)").find(saved)?.groupValues?.get(1) ?: return null
        return t.substringBefore('?').trimEnd('/') + "?key=" + key
    }

    /** What a web page instead of the emails means. */
    private fun page(html: String) = when {
        "accounts.google.com" in html || "ServiceLogin" in html -> "access must be: anyone"
        "doGet" in html -> "deploy the script again"
        else -> "wrong page · copy the /exec link"
    }

    /** Saves the web-app link (from the clipboard). Returns false if it isn't one. */
    fun setUrl(c: Context, u: String): Boolean {
        val t = link(u, url(c)) ?: return false
        save(c, "bacUrl", t)
        save(c, "bacLast", "")
        save(c, "bacErr", "")
        return true
    }

    fun status(c: Context): String {
        if (!configured(c)) return "NOT SET · COPY THE SCRIPT LINK, THEN TAP"
        if (isTest(url(c))) return "TEST LINK · COPY THE ONE ENDING IN /EXEC, TAP"
        val err = get(c, "bacErr")
        val last = get(c, "bacLast").toLongOrNull()
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm")) }
        val n = get(c, "bacAdded")
        return when {
            err.isNotEmpty() -> "ERROR · ${err.uppercase().take(40)}"
            last == null -> "WAITING FOR THE FIRST SYNC"
            else -> "SYNCED $last" + if (n.isNotEmpty() && n != "0") " · +$n" else ""
        }
    }

    private fun seen(c: Context): MutableList<String> = get(c, "bacSeen").split(',').filter { it.isNotEmpty() }.toMutableList()

    // ---- syncing --------------------------------------------------------------------------

    /** Fetches new emails at most every 10 minutes (or now with [force]). Does nothing offline or unset. */
    fun sync(c: Context, force: Boolean = false, done: ((Int?) -> Unit)? = null) {
        val app = c.applicationContext
        if (!configured(app)) { done?.invoke(null); return }
        val last = get(app, "bacTry").toLongOrNull() ?: 0L
        if (!force && System.currentTimeMillis() - last < EVERY_MS) { done?.invoke(null); return }
        if (!busy.compareAndSet(false, true)) { done?.invoke(null); return }
        save(app, "bacTry", System.currentTimeMillis().toString())
        Thread {
            var added: Int? = null
            try {
                // from 3 days before the last good sync (late emails), or from the 1st of the month the first time
                val ok = get(app, "bacLast").toLongOrNull()
                val since = ok?.minus(3 * 86_400_000L)
                    ?: LocalDate.now().withDayOfMonth(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                val u = url(app) + "&since=" + URLEncoder.encode(since.toString(), "UTF-8")
                val conn = URL(u).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000; conn.readTimeout = 30_000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", "SG-Launcher")
                val code = conn.responseCode
                if (code >= 400) throw IllegalStateException(if (code == 401 || code == 403) "access must be: anyone" else "google says $code · copy the /exec link")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                if (body.trimStart().startsWith("<")) throw IllegalStateException(page(body))
                val o = JSONObject(body)
                if (o.has("error")) throw IllegalStateException(o.getString("error"))
                added = take(app, o.getJSONArray("items"))
                save(app, "bacLast", System.currentTimeMillis().toString())
                save(app, "bacAdded", added.toString())
                save(app, "bacErr", "")
            } catch (e: Exception) {
                save(app, "bacErr", (e.message ?: e.javaClass.simpleName).replace(Regex("\\s+"), " "))
            } finally {
                busy.set(false)
                revision.intValue++
                android.os.Handler(android.os.Looper.getMainLooper()).post { done?.invoke(added) }
            }
        }.start()
    }

    /** Adds every email not seen before. Returns how many became entries. */
    private fun take(c: Context, items: org.json.JSONArray): Int {
        val seen = seen(c)
        var n = 0
        for (i in 0 until items.length()) {
            val it = items.getJSONObject(i)
            val id = it.optString("id")
            if (id.isEmpty() || id in seen) continue
            val t = parse(it.optString("body"))
            if (t != null && t.approved && Ledger.putCard(c, t, idFor(id, t.at))) n++
            // a body that couldn't be read is retried next time; everything else is done with
            if (t != null) seen += id
        }
        save(c, "bacSeen", seen.takeLast(SEEN_MAX).joinToString(","))
        return n
    }

    /** What lands in SPEND: euros in cents, and the label (with the original amount if it wasn't euros). */
    fun toEntry(c: Context, t: Txn): Pair<String, Long>? {
        val eur = if (t.currency == "EUR") t.amount else Rates.get(c).convert(t.amount, t.currency, "EUR")
        if (eur.isNaN() || eur <= 0) return null
        val name = ride(t.merchant) ?: t.merchant.replace(Regex("\\s+"), " ").take(40)
        val label = if (t.currency == "EUR") name else "$name · ${"%.2f".format(Locale.US, t.amount)} ${t.currency}"
        return label to Math.round(eur * 100)
    }
}
