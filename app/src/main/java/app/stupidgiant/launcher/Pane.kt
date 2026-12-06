package app.stupidgiant.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput

internal val LocalCompact = compositionLocalOf { false }
internal val LocalPaneHeight = compositionLocalOf { 844 }

// Keep the original mosaic on tall windows. Short windows scroll at phone width.
internal fun paneScale(width: Float) = minOf(width / 390f, 1f)
internal fun shortPane(width: Float, height: Float) = height < 740f * paneScale(width)
internal fun paneHeight(height: Float, scale: Float) = (height / scale).toInt().coerceIn(310, 844)

/** Split screen has no room for the swipe gestures: APPS and FIND sit on top as two tiles instead. */
@Composable
internal fun PaneBar(onApps: () -> Unit, onFind: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 6.u(), end = 6.u(), top = 4.u()), horizontalArrangement = Arrangement.spacedBy(4.u())) {
        PaneTile("APPS", "↑ 全部", C.Orange, Modifier.weight(1f), onApps)
        PaneTile("FIND", "↓ 検索", C.Cyan, Modifier.weight(1f), onFind)
    }
}

@Composable
private fun PaneTile(title: String, tag: String, color: Color, modifier: Modifier, onTap: () -> Unit) {
    val night = LocalNight.current
    Box(
        modifier.height(44.u()).background(if (night) Color.Black else color)
            .then(if (night) Modifier.border(2.u(), color) else Modifier)
            .pointerInput(onTap) { detectTapGestures { onTap() } },
    ) {
        Abs(l = 10, t = 2) { Txt(title, FAnton, 30, if (night) color else C.Ink, 0f, 1.1f) }
        Abs(r = 10, t = 16) { Txt(tag, FPixel, 11, if (night) color else C.Ink) }
    }
}
