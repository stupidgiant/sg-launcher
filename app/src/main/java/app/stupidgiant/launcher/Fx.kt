package app.stupidgiant.launcher

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** One hold trick: plays 0 -> 1, does the thing, then resets. */
class Fx(private val a: Animatable<Float, AnimationVector1D>, private val scope: CoroutineScope) {
    val v: Float get() = a.value
    fun play(ms: Int = 800, before: suspend () -> Unit = {}, then: suspend () -> Unit) {
        scope.launch {
            before()
            a.snapTo(0f)
            a.animateTo(1f, tween(ms, easing = LinearOutSlowInEasing))
            then()
            delay(450)
            a.snapTo(0f)
        }
    }
}

@Composable
fun rememberFx(): Fx {
    val a = remember { Animatable(0f) }
    val s = rememberCoroutineScope()
    return remember { Fx(a, s) }
}

private fun ease(t: Float) = 1f - (1f - t.coerceIn(0f, 1f)).let { it * it * it }
private fun seg(k: Float, from: Float, to: Float) = ((k - from) / (to - from)).coerceIn(0f, 1f)

@Composable
private fun BoxScope.Layer(k: Float, draw: DrawScope.(Float) -> Unit) {
    if (k <= 0f) return
    Canvas(Modifier.matchParentSize()) { draw(k) }
}

// ---------------------------------------------------------------- the effects

/** EXStar: a laser line sweeps down and leaves a point cloud behind. */
@Composable fun BoxScope.ScanFx(k: Float) = Layer(k) { t ->
    val w = size.width; val h = size.height; val y = h * t; val px = size.minDimension / 100f
    for (i in 1..5) drawLine(C.Lime.copy(alpha = 0.12f), Offset(w * i / 6f, 0f), Offset(w * i / 6f, y), px * 0.6f)
    val r = Random(7)
    repeat(220) {
        val x = r.nextFloat() * w; val yy = r.nextFloat() * h
        if (yy < y) drawCircle(C.Lime.copy(alpha = 0.35f + 0.6f * r.nextFloat()), px * (0.8f + r.nextFloat() * 1.2f), Offset(x, yy))
    }
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, C.Lime.copy(alpha = 0.35f)), y - px * 14, y), Offset(0f, y - px * 14), GSize(w, px * 14))
    drawLine(C.Lime, Offset(0f, y), Offset(w, y), px * 1.6f)
}

/** Obsidian: a graph of notes draws itself, node by node. */
@Composable fun BoxScope.GraphFx(k: Float) = Layer(k) { t ->
    val r = Random(31); val w = size.width; val h = size.height; val px = size.minDimension / 100f
    drawRect(C.Ink.copy(alpha = 0.55f * seg(t, 0f, 0.2f)))
    val n = 11
    val pts = List(n) { Offset(w * (0.12f + 0.76f * r.nextFloat()), h * (0.12f + 0.76f * r.nextFloat())) }
    val edges = List(16) { i -> if (i < n - 1) i to i + 1 else r.nextInt(n) to r.nextInt(n) }
    edges.forEachIndexed { i, (a, b) ->
        val e = seg(t, 0.15f + i * 0.04f, 0.3f + i * 0.04f)
        if (e > 0f) drawLine(C.Orange.copy(alpha = 0.9f), pts[a], pts[a] + (pts[b] - pts[a]) * e, px * 0.9f)
    }
    pts.forEachIndexed { i, p ->
        val e = seg(t, i * 0.06f, i * 0.06f + 0.2f)
        if (e > 0f) drawCircle(if (i == 0) C.Lime else C.Orange, px * (if (i == 0) 4.5f else 2.6f) * ease(e), p)
    }
}

/** Spotify: a CD spins out of the tile. */
@Composable fun BoxScope.CdFx(k: Float) = Layer(k) { t ->
    val w = size.width; val h = size.height
    val rad = min(w, h) * 0.44f
    val c = Offset(w * 0.25f + w * 0.42f * ease(seg(t, 0f, 0.6f)), h * 0.5f)
    drawCircle(Color(0xFFD8D8D0), rad, c)
    drawCircle(Color(0xFFB9B9B0), rad * 0.97f, c, style = Stroke(rad * 0.02f))
    rotate(t * 900f, c) {
        drawArc(Brush.sweepGradient(listOf(Color.Transparent, Color(0xFF8FF3FF).copy(alpha = 0.7f), Color(0xFFFF8FD8).copy(alpha = 0.6f), Color.Transparent), c),
            0f, 80f, true, Offset(c.x - rad, c.y - rad), GSize(rad * 2, rad * 2))
        drawArc(Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.5f), Color.Transparent), c),
            180f, 50f, true, Offset(c.x - rad, c.y - rad), GSize(rad * 2, rad * 2))
    }
    for (i in 1..5) drawCircle(Color.Black.copy(alpha = 0.06f), rad * (0.4f + i * 0.11f), c, style = Stroke(1f))
    drawCircle(C.Lime, rad * 0.3f, c)
    drawCircle(C.Ink, rad * 0.09f, c)
}

/** WhatsApp: chat bubbles pop up and stack. */
@Composable fun BoxScope.BubblesFx(k: Float) = Layer(k) { t ->
    val w = size.width; val h = size.height; val px = size.minDimension / 100f
    drawRect(C.Paper.copy(alpha = 0.6f * seg(t, 0f, 0.2f)))
    for (i in 0 until 4) {
        val e = ease(seg(t, i * 0.16f, i * 0.16f + 0.35f)); if (e <= 0f) continue
        val left = i % 2 == 0
        val bw = w * (0.5f + 0.12f * ((i * 37) % 3)); val bh = h * 0.13f
        val finalY = h * 0.78f - i * h * 0.19f
        val y = h + (finalY - h) * e
        val x = if (left) w * 0.08f else w * 0.92f - bw
        val col = if (left) C.Ink else Color(0xFF25D366)
        drawRoundRect(col, Offset(x, y), GSize(bw, bh), CornerRadius(px * 6))
        val tail = Path().apply {
            if (left) { moveTo(x + px * 4, y + bh); lineTo(x - px * 2, y + bh + px * 5); lineTo(x + px * 12, y + bh) }
            else { moveTo(x + bw - px * 4, y + bh); lineTo(x + bw + px * 2, y + bh + px * 5); lineTo(x + bw - px * 12, y + bh) }
            close()
        }
        drawPath(tail, col)
        for (d in 0..2) drawCircle(if (left) C.Paper else C.Ink, px * 2f, Offset(x + bw * (0.3f + d * 0.2f), y + bh / 2))
    }
}

/** Bank: a vault dial spins its combination and clicks. */
@Composable fun BoxScope.DialFx(k: Float) = Layer(k) { t ->
    val c = Offset(size.width / 2, size.height / 2); val rad = size.minDimension * 0.4f; val px = size.minDimension / 100f
    drawRect(C.Ink.copy(alpha = 0.55f * seg(t, 0f, 0.15f)))
    drawCircle(C.Panel, rad, c); drawCircle(C.Paper, rad, c, style = Stroke(px * 2))
    val ang = (sin(t * PI * 3) * 160 * (1 - t * 0.4)).toFloat()
    rotate(ang, c) {
        for (i in 0 until 40) {
            val a = i * 9f * PI.toFloat() / 180f
            val long = i % 5 == 0
            val r1 = rad * (if (long) 0.78f else 0.85f)
            drawLine(C.Paper, Offset(c.x + cos(a) * r1, c.y + sin(a) * r1), Offset(c.x + cos(a) * rad * 0.95f, c.y + sin(a) * rad * 0.95f), px * (if (long) 1.4f else 0.7f))
        }
        drawLine(C.Red, c, Offset(c.x, c.y - rad * 0.7f), px * 3)
    }
    drawCircle(C.Paper, rad * 0.2f, c)
    if (t > 0.86f) drawCircle(C.Lime, rad * (1f + (t - 0.86f) * 1.6f), c, style = Stroke(px * 2.5f * (1f - t) * 7f))
}

/** Maps: a radar sweep pings places. */
@Composable fun BoxScope.RadarFx(k: Float) = Layer(k) { t ->
    val c = Offset(size.width / 2, size.height / 2); val rad = size.maxDimension * 0.5f; val px = size.minDimension / 100f
    drawRect(C.Ink.copy(alpha = 0.7f * seg(t, 0f, 0.15f)))
    for (i in 1..4) drawCircle(C.Cyan.copy(alpha = 0.5f), rad * i / 4f, c, style = Stroke(px * 0.6f))
    drawLine(C.Cyan.copy(alpha = 0.3f), Offset(0f, c.y), Offset(size.width, c.y), px * 0.5f)
    drawLine(C.Cyan.copy(alpha = 0.3f), Offset(c.x, 0f), Offset(c.x, size.height), px * 0.5f)
    val sweep = t * 540f
    drawArc(Brush.sweepGradient(listOf(Color.Transparent, C.Cyan.copy(alpha = 0.55f)), c), sweep - 60f, 60f, true, Offset(c.x - rad, c.y - rad), GSize(rad * 2, rad * 2))
    val r = Random(3)
    repeat(5) {
        val a = r.nextFloat() * 360f; val d = rad * (0.25f + 0.65f * r.nextFloat())
        val passed = (sweep - a).let { if (it < 0) -1f else it % 360f }
        if (passed >= 0f) {
            val fade = 1f - passed / 360f
            val rr = a * PI.toFloat() / 180f
            drawCircle(C.Lime.copy(alpha = fade), px * 2.6f, Offset(c.x + cos(rr) * d, c.y + sin(rr) * d))
        }
    }
}

/** Balatro: the hand fans out, then shuffles. */
@Composable fun BoxScope.FanFx(k: Float) = Layer(k) { t ->
    val w = size.width; val h = size.height; val px = size.minDimension / 100f
    drawRect(C.Ink.copy(alpha = 0.5f * seg(t, 0f, 0.2f)))
    val pivot = Offset(w / 2, h * 1.05f)
    val cw = w * 0.26f; val ch = h * 0.55f
    val open = ease(seg(t, 0f, 0.55f))
    val shuffle = seg(t, 0.55f, 1f)
    for (i in 0 until 5) {
        val j = if (shuffle > 0f) (i + (shuffle * 7).toInt()) % 5 else i
        val ang = (j - 2) * 15f * open
        rotate(ang, pivot) {
            val x = w / 2 - cw / 2 + sin(shuffle * PI.toFloat() * 4 + i).times(px * 6 * shuffle)
            val y = h * 1.05f - ch - h * 0.12f
            drawRoundRect(C.Paper, Offset(x, y), GSize(cw, ch), CornerRadius(px * 3))
            drawRoundRect(if (i % 2 == 0) C.Red else C.Ink, Offset(x, y), GSize(cw, ch), CornerRadius(px * 3), style = Stroke(px * 1.2f))
            drawCircle(if (i % 2 == 0) C.Red else C.Ink, px * 3, Offset(x + cw / 2, y + ch / 2))
        }
    }
}

/** Chess: a knight hops in an L. */
@Composable fun BoxScope.KnightFx(k: Float) = Layer(k) { t ->
    val cols = 4; val rows = 3; val cw = size.width / cols; val chh = size.height / rows; val px = size.minDimension / 100f
    for (cx in 0 until cols) for (cy in 0 until rows) if ((cx + cy) % 2 == 0) drawRect(C.Paper.copy(alpha = 0.10f * min(1f, t * 4)), Offset(cx * cw, cy * chh), GSize(cw, chh))
    val path = listOf(0 to 2, 1 to 0, 3 to 1)
    val leg = min(1.999f, t * 2.2f); val i = leg.toInt(); val f = ease(leg - i)
    val (ax, ay) = path[i]; val (bx, by) = path[i + 1]
    drawRect(C.Lime.copy(alpha = 0.35f), Offset(bx * cw, by * chh), GSize(cw, chh))
    val x = (ax + (bx - ax) * f + 0.5f) * cw; val y = (ay + (by - ay) * f + 0.5f) * chh - sin(f * PI.toFloat()) * chh * 0.6f
    drawCircle(C.Lime, min(cw, chh) * 0.28f, Offset(x, y))
    drawCircle(C.Ink, min(cw, chh) * 0.12f, Offset(x + px * 2, y - px * 2))
}

/** Mail: the flap opens and a letter slides out. */
@Composable fun BoxScope.EnvelopeFx(k: Float) = Layer(k) { t ->
    val w = size.width; val h = size.height; val px = size.minDimension / 100f
    drawRect(C.Ink.copy(alpha = 0.6f * seg(t, 0f, 0.2f)))
    val ew = w * 0.8f; val eh = h * 0.36f; val x = (w - ew) / 2; val y = h * 0.52f
    val letter = ease(seg(t, 0.35f, 1f))
    drawRect(C.Paper, Offset(x + ew * 0.08f, y - eh * 0.9f * letter + px * 2), GSize(ew * 0.84f, eh * 0.9f))
    for (l in 0..2) drawLine(C.Grey, Offset(x + ew * 0.16f, y - eh * 0.9f * letter + eh * (0.25f + l * 0.18f)), Offset(x + ew * 0.8f, y - eh * 0.9f * letter + eh * (0.25f + l * 0.18f)), px)
    drawRect(C.Red, Offset(x, y), GSize(ew, eh))
    val flap = 1f - 2f * ease(seg(t, 0f, 0.4f))
    val tip = Path().apply { moveTo(x, y); lineTo(x + ew / 2, y + eh * 0.55f * flap); lineTo(x + ew, y); close() }
    drawPath(tip, if (flap > 0) Color(0xFFD9301A) else Color(0xFFFF6A50))
}

/** Focus: tunnel vision closes in. */
@Composable fun BoxScope.TunnelFx(k: Float) = Layer(k) { t ->
    val c = Offset(size.width / 2, size.height / 2)
    val hole = size.maxDimension * 0.8f * (1f - ease(t)) + size.minDimension * 0.08f
    val p = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(0f, 0f, size.width, size.height))
        addOval(Rect(c.x - hole, c.y - hole, c.x + hole, c.y + hole))
    }
    drawPath(p, Color.Black)
    drawCircle(C.Cyan, hole, c, style = Stroke(size.minDimension / 60f))
}

/** Doomscroll: TV static. */
@Composable fun BoxScope.StaticFx(k: Float) = Layer(k) { t ->
    val r = Random((t * 40).toInt())
    val px = size.minDimension / 40f
    drawRect(Color.Black.copy(alpha = 0.6f))
    repeat(260) {
        val g = r.nextFloat()
        drawRect(Color(g, g, g, 0.9f), Offset(r.nextFloat() * size.width, r.nextFloat() * size.height), GSize(px * (0.5f + r.nextFloat()), px * 0.5f))
    }
    repeat(3) {
        val y = r.nextFloat() * size.height
        drawRect(C.Paper.copy(alpha = 0.5f), Offset(0f, y), GSize(size.width, px * 0.6f))
    }
}

/** Index: usage bars rise like an equaliser. */
@Composable fun BoxScope.EqFx(k: Float) = Layer(k) { t ->
    val n = 9; val gap = size.width * 0.02f; val bw = (size.width - gap * (n + 1)) / n
    drawRect(C.Ink.copy(alpha = 0.85f * seg(t, 0f, 0.15f)))
    for (i in 0 until n) {
        val hgt = size.height * (0.2f + 0.7f * abs(sin(t * 9f + i * 1.3f))) * ease(seg(t, 0f, 0.4f))
        drawRect(if (i == 4) C.Lime else C.Paper, Offset(gap + i * (bw + gap), size.height - hgt), GSize(bw, hgt))
    }
}

/** Stillword: words flash one at a time, red anchor letter. */
@Composable
fun BoxScope.WordsFx(k: Float) {
    if (k <= 0f) return
    val words = listOf("READ", "MORE", "SCROLL", "LESS")
    val w = words[min(words.size - 1, (k * words.size).toInt())]
    val mid = (w.length - 1) / 2
    Box(Modifier.matchParentSize().background(C.Panel), contentAlignment = Alignment.Center) {
        Row {
            Txt(w.take(mid), FArchivo, 26, C.Paper, 0.04f)
            Txt(w[mid].toString(), FArchivo, 26, C.Red, 0.04f)
            Txt(w.drop(mid + 1), FArchivo, 26, C.Paper, 0.04f)
        }
    }
}

/** Inspire: the painting un-crops to its full frame under a spotlight. */
@Composable
fun BoxScope.UncropFx(k: Float, img: ImageBitmap?) {
    if (k <= 0f) return
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.92f * ease(k))))
    Canvas(Modifier.matchParentSize()) {
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.18f * k), Color.Transparent), center, size.maxDimension * 0.6f), size.maxDimension * 0.6f, center)
    }
    if (img != null) Image(img, null, Modifier.matchParentSize().padding(8.u()), contentScale = ContentScale.Fit, alpha = ease(k))
}

/** The render tile: a flip-book of the latest Everydays, oldest to newest. */
@Composable
fun BoxScope.FlipFx(k: Float, frames: List<ImageBitmap>) {
    if (k <= 0f || frames.isEmpty()) return
    val i = min(frames.size - 1, (k * frames.size * 1.15f).toInt())
    Image(frames[i], null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    Canvas(Modifier.matchParentSize()) {
        val px = size.minDimension / 100f
        drawRect(Color.Black, Offset.Zero, GSize(px * 7, size.height)); drawRect(Color.Black, Offset(size.width - px * 7, 0f), GSize(px * 7, size.height))
        var y = px * 3
        while (y < size.height) {
            drawRoundRect(C.Paper, Offset(px * 2, y), GSize(px * 3, px * 4), CornerRadius(px))
            drawRoundRect(C.Paper, Offset(size.width - px * 5, y), GSize(px * 3, px * 4), CornerRadius(px))
            y += px * 9
        }
    }
    Box(Modifier.align(Alignment.TopEnd).padding(top = 8.u(), end = 14.u()).background(C.Ink).padding(horizontal = 4.u())) {
        Txt("-${frames.size - 1 - i}", FMono, 9, C.Lime, 0.1f)
    }
}

// ---------------------------------------------------------------- what the holds do

/** The last [n] Everydays as thumbnails, oldest first, plus the newest one's address. */
fun recentRenders(ctx: Context, n: Int): Pair<List<ImageBitmap>, Uri?> {
    if (!photosGranted(ctx)) return emptyList<ImageBitmap>() to null
    return try {
        val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val out = ArrayList<ImageBitmap>(); var newest: Uri? = null
        ctx.contentResolver.query(
            base, arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?", arrayOf("${Config.EVERYDAYS_PATH}%"),
            "${MediaStore.Images.Media.DATE_ADDED} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < n) {
                val uri = ContentUris.withAppendedId(base, c.getLong(0))
                if (newest == null) newest = uri
                try { out.add(ctx.contentResolver.loadThumbnail(uri, Size(360, 360), null).asImageBitmap()) } catch (_: Exception) {}
            }
        }
        out.reversed() to newest
    } catch (_: Exception) { emptyList<ImageBitmap>() to null }
}

fun openImage(ctx: Context, uri: Uri?) {
    if (uri == null) { Apps.launch(ctx, Config.GALLERY); return }
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: Exception) { Apps.launch(ctx, Config.GALLERY) }
}

/** Play / pause whatever is playing (Spotify or anything else), like a headphone button. */
fun playPause(ctx: Context) {
    val am = ctx.getSystemService(AudioManager::class.java)
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
}

/** Today's daily note straight in Obsidian (or just Obsidian if the vault isn't found). */
suspend fun openDailyNote(ctx: Context) {
    val root = withContext(Dispatchers.IO) { try { Vault.root(ctx) } catch (_: Exception) { null } }
    if (root == null) { Apps.launch(ctx, Config.OBSIDIAN); return }
    val day = LocalDate.now()
    val path = "${Vault.DAILY}/${day.year}/%02d/%s".format(day.monthValue, day)
    val uri = Uri.parse("obsidian://open?vault=" + Uri.encode(root.name) + "&file=" + Uri.encode(path))
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: Exception) { Apps.launch(ctx, Config.OBSIDIAN) }
}

fun directionsHome(ctx: Context) {
    val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=Home&travelmode=transit")
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
}

fun composeMail(ctx: Context) {
    try { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: Exception) { Apps.launch(ctx, Config.MAIL) }
}
