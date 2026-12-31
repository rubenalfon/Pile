package es.pile.features.settings.ui.manageModels

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment.Companion.Center
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import es.pile.R
import es.pile.core.domain.models.llm.LlmModel
import es.pile.core.domain.models.llm.LlmModelState
import es.pile.core.domain.models.ocr.OcrModelGroup
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.ui.theme.PileTheme
import es.pile.features.settings.ui.composables.ItemPosition
import es.pile.features.settings.ui.composables.SettingsItem
import es.pile.features.settings.ui.composables.SettingsSection
import es.pile.features.settings.ui.composables.SettingsTopBar
import es.pile.features.settings.ui.localAI.SettingsLocalAIEvent
import es.pile.features.settings.ui.localAI.SettingsLocalAIState
import es.pile.features.settings.ui.localAI.SettingsLocalAIViewModel
import es.pile.features.settings.utils.formatModelSize
import org.koin.androidx.compose.koinViewModel

@Composable
fun SettingsManageModelsScreen(
    viewModel: SettingsLocalAIViewModel = koinViewModel(),
    popBackStack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    SettingsManageModelsContent(
        state = state,
        onEvent = { event ->
            when (event) {
                is SettingsLocalAIEvent.OnBackClicked -> popBackStack()
                else -> viewModel.handleEvent(event)
            }
        }
    )
}

@Preview(locale = "ES")
@Composable
private fun SettingsManageModelsPrev() {
    PileTheme {
        SettingsManageModelsContent(
            state = SettingsLocalAIState(
                isAIEnabled = true,
                ocrModelGroupsState = listOf(
                    OcrModelGroupState(
                        group = OcrModelGroup(
                            id = "latin",
                            languageCodes = listOf("es"),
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
                        isSelected = false
                    ),
                    OcrModelGroupState(
                        group = OcrModelGroup(
                            id = "chinese",
                            languageCodes = listOf("zh"),
                            sizeInMb = 340f
                        ),
                        isDownloaded = false,
                        isSelected = false
                    ),
                ),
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

@Preview()
@Composable
private fun SettingsManageModelsPrevEmpty() {
    PileTheme {
        SettingsManageModelsContent(
            state = SettingsLocalAIState(),
            onEvent = {}
        )
    }
}

@Composable
internal fun SettingsManageModelsContent(
    modifier: Modifier = Modifier,
    state: SettingsLocalAIState,
    onEvent: (SettingsLocalAIEvent) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()

    val downloadedOcr = state.ocrModelGroupsState.filter { it.isDownloaded }
    val downloadedLlms = state.llmModelsState.filter { it.isDownloaded }
    val isEmpty = downloadedOcr.isEmpty() && downloadedLlms.isEmpty()

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets.displayCutout,
        topBar = {
            SettingsTopBar(
                title = stringResource(R.string.downloaded_language_models),
                popBackStack = { onEvent(SettingsLocalAIEvent.OnBackClicked) },
                scrollBehavior = scrollBehavior,
                actions = {
                    if (!isEmpty) {
                        IconButton(onClick = { onEvent(SettingsLocalAIEvent.OnShowDeleteAllModelsDialog) }) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.delete_all_models)
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (isEmpty) {
            ManageModelsEmptyState(Modifier.padding(padding))
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (downloadedOcr.isNotEmpty()) {
                SettingsSection(title = stringResource(R.string.ocr_languages)) {
                    downloadedOcr.forEachIndexed { index, modelGroupState ->
                        val position = if (downloadedOcr.size == 1) ItemPosition.SINGLE
                        else when (index) {
                            0 -> ItemPosition.TOP
                            downloadedOcr.lastIndex -> ItemPosition.BOTTOM
                            else -> ItemPosition.MIDDLE
                        }

                        OcrLanguageItem(
                            itemPosition = position,
                            modelGroup = modelGroupState.group,
                            deviceLanguageCodes = state.recommendedLanguageCodes,
                            isInUse = modelGroupState.isSelected,
                            onLanguageClicked = {
                                onEvent(SettingsLocalAIEvent.OnDeleteAiModel(modelGroupState.group.id))
                            }
                        )
                    }
                }
            }

            if (downloadedLlms.isNotEmpty()) {
                SettingsSection(title = stringResource(R.string.llm_models)) {
                    downloadedLlms.forEachIndexed { index, modelState ->
                        val position = if (downloadedLlms.size == 1) ItemPosition.SINGLE
                        else when (index) {
                            0 -> ItemPosition.TOP
                            downloadedLlms.lastIndex -> ItemPosition.BOTTOM
                            else -> ItemPosition.MIDDLE
                        }

                        LlmModelManageItem(
                            itemPosition = position,
                            modelState = modelState,
                            onLanguageClicked = {
                                onEvent(SettingsLocalAIEvent.OnDeleteAiModel(modelState.model.id))
                            }
                        )
                    }
                }
            }
        }
    }

    if (state.showDeleteAiModelDialog) DeleteModelDialog(onEvent)

    if (state.showDeleteAllModelsDialog) DeleteAllModelsDialog(onEvent)
}

@Composable
private fun OcrLanguageItem(
    itemPosition: ItemPosition,
    modelGroup: OcrModelGroup,
    deviceLanguageCodes: List<String>,
    isInUse: Boolean,
    onLanguageClicked: () -> Unit
) {
    val sizeText = formatModelSize(modelGroup.sizeInMb)

    val subtitle = if (isInUse) {
        stringResource(
            R.string.model_subtitle_with_tag, sizeText, stringResource(R.string.in_use)
        )
    } else {
        sizeText
    }

    SettingsItem(
        itemPosition = itemPosition,
        title = modelGroup.getDisplayName(deviceLanguageCodes),
        subtitle = subtitle,
        trailingIcon = {
            IconButton(onClick = onLanguageClicked) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null
                )
            }
        },
        onAction = {}
    )
}

@Composable
private fun LlmModelManageItem(
    itemPosition: ItemPosition,
    modelState: LlmModelState,
    onLanguageClicked: () -> Unit
) {
    val sizeText = formatModelSize(modelState.model.sizeInMb)

    val subtitle = if (modelState.isSelected) {
        stringResource(
            R.string.model_subtitle_with_tag, sizeText, stringResource(R.string.in_use)
        )
    } else {
        sizeText
    }

    SettingsItem(
        itemPosition = itemPosition,
        title = modelState.model.name,
        subtitle = subtitle,
        trailingIcon = {
            IconButton(onClick = onLanguageClicked) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = null
                )
            }
        },
        onAction = {}
    )
}

@Composable
private fun ManageModelsEmptyState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Center
    ) {
        Column(
            horizontalAlignment = CenterHorizontally,
            modifier = Modifier.padding(top = 16.dp)
        ) {
            Icon(
                painter = rememberVectorPainter(Icons.Outlined.Translate),
                contentDescription = null,
                modifier = Modifier.size(60.dp),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
            )

            Spacer(Modifier.height(16.dp))

            Text(
                text = stringResource(R.string.no_downloaded_language_models),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun DeleteModelDialog(onEvent: (SettingsLocalAIEvent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onEvent(SettingsLocalAIEvent.OnDismissDeleteAiModel) },
        title = { Text(stringResource(R.string.delete_model_title)) },
        text = { Text(stringResource(R.string.delete_model_body)) },
        confirmButton = {
            TextButton(onClick = {
                onEvent(SettingsLocalAIEvent.OnConfirmDeleteAiModel)
            }) {
                Text(stringResource(R.string.delete))
            }
        },
        dismissButton = {
            TextButton(onClick = { onEvent(SettingsLocalAIEvent.OnDismissDeleteAiModel) }) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun DeleteAllModelsDialog(onEvent: (SettingsLocalAIEvent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onEvent(SettingsLocalAIEvent.OnDismissDeleteAllModelsDialog) },
        title = { Text(stringResource(R.string.delete_all_models_title)) },
        text = { Text(stringResource(R.string.delete_all_models_body)) },
        confirmButton = {
            TextButton(onClick = {
                onEvent(SettingsLocalAIEvent.OnDeleteAllModels)
            }) {
                Text(stringResource(R.string.delete))
            }
        },
        dismissButton = {
            TextButton(onClick = { onEvent(SettingsLocalAIEvent.OnDismissDeleteAllModelsDialog) }) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
