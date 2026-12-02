package es.pile.features.ocr.data.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import es.pile.features.ocr.data.workers.OcrWorker.Companion.MAX_RETRIES
import es.pile.features.ocr.domain.usecases.UpdateDocumentOcrTextUseCase
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException

/**
 * Background worker responsible for running OCR on a document and saving the extracted text.
 *
 * Retrieves [DOCUMENT_ID] from the input data and delegates OCR processing to
 * [UpdateDocumentOcrTextUseCase]. Transient failures are retried up to [MAX_RETRIES] times.
 * If the target document no longer exists or all retry attempts are exhausted, the worker returns
 * [Result.success] so chained tasks for other documents in the processing queue are not cancelled.
 */
class OcrWorker(
    context: Context,
    params: WorkerParameters,
    private val updateDocumentOcrTextUseCase: UpdateDocumentOcrTextUseCase
) : CoroutineWorker(context, params) {

    /**
     * Executes OCR processing for the document specified in [getInputData].
     *
     * @return [Result.success] if OCR completes, the document was deleted, or max retries were
     * reached; [Result.failure] if [DOCUMENT_ID] is missing; or [Result.retry] when a retryable
     * failure occurs below [MAX_RETRIES].
     */
    override suspend fun doWork(): Result {
        val documentId = inputData.getString(DOCUMENT_ID) ?: return Result.failure()

        return try {
            val ocrResult = updateDocumentOcrTextUseCase(documentId)

            if (ocrResult.isSuccess) {
                Result.success()
            } else {
                val exception = ocrResult.exceptionOrNull()
                if (exception is NoSuchElementException) {
                    Napier.w("Skipping OCR for deleted document $documentId")
                    return Result.success()
                }

                Napier.e("OCR worker failed for document $documentId", exception)
                if (runAttemptCount < MAX_RETRIES) {
                    Result.retry()
                } else {
                    Napier.e("Max retries reached for OCR worker on document $documentId; skipping")
                    Result.success()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Napier.e("Error executing OCR worker", e)
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        }
    }

    /**
     * Constants and helpers for configuring [OcrWorker] input data.
     */
    companion object {
        private const val MAX_RETRIES = 3

        /** Input data key for the target document identifier. */
        const val DOCUMENT_ID = "DOC_ID_KEY"

        /**
         * Creates the [androidx.work.Data] payload required to enqueue this worker.
         *
         * @param documentId The identifier of the document to process.
         */
        fun buildInputData(documentId: String) = workDataOf(DOCUMENT_ID to documentId)
    }
}
