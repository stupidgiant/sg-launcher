package app.stupidgiant.launcher

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Real Android widgets on the page left of Home. */
object Widgets {
    private const val HOST_ID = 2514
    lateinit var host: AppWidgetHost
    lateinit var mgr: AppWidgetManager
    val ids = mutableStateListOf<Int>()
    /** Goes up when a widget is added, so the app shows the widget page again. */
    val addedTick = mutableIntStateOf(0)
    /** Set by MainActivity: starts the bind / configure flow for the chosen widget. */
    var onPick: ((AppWidgetProviderInfo) -> Unit)? = null

    fun init(ctx: Context) {
        if (::host.isInitialized) return
        val app = ctx.applicationContext
        host = AppWidgetHost(app, HOST_ID)
        mgr = AppWidgetManager.getInstance(app)
        val saved = app.getSharedPreferences("widgets", Context.MODE_PRIVATE).getString("ids", "") ?: ""
        ids.clear()
        ids.addAll(saved.split(',').mapNotNull { it.toIntOrNull() }.filter { mgr.getAppWidgetInfo(it) != null })
    }

    private fun save(ctx: Context) {
        ctx.applicationContext.getSharedPreferences("widgets", Context.MODE_PRIVATE).edit()
            .putString("ids", ids.joinToString(",")).apply()
    }

    fun add(ctx: Context, id: Int) { ids.add(id); save(ctx); addedTick.intValue++ }

    fun remove(ctx: Context, id: Int) {
        try { host.deleteAppWidgetId(id) } catch (_: Exception) {}
        ids.remove(id); save(ctx)
    }

    fun move(ctx: Context, id: Int, by: Int) {
        val i = ids.indexOf(id); val j = i + by
        if (i < 0 || j !in ids.indices) return
        ids.removeAt(i); ids.add(j, id); save(ctx)
    }

    fun providers(): List<AppWidgetProviderInfo> = mgr.getInstalledProvidersForProfile(Process.myUserHandle())
}

@Composable
fun WidgetsScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    Widgets.init(ctx)
    var edit by remember { mutableStateOf(false) }
    val density = LocalDensity.current

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 80, C.Magenta, onClick = { edit = !edit }) {
            Abs(l = 8, t = 2) { DecodeTxt("WIDGETS", FAnton, 66, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ ウィジェット ]", FPixel, 12, C.Ink) }
            Abs(r = 10, t = 30) { Txt("${Widgets.ids.size} PLACED", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 10, b = 8) { Txt(if (edit) "TAP · DONE" else "TAP · EDIT", FMono, 8, C.Ink, 0.12f) }
        }

        // the widgets themselves, stacked and scrollable
        Box(Modifier.offset(6.u(), 124.u()).size(378.u(), 636.u()).clipToBounds()) {
            if (Widgets.ids.isEmpty()) {
                Tile(0, 0, 378, 636, C.Ink, border = 2, borderColor = C.Dim) {
                    Abs(l = 12, t = 12) { Txt("NOTHING HERE YET", FArchivo, 22, C.Paper, 0.04f) }
                    Abs(l = 12, t = 44) { Txt("TAP + ADD WIDGET BELOW", FMono, 9, C.Grey, 0.12f) }
                }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(Widgets.ids.toList(), key = { it }) { id ->
                    val info = Widgets.mgr.getAppWidgetInfo(id) ?: return@items
                    val minH = with(density) { info.minHeight.toDp() }
                    val h = maxOf(minH, 110.dp)
                    Column(Modifier.fillMaxWidth().padding(bottom = 4.u())) {
                        if (edit) {
                            Row(
                                Modifier.fillMaxWidth().height(30.u()).background(C.Paper).padding(horizontal = 8.u()),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f)) { Txt(info.loadLabel(ctx.packageManager).uppercase().take(26), FArchivo, 13, C.Ink, 0.03f) }
                                Box(Modifier.width(34.u()).pointerInput(id) { detectTapGestures { Widgets.move(ctx, id, -1) } }) { Txt("▲", FArchivo, 16, C.Ink) }
                                Box(Modifier.width(34.u()).pointerInput(id) { detectTapGestures { Widgets.move(ctx, id, 1) } }) { Txt("▼", FArchivo, 16, C.Ink) }
                                Box(Modifier.width(34.u()).pointerInput(id) { detectTapGestures { Widgets.remove(ctx, id) } }) { Txt("✕", FArchivo, 16, C.Red) }
                            }
                        }
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(h).let { if (edit) it.border(2.u(), C.Paper) else it },
                            factory = { c -> Widgets.host.createView(c.applicationContext, id, info) },
                        )
                    }
                }
                item { Spacer(Modifier.height(8.u())) }
            }
        }

        Tile(6, 764, 186, 58, C.Lime, onClick = { go(Screen.WidgetPick) }) {
            Abs(l = 12, t = 4) { Txt("+ ADD", FAnton, 34, C.Ink, 0f, 1.1f) }
            Abs(l = 12, b = 4) { Txt("WIDGET", FMono, 8, C.Ink, 0.12f) }
        }
        Tile(196, 764, 188, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 12, t = 14) { Txt("HOME  ▶", FArchivo, 20, C.Ink, 0.04f) }
        }
    }
}

private class Pick(val info: AppWidgetProviderInfo, val label: String, val app: String)

@Composable
fun WidgetPickScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    Widgets.init(ctx)
    val list by produceState(emptyList<Pick>()) {
        value = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            Widgets.providers().map {
                val app = try { pm.getApplicationLabel(pm.getApplicationInfo(it.provider.packageName, 0)).toString() } catch (e: Exception) { it.provider.packageName }
                Pick(it, it.loadLabel(pm), app)
            }.sortedWith(compareBy({ it.app.lowercase() }, { it.label.lowercase() }))
        }
    }
    val density = LocalDensity.current

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 80, C.Lime) {
            Abs(l = 8, t = 2) { DecodeTxt("PICK ONE", FAnton, 66, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ 追加 ]", FPixel, 12, C.Ink) }
            Abs(r = 10, t = 30) { Txt("${list.size} WIDGETS", FMono, 8, C.Ink, 0.1f) }
        }
        Tile(6, 124, 378, 636, C.Paper) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.u(), vertical = 6.u())) {
                items(list.size) { i ->
                    val p = list[i]
                    val newApp = i == 0 || list[i - 1].app != p.app
                    Column {
                        if (newApp) Box(Modifier.fillMaxWidth().height(34.u())) {
                            Abs(l = 0, t = 6) { Txt(p.app.uppercase().take(22), FAnton, 20, C.Ink, 0f, 1.0f) }
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.u()).background(ink()))
                        }
                        Box(
                            Modifier.fillMaxWidth().height(44.u())
                                .pointerInput(p) { detectTapGestures { Widgets.onPick?.invoke(p.info) } },
                        ) {
                            val w = with(density) { p.info.minWidth.toDp().value.toInt() }
                            val hh = with(density) { p.info.minHeight.toDp().value.toInt() }
                            Abs(l = 0, t = 6) { Txt(p.label.uppercase().take(30), FArchivo, 15, C.Ink, 0.02f) }
                            Abs(l = 0, t = 27) { Txt("${w}×${hh} DP", FMono, 8, C.Dim, 0.08f) }
                            Abs(r = 0, t = 12) { Txt("+", FArchivo, 18, C.Ink) }
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(1.u()).background(ink()))
                        }
                    }
                }
            }
        }
        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Widgets) }) {
            Abs(l = 14, t = 14) { Txt("◀  BACK · WIDGETS", FArchivo, 20, C.Ink, 0.04f) }
        }
    }
}
