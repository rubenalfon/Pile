package es.pile.features.settings.ui.localAI

import es.pile.core.domain.models.llm.LlmModelState
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.ui.util.UiText

data class SettingsLocalAIState(
    val isAIEnabled: Boolean = false,

    val ocrModelGroupsState: List<OcrModelGroupState> = emptyList(),
    val llmModelsState: List<LlmModelState> = emptyList(),
    val recommendedLanguageCodes: List<String> = emptyList(),

    val hasNotificationPermission: Boolean = true,
    val hasRequestedNotificationPermission: Boolean = false,
    val isNotificationPermissionPermanentlyDenied: Boolean = false,
    val showNotificationPermissionDialog: Boolean = false,

    val showDeleteAiModelDialog: Boolean = false,
    val showDeleteAllModelsDialog: Boolean = false,

    val snackbarMessage: UiText? = null,
)

sealed interface SettingsLocalAIEvent {
    data object OnBackClicked : SettingsLocalAIEvent
    data object OnNavigateToManageModels : SettingsLocalAIEvent

    data object OnUseAIClicked : SettingsLocalAIEvent

    data class OnOcrModelGroupClicked(val modelGroupId: String) : SettingsLocalAIEvent
    data class OnLlmModelClicked(val modelId: String) : SettingsLocalAIEvent
    data class OnDeleteAiModel(val modelId: String) : SettingsLocalAIEvent
    data object OnConfirmDeleteAiModel : SettingsLocalAIEvent
    data object OnDismissDeleteAiModel : SettingsLocalAIEvent

    data object OnShowDeleteAllModelsDialog : SettingsLocalAIEvent
    data object OnDismissDeleteAllModelsDialog : SettingsLocalAIEvent
    data object OnDeleteAllModels : SettingsLocalAIEvent

    data class OnPermissionInfoUpdated(val isGranted: Boolean, val shouldShowRationale: Boolean) : SettingsLocalAIEvent
    data object OnNotificationPermissionDialogConfirm : SettingsLocalAIEvent
    data object OnNotificationPermissionDialogDismiss : SettingsLocalAIEvent

    data object OnSnackbarMessageShown : SettingsLocalAIEvent
}

sealed interface SettingsLocalAINavigationEffect {
    data object RequestNotificationPermission : SettingsLocalAINavigationEffect
    data object NavigateToAppSettings : SettingsLocalAINavigationEffect
}
