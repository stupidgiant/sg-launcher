package app.stupidgiant.launcher

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Photo of a receipt → the total, the shop and the currency, read on the phone (no upload),
 * added to SPEND in euros. The photo is deleted straight after.
 */
object Receipt {
    /** One line of text the reader found, with where it sits on the photo. */
    data class Line(val text: String, val top: Int, val bottom: Int, val left: Int)
    data class Found(val amount: Double, val currency: String?, val shop: String)

    // words printed next to the amount you actually paid, in the languages of where Jorge goes
    private val TOTAL = Regex(
        """\b(total|totale|totaal|gesamt|summe|suma|razem|do zap[łl]aty|importe|a pagar|pagar|amount due|balance due|to pay|""" +
            """kokku|summa|yhteens[äa]|celkem|[öo]sszesen|totalt|i alt|итого|toplam)\b""",
        RegexOption.IGNORE_CASE,
    )
    // lines that look like a total but aren't the one you paid
    private val NOT_TOTAL = Regex("""\b(sub ?total|subtotal|podsuma|netto|net|iva|vat|ptu|tax|mwst|rabat|discount|change|cambio|reszta|vuelto)\b""", RegexOption.IGNORE_CASE)
    private val AMOUNT = Regex("""(?<![\d.,])(\d{1,3}(?:[ .,]\d{3})*|\d+)[.,](\d{2})(?!\d|[.,]\d)""")
    private val CURRENCY = listOf(
        "PLN" to Regex("""\bpln\b|zł|\bzl\b""", RegexOption.IGNORE_CASE),
        "EUR" to Regex("""€|\beur\b|\beuro""", RegexOption.IGNORE_CASE),
        "GBP" to Regex("""£|\bgbp\b"""),
        "CZK" to Regex("""\bczk\b|kč""", RegexOption.IGNORE_CASE),
        "HUF" to Regex("""\bhuf\b|\bft\b""", RegexOption.IGNORE_CASE),
        "CHF" to Regex("""\bchf\b""", RegexOption.IGNORE_CASE),
        "SEK" to Regex("""\bsek\b""", RegexOption.IGNORE_CASE),
        "NOK" to Regex("""\bnok\b""", RegexOption.IGNORE_CASE),
        "DKK" to Regex("""\bdkk\b""", RegexOption.IGNORE_CASE),
        "HNL" to Regex("""\bhnl\b|\blps\b""", RegexOption.IGNORE_CASE),
        "USD" to Regex("""\busd\b|us\$""", RegexOption.IGNORE_CASE),
    )

    fun amounts(t: String): List<Double> = AMOUNT.findAll(t).mapNotNull { m ->
        (m.groupValues[1].replace(Regex("[ .,]"), "") + "." + m.groupValues[2]).toDoubleOrNull()
    }.toList()

    /** Reads the paid total off the lines. Pure, so it's tested without a camera. */
    fun parse(lines: List<Line>): Found? {
        if (lines.isEmpty()) return null
        val all = lines.joinToString("\n") { it.text }
        val currency = CURRENCY.firstOrNull { it.second.containsMatchIn(all) }?.first
        val shop = lines.sortedBy { it.top }.map { it.text.trim() }
            .firstOrNull { l -> l.count { it.isLetter() } >= 3 && l.count { it.isDigit() } <= 2 }
            ?.lowercase()?.split(' ')?.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }?.take(24)
            ?: "Receipt"

        // a "TOTAL" line: the amount on it, or on whatever sits on the same row (receipts print it in a right column)
        val totals = lines.filter { TOTAL.containsMatchIn(it.text) && !NOT_TOTAL.containsMatchIn(it.text) }
        val fromTotals = totals.flatMap { t ->
            val mid = (t.top + t.bottom) / 2
            val h = (t.bottom - t.top).coerceAtLeast(8)
            val row = lines.filter { o -> abs((o.top + o.bottom) / 2 - mid) <= h * 0.7 }
            row.flatMap { amounts(it.text) }
        }.filter { it > 0 }
        // the last total printed is usually the one paid ("SUMA PLN" after the tax block)
        val picked = fromTotals.maxOrNull() ?: amounts(all).filter { it in 0.01..100_000.0 }.maxOrNull() ?: return null
        return Found(picked, currency, shop)
    }

    /** Runs the on-phone text reader over the photo, then deletes it whatever happens. */
    suspend fun read(c: Context, photo: File): Found? = try {
        val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(c, Uri.fromFile(photo)) }
        val text = suspendCancellableCoroutine { cont ->
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(image)
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resume(null) }
        }
        text?.textBlocks?.flatMap { b -> b.lines }?.mapNotNull { l ->
            val r = l.boundingBox ?: return@mapNotNull null
            Line(l.text, r.top, r.bottom, r.left)
        }?.let { parse(it) }
    } catch (_: Exception) {
        null
    } finally {
        photo.delete()
    }

    /** Turns what was read into a SPEND entry in euros. Returns the new entry. */
    fun add(c: Context, f: Found): Expense? {
        val cur = f.currency ?: Rates.local(c) ?: "EUR"
        val r = Rates.get(c)
        val eur = if (cur == "EUR") f.amount else r.convert(f.amount, cur, "EUR")
        if (eur.isNaN() || eur <= 0) return null
        val cents = Math.round(eur * 100)
        val label = if (cur == "EUR") f.shop else "${f.shop} · ${"%.2f".format(java.util.Locale.US, f.amount)} $cur"
        val id = Ledger.put(c, false, label, cents)
        return Ledger.entries(c).firstOrNull { it.id == id }
    }

    fun photoFile(c: Context): File = File(c.cacheDir, "receipt-${System.currentTimeMillis()}.jpg")
}
