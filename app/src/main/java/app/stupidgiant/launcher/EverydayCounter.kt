package app.stupidgiant.launcher

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Docs
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.*

internal fun renderDate(name: String): LocalDate? =
    runCatching {
            Regex("""^(\d{4})[-_.](\d{2})[-_.](\d{2})(?!\d)""").find(name)?.let {
                val (y, m, d) = it.destructured
                return@runCatching LocalDate.of(y.toInt(), m.toInt(), d.toInt())
            }
            Regex("""^(\d{2})\.(\d{2})\.(\d{4}|\d{2})(?!\d)""").find(name)?.let {
                val (m, d, y) = it.destructured
                LocalDate.of(y.toInt() + if (y.length == 2) 2000 else 0, m.toInt(), d.toInt())
            }
        }
        .getOrNull()

object EverydayCounter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var last = 0L
    var status by mutableStateOf("")
        private set

    private var revision by mutableIntStateOf(0)

    fun read(c: Context): String {
        revision
        val day =
            if (get(c, "tree").isEmpty()) LocalDate.now()
            else
                get(c, "render").takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
                    ?: return "—"
        return (ChronoUnit.DAYS.between(Config.EVERYDAY_START, day) + 1).toString() +
            if (status.startsWith("CHECK")) "*" else ""
    }

    fun choose(c: Context, uri: Uri?) {
        val old = get(c, "tree")
        if (old != uri?.toString().orEmpty()) {
            personal(c).edit().putString("tree", uri?.toString()).remove("render").apply()
            if (old.isNotEmpty())
                runCatching {
                    c.contentResolver.releasePersistableUriPermission(
                        Uri.parse(old),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
        }
        job?.cancel()
        status = ""
        revision++
        refresh(c, true)
    }

    fun refresh(context: Context, force: Boolean = false) {
        val c = context.applicationContext
        val tree = get(c, "tree")
        if (
            tree.isBlank() ||
                (!force && (job?.isActive == true || System.currentTimeMillis() - last < 300000))
        )
            return
        job?.cancel()
        job =
            scope.launch {
                status = "READING FOLDER"
                last = System.currentTimeMillis()
                try {
                    val date = withContext(Dispatchers.IO) { latest(c, Uri.parse(tree)) }
                    save(c, "render", date?.toString().orEmpty())
                    status = date?.let { "LATEST / $it" } ?: "NO DATED IMAGES"
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    status = "CHECK FOLDER / * CACHED"
                }
                revision++
            }
    }

    private suspend fun latest(c: Context, uri: Uri): LocalDate? {
        val queue = ArrayDeque<String>()
        queue.add(Docs.getTreeDocumentId(uri))
        val seen = HashSet<String>()
        val today = LocalDate.now()
        var best: LocalDate? = null
        val cols =
            arrayOf(
                Docs.Document.COLUMN_DOCUMENT_ID,
                Docs.Document.COLUMN_DISPLAY_NAME,
                Docs.Document.COLUMN_MIME_TYPE,
            )
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val id = queue.removeFirst()
            if (!seen.add(id)) continue
            check(seen.size <= 5000)
            val children = Docs.buildChildDocumentsUriUsingTree(uri, id)
            checkNotNull(c.contentResolver.query(children, cols, null, null, null)).use { rows ->
                check(
                    !rows.extras.getBoolean(Docs.EXTRA_LOADING) &&
                        !rows.extras.containsKey(Docs.EXTRA_ERROR)
                )
                while (rows.moveToNext()) {
                    val mime = rows.getString(2).orEmpty()
                    if (mime == Docs.Document.MIME_TYPE_DIR) queue.add(rows.getString(0))
                    if (!mime.startsWith("image/")) continue
                    val date = renderDate(rows.getString(1).orEmpty()) ?: continue
                    if (
                        date >= Config.EVERYDAY_START &&
                            date <= today &&
                            (best == null || date.isAfter(best))
                    )
                        best = date
                }
            }
        }
        return best
    }
}

@Composable
fun FolderControls(c: Context) {
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) {
                try {
                    c.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    EverydayCounter.choose(c, uri)
                } catch (_: SecurityException) {
                    android.widget.Toast.makeText(c, "Choose a synced local folder", 1).show()
                }
            }
        }
    Strip("EVERYDAYS / PICK FOLDER", C.Cyan) { picker.launch(null) }
    Txt("ONEDRIVE OR LOCAL SYNC · MM.DD.YY / YYYY-MM-DD", FMono, 10, C.Paper)
    Txt(
        "DAY ${EverydayCounter.read(c)}   ${EverydayCounter.status.ifEmpty { "CALENDAR" }}",
        FMono,
        11,
        C.Paper,
    )
    if (get(c, "tree").isNotEmpty()) {
        Strip("REFRESH FOLDER") { EverydayCounter.refresh(c, true) }
        Strip("USE CALENDAR INSTEAD") { EverydayCounter.choose(c, null) }
    }
}
