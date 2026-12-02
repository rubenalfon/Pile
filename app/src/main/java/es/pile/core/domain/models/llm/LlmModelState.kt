package es.pile.core.domain.models.llm

import es.pile.core.domain.models.DownloadState

/**
 * Represents the current state of a Large Language Model (LLM) on the user's device.
 *
 * @property model The [LlmModel] information.
 * @property isDownloaded True if the model file is successfully downloaded and available on device.
 * @property isSelected True if the user has selected this model to be used for local AI features.
 * @property downloadState Current state of the download process, if any.
 */
data class LlmModelState(
    val model: LlmModel,
    val isDownloaded: Boolean = false,
    val isSelected: Boolean = false,
    val downloadState: DownloadState = DownloadState.Idle
)
