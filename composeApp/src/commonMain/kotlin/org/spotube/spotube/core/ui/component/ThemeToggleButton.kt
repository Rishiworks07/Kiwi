/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.core.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.jetbrains.compose.resources.stringResource
import org.spotube.millennium.composables.MillenniumTooltip
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.settings_theme_dark
import spotube.composeapp.generated.resources.settings_theme_light
import spotube.composeapp.generated.resources.theme_toggle_switch_to_dark
import spotube.composeapp.generated.resources.theme_toggle_switch_to_light

/**
 * Animated KIWI day/night theme switch: morphs a sunlit emerald kiwi slice with rotating rays
 * into a moonlit crescent kiwi slice over a midnight starry sky capsule.
 */
@Composable
fun ThemeToggleButton(
    isDark: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(
        if (isDark) Res.string.theme_toggle_switch_to_light else Res.string.theme_toggle_switch_to_dark
    )
    val stateLabel = stringResource(
        if (isDark) Res.string.settings_theme_dark else Res.string.settings_theme_light
    )

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
    )

    val progress by animateFloatAsState(
        targetValue = if (isDark) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.66f, stiffness = Spring.StiffnessMediumLow)
    )

    var targetRotation by remember { mutableFloatStateOf(if (isDark) 180f else 0f) }
    val burst = remember { Animatable(0f) }
    var previousIsDark by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(isDark) {
        val prev = previousIsDark
        previousIsDark = isDark
        if (prev != null && prev != isDark) {
            targetRotation += 180f
            burst.snapTo(0f)
            burst.animateTo(1f, tween(durationMillis = 480, easing = FastOutSlowInEasing))
            burst.snapTo(0f)
        }
    }
    val rotation by animateFloatAsState(
        targetValue = targetRotation,
        animationSpec = tween(durationMillis = 540, easing = FastOutSlowInEasing)
    )

    val daySkyTop = Color(0xFFEAF7EE)
    val daySkyBottom = Color(0xFFF5FBF0)
    val nightSkyTop = Color(0xFF0A110C)
    val nightSkyBottom = Color(0xFF142218)
    val dayBorder = Color(0xFF1E8E3E).copy(alpha = 0.34f)
    val nightBorder = Color(0xFF68E34D).copy(alpha = 0.56f)

    val kiwiRindDay = Color(0xFF4F311D)
    val kiwiRindNight = Color(0xFF3E6E46)
    val kiwiOuterDay = Color(0xFF2AB84D)
    val kiwiOuterNight = Color(0xFF3DD668)
    val kiwiInnerDay = Color(0xFFA6F750)
    val kiwiInnerNight = Color(0xFF9DFC72)
    val kiwiCoreDay = Color(0xFFF5FDE6)
    val kiwiCoreNight = Color(0xFFE6FFE0)
    val sunRayColor = Color(0xFFF59E0B)
    val kiwiGlowDay = Color(0xFFA6F750)
    val kiwiGlowNight = Color(0xFF68E34D)

    val trackWidth = 58.dp
    val trackHeight = 32.dp
    val trackPadding = 3.dp
    val thumbSize = 26.dp

    MillenniumTooltip(label) {
        Box(
            modifier = modifier
                .size(width = trackWidth, height = 48.dp)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Switch,
                    onClick = onToggle
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .scale(pressScale)
                    .size(width = trackWidth, height = trackHeight)
                    .clip(CircleShape)
                    .border(1.dp, lerp(dayBorder, nightBorder, progress), CircleShape)
                    .semantics {
                        contentDescription = label
                        stateDescription = stateLabel
                    }
            ) {
            // Sky backdrop with drifting clouds (day), twinkling stars (night), and tap halo burst.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val top = lerp(daySkyTop, nightSkyTop, progress)
                val bottom = lerp(daySkyBottom, nightSkyBottom, progress)
                drawRect(brush = Brush.verticalGradient(listOf(top, bottom)))

                // Soft day clouds drifting out smoothly toward night.
                val dayAlpha = (1f - progress * 1.4f).coerceIn(0f, 1f)
                if (dayAlpha > 0.01f) {
                    val drift = progress * size.width * 0.25f
                    val cloudColor = Color.White.copy(alpha = 0.94f * dayAlpha)
                    drawCircle(cloudColor, radius = 4.2.dp.toPx(), center = Offset(size.width * 0.72f + drift, size.height * 0.62f))
                    drawCircle(cloudColor, radius = 3.2.dp.toPx(), center = Offset(size.width * 0.81f + drift, size.height * 0.66f))
                    drawCircle(cloudColor, radius = 3.0.dp.toPx(), center = Offset(size.width * 0.64f + drift, size.height * 0.68f))
                }

                // Starlight sparkling in (with tiny lime-tint kiwi sparkles) as night arrives.
                val nightAlpha = ((progress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                if (nightAlpha > 0.01f) {
                    val drift = (1f - progress) * -size.width * 0.18f
                    drawSparkleStar(
                        center = Offset(size.width * 0.26f + drift, size.height * 0.34f),
                        radius = (2.6.dp * (0.5f + 0.5f * nightAlpha)).toPx(),
                        color = Color(0xFFBDF7A6).copy(alpha = nightAlpha)
                    )
                    drawSparkleStar(
                        center = Offset(size.width * 0.43f + drift, size.height * 0.68f),
                        radius = (1.9.dp * (0.5f + 0.5f * nightAlpha)).toPx(),
                        color = Color(0xFFE4FCE0).copy(alpha = 0.88f * nightAlpha)
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.78f * nightAlpha),
                        radius = 1.dp.toPx(),
                        center = Offset(size.width * 0.16f + drift, size.height * 0.64f)
                    )
                }

                // Subtle expanding pulse centered under the moving kiwi orb on click.
                if (burst.value > 0.01f && burst.value < 0.99f) {
                    val thumbCenterX = trackPadding.toPx() + thumbSize.toPx() / 2f +
                        (size.width - trackPadding.toPx() * 2f - thumbSize.toPx()) * progress.coerceIn(0f, 1f)
                    val ringRadius = (thumbSize.toPx() * 0.45f) + burst.value * size.height * 0.55f
                    drawCircle(
                        color = lerp(kiwiOuterDay, kiwiGlowNight, progress).copy(alpha = (1f - burst.value) * 0.50f),
                        radius = ringRadius,
                        center = Offset(thumbCenterX, size.height / 2f),
                        style = Stroke(width = 1.8.dp.toPx())
                    )
                }
            }

            // Sliding Kiwi Slice <-> Moonlit Crescent Kiwi on its own offscreen layer.
            Canvas(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset {
                        val padPx = trackPadding.toPx()
                        val travelPx = (trackWidth - trackPadding * 2 - thumbSize).toPx()
                        IntOffset((padPx + travelPx * progress).roundToInt(), 0)
                    }
                    .size(thumbSize)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            ) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.minDimension / 2f
                val glowColor = lerp(kiwiGlowDay, kiwiGlowNight, progress)
                val rindColor = lerp(kiwiRindDay, kiwiRindNight, progress)
                val outerFlesh = lerp(kiwiOuterDay, kiwiOuterNight, progress)
                val innerFlesh = lerp(kiwiInnerDay, kiwiInnerNight, progress)
                val coreColor = lerp(kiwiCoreDay, kiwiCoreNight, progress)

                // Soft emerald/indigo aura behind kiwi slice
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor.copy(alpha = 0.46f), Color.Transparent),
                        center = c,
                        radius = maxR
                    ),
                    radius = maxR,
                    center = c
                )

                // Golden-lime sun rays rotate & tuck inside as it transitions to moonlit crescent kiwi
                val rayStrength = (1f - progress * 1.45f).coerceIn(0f, 1f)
                val orbRadius = maxR * (0.62f + 0.22f * progress)
                if (rayStrength > 0.01f) {
                    rotate(degrees = rotation, pivot = c) {
                        val inner = orbRadius + 1.1.dp.toPx()
                        val outer = inner + 2.0.dp.toPx() * rayStrength
                        for (i in 0 until 8) {
                            val angle = i * (PI / 4.0)
                            val cosA = cos(angle).toFloat()
                            val sinA = sin(angle).toFloat()
                            drawLine(
                                color = sunRayColor.copy(alpha = rayStrength),
                                start = Offset(c.x + cosA * inner, c.y + sinA * inner),
                                end = Offset(c.x + cosA * outer, c.y + sinA * outer),
                                strokeWidth = 1.3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                // Kiwi outer rind + luminous green flesh + ivory-mint core + rotating seeds
                drawCircle(color = rindColor, radius = orbRadius, center = c)
                val fleshRadius = orbRadius * 0.88f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(innerFlesh, outerFlesh),
                        center = c,
                        radius = fleshRadius
                    ),
                    radius = fleshRadius,
                    center = c
                )
                drawCircle(
                    color = coreColor,
                    radius = orbRadius * 0.34f,
                    center = c
                )
                rotate(degrees = rotation * 0.5f, pivot = c) {
                    val seedRingR = orbRadius * 0.59f
                    val seedDotR = (orbRadius * 0.095f).coerceAtLeast(0.8.dp.toPx())
                    val seedColor = Color(0xFF0E1318)
                    for (i in 0 until 6) {
                        val angle = i * (PI / 3.0)
                        drawCircle(
                            color = seedColor,
                            radius = seedDotR,
                            center = Offset(
                                x = c.x + cos(angle).toFloat() * seedRingR,
                                y = c.y + sin(angle).toFloat() * seedRingR
                            )
                        )
                    }
                }

                // Eclipse cutout carves the kiwi slice cleanly into a moonlit kiwi crescent in dark mode
                if (progress > 0.05f) {
                    val eclipseShift = 1f - progress
                    val biteCenter = Offset(
                        x = c.x + orbRadius * (0.43f + eclipseShift * 1.45f),
                        y = c.y - orbRadius * (0.35f + eclipseShift * 1.45f)
                    )
                    drawCircle(
                        color = Color.Black,
                        radius = orbRadius * 0.78f,
                        center = biteCenter,
                        blendMode = BlendMode.Clear
                    )
                }
            }
        }
        }
    }
}

private fun DrawScope.drawSparkleStar(center: Offset, radius: Float, color: Color) {
    val inner = radius * 0.32f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(path = path, color = color)
}
