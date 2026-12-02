package es.pile.core.domain.models

import es.pile.core.ui.util.UiText

/**
 * Represents the current state of a download process.
 */
sealed class DownloadState {
    /**
     * Initial state when no download is active.
     */
    object Idle : DownloadState()

    /**
     * State emitted while downloading model assets.
     *
     * @property progress A value between 0.0 and 1.0 indicating overall download completion percentage.
     */
    data class Downloading(val progress: Float) : DownloadState()

    /**
     * State emitted when all requested model files have been downloaded successfully.
     */
    object Success : DownloadState()

    /**
     * State emitted when an error occurs during model downloading.
     *
     * @property message A human-readable error message explaining the failure cause.
     */
    data class Error(val message: UiText) : DownloadState()
}
