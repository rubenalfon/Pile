package es.pile.core.data.processing

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import es.pile.core.domain.processing.DocumentProcessingService
import es.pile.features.localAI.data.workers.LlmExtractionWorker
import es.pile.features.ocr.data.workers.OcrWorker

class DocumentProcessingServiceImpl(
    private val workManager: WorkManager
) : DocumentProcessingService {

    override fun scheduleDocumentProcessing(documentId: String) {
        val documentTag = getDocumentTag(documentId)

        val ocrRequest = OneTimeWorkRequestBuilder<OcrWorker>()
            .setInputData(OcrWorker.buildInputData(documentId))
            .addTag(documentTag)
            .build()

        val llmRequest = OneTimeWorkRequestBuilder<LlmExtractionWorker>()
            .setInputData(LlmExtractionWorker.buildInputData(documentId))
            .addTag(documentTag)
            .build()

        workManager.beginUniqueWork(
            DOCUMENT_PROCESSING_QUEUE,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            ocrRequest
        ).then(llmRequest).enqueue()
    }

    override fun scheduleLlmExtraction(documentId: String) {
        val llmRequest = OneTimeWorkRequestBuilder<LlmExtractionWorker>()
            .setInputData(LlmExtractionWorker.buildInputData(documentId))
            .addTag(getDocumentTag(documentId))
            .build()

        workManager.enqueueUniqueWork(
            DOCUMENT_PROCESSING_QUEUE,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            llmRequest
        )
    }

    override fun processPendingDocuments() {
        val pendingRequest = OneTimeWorkRequestBuilder<PendingDocumentProcessingWorker>().build()

        workManager.enqueueUniqueWork(
            PendingDocumentProcessingWorker.WORK_NAME,
            ExistingWorkPolicy.KEEP,
            pendingRequest
        )
    }

    companion object {
        const val DOCUMENT_PROCESSING_QUEUE = "document_processing_queue"

        fun getDocumentTag(documentId: String) = "doc_processing_$documentId"
    }
}
