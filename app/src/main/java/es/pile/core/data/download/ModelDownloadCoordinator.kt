package es.pile.core.data.download


import es.pile.R
import es.pile.core.domain.models.DownloadState
import es.pile.core.ui.util.UiText
import es.pile.core.utils.DownloadNotificationHelper
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Coordinates the download process of AI models, managing their internal state and user-facing notifications.
 * 
 * This class acts as a central hub for tracking which models are currently downloading, have succeeded, 
 * or have failed. It prevents concurrent downloads of the same model and seamlessly integrates with 
 * [DownloadNotificationHelper] to provide system notifications during the lifecycle of the download.
 *
 * @property ioDispatcher The [CoroutineDispatcher] used for coordinating the state updates and notifications.
 */
class ModelDownloadCoordinator(
    private val notificationHelper: DownloadNotificationHelper,
    private val ioDispatcher: CoroutineDispatcher
) {
    private val _downloadStates = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    
    /**
     * A reactive [StateFlow] exposing a map of model IDs to their current [DownloadState].
     * Can be combined with other flows to construct rich UI states representing the model availability.
     */
    val downloadStates: StateFlow<Map<String, DownloadState>> = _downloadStates.asStateFlow()

    /**
     * Initiates and manages a download process for a specific model.
     * 
     * If a download for the given [id] is already in progress, this method will return immediately.
     * It updates the internal state to [DownloadState.Downloading], shows a progress notification, 
     * and executes the [downloadBlock]. Upon success, failure, or cancellation, it updates both 
     * the state and the system notification accordingly.
     *
     * @param id The unique identifier for the model being downloaded.
     * @param displayName The human-readable name of the model to show in notifications.
     * @param onCompleted An optional callback invoked immediately after the [downloadBlock] finishes successfully.
     * @param downloadBlock The suspending block that actually performs the download. It provides an `onProgress` callback expecting values from 0.0 to 1.0.
     */
    suspend fun runDownload(
        id: String,
        displayName: String,
        onCompleted: suspend () -> Unit = {},
        downloadBlock: suspend (onProgress: (Float) -> Unit) -> Unit
    ) = withContext(ioDispatcher) {
        if (_downloadStates.value[id] is DownloadState.Downloading) return@withContext

        val notificationId = id.hashCode()
        _downloadStates.update { it + (id to DownloadState.Downloading(0f)) }
        notificationHelper.showProgress(
            id = notificationId,
            title = UiText.StringResource(R.string.notification_downloading_model, displayName),
            progress = 0
        )

        try {
            downloadBlock { progress ->
                val progressInt = (progress * 100).toInt()
                _downloadStates.update { it + (id to DownloadState.Downloading(progress)) }
                notificationHelper.showProgress(
                    id = notificationId,
                    title = UiText.StringResource(R.string.notification_downloading_model, displayName),
                    progress = progressInt
                )
            }

            onCompleted()
            _downloadStates.update { it + (id to DownloadState.Success) }
            notificationHelper.showSuccess(
                id = notificationId,
                title = UiText.StringResource(R.string.notification_downloaded_model, displayName)
            )
        } catch (e: CancellationException) {
            notificationHelper.cancel(notificationId)
            _downloadStates.update { it - id }
            throw e
        } catch (e: Exception) {
            Napier.e("Model download failed for $id", e)
            val errorMessage = e.message ?: "Unknown error: ${e.javaClass.simpleName}"
            _downloadStates.update { it + (id to DownloadState.Error(UiText.DynamicString(errorMessage))) }
            notificationHelper.showError(
                id = notificationId,
                title = UiText.StringResource(R.string.notification_error_downloading_model, displayName),
                error = UiText.DynamicString(errorMessage)
            )
        }
    }

    /**
     * Manually marks a model download as successful.
     * Useful when a model is verified to already exist on disk, bypassing the actual download process.
     *
     * @param id The unique identifier of the model.
     */
    fun markSuccess(id: String) {
        _downloadStates.update { it + (id to DownloadState.Success) }
    }

    /**
     * Clears the download state for a specific model.
     * Typically called when a model is deleted or its state needs to be reset.
     *
     * @param id The unique identifier of the model to clear.
     */
    fun clear(id: String) {
        _downloadStates.update { it - id }
    }
}
