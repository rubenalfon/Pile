package es.pile.features.settings.ui.composables

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import es.pile.R
import es.pile.core.ui.theme.PileTheme

@Preview
@Composable
private fun SettingsItemPrev() {
    PileTheme {
        Surface {
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.padding(16.dp)
            ) {
                SettingsItem(
                    itemPosition = ItemPosition.TOP,
                    title = "Dark theme",
                    subtitle = "Follow system",
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.dark_mode_24px),
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.check_24px),
                            contentDescription = null
                        )
                    },
                    onAction = {}
                )
                SettingsItem(
                    itemPosition = ItemPosition.MIDDLE,
                    title = "Use system theme color",
                    onAction = {},
                    checked = false
                )
                SettingsItem(
                    itemPosition = ItemPosition.BOTTOM,
                    title = "Activate local AI features",
                    subtitle = "Use AI in device to extract data from your documents.",
                    checked = true,
                    onAction = {}
                )
                SettingsItem(
                    enabled = false,
                    itemPosition = ItemPosition.TOP,
                    title = "Dark theme",
                    subtitle = "Follow system",
                    leadingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.dark_mode_24px),
                            contentDescription = null
                        )
                    },
                    onAction = {},
                    trailingIcon = {
                        Icon(
                            painter = painterResource(R.drawable.check_24px),
                            contentDescription = null
                        )
                    },
                )
                SettingsItem(
                    enabled = false,
                    itemPosition = ItemPosition.BOTTOM,
                    title = "Activate local AI features",
                    subtitle = "Use AI in device to extract data from your documents.",
                    checked = true,
                    onAction = {}
                )
            }
        }
    }
}

enum class ItemPosition {
    TOP, MIDDLE, BOTTOM, SINGLE;

    @Composable
    fun getShape(cornerSize: Dp = 12.dp, innerCornerSize: Dp = 4.dp): RoundedCornerShape {
        return when (this) {
            TOP -> RoundedCornerShape(
                topStart = cornerSize,
                topEnd = cornerSize,
                bottomStart = innerCornerSize,
                bottomEnd = innerCornerSize
            )

            BOTTOM -> RoundedCornerShape(
                topStart = innerCornerSize,
                topEnd = innerCornerSize,
                bottomStart = cornerSize,
                bottomEnd = cornerSize
            )

            MIDDLE -> RoundedCornerShape(innerCornerSize)
            SINGLE -> RoundedCornerShape(cornerSize)
        }
    }
}

@Composable
fun SettingsItem(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    itemPosition: ItemPosition,
    title: String,
    subtitle: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    checked: Boolean? = null,
    progress: Float? = null,
    onAction: () -> Unit
) {
    val containerColor = if (enabled) {
        MaterialTheme.colorScheme.surfaceContainerHigh
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    }
    val contentAlpha = if (enabled) 1f else 0.38f

    val clampedProgress = progress?.coerceIn(0f, 1f) ?: 0f
    val animatedProgress by animateFloatAsState(
        targetValue = clampedProgress,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "entranceProgress"
    )
    val progressColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)

    Card(
        modifier = modifier
            .fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        shape = itemPosition.getShape(),
        enabled = enabled,
        onClick = { onAction() }
    ) {
        Box(
            modifier = Modifier.drawBehind {
                if (clampedProgress > 0f) {
                    drawRect(
                        color = progressColor,
                        size = Size(
                            width = size.width * animatedProgress,
                            height = size.height
                        )
                    )
                }
            }
        ) {
            val paddingValues = if (subtitle != null) PaddingValues(16.dp)
            else PaddingValues(horizontal = 16.dp, vertical = 12.dp)

            Row(
                modifier = Modifier.padding(paddingValues),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                leadingIcon?.let {
                    CompositionLocalProvider(
                        LocalContentColor provides LocalContentColor.current.copy(alpha = contentAlpha)
                    ) {
                        it()
                    }
                }

                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha)
                    )
                    subtitle?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
                        )
                    }
                }

                checked?.let {
                    Switch(
                        enabled = enabled,
                        checked = it,
                        onCheckedChange = { onAction() }
                    )
                }

                trailingIcon?.let {
                    CompositionLocalProvider(
                        LocalContentColor provides LocalContentColor.current.copy(alpha = contentAlpha)
                    ) {
                        it()
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsRadioItem(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    itemPosition: ItemPosition,
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    progress: Float? = null,
    onAction: () -> Unit,
    hasError: Boolean
) {
    SettingsItem(
        modifier = modifier,
        enabled = enabled,
        itemPosition = itemPosition,
        title = title,
        subtitle = subtitle,
        progress = progress,
        onAction = onAction,
        leadingIcon = {
            CompositionLocalProvider(
                LocalMinimumInteractiveComponentSize provides Dp.Unspecified
            ) {
                RadioButton(
                    selected = selected,
                    onClick = null,
                    enabled = enabled,
                    colors = RadioButtonDefaults.colors(
                        unselectedColor = if (hasError) MaterialTheme.colorScheme.error else Color.Unspecified
                    )
                )
            }
        }
    )
}

@Composable
fun SettingsCheckboxItem(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    itemPosition: ItemPosition,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    progress: Float? = null,
    onAction: () -> Unit,
    hasError: Boolean
) {
    SettingsItem(
        modifier = modifier,
        enabled = enabled,
        itemPosition = itemPosition,
        title = title,
        subtitle = subtitle,
        progress = progress,
        onAction = onAction,
        leadingIcon = {
            CompositionLocalProvider(
                LocalMinimumInteractiveComponentSize provides Dp.Unspecified
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = null,
                    enabled = enabled,
                    colors = CheckboxDefaults.colors(
                        uncheckedColor = if (hasError) MaterialTheme.colorScheme.error else Color.Unspecified
                    )
                )
            }
        }
    )
}