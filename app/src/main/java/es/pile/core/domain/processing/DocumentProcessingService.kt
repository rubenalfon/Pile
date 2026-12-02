package es.pile.core.domain.processing

/**
 * Unified service responsible for scheduling and orchestrating background document processing
 * pipelines (OCR text extraction followed by local LLM detail/summary extraction).
 */
interface DocumentProcessingService {
    /**
     * Schedules the full sequential processing pipeline (OCR followed by LLM extraction)
     * for a specific document. Typically called after a document is created or modified.
     *
     * @param documentId The unique identifier of the document to process.
     */
    fun scheduleDocumentProcessing(documentId: String)

    /**
     * Schedules only local LLM extraction for a specific document that already has OCR text.
     *
     * @param documentId The unique identifier of the document to analyze with the LLM.
     */
    fun scheduleLlmExtraction(documentId: String)

    /**
     * Scans for documents pending OCR and/or LLM processing and enqueues the required work.
     */
    fun processPendingDocuments()
}
