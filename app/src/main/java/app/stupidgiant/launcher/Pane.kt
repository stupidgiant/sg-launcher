package app.stupidgiant.launcher

import androidx.compose.runtime.compositionLocalOf

internal val LocalCompact = compositionLocalOf { false }
internal val LocalPaneHeight = compositionLocalOf { 844 }

// Keep the original mosaic on tall windows. Short windows scroll at phone width.
internal fun paneScale(width: Float) = minOf(width / 390f, 1f)
internal fun shortPane(width: Float, height: Float) = height < 740f * paneScale(width)
internal fun paneHeight(height: Float, scale: Float) = (height / scale).toInt().coerceIn(310, 844)
