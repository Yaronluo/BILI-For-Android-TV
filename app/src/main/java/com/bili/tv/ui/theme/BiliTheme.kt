package com.bili.tv.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme

val BiliPink = Color(0xFFFB7299)
val BiliBlue = Color(0xFF23ADE5)

// 星夜电波 (Starry Night Radio) tokens: keep BILI pink, add radio-wave blue and star-light purple.
val BiliWaveBlue = Color(0xFF38C7FF)
val BiliStarPurple = Color(0xFFA78BFA)
val BiliBackground = Color(0xFF070B17)
val BiliBackgroundDeep = Color(0xFF04060D)
val BiliSurface = Color(0xFF151C2E)
val BiliSurfaceElevated = Color(0xFF1C2440)
val BiliTextSecondary = Color(0xFFA8B2C6)

private val BiliColorScheme = darkColorScheme(
    primary = BiliPink,
    secondary = BiliWaveBlue,
    tertiary = BiliStarPurple,
    background = BiliBackground,
    surface = BiliSurface,
    onPrimary = Color.White,
    onSecondary = Color.White,
    onBackground = Color.White,
    onSurface = Color.White,
)

@Composable
fun BiliTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = BiliColorScheme,
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.LocalIndication provides NoFocusOverlay,
                // Keep TextStyle.Default so androidx.compose.material3.MaterialTheme's bodyLarge
                // (24sp lineHeight, 0.5sp letterSpacing) does not bloat compact TV badges/labels.
                androidx.compose.material3.LocalTextStyle provides androidx.compose.ui.text.TextStyle.Default,
                content = content,
            )
        },
    )
}

// Components draw their own TV focus ring; the default focus state layer paints rectangles.
private object NoFocusOverlay : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(interactionSource: androidx.compose.foundation.interaction.InteractionSource): androidx.compose.ui.node.DelegatableNode =
        object : androidx.compose.ui.Modifier.Node(), androidx.compose.ui.node.DrawModifierNode {
            override fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.draw() { drawContent() }
        }
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = 0
}

private data class BackdropStar(
    val nx: Float,
    val ny: Float,
    val radiusDp: Float,
    val alpha: Float,
    val color: Color,
    val glint: Boolean,
)

// Deterministic, pre-computed once per process: stable across recompositions and restarts so the
// backdrop never re-rolls its star field.
private val StarNightStars = run {
    var seed = 0x51ED_270B
    fun next(): Float {
        // Classic LCG with implicit Int wraparound; keeps the field deterministic.
        seed = seed * 1_664_525 + 1_013_904_223
        return ((seed ushr 8) and 0x00FF_FFFF) / 16_777_215f
    }
    val palette = listOf(
        Color.White,
        Color(0xFFCFE6FF),
        BiliWaveBlue,
        BiliStarPurple,
    )
    List(64) {
        val r = next()
        val g = next()
        val pick = next()
        BackdropStar(
            nx = r,
            ny = g * 0.86f,
            radiusDp = 0.5f + next() * 0.9f,
            alpha = 0.05f + next() * 0.11f,
            color = palette[(pick * palette.size).toInt().coerceIn(0, palette.lastIndex)],
            glint = next() > 0.93f,
        )
    }
}

/**
 * Lightweight full-screen "星夜电波" backdrop: layered midnight blue-black gradients, sparse
 * very-low-alpha stars and a pair of radio-wave arcs. Everything is static (drawn once per size
 * change): no real-time blur, no remote assets, no continuous animation, so it stays cheap on
 * low-end TV hardware. It is a plain Canvas with no pointer/key handlers, so it never intercepts
 * DPAD or click input.
 */
@Composable
fun StarNightBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        // Layered deep-night background.
        drawRect(
            brush = Brush.verticalGradient(
                listOf(
                    Color(0xFF050812),
                    BiliBackground,
                    Color(0xFF0B1226),
                    BiliBackgroundDeep,
                ),
            ),
        )
        // One very faint purple nebula in the upper right, drawn once per size change.
        val nebulaCenter = Offset(size.width * 0.82f, size.height * 0.10f)
        val nebulaRadius = size.minDimension * 0.42f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(
                    BiliStarPurple.copy(alpha = 0.05f),
                    BiliStarPurple.copy(alpha = 0f),
                ),
                center = nebulaCenter,
                radius = nebulaRadius,
            ),
            radius = nebulaRadius,
            center = nebulaCenter,
        )
        // Sparse star field.
        StarNightStars.forEach { star ->
            val center = Offset(star.nx * size.width, star.ny * size.height)
            val radius = star.radiusDp.dp.toPx()
            drawCircle(
                color = star.color.copy(alpha = star.alpha),
                radius = radius,
                center = center,
            )
            if (star.glint) {
                val glint = radius * 4f
                drawLine(
                    color = star.color.copy(alpha = star.alpha * 0.7f),
                    start = Offset(center.x - glint, center.y),
                    end = Offset(center.x + glint, center.y),
                    strokeWidth = radius * 0.45f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = star.color.copy(alpha = star.alpha * 0.7f),
                    start = Offset(center.x, center.y - glint),
                    end = Offset(center.x, center.y + glint),
                    strokeWidth = radius * 0.45f,
                    cap = StrokeCap.Round,
                )
            }
        }
        // Radio-wave arcs, upper right.
        val arcCenter = Offset(size.width * 0.80f, size.height * 0.20f)
        val arcStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        repeat(3) { index ->
            val radius = size.minDimension * (0.15f + index * 0.11f)
            drawArc(
                color = BiliWaveBlue.copy(alpha = 0.07f),
                startAngle = 205f,
                sweepAngle = 42f + index * 14f,
                useCenter = false,
                topLeft = Offset(arcCenter.x - radius, arcCenter.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = arcStroke,
            )
        }
        // Tiny signal dot at the arc origin.
        drawCircle(
            color = BiliStarPurple.copy(alpha = 0.10f),
            radius = 2.2.dp.toPx(),
            center = arcCenter,
        )
    }
}
