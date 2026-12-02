package es.pile.features.settings.utils

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import es.pile.R

/**
 * Formats a model size in MB into a readable string (e.g., "100 MB" or "1.5 GB").
 */
@Composable
fun formatModelSize(sizeInMb: Float): String {
    val isLarge = sizeInMb >= 1000f
    return stringResource(
        R.string.model_size,
        if (isLarge) String.format(
            LocalLocale.current.platformLocale,
            "%.1f",
            sizeInMb / 1024f
        ) else sizeInMb.toInt().toString(),
        stringResource(if (isLarge) R.string.gb else R.string.mb)
    )
}
