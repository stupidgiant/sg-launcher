package app.stupidgiant.launcher

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.location.LocationManager
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

/**
 * A reference: one small note of its own in the vault's REF folder, linked from today's daily note.
 * One file per capture, so two devices never fight over the same one.
 */
object Refs {
    class Ref(val name: String, val at: LocalDateTime, val source: String) {
        var note = ""
        var text = ""
        var taken: String? = null
        var place: String? = null
        val images = mutableListOf<String>()
        var file: File? = null
        /** What we last wrote, to notice if the note was changed by someone else since. */
        var written = ""
        var addedNote = ""
    }

    /** All vault writes go through one thread, in order. */
    val io = Executors.newSingleThreadExecutor()

    private val NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd HHmmss")
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    fun new(source: String): Ref {
        val at = LocalDateTime.now()
        return Ref("REF ${at.format(NAME)}", at, source)
    }

    private fun dir(root: File, r: Ref) = File(root, "${Config.REF_DIR}/${r.at.year}/%02d".format(r.at.monthValue))

    private fun render(r: Ref) = buildString {
        append("---\ntags:\n  - ref\n")
        append("created: ${r.at.toLocalDate()}T${r.at.format(TIME)}\n")
        append("source: ${r.source}\n")
        r.taken?.let { append("taken: $it\n") }
        r.place?.let { append("location: \"$it\"\n") }
        append("---\n\n")
        if (r.note.isNotBlank()) append(r.note.trim() + "\n\n")
        if (r.text.isNotBlank()) append(r.text.trim() + "\n\n")
        r.images.forEach { append("![[$it]]\n") }
        r.place?.let { append("\n[map](https://maps.google.com/?q=${it.replace(" ", "")})\n") }
    }

    /** Writes (or rewrites) the note. The first write also links it from today's daily note. */
    fun save(c: Context, r: Ref): Boolean {
        val root = Vault.root(c) ?: return false
        val existing = r.file
        if (existing == null) {
            val d = dir(root, r).apply { mkdirs() }
            var f = File(d, "${r.name}.md")
            var n = 2
            while (f.exists()) f = File(d, "${r.name} ${n++}.md")
            r.written = render(r)
            f.writeText(r.written)
            r.file = f
            r.addedNote = r.note
            val daily = Vault.daily(root, r.at.toLocalDate(), create = true) ?: return true
            daily.writeText(linkUnderRef(daily.readText(), "- ${r.at.format(TIME)} [[${f.name.removeSuffix(".md")}]]"))
        } else if (existing.exists()) {
            val now = existing.readText()
            if (now == r.written) {
                r.written = render(r)
                existing.writeText(r.written)
                r.addedNote = r.note
            } else if (r.note.isNotBlank() && r.note != r.addedNote) {
                // edited elsewhere in the meantime: only add, never overwrite
                existing.appendText("\n${r.note.trim()}\n")
                r.addedNote = r.note
            }
        }
        Vault.bump()
        return true
    }

    /** A copy small enough to sync, inside the vault. The original stays where it is. */
    fun attach(c: Context, r: Ref, uri: Uri): Boolean {
        val root = Vault.root(c) ?: return false
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val long = maxOf(info.size.width, info.size.height)
            if (long > Config.REF_PX) {
                val k = Config.REF_PX.toFloat() / long
                d.setTargetSize((info.size.width * k).toInt().coerceAtLeast(1), (info.size.height * k).toInt().coerceAtLeast(1))
            }
        }
        val d = File(dir(root, r), "files").apply { mkdirs() }
        var n = r.images.size + 1
        var f = File(d, "${r.name} $n.jpg")
        while (f.exists()) f = File(d, "${r.name} ${++n}.jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        r.images.add(f.name)
        return true
    }

    /** When and where a shared photo was taken, if the file still says. */
    fun readExif(c: Context, r: Ref, uri: Uri) {
        runCatching {
            c.contentResolver.openInputStream(uri)?.use { s ->
                val e = ExifInterface(s)
                if (r.taken == null) r.taken = e.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?.takeIf { it.length >= 16 }
                    ?.let { it.substring(0, 10).replace(':', '-') + "T" + it.substring(11, 16) }
                val ll = FloatArray(2)
                if (r.place == null && e.getLatLong(ll) && (ll[0] != 0f || ll[1] != 0f)) r.place = coords(ll[0].toDouble(), ll[1].toDouble())
            }
        }
    }

    /**
     * Puts the link at the end of the daily note's own "#### REF" section (made at the bottom the first time),
     * so captures never land inside the To-do list, wherever that heading sits.
     */
    fun linkUnderRef(note: String, line: String): String = underHeading(note, "#### REF", line)

    /** Same, for any heading (the post-it saves under "#### Post-it"). */
    fun underHeading(note: String, heading: String, line: String): String {
        val lines = note.split("\n").toMutableList()
        if (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.size - 1)
        val head = lines.indexOfFirst { it.trim() == heading }
        if (head < 0) {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
            lines.add(heading)
            lines.add(line)
        } else {
            var end = head + 1
            while (end < lines.size && !lines[end].trimStart().startsWith("#")) end++
            // stay above any blank lines that separate it from the next heading
            var at = end
            while (at > head + 1 && lines[at - 1].isBlank()) at--
            lines.add(at, line)
        }
        return lines.joinToString("\n") + "\n"
    }

    fun coords(lat: Double, lon: Double) = String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon)
}

/** The capture sheet: opened from Today, or by sharing anything to SG. Saves first, asks for words after. */
class RefActivity : ComponentActivity() {
    private var ref by mutableStateOf<Refs.Ref?>(null)
    /** The photo the camera is writing into. State, so the sheet shows "waiting" instead of a blank screen. */
    private var shot by mutableStateOf<Uri?>(null)
    /** Left for the camera and not back yet: if Android never delivers its answer, we go and look ourselves. */
    private var away = false
    private var status by mutableStateOf("SAVING")
    private var where by mutableStateOf("")

    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> landed(ok) }

    /**
     * The camera is done. Some camera apps (Xiaomi's among them) answer "cancelled" or nothing at all
     * even after saving the photo, so the file itself decides: if it has bytes, it's a photo.
     */
    private fun landed(ok: Boolean) {
        val uri = shot ?: pending(this) ?: run { finish(); return }
        shot = null
        away = false
        pending(this, null)
        if (ok || hasBytes(uri)) capture("camera", listOf(uri), "")
        else {
            runCatching { contentResolver.delete(uri, null, null) }
            finish()
        }
    }

    private fun hasBytes(uri: Uri) = runCatching {
        contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize > 0 } ?: false
    }.getOrDefault(false)

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val u = LocalConfiguration.current.screenWidthDp.coerceAtMost(430) / 390f
            val d = LocalDensity.current
            CompositionLocalProvider(LocalU provides u, LocalDensity provides Density(d.density, 1f)) { Sheet() }
        }
        // the camera is still open and Android rebuilt us: wait for its answer
        (savedInstanceState?.getString("shot")?.let(Uri::parse) ?: pending(this).takeIf { savedInstanceState != null })?.let {
            shot = it; away = true; return
        }
        if (savedInstanceState != null) { finish(); return }
        when (intent.action) {
            ACTION_PHOTO -> openCamera()
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> shared()
            else -> capture("note", emptyList(), "")
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        shot?.let { outState.putString("shot", it.toString()) }
    }

    private fun openCamera() {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "REF_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/REF")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri == null) { fail("Couldn't make a file for the photo"); return }
        shot = uri
        pending(this, uri)
        try { camera.launch(uri); away = true } catch (_: Exception) {
            shot = null; pending(this, null)
            contentResolver.delete(uri, null, null); fail("No camera app found")
        }
    }

    override fun onResume() {
        super.onResume()
        // back from the camera: its answer normally arrives just before this. If it didn't, look at the file.
        if (away) window.decorView.postDelayed({ if (away && shot != null && !isFinishing) landed(false) }, 700)
    }

    @Suppress("DEPRECATION")
    private fun shared() {
        val uris = if (intent.action == Intent.ACTION_SEND_MULTIPLE) intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        else listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        if (uris.isEmpty() && text.isBlank()) fail("Nothing to save") else capture("shared", uris, text)
    }

    private fun capture(source: String, uris: List<Uri>, text: String) {
        val r = Refs.new(source)
        r.text = text
        ref = r
        val app = applicationContext
        Refs.io.execute {
            var missed = 0
            val ok = runCatching {
                uris.forEach { u ->
                    if (source == "shared") Refs.readExif(app, r, u)
                    if (!runCatching { Refs.attach(app, r, u) }.getOrDefault(false)) missed++
                }
                // a note with nothing in it yet is only written once there are words
                if (source == "note") Vault.root(app) != null else Refs.save(app, r)
            }.getOrDefault(false)
            runOnUiThread {
                status = when {
                    !ok -> "NOT SAVED · VAULT?"
                    missed > 0 -> "SAVED · $missed IMAGE(S) FAILED"
                    source == "note" -> "NEW NOTE"
                    else -> "SAVED"
                }
                // a shared item was made somewhere else, so where the phone is now says nothing about it
                if (ok && source != "shared") askLocation()
                else where = r.place ?: ""
            }
        }
    }

    private fun granted() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun askLocation() {
        if (granted()) locate()
        else locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    /** One fix from the phone itself (GPS works with no signal). The note is saved with or without it. */
    private fun locate() {
        val r = ref ?: return
        if (!granted()) { where = "NO LOCATION"; return }
        val lm = getSystemService(LocationManager::class.java)
        val provider = listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (provider == null) { where = "LOCATION OFF"; return }
        where = "FINDING PLACE"
        val app = applicationContext
        try {
            lm.getCurrentLocation(provider, CancellationSignal(), mainExecutor) { loc ->
                if (loc == null) where = "NO FIX"
                else {
                    val p = Refs.coords(loc.latitude, loc.longitude)
                    where = p
                    Refs.io.execute { r.place = p; if (r.file != null) runCatching { Refs.save(app, r) } }
                }
            }
        } catch (_: SecurityException) { where = "NO LOCATION" }
    }

    private var words = ""

    /** Keeps whatever was typed, however the sheet is left. */
    private fun keep() {
        val r = ref ?: return
        val w = words.trim()
        val app = applicationContext
        Refs.io.execute {
            if (w == r.note || (w.isEmpty() && r.file == null)) return@execute
            r.note = w
            if (!runCatching { Refs.save(app, r) }.getOrDefault(false)) {
                runOnUiThread { Toast.makeText(app, "REF note not saved: vault not found", Toast.LENGTH_LONG).show() }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        keep()
    }

    private fun fail(why: String) {
        Toast.makeText(this, why, Toast.LENGTH_LONG).show()
        finish()
    }

    @androidx.compose.runtime.Composable
    private fun Sheet() {
        Column(
            Modifier.fillMaxSize().background(C.Ink).systemBarsPadding().imePadding().padding(4.u()),
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (shot != null) Card("REF", B.Scan, "WAITING FOR CAMERA") {
                Btns {
                    Btn("CHECK PHOTO", B.Scan, solid = true) { landed(false) }
                    Btn("CANCEL", B.Scan) {
                        val u = shot; shot = null; away = false; pending(this@RefActivity, null)
                        u?.let { runCatching { contentResolver.delete(it, null, null) } }
                        finish()
                    }
                }
            }
            else if (ref != null) Card("REF", B.Scan, status) {
                if (where.isNotEmpty()) Para(where)
                LineField("what is it? #streetlamp #pole", "", autoFocus = true, keep = true, onChange = { words = it }) { finish() }
                Btns {
                    Btn("DONE", B.Scan, solid = true) { finish() }
                    Btn("ANOTHER PHOTO", B.Scan) {
                        keep(); words = ""
                        startActivity(Intent(this@RefActivity, RefActivity::class.java).setAction(ACTION_PHOTO))
                        finish()
                    }
                }
            }
        }
    }

    companion object {
        /** The photo in flight, kept outside the activity so it survives Android killing the whole app. */
        fun pending(c: Context): Uri? = c.getSharedPreferences("ref", Context.MODE_PRIVATE).getString("shot", null)?.let(Uri::parse)
        fun pending(c: Context, uri: Uri?) { c.getSharedPreferences("ref", Context.MODE_PRIVATE).edit().putString("shot", uri?.toString()).commit() }

        const val ACTION_PHOTO = "app.stupidgiant.launcher.REF_PHOTO"
        const val ACTION_NOTE = "app.stupidgiant.launcher.REF_NOTE"
    }
}
