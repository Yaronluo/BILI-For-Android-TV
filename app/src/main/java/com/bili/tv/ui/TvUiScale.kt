package com.bili.tv.ui

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Density
import com.bili.tv.data.TvUiScale

// Existing 1080p / 320 dpi presentation is the visual reference for the TV interface.
private const val REFERENCE_WIDTH_DP = 960f
private const val REFERENCE_HEIGHT_DP = 540f
private const val REFERENCE_DENSITY_SCALE = 0.86f
// Prevent portrait/narrow non-TV windows from collapsing text and controls below readable size
// while preserving landscape phone scaling (e.g. 800x360 dp -> 360/540 = 0.667).
private const val MIN_COMPACT_VIEWPORT_FACTOR = 0.62f

// Default to the established TV layout for previews and isolated component hosts.
internal val LocalCompactUi = staticCompositionLocalOf { false }

internal fun useCompactUi(widthDp: Float, heightDp: Float, television: Boolean): Boolean =
    !television && widthDp.isFinite() && heightDp.isFinite() &&
        widthDp > 0f && heightDp > 0f &&
        (widthDp < REFERENCE_WIDTH_DP || heightDp < REFERENCE_HEIGHT_DP)

internal fun appUiDensityScale(
    widthDp: Float,
    heightDp: Float,
    preference: TvUiScale,
    television: Boolean,
): Float {
    if (!useCompactUi(widthDp, heightDp, television)) {
        return tvUiDensityScale(widthDp, heightDp, preference)
    }
    // Small landscape test devices also need the menus and player panels to fit vertically.
    // Clamp narrow/portrait non-TV viewports so text stays legible, while keeping the original TV
    // calculation intact.
    val factor = minOf(widthDp / REFERENCE_WIDTH_DP, heightDp / REFERENCE_HEIGHT_DP)
        .coerceAtLeast(MIN_COMPACT_VIEWPORT_FACTOR)
    return REFERENCE_DENSITY_SCALE * factor * preference.multiplier
}

internal fun compactCardColumns(widthDp: Float, tvColumns: Int, compact: Boolean): Int =
    if (!compact || !widthDp.isFinite()) tvColumns
    else ((widthDp + 16f) / 236f).toInt().coerceIn(1, tvColumns)

/**
 * Normalizes the UI's physical size across TV resolutions and vendor-reported display densities.
 * A 1080p / 240 dpi TV exposes 1280 x 720 dp, so it needs 4/3 of the reference density to
 * present the same cards and text size as a 1080p / 320 dpi TV. The smaller viewport dimension
 * governs the scale so wide screens cannot make dialogs taller than the available height.
 */
internal fun tvUiDensityScale(
    viewportWidthDp: Float,
    viewportHeightDp: Float,
    preference: TvUiScale,
): Float {
    val viewportFactor = minOf(
        viewportWidthDp / REFERENCE_WIDTH_DP,
        viewportHeightDp / REFERENCE_HEIGHT_DP,
    ).takeIf { it.isFinite() }?.coerceIn(1f, 2f) ?: 1f
    return REFERENCE_DENSITY_SCALE * viewportFactor * preference.multiplier
}

@Composable
internal fun TvUiDensity(
    preference: TvUiScale,
    content: @Composable () -> Unit,
) {
    val systemDensity = LocalDensity.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val leanback = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
    val television = (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
        Configuration.UI_MODE_TYPE_TELEVISION || leanback
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val compact = useCompactUi(maxWidth.value, maxHeight.value, television)
        val densityScale = appUiDensityScale(maxWidth.value, maxHeight.value, preference, television)
        val tvDensity = remember(systemDensity.density, systemDensity.fontScale, densityScale) {
            Density(
                density = systemDensity.density * densityScale,
                fontScale = systemDensity.fontScale,
            )
        }
        CompositionLocalProvider(
            LocalDensity provides tvDensity,
            LocalCompactUi provides compact,
            content = content,
        )
    }
}
