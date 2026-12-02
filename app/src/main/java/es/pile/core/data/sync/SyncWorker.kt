package es.pile.core.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import es.pile.core.data.backup.EncryptionKeyRequiredException
import es.pile.core.data.backup.EncryptionStateMismatchException
import es.pile.core.data.backup.InvalidEncryptionKeyException
import es.pile.core.domain.models.SyncState
import es.pile.core.domain.usecases.sync.PerformSyncUseCase
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent

/**
 * Background worker responsible for synchronizing local data with the configured backup provider.
 *
 * Delegates synchronization logic to [PerformSyncUseCase], publishing intermediate [SyncState]
 * progress updates via [setProgress]. Transient network errors trigger [Result.retry], while
 * encryption or non-recoverable errors terminate with [Result.failure] and structured error data.
 */
class SyncWorker(
    context: Context,
    params: WorkerParameters,
    private val performSyncUseCase: PerformSyncUseCase
) : CoroutineWorker(context, params), KoinComponent {

    /**
     * Executes the synchronization workflow and maps its outcome to a WorkManager [Result].
     *
     * @return [Result.success] if synchronization completes, [Result.retry] on transient network
     * errors, or [Result.failure] with [ERROR_TYPE_KEY] and [ERROR_MESSAGE_KEY] (plus
     * [IS_CLOUD_ENCRYPTED] on encryption state mismatches) for non-retryable failures.
     */
    override suspend fun doWork(): Result {
        val result = performSyncUseCase { state ->
            val progress = when (state) {
                SyncState.Downloading -> STATE_DOWNLOADING
                SyncState.Uploading -> STATE_UPLOADING
                else -> STATE_SYNCING
            }

            runBlocking {
                setProgress(workDataOf(PROGRESS_STATE_KEY to progress))
            }
        }

        return result.fold(
            onSuccess = { Result.success() },
            onFailure = { error ->
                if (isNetworkError(error)) {
                    Result.retry()
                } else {
                    val errorType = when (error) {
                        is EncryptionKeyRequiredException -> ERROR_TYPE_KEY_REQUIRED
                        is InvalidEncryptionKeyException -> ERROR_TYPE_INVALID_KEY
                        is EncryptionStateMismatchException -> {
                            val outputData = workDataOf(
                                ERROR_TYPE_KEY to ERROR_TYPE_ENCRYPTION_MISMATCH,
                                IS_CLOUD_ENCRYPTED to error.isCloudEncrypted,
                                ERROR_MESSAGE_KEY to (error.message ?: "Sync failed")
                            )
                            return@fold Result.failure(outputData)
                        }
                        else -> ERROR_TYPE_GENERIC
                    }
                    val outputData = workDataOf(
                        ERROR_TYPE_KEY to errorType,
                        ERROR_MESSAGE_KEY to (error.message ?: "Sync failed")
                    )
                    Result.failure(outputData)
                }
            }
        )
    }

    private fun isNetworkError(throwable: Throwable): Boolean {
        return throwable is java.net.UnknownHostException ||
                throwable is java.net.ConnectException ||
                throwable is java.net.SocketTimeoutException ||
                throwable is java.io.IOException && !isDiskError(throwable)
    }

    private fun isDiskError(throwable: Throwable): Boolean {
        val message = throwable.message?.lowercase() ?: ""
        return message.contains("disk full") || message.contains("no space")
    }

    /**
     * Constants for [SyncWorker] scheduling, progress reporting, and failure output data.
     */
    companion object {
        /** Unique work name used to enqueue and observe synchronization work. */
        const val WORK_NAME = "SyncWorker"

        /** Progress data key holding the current synchronization phase. */
        const val PROGRESS_STATE_KEY = "STATE"

        /** Progress value indicating remote changes are being downloaded. */
        const val STATE_DOWNLOADING = "DOWNLOADING"

        /** Progress value indicating local changes are being uploaded. */
        const val STATE_UPLOADING = "UPLOADING"

        /** Progress value indicating a general synchronization step is in progress. */
        const val STATE_SYNCING = "SYNCING"

        /** Output data key indicating whether the remote backup is encrypted on a state mismatch. */
        const val IS_CLOUD_ENCRYPTED = "CLOUD_ENCRYPTED"

        /** Output data key classifying the synchronization failure reason. */
        const val ERROR_TYPE_KEY = "ERROR_TYPE"

        /** Output data key containing a human-readable error message. */
        const val ERROR_MESSAGE_KEY = "ERROR_MESSAGE"

        /** Error type indicating an encryption key is required to proceed. */
        const val ERROR_TYPE_KEY_REQUIRED = "KEY_REQUIRED"

        /** Error type indicating the provided encryption key is invalid. */
        const val ERROR_TYPE_INVALID_KEY = "INVALID_KEY"

        /** Error type indicating local and cloud encryption settings do not match. */
        const val ERROR_TYPE_ENCRYPTION_MISMATCH = "ENCRYPTION_MISMATCH"

        /** Error type for unclassified synchronization failures. */
        const val ERROR_TYPE_GENERIC = "GENERIC"
    }
}
