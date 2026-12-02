package es.pile.features.settings.ui.localAI

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import es.pile.R
import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.llm.LlmModel
import es.pile.core.domain.models.llm.LlmModelState
import es.pile.core.domain.models.ocr.OcrModelGroup
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.ui.theme.PileTheme
import es.pile.core.ui.util.UiText
import es.pile.core.ui.util.checkNotificationPermissionState
import es.pile.core.ui.util.openAppNotificationSettings
import es.pile.features.settings.ui.composables.ItemPosition
import es.pile.features.settings.ui.composables.SettingsCheckboxItem
import es.pile.features.settings.ui.composables.SettingsItem
import es.pile.features.settings.ui.composables.SettingsRadioItem
import es.pile.features.settings.ui.composables.SettingsSection
import es.pile.features.settings.ui.composables.SettingsTopBar
import es.pile.features.settings.utils.formatModelSize
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingsLocalAIScreen(
    viewModel: SettingsLocalAIViewModel = koinViewModel(),
    navigateToManageModels: () -> Unit,
    popBackStack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    NotificationPermissionSideEffects(viewModel)

    SettingsLocalAIContent(
        state = state,
        onEvent = { event ->
            when (event) {
                is SettingsLocalAIEvent.OnBackClicked -> popBackStack()
                is SettingsLocalAIEvent.OnNavigateToManageModels -> navigateToManageModels()
                else -> viewModel.handleEvent(event)
            }
        }
    )
}

@Preview
@Composable
private fun SettingsLocalAIPrev() {
    PileTheme {
        SettingsLocalAIContent(
            state = SettingsLocalAIState(
                isAIEnabled = true,
                ocrModelGroupsState = listOf(
                    OcrModelGroupState(
                        group = OcrModelGroup(
                            id = "latin",
                            languageCodes = listOf("es", "en", "ca"),
                            sizeInMb = 100f
                        ),
                        isDownloaded = true,
                        isSelected = true
                    ),
                    OcrModelGroupState(
                        group = OcrModelGroup(
                            id = "english",
                            languageCodes = listOf("en"),
                            sizeInMb = 180f
                        ),
                        isDownloaded = true,
                        isSelected = false,
                        downloadState = DownloadState.Error(UiText.DynamicString(""))
                    ),
                    OcrModelGroupState(
                        group = OcrModelGroup(
                            id = "chinese",
                            languageCodes = listOf("zh"),
                            sizeInMb = 340f
                        ),
                        isDownloaded = false,
                        isSelected = false
                    )
                ),
                recommendedLanguageCodes = listOf("ht", "zh"),
                llmModelsState = listOf(
                    LlmModelState(
                        model = LlmModel(
                            id = "",
                            name = "Quen 0.6B",
                            sizeInMb = 600f,
                            downloadUrl = "",
                            isRecommended = true
                        ),
                        isDownloaded = true,
                        isSelected = true,
                    ),
                    LlmModelState(
                        model = LlmModel(
                            id = "",
                            name = "Gemma 4 E2B",
                            sizeInMb = 2600f,
                            downloadUrl = "",
                            isRecommended = true
                        ),
                        isDownloaded = true,
                        isSelected = false,
                    )
                )
            ),
            onEvent = {}
        )
    }
}

@Composable
private fun SettingsLocalAIContent(
    modifier: Modifier = Modifier,
    state: SettingsLocalAIState,
    onEvent: (SettingsLocalAIEvent) -> Unit
) {
    val context = LocalContext.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() } // TODO: Show errors better

    LaunchedEffect(state.ocrModelGroupsState, state.llmModelsState) {
        val ocrError =
            state.ocrModelGroupsState.firstOrNull { it.downloadState is DownloadState.Error }
        if (ocrError != null) {
            val errorMessage = (ocrError.downloadState as DownloadState.Error).message.asString(context)
            snackbarHostState.showSnackbar(message = errorMessage)
        }

        val llmError = state.llmModelsState.firstOrNull { it.downloadState is DownloadState.Error }
        if (llmError != null) {
            val errorMessage = (llmError.downloadState as DownloadState.Error).message.asString(context)
            snackbarHostState.showSnackbar(message = errorMessage)
        }
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Horizontal),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.local_ai_features),
                popBackStack = { onEvent(SettingsLocalAIEvent.OnBackClicked) },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        val layoutDirection = LocalLayoutDirection.current

        Column(
            modifier = Modifier
                .padding(
                    top = innerPadding.calculateTopPadding(),
                    start = innerPadding.calculateStartPadding(layoutDirection),
                    end = innerPadding.calculateEndPadding(layoutDirection)
                )
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.local_ai_features_body),
                style = MaterialTheme.typography.bodyMedium
            )

            val cardContainerColor by animateColorAsState(
                targetValue = if (state.isAIEnabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                label = "containerColor"
            )
            val cardContentColor by animateColorAsState(
                targetValue = if (state.isAIEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                label = "containerColor"
            )
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                shape = CircleShape,
                onClick = { onEvent(SettingsLocalAIEvent.OnUseAIClicked) },
                colors = CardDefaults.cardColors(
                    containerColor = cardContainerColor,
                    contentColor = cardContentColor
                )
            ) {
                Row(
                    modifier = Modifier
                        .padding(
                            start = 32.dp,
                            end = 20.dp,
                            top = 16.dp,
                            bottom = 16.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.use_ai_features),
                        style = MaterialTheme.typography.titleMedium
                    )

                    Spacer(Modifier.weight(1f))

                    Switch(
                        checked = state.isAIEnabled,
                        onCheckedChange = { onEvent(SettingsLocalAIEvent.OnUseAIClicked) }
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.ocr_languages)) {
                state.ocrModelGroupsState.forEachIndexed { index, modelGroupState ->
                    val position = when (index) {
                        0 -> ItemPosition.TOP
                        state.ocrModelGroupsState.lastIndex -> ItemPosition.BOTTOM
                        else -> ItemPosition.MIDDLE
                    }

                    val isRecommended =
                        modelGroupState.group.languageCodes.any { it in state.recommendedLanguageCodes }
                    OcrLanguageItem(
                        itemPosition = position,
                        modelGroupState = modelGroupState,
                        enabled = state.isAIEnabled,
                        isRecommended = isRecommended,
                        deviceLanguageCodes = state.recommendedLanguageCodes,
                        checked = modelGroupState.isSelected,
                        onLanguageClicked = {
                            onEvent(SettingsLocalAIEvent.OnOcrModelGroupClicked(modelGroupState.group.id))
                        }
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.llm_models)) {
                state.llmModelsState.forEachIndexed { index, modelState ->
                    val position = when (index) {
                        0 -> ItemPosition.TOP
                        state.llmModelsState.lastIndex -> ItemPosition.BOTTOM
                        else -> ItemPosition.MIDDLE
                    }

                    LlmModelItem(
                        itemPosition = position,
                        modelState = modelState,
                        enabled = state.isAIEnabled,
                        selected = modelState.isSelected,
                        onLanguageClicked = {
                            onEvent(SettingsLocalAIEvent.OnLlmModelClicked(modelState.model.id))
                        }
                    )
                }
            }

            SettingsSection(title = stringResource(R.string.data)) {
                SettingsItem(
                    itemPosition = ItemPosition.SINGLE,
                    title = stringResource(R.string.manage_downloaded_language_models),
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null
                        )
                    },
                    onAction = { onEvent(SettingsLocalAIEvent.OnNavigateToManageModels) }
                )
            }
        }
    }

    if (state.showNotificationPermissionDialog) {
        NotificationPermissionDialog(
            onDismissRequest = {
                onEvent(SettingsLocalAIEvent.OnNotificationPermissionDialogDismiss)
            },
            onConfirm = {
                onEvent(SettingsLocalAIEvent.OnNotificationPermissionDialogConfirm)
            }
        )
    }
}

@Composable
private fun NotificationPermissionSideEffects(viewModel: SettingsLocalAIViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { _ ->
            val permissionState = context.checkNotificationPermissionState()
            viewModel.handleEvent(
                SettingsLocalAIEvent.OnPermissionInfoUpdated(
                    isGranted = permissionState.isGranted,
                    shouldShowRationale = permissionState.shouldShowRationale
                )
            )
        }
    )

    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.navigationEffect.collect { effect ->
                when (effect) {
                    SettingsLocalAINavigationEffect.RequestNotificationPermission -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }

                    SettingsLocalAINavigationEffect.NavigateToAppSettings -> {
                        context.openAppNotificationSettings()
                    }
                }
            }
        }
    }

    LifecycleResumeEffect(Unit) {
        val permissionState = context.checkNotificationPermissionState()
        viewModel.handleEvent(
            SettingsLocalAIEvent.OnPermissionInfoUpdated(
                isGranted = permissionState.isGranted,
                shouldShowRationale = permissionState.shouldShowRationale
            )
        )
        onPauseOrDispose { }
    }
}

@Composable
private fun OcrLanguageItem(
    itemPosition: ItemPosition,
    modelGroupState: OcrModelGroupState,
    enabled: Boolean,
    isRecommended: Boolean,
    deviceLanguageCodes: List<String>,
    checked: Boolean,
    onLanguageClicked: () -> Unit
) {
    val sizeText = formatModelSize(modelGroupState.group.sizeInMb)

    val subtitle = if (isRecommended) {
        stringResource(
            R.string.model_subtitle_with_tag, sizeText, stringResource(R.string.recommended_for_you)
        )
    } else {
        sizeText
    }

    SettingsCheckboxItem(
        enabled = enabled,
        itemPosition = itemPosition,
        title = modelGroupState.group.getDisplayName(deviceLanguageCodes),
        subtitle = subtitle,
        checked = checked,
        progress = (modelGroupState.downloadState as? DownloadState.Downloading)?.progress,
        onAction = onLanguageClicked,
        hasError = modelGroupState.downloadState is DownloadState.Error
    )
}

@Composable
private fun LlmModelItem(
    itemPosition: ItemPosition,
    modelState: LlmModelState,
    enabled: Boolean,
    selected: Boolean,
    onLanguageClicked: () -> Unit
) {
    val sizeText = formatModelSize(modelState.model.sizeInMb)

    val subtitle = if (modelState.model.isRecommended) {
        stringResource(
            R.string.model_subtitle_with_tag, sizeText, stringResource(R.string.recommended_for_you)
        )
    } else {
        sizeText
    }

    SettingsRadioItem(
        enabled = enabled,
        itemPosition = itemPosition,
        title = modelState.model.name,
        subtitle = subtitle,
        selected = selected,
        progress = (modelState.downloadState as? DownloadState.Downloading)?.progress,
        onAction = onLanguageClicked,
        hasError = modelState.downloadState is DownloadState.Error
    )
}

@Composable
private fun NotificationPermissionDialog(
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(stringResource(R.string.notification_permission_title)) },
        text = { Text(stringResource(R.string.notification_permission_rationale)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.grant))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text(stringResource(R.string.no_thanks))
            }
        }
    )
}
