package app.stupidgiant.launcher

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import java.io.File

/**
 * The idea bucket: type an idea, pick a platform, and a note appears in 07 - Content built from the
 * vault's own content template (99 - System/Templates), with Status: Idea so it shows up on Today.
 * No AI: the template is filled with what you typed and everything else stays yours to write.
 */
object IdeaBucket {
    /** Edit this list to change the platform chips. */
    val PLATFORMS = listOf("Instagram", "TikTok", "YouTube", "Reddit")

    private const val TEMPLATES = "99 - System/Templates"

    /** Used only when no content template is found in the vault. Same shape as the one in THE VAULT. */
    private const val FALLBACK = """---
Platform:
Status:
Type of Content:
Due Date:
cssclasses:
  - page-grid
  - pen-white
tags:
  - content
---
# Content Description




# Notes:


## Resource Needed

:- [ ] 08:00 - 10:00 task⏳



### Script
###### Possible Text Ideas:
###### Caption:
###### Song:
"""

    /** "title · what it is" gives a title and a description; with no dot the whole line is both. */
    fun split(raw: String): Pair<String, String> {
        val t = raw.trim()
        val i = t.indexOf(" · ")
        val title = (if (i > 0) t.substring(0, i) else t).trim().take(60)
        val desc = if (i > 0) t.substring(i + 3).trim() else t
        return title to desc
    }

    private fun templateText(root: File): String {
        val dir = File(root, TEMPLATES)
        val f = dir.listFiles { x -> x.isFile && x.name.endsWith(".md") && x.name.contains("content", ignoreCase = true) }
            ?.minByOrNull { it.name.length }
        return f?.takeIf { it.canRead() }?.readText() ?: FALLBACK
    }

    /** The template with the front matter and description filled in. Everything else is left as it was. */
    fun fill(template: String, platform: String, description: String): String {
        val lines = template.lines().toMutableList()
        var desc = false
        var wrote = false
        for (i in lines.indices) {
            val l = lines[i]
            when {
                l.startsWith("Platform:") -> lines[i] = "Platform: $platform".trimEnd()
                l.startsWith("Status:") -> lines[i] = "Status: Idea"
                l.trim() == "# Content Description" -> desc = true
                desc && !wrote && l.isBlank() -> { lines[i] = description; wrote = true; desc = false }
                desc && l.startsWith("#") -> { lines.add(i, description); wrote = true; desc = false; break }
            }
        }
        return lines.joinToString("\n")
    }

    private fun safe(s: String): String =
        s.replace(Regex("""[\\/:*?"<>|#^\[\]]"""), " ").replace(Regex("""\s+"""), " ").trim().ifEmpty { "Untitled idea" }

    /** Creates the note; returns its name, or null when THE VAULT can't be reached. */
    fun create(c: Context, raw: String, platform: String): String? {
        val root = Vault.root(c) ?: return null
        val (title, desc) = split(raw)
        if (title.isBlank()) return null
        val dir = File(root, Vault.CONTENT).apply { mkdirs() }
        val base = safe(title)
        var f = File(dir, "$base.md"); var n = 2
        while (f.exists()) { f = File(dir, "$base ($n).md"); n++ }
        f.writeText(fill(templateText(root), platform, desc))
        Vault.bump()
        return f.name.removeSuffix(".md")
    }
}

/** The IDEA card on Today. */
@Composable
fun IdeaCard() {
    val c = LocalContext.current
    var text by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("") }
    var reset by remember { mutableIntStateOf(0) }
    Card("IDEA", B.Content, "→ 07 - CONTENT") {
        key(reset) {
            LineField("idea · or  title · what it is", "", keep = true, onChange = { text = it }, onDone = { text = it })
        }
        Row(Modifier.padding(top = 2.u()), horizontalArrangement = Arrangement.spacedBy(4.u())) {
            IdeaBucket.PLATFORMS.forEach { p ->
                val on = platform == p
                Box(
                    Modifier.then(if (on) Modifier.background(ink()) else Modifier.border(2.u(), ink()))
                        .pointerInput(p, on) { detectTapGestures { platform = if (on) "" else p } }
                        .padding(horizontal = 6.u(), vertical = 3.u()),
                ) {
                    Txt(p.uppercase(), FMono, 9, if (on) (if (LocalNight.current) androidx.compose.ui.graphics.Color.Black else C.Lime) else C.Ink, 0.08f)
                }
            }
        }
        Btns {
            Btn("ADD IDEA", B.Content, solid = true) {
                val raw = text
                if (raw.isNotBlank()) {
                    val p = platform
                    Thread {
                        val name = try { IdeaBucket.create(c, raw, p) } catch (_: Exception) { null }
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            Toast.makeText(c, if (name != null) "Idea saved: $name" else "Vault not found: pick it in Settings", Toast.LENGTH_SHORT).show()
                        }
                    }.start()
                    text = ""; platform = ""; reset++
                }
            }
        }
    }
}
