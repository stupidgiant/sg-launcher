package app.stupidgiant.launcher

import android.content.Context
import android.os.Environment
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * THE VAULT on the phone (synced by Resilio). Plain .md files are the source of truth:
 * the launcher reads today's daily note, and every tap writes straight back into it.
 */
object Vault {
    const val DAILY = "01 - Daily Log"
    const val TEMPLATE = "99 - System/Templates/daily-template V2.md"
    const val CONTENT = "07 - Content"
    const val PARKED = "Parked.md"
    /** The day's to-do list lives under this heading, with an empty box under it ready to type in. */
    const val TODO = "#### To-do"
    const val BLANK = "- [ ] "

    /** Goes up after every write, so the screens re-read. */
    val tick = mutableIntStateOf(0)

    @Volatile private var cached: File? = null

    /** Finds the folder named THE VAULT (with an .obsidian inside) anywhere in the top 4 levels of storage. */
    fun root(c: Context): File? {
        cached?.let { if (File(it, ".obsidian").isDirectory) return it }
        val prefs = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
        prefs.getString("root", null)?.let { p ->
            val f = File(p)
            if (File(f, ".obsidian").isDirectory) { cached = f; return f }
        }
        if (!Environment.isExternalStorageManager()) return null
        val found = search(Environment.getExternalStorageDirectory(), 0) ?: return null
        prefs.edit().putString("root", found.absolutePath).apply()
        cached = found
        return found
    }

    private fun search(dir: File, depth: Int): File? {
        if (depth > 4) return null
        val kids = dir.listFiles() ?: return null
        kids.firstOrNull { it.isDirectory && it.name.equals(Config.VAULT_NAME, true) && File(it, ".obsidian").isDirectory }?.let { return it }
        for (k in kids) {
            if (!k.isDirectory || k.name.startsWith(".") || k.name == "Android") continue
            search(k, depth + 1)?.let { return it }
        }
        return null
    }

    fun forget(c: Context) {
        cached = null
        c.getSharedPreferences("vault", Context.MODE_PRIVATE).edit().remove("root").apply()
    }

    fun dailyFile(root: File, d: LocalDate): File =
        File(root, "$DAILY/${d.year}/%02d/%s.md".format(d.monthValue, d))

    /** Today's note, created from the daily template when it doesn't exist yet (same as Auto Daily Note does). */
    fun daily(root: File, d: LocalDate, create: Boolean): File? {
        val f = dailyFile(root, d)
        if (f.exists() || !create) return if (f.exists()) f else null
        f.parentFile?.mkdirs()
        val tpl = File(root, TEMPLATE).takeIf { it.exists() }?.readText()
            ?: "---\nlocation:\nplace:\ntags:\n  - daily/log\n---\n\n\n# Journal\n---\n{{date:dddd, MMMM Do, YYYY}}\n$TODO\n$BLANK\n"
        val dow = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val long = "$dow, ${d.month.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} ${ordinal(d.dayOfMonth)}, ${d.year}"
        val text = tpl
            .replace("{{date:dddd, MMMM Do, YYYY}}", long)
            .replace("{{date:dddd}}", dow)
            .replace("{{date}}", d.toString())
            .lines().filterNot { it.trim() == "- template" }.joinToString("\n")
        f.writeText(text)
        ensureTodo(f)
        return f
    }

    private fun isTask(l: String) = Regex("""^\s*- \[.] ?.*$""").matches(l)

    /**
     * Makes sure the note has the To-do heading. Notes made before it existed get it right under
     * the Journal date line (so tasks already sitting there end up under it), with an empty box
     * after the tasks so there's always somewhere to type. Returns the heading's line.
     */
    fun ensureTodo(f: File): Int {
        val lines = f.readText().removeSuffix("\n").split("\n").toMutableList()
        val have = lines.indexOfFirst { it.trim().equals(TODO, true) }
        if (have >= 0) return have
        val j = lines.indexOfFirst { it.trim() == "# Journal" }
        var at = lines.size
        if (j >= 0) {
            at = j + 1
            if (at < lines.size && lines[at].trim() == "---") at++
            // the long date line ("Friday, December 4th, 2026")
            if (at < lines.size && lines[at].isNotBlank() && !lines[at].startsWith("#") && !isTask(lines[at])) at++
        }
        lines.add(at, TODO)
        var end = at + 1
        while (end < lines.size && isTask(lines[end])) end++
        if ((at + 1 until end).none { lines[it].trim() == BLANK.trim() }) lines.add(end, BLANK)
        f.writeText(lines.joinToString("\n") + "\n")
        bump()
        return at
    }

    /** Adds a task at the end of the To-do list, above the empty box. */
    fun addTask(f: File, line: String) {
        val h = ensureTodo(f)
        val lines = f.readText().removeSuffix("\n").split("\n").toMutableList()
        var end = h + 1
        while (end < lines.size && isTask(lines[end])) end++
        val blank = (h + 1 until end).lastOrNull { lines[it].trim() == BLANK.trim() }
        lines.add(blank ?: end, line)
        f.writeText(lines.joinToString("\n") + "\n")
        bump()
    }

    private fun ordinal(n: Int) = n.toString() + when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }

    fun bump() { tick.intValue++ }
}

enum class Block(val label: String) { PERSONAL("PERSONAL"), CONTENT("CONTENT"), SCAN("SCANNING") }

data class Task(
    val file: File,
    val date: LocalDate,
    val line: Int,
    val raw: String,
    val text: String,
    val done: Boolean,
    val moved: Int,
    val block: Block,
) {
    val key get() = "${date}|${text}"
}

/** Reading and changing the - [ ] lines. Writes are line edits, so nothing else in the note is touched. */
object Tasks {
    private val TASK = Regex("""^(\s*)- \[([ xX])] (.*)$""")
    private val MOVED = Regex("""\s*\[moved:: (\d+)]""")
    private val DONE_DATE = Regex("""\s*✅ \d{4}-\d{2}-\d{2}""")

    private val SCAN_WORDS = listOf("scan", "photoscan", "photogrammetry", "ez go", "capture")
    private val CONTENT_WORDS = listOf("record", "clip", "post", "reel", "film", "upload", "everyday", "render", "video", "edit", "shoot", "content", "story", "youtube", "instagram")

    /** Tags win (#scan, #content, #personal); otherwise a guess from the words. */
    fun blockOf(text: String): Block {
        val t = text.lowercase()
        if ("#scan" in t) return Block.SCAN
        if ("#content" in t) return Block.CONTENT
        if ("#personal" in t || "#email" in t) return Block.PERSONAL
        if (SCAN_WORDS.any { Regex("""\b${Regex.escape(it)}""").containsMatchIn(t) }) return Block.SCAN
        if (CONTENT_WORDS.any { Regex("""\b${Regex.escape(it)}""").containsMatchIn(t) }) return Block.CONTENT
        return Block.PERSONAL
    }

    /** What to show: tags, the moved counter and the done date stripped off. */
    fun clean(text: String) = text.replace(MOVED, "").replace(DONE_DATE, "")
        .replace(Regex("""#(scan|content|personal|email)\b"""), "")
        .replace(Regex("""\[\[([^]|]+)(\|([^]]+))?]]""")) { it.groupValues[3].ifEmpty { it.groupValues[1] } }
        .trim()

    fun read(f: File, d: LocalDate): List<Task> {
        if (!f.exists()) return emptyList()
        return f.readLines().mapIndexedNotNull { i, l ->
            val m = TASK.matchEntire(l) ?: return@mapIndexedNotNull null
            val body = m.groupValues[3]
            if (body.isBlank()) return@mapIndexedNotNull null // the empty box under To-do
            Task(
                file = f, date = d, line = i, raw = l,
                text = body,
                done = m.groupValues[2] != " ",
                moved = MOVED.find(body)?.groupValues?.get(1)?.toInt() ?: 0,
                block = blockOf(body),
            )
        }
    }

    /** Today's tasks, plus anything left open in the last week's notes (carried). */
    fun load(root: File, today: LocalDate): Pair<List<Task>, List<Task>> {
        val now = Vault.daily(root, today, create = false)?.let { read(it, today) } ?: emptyList()
        val old = (1..7).flatMap { back ->
            val d = today.minusDays(back.toLong())
            Vault.daily(root, d, create = false)?.let { f -> read(f, d).filter { !it.done } } ?: emptyList()
        }
        return now to old
    }

    /** Re-finds the line by its text, in case the note changed since we read it (Resilio, the laptop). */
    private fun locate(lines: List<String>, t: Task): Int {
        if (t.line in lines.indices && lines[t.line] == t.raw) return t.line
        return lines.indexOf(t.raw)
    }

    private fun edit(f: File, change: (MutableList<String>) -> Boolean): Boolean {
        if (!f.exists()) return false
        val text = f.readText()
        // a note saved on the laptop can have Windows line ends; reading splits those off, so editing must too
        val eol = if ("\r\n" in text) "\r\n" else "\n"
        val nl = if (text.endsWith("\n")) eol else ""
        val lines = text.removeSuffix("\n").removeSuffix("\r").split(eol).toMutableList()
        if (!change(lines)) return false
        f.writeText(lines.joinToString(eol) + nl)
        Vault.bump()
        return true
    }

    private fun append(f: File, line: String) {
        val text = if (f.exists()) f.readText() else ""
        val sep = if (text.isEmpty() || text.endsWith("\n")) "" else "\n"
        f.writeText(text + sep + line + "\n")
        Vault.bump()
    }

    private fun withMoved(body: String, n: Int) = body.replace(MOVED, "").trimEnd() + " [moved:: $n]"

    fun toggle(t: Task, today: LocalDate) = edit(t.file) { l ->
        val i = locate(l, t); if (i < 0) return@edit false
        l[i] = if (t.done) l[i].replaceFirst("- [x]", "- [ ]").replaceFirst("- [X]", "- [ ]").replace(DONE_DATE, "")
        else l[i].replaceFirst("- [ ]", "- [x]").trimEnd() + " ✅ $today"
        true
    }

    /** Off this note and onto tomorrow's, one more on the moved counter. */
    fun later(root: File, t: Task, today: LocalDate): Boolean {
        val removed = edit(t.file) { l -> val i = locate(l, t); if (i < 0) false else { l.removeAt(i); true } }
        if (!removed) return false
        val tomorrow = Vault.daily(root, today.plusDays(1), create = true) ?: return false
        Vault.addTask(tomorrow, "- [ ] " + withMoved(t.text, t.moved + 1))
        return true
    }

    /** An open task from an earlier day comes into today's note (it waited, so it counts as moved). */
    fun pull(root: File, t: Task, today: LocalDate): Boolean {
        if (t.date == today) return true
        val removed = edit(t.file) { l -> val i = locate(l, t); if (i < 0) false else { l.removeAt(i); true } }
        if (!removed) return false
        val f = Vault.daily(root, today, create = true) ?: return false
        Vault.addTask(f, "- [ ] " + withMoved(t.text, t.moved + 1))
        return true
    }

    /** Parked: out of the dashboard, kept in Parked.md. */
    fun park(root: File, t: Task, today: LocalDate): Boolean {
        val removed = edit(t.file) { l -> val i = locate(l, t); if (i < 0) false else { l.removeAt(i); true } }
        if (!removed) return false
        append(File(root, Vault.PARKED), "- [ ] ${t.text.replace(MOVED, "").trim()} (parked $today)")
        return true
    }

    /** Dropped: stays in the note as cancelled, the Tasks plugin way. */
    fun drop(t: Task) = edit(t.file) { l ->
        val i = locate(l, t); if (i < 0) return@edit false
        l[i] = l[i].replaceFirst("- [ ]", "- [-]"); true
    }

    /** Shrink: replaces the task with a smaller first step and resets the counter. */
    fun shrink(t: Task, smaller: String) = edit(t.file) { l ->
        val i = locate(l, t); if (i < 0 || smaller.isBlank()) return@edit false
        val indent = l[i].takeWhile { it == ' ' || it == '\t' }
        l[i] = "$indent- [ ] ${smaller.trim()}"; true
    }

    /** New words for a task; keeps its checkbox, indent and moved counter. */
    fun rename(t: Task, words: String) = edit(t.file) { l ->
        val i = locate(l, t); if (i < 0 || words.isBlank()) return@edit false
        val line = l[i]
        val indent = line.takeWhile { it == ' ' || it == '\t' }
        val box = Regex("^\\s*- \\[.\\]").find(line)?.value?.trim() ?: "- [ ]"
        val moved = MOVED.find(line)?.value?.let { " $it" } ?: ""
        val done = DONE_DATE.find(line)?.value?.let { " ${it.trim()}" } ?: ""
        l[i] = "$indent$box ${words.trim()}$moved$done"; true
    }

    /** Gone for good: the line is removed from the note. */
    fun delete(t: Task) = edit(t.file) { l ->
        val i = locate(l, t); if (i < 0) false else { l.removeAt(i); true }
    }

    fun add(root: File, today: LocalDate, text: String) {
        val f = Vault.daily(root, today, create = true) ?: return
        Vault.addTask(f, "- [ ] ${text.trim()}")
    }
}

/** The morning sort, remembered on the phone: which of today's tasks you already said yes to. */
object Triage {
    private fun prefs(c: Context) = c.getSharedPreferences("triage", Context.MODE_PRIVATE)
    fun accepted(c: Context, d: LocalDate): Set<String> = prefs(c).getStringSet(d.toString(), emptySet()) ?: emptySet()
    fun accept(c: Context, d: LocalDate, text: String) {
        val p = prefs(c)
        val s = (p.getStringSet(d.toString(), emptySet()) ?: emptySet()) + text
        p.edit().clear().putStringSet(d.toString(), s).apply() // only today's set is kept
        Vault.bump()
    }
}

/** The habits already in the daily template's frontmatter. */
object Habits {
    data class H(val key: String, val label: String, val count: Boolean = false, val goal: Int = 1)
    val LIST = listOf(
        H("WaterIntake", "WATER", count = true, goal = 8),
        H("brushAM", "TEETH AM"), H("brushPM", "TEETH PM"),
        H("skinAM", "SKIN AM"), H("skinPM", "SKIN PM"),
    )

    fun read(f: File?): Map<String, String> {
        if (f == null || !f.exists()) return emptyMap()
        val lines = f.readLines()
        if (lines.firstOrNull()?.trim() != "---") return emptyMap()
        val end = lines.drop(1).indexOfFirst { it.trim() == "---" }
        if (end < 0) return emptyMap()
        return lines.subList(1, end + 1).mapNotNull { l ->
            val k = l.substringBefore(":", "")
            if (k.isEmpty() || l.startsWith(" ")) null else k.trim() to l.substringAfter(":").trim().trim('"')
        }.toMap()
    }

    fun set(f: File, key: String, value: String) {
        val lines = f.readLines().toMutableList()
        if (lines.firstOrNull()?.trim() != "---") return
        val end = lines.drop(1).indexOfFirst { it.trim() == "---" } + 1
        if (end <= 0) return
        val i = (1 until end).firstOrNull { lines[it].substringBefore(":").trim() == key }
        val l = if (value.isEmpty()) "$key:" else "$key: $value"
        if (i != null) lines[i] = l else lines.add(end, l)
        f.writeText(lines.joinToString("\n") + "\n")
        Vault.bump()
    }

    fun done(h: H, v: String?): Boolean =
        if (h.count) (v?.toIntOrNull() ?: 0) >= h.goal else v.equals("true", true)
}

/** Content ideas: top-level notes in 07 - Content whose Status is Idea or Draft. */
object Ideas {
    data class Idea(val file: File, val name: String, val status: String)

    fun load(root: File): List<Idea> {
        val dir = File(root, Vault.CONTENT)
        return (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.endsWith(".md") && it.name != "Untitled.md" }
            .mapNotNull { f ->
                val s = Habits.read(f)["Status"] ?: ""
                if (s.equals("Idea", true) || s.equals("Draft", true)) Idea(f, f.name.removeSuffix(".md"), s.uppercase()) else null
            }
            .sortedByDescending { it.file.lastModified() }
    }

    fun park(i: Idea) = Habits.set(i.file, "Status", "Parked")

    /** Posted: Status Published plus the day it went out. */
    fun posted(i: Idea, d: LocalDate) { Habits.set(i.file, "Status", "Published"); Habits.set(i.file, "Posted", d.toString()) }

    /** The content note a task links to ([[Name]]), if it is in 07 - Content. */
    fun linked(root: File, text: String): Idea? {
        val name = Regex("""\[\[([^]|]+)""").find(text)?.groupValues?.get(1) ?: return null
        val f = File(File(root, Vault.CONTENT), "$name.md")
        return if (f.exists()) Idea(f, name, Habits.read(f)["Status"] ?: "") else null
    }

    /** How many went out this week (Posted dates), for the block header. */
    fun postedSince(root: File, from: LocalDate): Int =
        (File(root, Vault.CONTENT).listFiles() ?: emptyArray()).count { f ->
            f.isFile && f.name.endsWith(".md") &&
                (Habits.read(f)["Posted"]?.let { runCatching { !LocalDate.parse(it).isBefore(from) }.getOrDefault(false) } ?: false)
        }

    private fun prefs(c: Context) = c.getSharedPreferences("ideas", Context.MODE_PRIVATE)
    fun snoozed(c: Context, d: LocalDate): Set<String> = prefs(c).getStringSet(d.toString(), emptySet()) ?: emptySet()
    fun snooze(c: Context, d: LocalDate, name: String) {
        val s = snoozed(c, d) + name
        prefs(c).edit().clear().putStringSet(d.toString(), s).apply()
        Vault.bump()
    }
}

val DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE dd.MM", Locale.ENGLISH)

/** Open tasks in today's note, for the home tile. -1 when the vault isn't reachable. */
@androidx.compose.runtime.Composable
fun rememberTodoCount(): androidx.compose.runtime.State<Int> {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val now by rememberNow()
    val tick = Vault.tick.intValue
    return androidx.compose.runtime.produceState(-1, tick, now.toLocalDate()) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val root = Vault.root(ctx) ?: return@withContext -1
                val (t, o) = Tasks.load(root, now.toLocalDate())
                t.count { !it.done } + o.size
            } catch (_: Exception) { -1 }
        }
    }
}
