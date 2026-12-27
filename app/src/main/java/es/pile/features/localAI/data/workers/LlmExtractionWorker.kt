package es.pile.features.localAI.data.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import es.pile.features.localAI.data.workers.LlmExtractionWorker.Companion.MAX_RETRIES
import es.pile.features.localAI.domain.engine.LlmInputTooLongException
import es.pile.features.localAI.domain.usecases.ExtractDocumentDetailsUseCase
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException

/**
 * Background worker responsible for extracting structured document details using an on-device LLM.
 *
 * Retrieves [KEY_DOCUMENT_ID] from the input data and delegates extraction to
 * [ExtractDocumentDetailsUseCase]. Transient failures are retried up to [MAX_RETRIES] times.
 * If the target document no longer exists or all retry attempts are exhausted, the worker returns
 * [Result.success] so chained tasks for other documents in the processing queue are not cancelled.
 */
class LlmExtractionWorker(
    context: Context,
    workerParams: WorkerParameters,
    private val extractDocumentDetailsUseCase: ExtractDocumentDetailsUseCase
) : CoroutineWorker(context, workerParams) {

    /**
     * Executes on-device LLM detail extraction for the document specified in [getInputData].
     *
     * @return [Result.success] if extraction completes, the document was deleted, or max retries
     * were reached; [Result.failure] if [KEY_DOCUMENT_ID] is missing; or [Result.retry] when a
     * retryable failure occurs below [MAX_RETRIES].
     */
    override suspend fun doWork(): Result {
        val documentId = inputData.getString(KEY_DOCUMENT_ID) ?: return Result.failure()

        return try {
            val llmResult = extractDocumentDetailsUseCase(documentId)

            if (llmResult.isSuccess) {
                Result.success()
            } else {
                val exception = llmResult.exceptionOrNull()
                if (exception is NoSuchElementException) {
                    Napier.w("Skipping LLM extraction for deleted document $documentId")
                    return Result.success()
                }
                if (exception is LlmInputTooLongException) {
                    Napier.w("Skipping LLM extraction for document $documentId: prompt exceeds model context window")
                    return Result.success()
                }

                Napier.e("LLM extraction failed for document $documentId", exception)
                if (runAttemptCount < MAX_RETRIES) {
                    Result.retry()
                } else {
                    Napier.e("Max retries reached for LLM extraction on document $documentId; skipping")
                    Result.success()
                }
            }
        } catch (e: CancellationException) {
            Napier.d("LLM Extraction worker cancelled for document $documentId")
            throw e
        } catch (e: Exception) {
            Napier.e("Error during LLM extraction for document $documentId", e)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        }
    }

    /**
     * Constants and helpers for configuring [LlmExtractionWorker] input data.
     */
    companion object {
        private const val MAX_RETRIES = 3

        /** Input data key for the target document identifier. */
        const val KEY_DOCUMENT_ID = "document_id"

        /**
         * Creates the [androidx.work.Data] payload required to enqueue this worker.
         *
         * @param documentId The identifier of the document to process.
         */
        fun buildInputData(documentId: String) = workDataOf(KEY_DOCUMENT_ID to documentId)
    }
}
