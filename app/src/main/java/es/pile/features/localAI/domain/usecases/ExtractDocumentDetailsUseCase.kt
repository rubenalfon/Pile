package es.pile.features.localAI.domain.usecases

import es.pile.core.domain.models.StringDetail
import es.pile.core.domain.models.ocr.DocumentOcrData
import es.pile.core.domain.repositories.DocumentModelRepository
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.features.localAI.domain.engine.LlmEngineProvider
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Use case responsible for orchestrating the local extraction of information (details and note)
 * from a document's OCR text using a Large Language Model.
 */
class ExtractDocumentDetailsUseCase(
    private val ioDispatcher: CoroutineDispatcher,
    private val documentModelRepository: DocumentModelRepository,
    private val llmModelRepository: LlmModelRepository,
    private val llmEngineProvider: LlmEngineProvider
) {
    /**
     * Executes the extraction process for the specified [documentId].
     * It looks up the selected LLM, initializes the engine, generates a summary and structured details
     * from the OCR text, and updates the document record.
     *
     * @param documentId The unique identifier of the document to process.
     * @return A [Result] indicating success or failure of the extraction.
     */
    suspend operator fun invoke(documentId: String): Result<Unit> = withContext(ioDispatcher) {
        try {
            val document = documentModelRepository.getDocumentModelById(documentId).firstOrNull()
                ?: throw NoSuchElementException("Document with ID $documentId not found")

            val ocrText = document.ocrText
            if (ocrText.isBlank()) {
                return@withContext Result.success(Unit)
            }

            val extractedText = try {
                val ocrData = Json.decodeFromString<DocumentOcrData>(ocrText)
                ocrData.images.joinToString("\n") { it.text }
            } catch (e: Exception) {
                ocrText
            }

            if (extractedText.isBlank()) return@withContext Result.success(Unit)

            val selectedModelId = llmModelRepository.activeModelId.firstOrNull()
                ?: return@withContext Result.success(Unit)

            val modelPath = llmModelRepository.getModelFilePath(selectedModelId)
                ?: return@withContext Result.success(Unit)

            val response = try {
                llmEngineProvider.initialize(modelPath)
                llmEngineProvider.generateResponse(buildPrompt(extractedText))
            } finally {
                withContext(NonCancellable) {
                    llmEngineProvider.release()
                }
            }

            Napier.d { "Llm response ($selectedModelId): $response" }

            val extractedDetails = parseResponseToDetails(response)
            val extractedNote = parseResponseToNote(response)

            val newDetails = document.documentDetails + extractedDetails.map { (key, value) ->
                StringDetail(id = UUID.randomUUID().toString(), name = key, value = value)
            }

            val newNote = if (document.documentNote.isBlank()) {
                extractedNote
            } else {
                document.documentNote + "\n\n---\n\n" + extractedNote
            }

            documentModelRepository.updateDetails(documentId, newDetails)
            documentModelRepository.updateNote(documentId, newNote)

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Napier.e("Error extracting document details for document $documentId", e)
            Result.failure(e)
        }
    }

    private fun buildPrompt(text: String): String {
        return """
            Please analyze the following text extracted from a document.
            1. Create a short summary of the document (Note).
            2. Extract key information as key-value pairs (Details).
            
            Format your response exactly like this:
            NOTE: [Your summary here]
            DETAILS:
            [Key1]: [Value1]
            [Key2]: [Value2]
            
            Document Text:
            \"\"\"
            $text
            \"\"\"
        """.trimIndent()
    }

    private fun parseResponseToDetails(response: String): Map<String, String> {
        val details = mutableMapOf<String, String>()
        val detailsSection = response.substringAfter("DETAILS:", "").trim()
        if (detailsSection.isNotEmpty()) {
            detailsSection.lines().forEach { line ->
                if (line.contains(":")) {
                    val key = line.substringBefore(":").trim().removePrefix("-").removePrefix("*").trim()
                    val value = line.substringAfter(":").trim()
                    if (key.isNotBlank() && value.isNotBlank()) {
                        details[key] = value
                    }
                }
            }
        }
        return details
    }

    private fun parseResponseToNote(response: String): String {
        val noteSection = response.substringAfter("NOTE:", response)
        return noteSection.substringBefore("DETAILS:").trim()
    }
}
