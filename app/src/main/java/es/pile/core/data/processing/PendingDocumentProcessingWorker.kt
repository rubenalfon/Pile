package es.pile.core.data.processing

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import es.pile.core.domain.processing.DocumentProcessingService
import es.pile.core.domain.repositories.DocumentModelRepository
import es.pile.core.domain.repositories.SettingsRepository
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Background worker that scans existing documents and enqueues pending local AI processing tasks.
 *
 * When local AI is enabled and at least one OCR or LLM model is selected, this worker inspects
 * every stored document and schedules:
 * - Full document processing (OCR followed by LLM extraction) for eligible documents missing OCR text.
 * - LLM extraction only for documents that already have OCR text but are missing extracted details.
 *
 * Documents that already have queued or running work in [WorkManager] are skipped.
 */
class PendingDocumentProcessingWorker(
    context: Context,
    workerParams: WorkerParameters,
    private val documentModelRepository: DocumentModelRepository,
    private val settingsRepository: SettingsRepository,
    private val documentProcessingService: DocumentProcessingService,
    private val workManager: WorkManager,
) : CoroutineWorker(context, workerParams) {

    /**
     * Checks user settings and schedules any missing OCR or LLM extraction work for stored documents.
     *
     * @return [Result.success] once pending tasks have been evaluated and scheduled (or when local AI
     * is disabled / no models are configured), or [Result.retry] if an unexpected error occurs.
     */
    override suspend fun doWork(): Result {
        return try {
            val userSettings = settingsRepository.userSettings.first()
            if (!userSettings.isLocalAiEnabled) {
                return Result.success()
            }

            val hasSelectedOcrModels = userSettings.selectedOcrModelGroups.isNotEmpty()
            val hasSelectedLlmModel = userSettings.selectedLlmModelId != null

            if (!hasSelectedOcrModels && !hasSelectedLlmModel) {
                return Result.success()
            }

            val documents = documentModelRepository.getAllDocumentModels()

            documents.forEach { doc ->
                val isOcrEligible = doc.imageIds.isNotEmpty() || doc.isIncomingPdf
                val needsOcr = hasSelectedOcrModels && isOcrEligible && doc.ocrText.isEmpty()
                val needsLlmOnly =
                    hasSelectedLlmModel && doc.ocrText.isNotEmpty() && doc.documentDetails.isEmpty()

                if (!needsOcr && !needsLlmOnly) return@forEach
                if (isAlreadyQueuedOrRunning(doc.id)) return@forEach

                if (needsOcr) {
                    documentProcessingService.scheduleDocumentProcessing(doc.id)
                } else {
                    documentProcessingService.scheduleLlmExtraction(doc.id)
                }
            }

            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Napier.e("Error syncing pending document processing tasks", e)
            Result.retry()
        }
    }

    private suspend fun isAlreadyQueuedOrRunning(documentId: String): Boolean {
        val tag = DocumentProcessingServiceImpl.getDocumentTag(documentId)
        val workInfos = workManager.getWorkInfosByTagFlow(tag).first()
        return workInfos.any { !it.state.isFinished }
    }

    /**
     * Constants for scheduling [PendingDocumentProcessingWorker].
     */
    companion object {
        /** Unique work name used when enqueuing this worker in [WorkManager]. */
        const val WORK_NAME = "sync_pending_document_processing"
    }
}
