package app.stupidgiant.launcher

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import java.time.LocalTime

private val sleepLook by lazy {
    android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(sleepMatrix())).asComposeRenderEffect()
}

/** Sleep mode's warm, dim colours, for what lives outside the launcher's own screen. */
@Composable
internal fun Modifier.asleep(on: Boolean? = null): Modifier {
    Modes.load(LocalContext.current)
    return if (on ?: Modes.sleepNow(LocalTime.now())) graphicsLayer { renderEffect = sleepLook } else this
}

/** The same look for a plain Android view. */
internal fun sleepEffect(c: Context): android.graphics.RenderEffect? {
    Modes.load(c)
    return if (Modes.sleepNow(LocalTime.now())) android.graphics.RenderEffect.createColorFilterEffect(android.graphics.ColorMatrixColorFilter(sleepMatrix())) else null
}

/** And its brightness: this window only, back to normal when it closes. */
internal fun sleepLight(c: Context): Float {
    Modes.load(c)
    return if (Modes.sleepNow(LocalTime.now())) 0.04f else android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
}

/** Which look is on (AUTO / NIGHT / SLEEP / DAY) and the hours night and sleep switch on, kept between restarts. */
object Modes {
    const val AUTO = 0; const val NIGHT = 1; const val DAY = 2; const val SLEEP = 3

    val nightStart = mutableStateOf(Config.NIGHT_START)
    val nightEnd = mutableStateOf(Config.NIGHT_END)
    val sleepStart = mutableStateOf(Config.SLEEP_START)
    val sleepEnd = mutableStateOf(Config.SLEEP_END)
    /** The feed hour: Instagram and Reddit open freely in it; at every other time they show a prompt first. */
    val feedStart = mutableStateOf(LocalTime.of(21, 0))
    val feedEnd = mutableStateOf(LocalTime.of(22, 0))
    private var loaded = false

    private fun p(c: Context) = c.getSharedPreferences("modes", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        val pr = p(c)
        fun t(key: String, d: LocalTime) = pr.getString(key, null)?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: d
        nightStart.value = t("night_start", Config.NIGHT_START)
        nightEnd.value = t("night_end", Config.NIGHT_END)
        sleepStart.value = t("sleep_start", Config.SLEEP_START)
        sleepEnd.value = t("sleep_end", Config.SLEEP_END)
        feedStart.value = t("feed_start", LocalTime.of(21, 0))
        feedEnd.value = t("feed_end", LocalTime.of(22, 0))
        Ui.nightOverride.intValue = pr.getInt("mode", AUTO)
    }

    fun setMode(c: Context, m: Int) { Ui.nightOverride.intValue = m; p(c).edit().putInt("mode", m).apply() }

    fun next(c: Context) = setMode(c, when (Ui.nightOverride.intValue) { AUTO -> NIGHT; NIGHT -> SLEEP; SLEEP -> DAY; else -> AUTO })

    fun label(m: Int = Ui.nightOverride.intValue) = when (m) { NIGHT -> "NIGHT"; DAY -> "DAY"; SLEEP -> "SLEEP"; else -> "AUTO" }

    fun set(c: Context, key: String, state: androidx.compose.runtime.MutableState<LocalTime>, t: LocalTime) {
        state.value = t
        p(c).edit().putString(key, t.toString()).apply()
    }

    /** The night look, for windows that live outside the launcher's own screen. */
    fun nightNow(c: Context): Boolean {
        load(c)
        val t = LocalTime.now()
        return sleepNow(t) || when (Ui.nightOverride.intValue) {
            NIGHT -> true
            DAY -> false
            else -> when (Config.NIGHT) {
                NightMode.ALWAYS -> true
                NightMode.NEVER -> false
                NightMode.SYSTEM -> c.resources.configuration.isNightModeActive
                NightMode.TIME -> inWindow(t, nightStart.value, nightEnd.value)
            }
        }
    }

    fun sleepNow(t: LocalTime): Boolean {
        val o = Ui.nightOverride.intValue
        return o == SLEEP || (o == AUTO && inWindow(t, sleepStart.value, sleepEnd.value))
    }
}

private fun hm(t: LocalTime) = "%02d:%02d".format(t.hour, t.minute)

@Composable
fun ModeScreen(go: (Screen) -> Unit) {
    val ctx = LocalContext.current
    Modes.load(ctx)
    val cur = Ui.nightOverride.intValue

    fun pick(key: String, state: androidx.compose.runtime.MutableState<LocalTime>) {
        val t = state.value
        TimePickerDialog(ctx, { _, h, m -> Modes.set(ctx, key, state, LocalTime.of(h, m)) }, t.hour, t.minute, true).show()
    }

    Box(Modifier.fillMaxSize()) {
        Tile(6, 40, 378, 80, C.Magenta) {
            Abs(l = 8, t = 2) { DecodeTxt("MODE", FAnton, 66, C.Ink, -0.01f, 1.0f) }
            Abs(r = 10, t = 8) { Txt("[ モード ]", FPixel, 12, C.Ink) }
            Abs(r = 10, t = 30) { Txt("NOW: ${Modes.label()}", FMono, 9, C.Ink, 0.1f) }
        }

        data class M(val id: Int, val name: String, val what: String, val x: Int, val y: Int)
        val ms = listOf(
            M(Modes.AUTO, "AUTO", "FOLLOWS THE HOURS BELOW", 6, 124),
            M(Modes.NIGHT, "NIGHT", "BLACK · THIN OUTLINES", 196, 124),
            M(Modes.SLEEP, "SLEEP", "WARM · DIM · PLAIN", 6, 248),
            M(Modes.DAY, "DAY", "FULL COLOUR", 196, 248),
        )
        for (m in ms) {
            val on = cur == m.id
            Tile(m.x, m.y, if (m.x == 6) 186 else 188, 120, if (on) C.Lime else C.Ink, border = if (on) 0 else 2, borderColor = C.Dim,
                onClick = { Modes.setMode(ctx, m.id) }) {
                Abs(l = 10, t = 2) { Txt(m.name, FAnton, 48, if (on) C.Ink else C.Paper, 0f, 1.1f) }
                Abs(l = 10, b = 26) { Txt(m.what, FMono, 8, if (on) C.Ink else C.Grey, 0.1f) }
                Abs(l = 10, b = 8) { Txt(if (on) "● ON" else "○ TAP", FMono, 8, if (on) C.Ink else C.Grey, 0.12f) }
            }
        }

        // hours
        TimeRow(372, "NIGHT", "夜", C.Cyan, hm(Modes.nightStart.value), hm(Modes.nightEnd.value),
            { pick("night_start", Modes.nightStart) }, { pick("night_end", Modes.nightEnd) })
        TimeRow(466, "SLEEP", "眠", C.Orange, hm(Modes.sleepStart.value), hm(Modes.sleepEnd.value),
            { pick("sleep_start", Modes.sleepStart) }, { pick("sleep_end", Modes.sleepEnd) })

        TimeRow(560, "FEED", "窓", C.Lime, hm(Modes.feedStart.value), hm(Modes.feedEnd.value),
            { pick("feed_start", Modes.feedStart) }, { pick("feed_end", Modes.feedEnd) })

        Tile(6, 654, 378, 42, C.Ink, border = 2, borderColor = C.Dim) {
            Abs(l = 12, t = 14) { Txt("FEED HOUR = INSTA & REDDIT OPEN FREELY · ANY OTHER TIME: PROMPT FIRST", FMono, 7, C.Grey, 0.06f) }
        }
        if (false) Tile(6, 560, 378, 136, C.Ink, border = 2, borderColor = C.Dim) {
            Abs(l = 12, t = 12) { Txt("HOW IT WORKS", FArchivo, 18, C.Paper, 0.04f) }
            Abs(l = 12, t = 44) { Txt("AUTO: NIGHT HOURS = BLACK, SLEEP HOURS = WARM", FMono, 8, C.Grey, 0.08f) }
            Abs(l = 12, t = 62) { Txt("SLEEP WINS WHEN THE TWO OVERLAP", FMono, 8, C.Grey, 0.08f) }
            Abs(l = 12, t = 80) { Txt("TAP AN HOUR TO CHANGE IT", FMono, 8, C.Grey, 0.08f) }
            Abs(l = 12, t = 98) { Txt("ON HOME: TAP BATTERY = NEXT MODE", FMono, 8, C.Grey, 0.08f) }
            Abs(l = 12, t = 116) { Txt("          HOLD BATTERY = THIS SCREEN", FMono, 8, C.Grey, 0.08f) }
        }
        Tile(6, 700, 378, 60, C.Orange, onClick = { go(Screen.Setup) }) {
            Abs(l = 12, t = 4) { Txt("SETTINGS", FAnton, 36, C.Ink, 0f, 1.1f) }
            Abs(r = 12, t = 12) { Txt("PERMISSIONS · EVERYTHING ▶", FMono, 8, C.Ink, 0.1f) }
            Abs(r = 12, b = 10) { Txt("[ 設定 ]", FPixel, 11, C.Ink) }
        }

        Tile(6, 764, 378, 58, C.Paper, onClick = { go(Screen.Home) }) {
            Abs(l = 14, t = 14) { Txt("▼  BACK · HOME", FArchivo, 20, C.Ink, 0.04f) }
            Abs(r = 14, t = 18) { Txt("ホーム", FPixel, 14, C.Ink) }
        }
    }
}

@Composable
private fun TimeRow(y: Int, name: String, kanji: String, color: androidx.compose.ui.graphics.Color, from: String, to: String,
                    onFrom: () -> Unit, onTo: () -> Unit) {
    Tile(6, y, 120, 90, color) {
        Abs(l = 10, t = 2) { Txt(name, FAnton, 40, C.Ink, 0f, 1.1f) }
        Abs(l = 10, b = 8) { Txt(kanji, FPixel, 16, C.Ink) }
    }
    Tile(130, y, 124, 90, C.Paper, onClick = onFrom) {
        Abs(l = 10, t = 8) { Txt("FROM", FMono, 8, C.Ink, 0.12f) }
        Abs(l = 8, b = 2) { Txt(from, FAnton, 46, C.Ink, 0f, 1.1f) }
    }
    Tile(258, y, 126, 90, C.Paper, onClick = onTo) {
        Abs(l = 10, t = 8) { Txt("TO", FMono, 8, C.Ink, 0.12f) }
        Abs(l = 8, b = 2) { Txt(to, FAnton, 46, C.Ink, 0f, 1.1f) }
    }
}
