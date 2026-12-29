package app.stupidgiant.launcher

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.HandlerThread
import java.io.File
import java.time.LocalDate

/**
 * Notices when THE VAULT changed behind our back: a line written on the PC, a new work-stats file,
 * a render that just synced. Listens to the few folders that matter and, in case the phone keeps
 * quiet about them, compares a handful of file dates now and then. Only while the launcher is on
 * screen; it always looks once when you come back.
 */
object VaultWatch {
    private const val EVERY = 20_000L
    private var hand: Handler? = null
    private var ears: List<FileObserver> = emptyList()
    private var heard: LocalDate? = null
    @Volatile private var on = false
    @Volatile private var mark = ""
    private var app: Context? = null

    fun start(c: Context) {
        app = c.applicationContext
        on = true
        val h = hand ?: Handler(HandlerThread("vault-watch", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper).also { hand = it }
        h.removeCallbacksAndMessages(null)
        h.post(round)
    }

    fun stop() {
        on = false
        val h = hand ?: return
        h.removeCallbacksAndMessages(null)
        h.post { ears.forEach { it.stopWatching() }; ears = emptyList(); heard = null }
    }

    private val round = object : Runnable {
        override fun run() {
            if (!on) return
            runCatching { look() }
            hand?.postDelayed(this, EVERY)
        }
    }
    private val soon = Runnable { if (on) runCatching { look() } }

    private fun renders() = File(Environment.getExternalStorageDirectory(), Config.EVERYDAYS_PATH.trimEnd('/', '%'))

    private fun look() {
        val c = app ?: return
        val root = Vault.root(c) ?: return
        val today = LocalDate.now()
        if (heard != today) listen(root, today)
        val now = signature(root, today)
        if (now == mark) return
        val first = mark.isEmpty()
        mark = now
        freshRenders(c)
        // the screens read everything when they first open; after that, only when told
        if (!first) Vault.bump()
    }

    /** Dates and sizes of what the screens show. A week of notes, because BODY and the streaks look back. */
    internal fun signature(root: File, today: LocalDate): String {
        val f = (0L..7L).map { Vault.dailyFile(root, today.minusDays(it)) } +
            File(root, "99 - System/work-stats.json") + File(root, Vault.CONTENT) + renders() +
            (File(root, "Travel").listFiles()?.sorted() ?: emptyList())
        return f.joinToString("|") { "${it.lastModified()}.${if (it.isFile) it.length() else 0}" }
    }

    private fun listen(root: File, today: LocalDate) {
        ears.forEach { it.stopWatching() }
        heard = today
        val what = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.CREATE or FileObserver.DELETE
        ears = listOfNotNull(Vault.dailyFile(root, today).parentFile, File(root, "99 - System"), File(root, "Travel"), renders()).filter { it.isDirectory }.map { d ->
            object : FileObserver(d, what) {
                // a sync writes in bits: wait until it's been quiet for a moment
                override fun onEvent(event: Int, path: String?) { hand?.let { it.removeCallbacks(soon); it.postDelayed(soon, 700L) } }
            }.also { it.startWatching() }
        }
    }

    private val told = HashSet<String>()

    /** Renders that came in through the sync aren't in the phone's gallery index until somebody mentions them. */
    private fun freshRenders(c: Context) {
        val since = System.currentTimeMillis() - 14 * 86_400_000L
        val new = (renders().listFiles() ?: return).filter {
            it.isFile && it.lastModified() > since && it.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp") && it.path !in told
        }.take(40)
        if (new.isEmpty()) return
        told += new.map { it.path }
        var left = new.size
        MediaScannerConnection.scanFile(c, new.map { it.path }.toTypedArray(), null) { _, _ -> if (--left == 0) Vault.bump() }
    }
}
