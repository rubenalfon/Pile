package es.pile.core.ui.util

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Applies a smooth entrance transition (fade + vertical offset) controlled by [progress] (0f..1f).
 */
fun Modifier.entranceTransition(
    progress: Float,
    offsetY: Dp = 16.dp
): Modifier = this.graphicsLayer {
    val clamped = progress.coerceIn(0f, 1f)
    alpha = clamped
    translationY = (1f - clamped) * offsetY.toPx()
}

@Composable
fun rememberStaggeredEntranceProgress(
    sectionIndex: Int,
    triggerKey: Any?,
    durationMillis: Int = 350,
    baseDelayMillis: Int = 100,
    staggerMillis: Int = 45
): Float {
    val progress = remember(triggerKey) { Animatable(0f) }

    LaunchedEffect(triggerKey) {
        if (triggerKey == null) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = durationMillis,
                delayMillis = baseDelayMillis + (sectionIndex * staggerMillis),
                easing = FastOutSlowInEasing
            )
        )
    }

    return progress.value
}