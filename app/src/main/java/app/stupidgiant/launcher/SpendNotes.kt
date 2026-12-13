package app.stupidgiant.launcher

import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * SPEND in THE VAULT: one note per month at Spending/2026-12.md, a table you can read and edit in
 * Obsidian (date, time, what, euros, expense or ride, and "· card" when it came from a BAC email), with the month's totals in the frontmatter.
 * The last column is the entry's id, so a fix made on the phone lands on the right row.
 */
object SpendNotes {
    const val FOLDER = "Spending"
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun file(root: File, m: YearMonth) = File(root, "$FOLDER/$m.md")

    fun all(root: File): List<Expense> =
        File(root, FOLDER).listFiles { f -> f.isFile && f.name.matches(Regex("""\d{4}-\d{2}\.md""")) }
            .orEmpty().flatMap { f -> runCatching { parse(f.readText()) }.getOrDefault(emptyList()) }

    fun upsert(root: File, e: Expense) {
        // an edit can't move months (the date stays), but clear it from anywhere else just in case
        all(root).firstOrNull { it.id == e.id && YearMonth.from(it.date) != YearMonth.from(e.date) }?.let { delete(root, it) }
        val m = YearMonth.from(e.date)
        val f = file(root, m)
        val rows = (if (f.isFile) parse(f.readText()) else emptyList()).filter { it.id != e.id } + e
        write(f, m, rows)
    }

    fun delete(root: File, e: Expense) {
        val m = YearMonth.from(e.date)
        val f = file(root, m)
        if (!f.isFile) return
        write(f, m, parse(f.readText()).filter { it.id != e.id })
    }

    private fun write(f: File, m: YearMonth, rows: List<Expense>) {
        f.parentFile?.mkdirs()
        f.writeText(render(m, rows))
        Vault.tick.intValue++
    }

    /** The note for a month. Pure, so it's tested. */
    fun render(m: YearMonth, rows: List<Expense>): String {
        val sorted = rows.sortedWith(compareBy<Expense> { it.date }.thenBy { it.id })
        val total = sorted.sumOf { it.amount }
        val rides = sorted.filter { it.ride }.sumOf { it.amount }
        val name = m.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + m.year
        return buildString {
            append("---\ntags:\n  - spending\nmonth: $m\ntotal: ${money(total)}\nrides: ${money(rides)}\n---\n\n")
            append("# Spending · $name\n\n")
            append("**€${money(total)}** spent · rides €${money(rides)} · ${sorted.size} entries\n\n")
            append("| Date | Time | What | € | Type | id |\n| --- | --- | --- | ---: | --- | --- |\n")
            sorted.forEach { e ->
                val what = e.label.replace("|", "/").replace("\n", " ")
                append("| ${e.date} | ${e.time?.format(HM) ?: ""} | $what | ${money(e.amount)} | ${if (e.ride) "ride" else "expense"}${if (e.card) " · card" else ""} | ${e.id.removePrefix("bill/")} |\n")
            }
        }
    }

    fun parse(note: String): List<Expense> = note.lines().mapNotNull { line ->
        val cells = line.trim().trim('|').split("|").map { it.trim() }
        if (cells.size < 6) return@mapNotNull null
        val date = runCatching { LocalDate.parse(cells[0]) }.getOrNull() ?: return@mapNotNull null
        val amount = cents(cells[3].removePrefix("€").replace(" ", "")) ?: return@mapNotNull null
        val id = cells[5].ifEmpty { "${date}-${cells[2].hashCode()}" }
        val type = cells[4].lowercase()
        Expense("bill/$id", date, "ride" in type, cells[2], amount, card = "card" in type)
    }
}
