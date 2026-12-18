package com.resq.emergency.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.resq.emergency.core.theme.Motion
import com.resq.emergency.core.theme.Spacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Brief startup intro overlay for ResQ that animates the brand emblem, beacon rings, and title
 * while session verification runs underneath. Tap anywhere to dismiss early.
 */
@Composable
fun AppIntroOverlay(
    visible: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnFinished by rememberUpdatedState(onFinished)

    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = EnterTransition.None,
        exit = fadeOut(tween(durationMillis = Motion.NORMAL_MS, easing = FastOutSlowInEasing)) +
            scaleOut(
                targetScale = 1.04f,
                animationSpec = tween(durationMillis = Motion.NORMAL_MS, easing = FastOutSlowInEasing),
            ),
        label = "app_intro_overlay",
    ) {
        val emblemScale = remember { Animatable(0.72f) }
        val emblemAlpha = remember { Animatable(0f) }
        val ring1Progress = remember { Animatable(0f) }
        val ring2Progress = remember { Animatable(0f) }
        val titleProgress = remember { Animatable(0f) }
        val dividerProgress = remember { Animatable(0f) }
        val subtitleProgress = remember { Animatable(0f) }

        LaunchedEffect(Unit) {
            launch {
                emblemScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.68f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
            launch {
                emblemAlpha.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 240, easing = LinearOutSlowInEasing),
                )
            }
            launch {
                delay(140)
                ring1Progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing),
                )
            }
            launch {
                delay(160)
                titleProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                )
            }
            launch {
                delay(260)
                dividerProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
                )
            }
            launch {
                delay(300)
                ring2Progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 760, easing = FastOutSlowInEasing),
                )
            }
            launch {
                delay(300)
                subtitleProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
                )
            }

            delay(1150)
            currentOnFinished()
        }

        val primaryColor = MaterialTheme.colorScheme.primary
        val density = LocalDensity.current
        val titleOffsetPx = with(density) { 10.dp.toPx() }
        val subtitleOffsetPx = with(density) { 6.dp.toPx() }

        Surface(
            modifier = Modifier
                .fillMaxSize()
                .semantics { contentDescription = "ResQ launching. Tap to skip." }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { currentOnFinished() },
                ),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier.size(168.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val baseRadius = 36.dp.toPx()
                            val maxRadius = size.minDimension / 2f

                            val p1 = ring1Progress.value
                            if (p1 > 0f && p1 < 1f) {
                                val radius = baseRadius + (maxRadius - baseRadius) * p1
                                val alpha = (1f - p1) * (1f - p1) * 0.30f
                                drawCircle(
                                    color = primaryColor.copy(alpha = alpha),
                                    radius = radius,
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                            }

                            val p2 = ring2Progress.value
                            if (p2 > 0f && p2 < 1f) {
                                val radius = baseRadius + (maxRadius - baseRadius) * p2
                                val alpha = (1f - p2) * (1f - p2) * 0.18f
                                drawCircle(
                                    color = primaryColor.copy(alpha = alpha),
                                    radius = radius,
                                    style = Stroke(width = 1.5.dp.toPx()),
                                )
                            }
                        }

                        ResQBrandMark(
                            size = 76.dp,
                            modifier = Modifier.graphicsLayer {
                                val scale = emblemScale.value
                                scaleX = scale
                                scaleY = scale
                                alpha = emblemAlpha.value
                            },
                        )
                    }

                    Spacer(Modifier.height(Spacing.s))

                    Text(
                        text = "ResQ",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.graphicsLayer {
                            val p = titleProgress.value
                            alpha = p
                            translationY = (1f - p) * titleOffsetPx
                        },
                    )

                    Spacer(Modifier.height(Spacing.s))

                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(2.dp)
                            .graphicsLayer {
                                scaleX = dividerProgress.value
                                alpha = dividerProgress.value
                            }
                            .clip(CircleShape)
                            .background(primaryColor),
                    )

                    Spacer(Modifier.height(Spacing.s))

                    Text(
                        text = "Emergency & Safe Route Companion",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.graphicsLayer {
                            val p = subtitleProgress.value
                            alpha = p
                            translationY = (1f - p) * subtitleOffsetPx
                        },
                    )
                }
            }
        }
    }
}
