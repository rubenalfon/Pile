package es.pile.core.data.processing

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkContinuation
import androidx.work.WorkManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Test

class DocumentProcessingServiceImplTest {

    private val workManager: WorkManager = mockk(relaxed = true)
    private val continuation: WorkContinuation = mockk(relaxed = true)

    private val service = DocumentProcessingServiceImpl(workManager)

    @Test
    fun `scheduleDocumentProcessing chains OCR and LLM sequentially on shared queue`() {
        every {
            workManager.beginUniqueWork(
                DocumentProcessingServiceImpl.DOCUMENT_PROCESSING_QUEUE,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                any<OneTimeWorkRequest>()
            )
        } returns continuation
        every { continuation.then(any<OneTimeWorkRequest>()) } returns continuation

        service.scheduleDocumentProcessing("doc-42")

        verify {
            workManager.beginUniqueWork(
                DocumentProcessingServiceImpl.DOCUMENT_PROCESSING_QUEUE,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                match<OneTimeWorkRequest> {
                    DocumentProcessingServiceImpl.getDocumentTag("doc-42") in it.tags
                }
            )
        }
        verify {
            continuation.then(
                match<OneTimeWorkRequest> {
                    DocumentProcessingServiceImpl.getDocumentTag("doc-42") in it.tags
                }
            )
        }
        verify { continuation.enqueue() }
    }

    @Test
    fun `scheduleLlmExtraction enqueues LLM work sequentially on shared queue`() {
        service.scheduleLlmExtraction("doc-99")

        verify {
            workManager.enqueueUniqueWork(
                DocumentProcessingServiceImpl.DOCUMENT_PROCESSING_QUEUE,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                match<OneTimeWorkRequest> {
                    DocumentProcessingServiceImpl.getDocumentTag("doc-99") in it.tags
                }
            )
        }
    }

    @Test
    fun `processPendingDocuments enqueues unique pending worker with KEEP policy`() {
        service.processPendingDocuments()

        verify {
            workManager.enqueueUniqueWork(
                PendingDocumentProcessingWorker.WORK_NAME,
                ExistingWorkPolicy.KEEP,
                any<OneTimeWorkRequest>()
            )
        }
    }

    @Test
    fun `DPS-01 scheduleDocumentProcessing populates inputData for OCR and LLM requests`() {
        every {
            workManager.beginUniqueWork(
                DocumentProcessingServiceImpl.DOCUMENT_PROCESSING_QUEUE,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                any<OneTimeWorkRequest>()
            )
        } returns continuation
        every { continuation.then(any<OneTimeWorkRequest>()) } returns continuation

        service.scheduleDocumentProcessing("doc-input-check")

        verify {
            workManager.beginUniqueWork(
                DocumentProcessingServiceImpl.DOCUMENT_PROCESSING_QUEUE,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                match<OneTimeWorkRequest> {
                    it.workSpec.input.getString(es.pile.features.ocr.data.workers.OcrWorker.DOCUMENT_ID) ==
                        "doc-input-check"
                }
            )
        }
        verify {
            continuation.then(
                match<OneTimeWorkRequest> {
                    it.workSpec.input.getString(es.pile.features.localAI.data.workers.LlmExtractionWorker.KEY_DOCUMENT_ID) ==
                        "doc-input-check"
                }
            )
        }
    }
}
