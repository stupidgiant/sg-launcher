package app.stupidgiant.launcher

import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.media.ExifInterface
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.coroutines.resume

/**
 * PAPERS: passport, ID, and the numbers on them, behind the fingerprint (or the phone PIN).
 *
 * Everything is encrypted with an AES key that lives in the phone's secure hardware (Android Keystore)
 * and only works for 30 seconds after you unlock with fingerprint or PIN. The files sit in the launcher's
 * private folder (no other app, no gallery, no backup, not in file search). Nothing leaves the phone.
 * While it's open: no screenshots, blank in recents, and it locks when you leave or after 3 minutes.
 */
object IdVault {
    private const val ALIAS = "sg_papers_v1"
    private const val WINDOW_S = 30

    /** An image (file != null) or a line of info (value != null). */
    class Entry(val id: String, val label: String, val value: String? = null, val file: String? = null)

    val entries = mutableStateListOf<Entry>()
    val thumbs = mutableStateMapOf<String, ImageBitmap>()
    val images = HashMap<String, ByteArray>() // decrypted jpegs, only while open
    var open by mutableStateOf(false)
    /** set while the camera / picker is up, so leaving the app for it doesn't lock */
    var away = false

    private val WORDS = listOf("passport", "pasaporte", "papers", "papeles", "documents", "documentos", "identidad",
        "cedula", "cédula", "license", "licencia", "visa", "residencia")

    fun matches(low: String): Boolean {
        val s = low.trim()
        if (s in setOf("id", "ids", "dni", "nie", "dpi", "rnp")) return true
        return WORDS.any { (s.length >= 3 && it.startsWith(s)) || s.startsWith(it) }
    }

    fun secure(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java).isDeviceSecure

    private fun dir(ctx: Context) = File(ctx.filesDir, "papers").apply { mkdirs() }

    // ---- crypto -------------------------------------------------------------------------

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(WINDOW_S, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                // adding a new fingerprint shouldn't wipe your papers
                .setInvalidatedByBiometricEnrollment(false)
                .build()
        )
        return kg.generateKey()
    }

    private fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return c.iv + c.doFinal(plain) // 12-byte IV first
    }

    private fun unseal(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12))
        return c.doFinal(blob, 12, blob.size - 12)
    }

    // ---- auth ---------------------------------------------------------------------------

    suspend fun prompt(ctx: Context): Boolean = suspendCancellableCoroutine { cont ->
        val signal = CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() }
        try {
            BiometricPrompt.Builder(ctx)
                .setTitle("PAPERS")
                .setSubtitle("Passport and ID")
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL)
                .build()
                .authenticate(signal, ctx.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(true) }
                    override fun onAuthenticationError(code: Int, msg: CharSequence) { if (cont.isActive) cont.resume(false) }
                })
        } catch (_: Exception) { if (cont.isActive) cont.resume(false) }
    }

    class KeyGone : Exception()

    /** Runs [work] off the main thread; if the 30 s window has passed, asks for the fingerprint once and retries. */
    suspend fun <T> guarded(ctx: Context, work: () -> T): T? {
        repeat(2) { attempt ->
            try {
                return withContext(Dispatchers.IO) { work() }
            } catch (e: UserNotAuthenticatedException) {
                if (attempt == 1 || !prompt(ctx)) return null
            } catch (e: KeyPermanentlyInvalidatedException) {
                throw KeyGone()
            }
        }
        return null
    }

    // ---- storage ------------------------------------------------------------------------

    private class Loaded(val list: List<Entry>, val imgs: Map<String, ByteArray>, val th: Map<String, ImageBitmap>)

    private fun readAll(ctx: Context): Loaded {
        val idx = File(dir(ctx), "index.sg")
        if (!idx.exists()) { key(); return Loaded(emptyList(), emptyMap(), emptyMap()) }
        val arr = JSONArray(String(unseal(idx.readBytes())))
        val list = ArrayList<Entry>()
        val imgs = HashMap<String, ByteArray>()
        val th = HashMap<String, ImageBitmap>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val e = Entry(o.getString("id"), o.getString("label"), o.optString("value").ifEmpty { null }, o.optString("file").ifEmpty { null })
            list += e
            if (e.file != null) {
                val f = File(dir(ctx), e.file)
                if (f.exists()) {
                    val b = unseal(f.readBytes())
                    imgs[e.id] = b
                    thumb(b)?.let { th[e.id] = it }
                }
            }
        }
        return Loaded(list, imgs, th)
    }

    private fun writeIndex(ctx: Context, list: List<Entry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().put("id", e.id).put("label", e.label).apply {
                e.value?.let { put("value", it) }; e.file?.let { put("file", it) }
            })
        }
        val tmp = File(dir(ctx), "index.tmp")
        tmp.writeBytes(seal(arr.toString().toByteArray()))
        tmp.renameTo(File(dir(ctx), "index.sg"))
    }

    private fun thumb(jpeg: ByteArray): ImageBitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 360) s *= 2
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
    } catch (_: Exception) { null }

    /** Opens the papers: fingerprint first, always. */
    suspend fun unlock(ctx: Context): String? {
        if (!secure(ctx)) return "SET A SCREEN LOCK FIRST"
        if (!prompt(ctx)) return null
        return try {
            val l = guarded(ctx) { readAll(ctx) } ?: return null
            entries.clear(); entries.addAll(l.list)
            images.clear(); images.putAll(l.imgs)
            thumbs.clear(); thumbs.putAll(l.th)
            open = true
            null
        } catch (_: KeyGone) {
            "KEY GONE · THE SCREEN LOCK WAS REMOVED"
        } catch (e: Exception) {
            "COULDN'T OPEN · ${e.javaClass.simpleName.uppercase()}"
        }
    }

    fun lock() {
        open = false
        entries.clear(); thumbs.clear(); images.clear()
    }

    suspend fun addText(ctx: Context, label: String, value: String): Boolean {
        val e = Entry(newId(), label.trim().ifEmpty { "INFO" }, value = value.trim())
        val list = entries.toList() + e
        return try { guarded(ctx) { writeIndex(ctx, list) } != null && run { entries.add(e); true } } catch (_: KeyGone) { false }
    }

    suspend fun addImage(ctx: Context, label: String, jpeg: ByteArray): Boolean {
        val e = Entry(newId(), label.trim().ifEmpty { "IMAGE" }, file = newId() + ".sg")
        val list = entries.toList() + e
        val ok = try {
            guarded(ctx) {
                File(dir(ctx), e.file!!).writeBytes(seal(jpeg))
                writeIndex(ctx, list)
            } != null
        } catch (_: KeyGone) { false }
        if (ok) { entries.add(e); images[e.id] = jpeg; withContext(Dispatchers.Default) { thumb(jpeg) }?.let { thumbs[e.id] = it } }
        return ok
    }

    suspend fun delete(ctx: Context, e: Entry): Boolean {
        val list = entries.filter { it.id != e.id }
        val ok = try { guarded(ctx) { writeIndex(ctx, list) } != null } catch (_: KeyGone) { false }
        if (ok) {
            e.file?.let { File(dir(ctx), it).delete() }
            entries.removeAll { it.id == e.id }; images.remove(e.id); thumbs.remove(e.id)
        }
        return ok
    }

    /** After the key is lost (screen lock removed) nothing can be read back: start over. */
    fun wipe(ctx: Context) {
        dir(ctx).listFiles()?.forEach { it.delete() }
        try { KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS) } catch (_: Exception) {}
        lock()
    }

    private fun newId() = java.util.UUID.randomUUID().toString().take(12)

    /**
     * Photo → upright, at most 2400 px, re-saved as JPEG. Re-saving also drops the EXIF data
     * (GPS, camera, date), so the copy in here carries nothing but the picture.
     */
    fun prepare(ctx: Context, uri: Uri): ByteArray? = try {
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 2400) s *= 2
        var b = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        val rot = try {
            when (cr.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) }) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) { 0f }
        if (b != null) {
            val big = maxOf(b.width, b.height)
            if (big > 2400 || rot != 0f) {
                val k = minOf(1f, 2400f / big)
                val m = Matrix().apply { postScale(k, k); postRotate(rot) }
                b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
            }
            ByteArrayOutputStream().use { out -> b.compress(Bitmap.CompressFormat.JPEG, 92, out); out.toByteArray() }
        } else null
    } catch (_: Exception) { null }

    /** Copies quietly: marked sensitive (no clipboard preview) and cleared again after 45 s. */
    fun copy(ctx: Context, text: String) {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        val clip = ClipData.newPlainText("papers", text)
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        cm.setPrimaryClip(clip)
        Toast.makeText(ctx, "Copied · clears in 45 s", Toast.LENGTH_SHORT).show()
        Handler(Looper.getMainLooper()).postDelayed({
            try { if (cm.primaryClip?.getItemAt(0)?.text?.toString() == text) cm.clearPrimaryClip() } catch (_: Exception) {}
        }, 45_000)
    }
}

private val QUICK = listOf("PASSPORT", "ID", "NIE", "LICENSE", "VISA")

@Composable
fun IdsScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? Activity
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    val open = IdVault.open
    var err by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // adding: null = list; "text" = a line of info; "image" = naming a photo
    var form by remember { mutableStateOf<String?>(null) }
    var label by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<ByteArray?>(null) }
    var armed by remember { mutableStateOf<String?>(null) }
    var viewing by remember { mutableStateOf<IdVault.Entry?>(null) }

    fun unlock() {
        if (busy) return
        busy = true
        scope.launch { err = IdVault.unlock(ctx); busy = false }
    }

    // no screenshots, blank in recents; lock when you leave
    DisposableEffect(Unit) {
        act?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && !IdVault.away) { IdVault.lock(); viewing = null; form = null } }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            IdVault.lock()
        }
    }
    LaunchedEffect(Unit) { if (!IdVault.open) unlock() }
    LaunchedEffect(open) { if (open) { delay(3 * 60_000L); IdVault.lock(); viewing = null } }

    // camera: shoots into the launcher's cache (never the gallery), read once, then deleted
    val camFile = remember { File(ctx.cacheDir, "papers_cam.jpg") }
    val camUri = remember { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", camFile) }
    fun took(uri: Uri?, cleanup: Boolean) {
        IdVault.away = false
        if (uri == null) { if (cleanup) camFile.delete(); return }
        scope.launch {
            val b = withContext(Dispatchers.IO) { IdVault.prepare(ctx, uri) }
            if (cleanup) camFile.delete()
            if (b == null) { Toast.makeText(ctx, "Couldn't read that image", Toast.LENGTH_SHORT).show(); return@launch }
            if (!IdVault.open) { Toast.makeText(ctx, "Locked meanwhile. Unlock and add it again.", Toast.LENGTH_SHORT).show(); return@launch }
            pending = b; label = ""; form = "image"
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> took(if (ok) camUri else null, cleanup = true) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> took(uri, cleanup = false) }

    BackHandler(enabled = viewing != null || form != null || armed != null) {
        when {
            viewing != null -> viewing = null
            form != null -> { form = null; pending = null }
            else -> armed = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 100, C.Red, onLongClick = {
            if (err?.startsWith("KEY GONE") == true) { IdVault.wipe(ctx); err = null; Toast.makeText(ctx, "Wiped. Add your papers again.", Toast.LENGTH_SHORT).show() }
        }) {
            Abs(l = 8, t = 2) { DecodeTxt("PAPERS", FAnton, 80, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ 身分証 ]", FPixel, 13, C.Ink) }
            Abs(r = 10, t = 30) { Txt("PASSPORT · ID · NUMBERS", FMono, 8, C.Ink, 0.1f) }
            Abs(l = 10, b = 6) {
                Txt(
                    when {
                        err != null -> err!! + if (err!!.startsWith("KEY GONE")) " · HOLD = WIPE" else ""
                        open -> "OPEN · ${IdVault.entries.size} ITEMS · LOCKS IN 3 MIN · NO SCREENSHOTS"
                        else -> "LOCKED · ENCRYPTED ON THIS PHONE ONLY"
                    },
                    FMono, 8, C.Ink, 0.1f,
                )
            }
        }

        if (!open) {
            val secure = remember { IdVault.secure(ctx) }
            Tile(6, 144, 378, 400, C.Ink, border = 2, borderColor = C.Red, onClick = {
                if (secure) unlock() else try { ctx.startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            }) {
                Abs(l = 12, t = 10) { Txt(if (busy) "…" else "LOCKED", FAnton, 96, C.Red, 0f, 1.1f) }
                Abs(l = 14, t = 140) { Txt(if (secure) "TAP · FINGERPRINT OR PIN" else "NO SCREEN LOCK ON THIS PHONE", FArchivo, 18, C.Paper, 0.02f) }
                Abs(l = 14, t = 168) { Txt(if (secure) "WORKS OFFLINE · NOTHING LEAVES THE PHONE" else "TAP TO SET ONE, PAPERS NEED IT", FMono, 8, C.Grey, 0.1f) }
                Abs(r = 12, b = 10) { Stripes(60, 120, C.Ink, C.Red, 6) }
            }
        } else if (form != null) {
            val img = form == "image"
            Tile(6, 144, 378, if (img) 236 else 300, C.Paper) {
                Abs(l = 12, t = 8) { Txt(if (img) "NAME THIS IMAGE" else "NEW LINE OF INFO", FMono, 9, C.Dim, 0.1f) }
                Field(12, 26, 354, label, { label = it.uppercase() }, "LABEL · PASSPORT NO.")
                // quick labels
                Row(Modifier.offset(12.u(), 80.u())) {
                    QUICK.forEach { w ->
                        Box(Modifier.padding(end = 6.u()).background(C.Ink).pointerInput(w) { detectTapGestures { label = if (img) w else "$w NO." } }) {
                            Box(Modifier.padding(horizontal = 7.u(), vertical = 4.u())) { Txt(w, FMono, 9, C.Paper, 0.08f) }
                        }
                    }
                }
                if (!img) Field(12, 116, 354, value, { value = it }, "VALUE · NUMBER, DATE, ANYTHING")
                val by = if (img) 130 else 194
                Box(Modifier.offset(12.u(), by.u()).size(170.u(), 56.u()).background(C.Lime).pointerInput(label, value, pending) {
                    detectTapGestures {
                        if (busy) return@detectTapGestures
                        if (!img && value.isBlank()) return@detectTapGestures
                        busy = true
                        scope.launch {
                            val ok = if (img) pending?.let { IdVault.addImage(ctx, label, it) } ?: false else IdVault.addText(ctx, label, value)
                            busy = false
                            if (ok) { form = null; pending = null; label = ""; value = "" }
                            else Toast.makeText(ctx, "Not saved", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Abs(l = 12, t = 4) { Txt(if (busy) "…" else "SAVE", FAnton, 38, Color.Black, 0f, 1.1f) } }
                Box(Modifier.offset(190.u(), by.u()).size(176.u(), 56.u()).background(C.Ink).pointerInput(Unit) {
                    detectTapGestures { form = null; pending = null }
                }) { Abs(l = 12, t = 4) { Txt("CANCEL", FAnton, 38, C.Paper, 0f, 1.1f) } }
            }
        } else {
            Tile(6, 144, 378, 556, C.Paper) {
                if (IdVault.entries.isEmpty()) {
                    Abs(l = 14, t = 14) { Txt("NOTHING HERE YET", FAnton, 40, C.Ink, 0f, 1.1f) }
                    Abs(l = 14, t = 70) { Txt("+ PHOTO  shoot your passport / ID", FMono, 9, C.Dim, 0.06f) }
                    Abs(l = 14, t = 86) { Txt("+ IMAGE  pick one you already have", FMono, 9, C.Dim, 0.06f) }
                    Abs(l = 14, t = 102) { Txt("+ INFO   numbers, expiry dates, anything", FMono, 9, C.Dim, 0.06f) }
                }
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 8.u())) {
                    items(IdVault.entries, key = { it.id }) { e ->
                        val isArmed = armed == e.id
                        val img = e.file != null
                        Box(
                            Modifier.fillMaxWidth().height((if (img) 96 else 60).u())
                                .background(if (isArmed) C.Red else Color.Transparent)
                                .pointerInput(e.id, isArmed) {
                                    detectTapGestures(
                                        onTap = {
                                            when {
                                                isArmed -> scope.launch { if (!IdVault.delete(ctx, e)) Toast.makeText(ctx, "Not deleted", Toast.LENGTH_SHORT).show(); armed = null }
                                                armed != null -> armed = null
                                                img -> viewing = e
                                                else -> IdVault.copy(ctx, e.value ?: "")
                                            }
                                        },
                                        onLongPress = { armed = e.id },
                                    )
                                },
                        ) {
                            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                if (img) {
                                    Box(Modifier.size(120.u(), 80.u()).background(C.Ink)) {
                                        IdVault.thumbs[e.id]?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                                    }
                                    Box(Modifier.width(12.u()))
                                }
                                Box(Modifier.weight(1f).height((if (img) 80 else 52).u())) {
                                    Abs(l = 0, t = 2) { Txt(e.label.take(24), if (img) FAnton else FMono, if (img) 26 else 9, if (img) C.Ink else C.Dim, if (img) 0f else 0.1f, 1.1f) }
                                    if (!img) Abs(l = 0, t = 18) { Txt((e.value ?: "").take(28), FArchivo, 20, C.Ink, 0.02f) }
                                    Abs(l = 0, b = 2) {
                                        Txt(if (isArmed) "TAP AGAIN = DELETE · ELSEWHERE = KEEP" else if (img) "TAP = FULL SCREEN · HOLD = DELETE" else "TAP = COPY · HOLD = DELETE", FMono, 7, C.Dim, 0.08f)
                                    }
                                }
                            }
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
                        }
                    }
                }
            }
            Tile(6, 704, 122, 56, C.Lime, onClick = {
                IdVault.away = true
                try { camera.launch(camUri) } catch (_: Exception) { IdVault.away = false; Toast.makeText(ctx, "No camera app", Toast.LENGTH_SHORT).show() }
            }) { Abs(l = 10, t = 6) { Txt("+ PHOTO", FAnton, 30, C.Ink, 0f, 1.1f) } }
            Tile(132, 704, 122, 56, C.Cyan, onClick = {
                IdVault.away = true
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) { Abs(l = 10, t = 6) { Txt("+ IMAGE", FAnton, 30, C.Ink, 0f, 1.1f) } }
            Tile(258, 704, 126, 56, C.Orange, onClick = { label = ""; value = ""; form = "text" }) {
                Abs(l = 10, t = 6) { Txt("+ INFO", FAnton, 30, C.Ink, 0f, 1.1f) }
            }
        }

        if (form == null) {
            Tile(6, 764, 186, 58, C.Paper, onClick = { go(Screen.Home) }) {
                Abs(l = 12, t = 14) { Txt("◀  HOME", FArchivo, 20, C.Ink, 0.04f) }
            }
            Tile(196, 764, 188, 58, C.Ink, border = 2, borderColor = C.Red, onClick = { if (open) { IdVault.lock(); viewing = null } else unlock() }) {
                Abs(l = 12, t = 4) { Txt(if (open) "LOCK" else "UNLOCK", FAnton, 38, C.Red, 0f, 1.1f) }
            }
        }

        viewing?.let { e -> Viewer(e) { viewing = null } }
    }
}

@Composable
private fun Field(x: Int, y: Int, w: Int, v: String, set: (String) -> Unit, hint: String) {
    Box(Modifier.offset(x.u(), y.u()).size(w.u(), 46.u()).background(Color.White)) {
        BasicTextField(
            value = v,
            onValueChange = set,
            singleLine = true,
            textStyle = TextStyle(fontFamily = FArchivo, fontSize = (19 * LocalU.current).sp, color = C.Ink),
            cursorBrush = SolidColor(C.Ink),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 11.u()),
            decorationBox = { inner -> Box { if (v.isEmpty()) Txt(hint, FArchivo, 15, C.Grey, 0.03f); inner() } },
        )
    }
}

/** Full screen, pinch to zoom, double-tap to reset. Brightness up so it reads well at a counter. */
@Composable
private fun Viewer(e: IdVault.Entry, close: () -> Unit) {
    val ctx = LocalContext.current
    val act = ctx as? Activity
    val bmp by androidx.compose.runtime.produceState<ImageBitmap?>(null, e.id) {
        value = withContext(Dispatchers.Default) {
            IdVault.images[e.id]?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
        }
    }
    DisposableEffect(Unit) {
        val w = act?.window
        val before = w?.attributes?.screenBrightness
        w?.let { val lp = it.attributes; lp.screenBrightness = 1f; it.attributes = lp }
        onDispose { w?.let { val lp = it.attributes; lp.screenBrightness = before ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE; it.attributes = lp } }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    off = if (scale == 1f) Offset.Zero else off + pan
                }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = 1f; off = Offset.Zero }) },
    ) {
        bmp?.let {
            Image(it, e.label, Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = off.x; translationY = off.y }, contentScale = ContentScale.Fit)
        }
        Box(Modifier.align(Alignment.TopStart).padding(top = 40.u(), start = 6.u()).background(C.Red)) {
            Box(Modifier.padding(horizontal = 10.u(), vertical = 2.u())) { Txt(e.label.take(22), FAnton, 26, C.Ink, 0f, 1.1f) }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(top = 40.u(), end = 6.u()).size(56.u()).background(C.Paper).pointerInput(Unit) { detectTapGestures { close() } }) {
            Box(Modifier.align(Alignment.Center)) { Txt("✕", FArchivo, 26, C.Ink) }
        }
        Box(Modifier.align(Alignment.BottomStart).padding(bottom = 30.u(), start = 10.u())) {
            Txt("PINCH = ZOOM · DOUBLE-TAP = RESET · BACK = CLOSE", FMono, 8, C.Grey, 0.1f)
        }
    }
}
