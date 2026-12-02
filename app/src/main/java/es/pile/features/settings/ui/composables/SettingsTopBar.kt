package es.pile.features.settings.ui.composables

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import es.pile.R
import es.pile.core.ui.theme.PileTheme

@Preview
@Composable
private fun SettingsTopBarPreview() {
    PileTheme {
        SettingsTopBar(
            title = "Settings",
            popBackStack = {},
            modifier = Modifier,
            scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        )
    }
}


@Composable
fun SettingsTopBar(
    modifier: Modifier = Modifier,
    title: String,
    popBackStack: () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
    scrollBehavior: TopAppBarScrollBehavior
) {
    LargeFlexibleTopAppBar(
        modifier = modifier,
        title = { Text(title) },
        navigationIcon = {
            IconButton(onClick = popBackStack) {
                Icon(
                    painter = painterResource(R.drawable.arrow_back_24px),
                    contentDescription = stringResource(R.string.return_)
                )
            }
        },
        actions = {
            if (actions != null) {
                actions()
            }
        },
        scrollBehavior = scrollBehavior
    )
}