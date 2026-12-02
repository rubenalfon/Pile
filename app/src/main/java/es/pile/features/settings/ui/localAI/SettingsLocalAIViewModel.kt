package es.pile.features.settings.ui.localAI

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.domain.providers.DeviceLocaleProvider
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.core.domain.repositories.OcrModelRepository
import es.pile.core.domain.repositories.SettingsRepository
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SettingsLocalAIViewModel(
    private val settingsRepository: SettingsRepository,
    private val ocrModelRepository: OcrModelRepository,
    private val llmModelRepository: LlmModelRepository,
    private val deviceLocaleProvider: DeviceLocaleProvider
) : ViewModel() {
    private val _state = MutableStateFlow(SettingsLocalAIState())
    val state: StateFlow<SettingsLocalAIState> = _state.asStateFlow()

    private val _navigationEffect = MutableSharedFlow<SettingsLocalAINavigationEffect>()
    val navigationEffect: SharedFlow<SettingsLocalAINavigationEffect> =
        _navigationEffect.asSharedFlow()

    private var aiModelIdToDelete: String? = null

    init {
        viewModelScope.launch {
            val recommendedLanguageCodes = deviceLocaleProvider.getLanguageCodes()
            val recommendedLanguageCodesSet = recommendedLanguageCodes.toSet()

            combine(
                settingsRepository.userSettings,
                ocrModelRepository.ocrModelGroupsState,
                llmModelRepository.llmModelsState
            ) { userSettings, modelGroupStates, llmModels ->
                val sortedModelGroupStates = modelGroupStates.sortedWith(
                    compareByDescending<OcrModelGroupState> { item ->
                        item.group.languageCodes.any { it in recommendedLanguageCodesSet }
                    }.thenBy { it.group.getDisplayName(recommendedLanguageCodes) }
                )

                Triple(userSettings.isLocalAiEnabled, sortedModelGroupStates, llmModels)
            }.collect { (isAIEnabled, sortedModelGroupStates, llmModels) ->
                _state.update { current ->
                    current.copy(
                        isAIEnabled = isAIEnabled,
                        ocrModelGroupsState = sortedModelGroupStates,
                        llmModelsState = llmModels,
                        recommendedLanguageCodes = recommendedLanguageCodes
                    )
                }
            }


        }
    }

    fun handleEvent(event: SettingsLocalAIEvent) {
        when (event) {
            SettingsLocalAIEvent.OnBackClicked -> {}
            SettingsLocalAIEvent.OnNavigateToManageModels -> {}

            SettingsLocalAIEvent.OnUseAIClicked -> {
                viewModelScope.launch {
                    val currentState = settingsRepository.userSettings.first().isLocalAiEnabled
                    settingsRepository.updateLocalAi(!currentState)
                }
            }

            is SettingsLocalAIEvent.OnOcrModelGroupClicked -> {
                selectOcrModelGroup(event.modelGroupId)
            }

            is SettingsLocalAIEvent.OnLlmModelClicked -> selectLlmModel(event.modelId)


            is SettingsLocalAIEvent.OnDeleteAiModel -> {
                aiModelIdToDelete = event.modelId
                _state.update { it.copy(showDeleteAiModelDialog = true) }
            }

            SettingsLocalAIEvent.OnConfirmDeleteAiModel -> {
                _state.update { it.copy(showDeleteAiModelDialog = false) }
                deleteAiModel()
            }

            SettingsLocalAIEvent.OnDismissDeleteAiModel -> {
                aiModelIdToDelete = null
                _state.update { it.copy(showDeleteAiModelDialog = false) }
            }

            SettingsLocalAIEvent.OnShowDeleteAllModelsDialog -> {
                _state.update { it.copy(showDeleteAllModelsDialog = true) }
            }

            SettingsLocalAIEvent.OnDismissDeleteAllModelsDialog -> {
                _state.update { it.copy(showDeleteAllModelsDialog = false) }
            }

            SettingsLocalAIEvent.OnDeleteAllModels -> {
                _state.update { it.copy(showDeleteAllModelsDialog = false) }
                deleteAllModels()
            }

            is SettingsLocalAIEvent.OnPermissionInfoUpdated -> {
                _state.update {
                    it.copy(
                        hasNotificationPermission = event.isGranted,
                        isNotificationPermissionPermanentlyDenied = event.shouldShowRationale
                    )
                }
            }

            SettingsLocalAIEvent.OnNotificationPermissionDialogConfirm -> {
                _state.update { it.copy(showNotificationPermissionDialog = false) }

                viewModelScope.launch {
                    if (state.value.isNotificationPermissionPermanentlyDenied) {
                        _navigationEffect.emit(SettingsLocalAINavigationEffect.RequestNotificationPermission)
                    } else {
                        _navigationEffect.emit(SettingsLocalAINavigationEffect.NavigateToAppSettings)
                    }
                }
            }

            SettingsLocalAIEvent.OnNotificationPermissionDialogDismiss -> {
                _state.update { it.copy(showNotificationPermissionDialog = false) }
            }
        }
    }

    private fun selectOcrModelGroup(modelGroupId: String) {
        viewModelScope.launch {
            val ocrModelGroupState =
                state.value.ocrModelGroupsState.find { it.group.id == modelGroupId }
                    ?: return@launch

            if (ocrModelGroupState.isDownloaded) {
                ocrModelRepository.toggleModelGroupSelection(modelGroupId)
            } else if (ocrModelGroupState.downloadState !is DownloadState.Downloading) {
                checkNotificationPermission()
                ocrModelRepository.downloadModel(modelGroupId)
            }
        }
    }

    private fun selectLlmModel(modelId: String) {
        viewModelScope.launch {
            val llmModelState =
                state.value.llmModelsState.find { it.model.id == modelId } ?: return@launch

            if (llmModelState.isDownloaded) {
                llmModelRepository.selectModel(modelId)
            } else if (llmModelState.downloadState !is DownloadState.Downloading) {
                checkNotificationPermission()
                llmModelRepository.downloadModel(modelId)
            }
        }
    }

    private suspend fun checkNotificationPermission() {
        val currentState = _state.value
        if (!currentState.hasNotificationPermission && !currentState.hasRequestedNotificationPermission) {
            _state.update { it.copy(hasRequestedNotificationPermission = true) }
            if (currentState.isNotificationPermissionPermanentlyDenied) {
                _state.update { it.copy(showNotificationPermissionDialog = true) }
            } else {
                _navigationEffect.emit(SettingsLocalAINavigationEffect.RequestNotificationPermission)
            }
        }
    }

    private fun deleteAiModel() {
        val modelIdToDelete = aiModelIdToDelete ?: return
        val state = state.value

        if (state.ocrModelGroupsState.any { it.group.id == modelIdToDelete }) {
            deleteOcrModelGroup(modelIdToDelete)
        } else if (state.llmModelsState.any { it.model.id == modelIdToDelete }) {
            deleteLlmModel(modelIdToDelete)
        }

        aiModelIdToDelete = null
    }

    private fun deleteOcrModelGroup(modelGroupId: String) {
        viewModelScope.launch {
            ocrModelRepository.deleteModel(modelGroupId)
        }
    }

    private fun deleteLlmModel(modelId: String) {
        viewModelScope.launch {
            llmModelRepository.deleteModel(modelId)
        }
    }

    private fun deleteAllModels() {
        viewModelScope.launch {
            val downloadedOcr = state.value.ocrModelGroupsState.filter { it.isDownloaded }
            val downloadedLlm = state.value.llmModelsState.filter { it.isDownloaded }
            downloadedOcr.forEach { ocrModelRepository.deleteModel(it.group.id) }
            downloadedLlm.forEach { llmModelRepository.deleteModel(it.model.id) }
        }
    }
}
