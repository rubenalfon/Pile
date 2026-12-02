package es.pile.core.domain.models

import kotlinx.serialization.Serializable

@Serializable
data class UserSettings(
    val theme: AppTheme = AppTheme.SYSTEM,
    val isMaterialColor: Boolean = true,

    val imageResolution: ImageResolution = ImageResolution.ORIGINAL,

    val isLocalAiEnabled: Boolean = false,
    val selectedLlmModelId: String? = null,
    val selectedOcrModelGroups: Set<String> = emptySet(),

    val selectedBackupProviderName: String? = null,
    val isBackupOverCellularEnabled: Boolean = false,
    val isBackupEncryptionEnabled: Boolean = false,
    val lastSyncTimestamp: Long? = null
)