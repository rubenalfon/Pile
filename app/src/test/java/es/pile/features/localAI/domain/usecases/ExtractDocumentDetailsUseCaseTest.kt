package es.pile.features.localAI.domain.usecases

import es.pile.DocumentModel
import es.pile.core.domain.models.DocumentStatusConstants
import es.pile.core.domain.models.StringDetail
import es.pile.core.domain.models.ocr.DocumentOcrData
import es.pile.core.domain.models.ocr.ImageOcrData
import es.pile.core.domain.repositories.DocumentModelRepository
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.features.localAI.domain.engine.LlmEngineProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class ExtractDocumentDetailsUseCaseTest {

    private val documentModelRepository: DocumentModelRepository = mockk(relaxed = true)
    private val llmModelRepository: LlmModelRepository = mockk()
    private val llmEngineProvider: LlmEngineProvider = mockk(relaxed = true)
    private val testDispatcher = UnconfinedTestDispatcher()

    private val useCase = ExtractDocumentDetailsUseCase(
        ioDispatcher = testDispatcher,
        documentModelRepository = documentModelRepository,
        llmModelRepository = llmModelRepository,
        llmEngineProvider = llmEngineProvider
    )

    private fun createDocument(
        id: String = "doc1",
        ocrText: String = Json.encodeToString(
            DocumentOcrData(images = listOf(ImageOcrData(id = "img1", text = "Invoice Total: 42 EUR")))
        ),
        documentNote: String = ""
    ) = DocumentModel(
        id = id,
        title = "Doc",
        imageIds = listOf("img1"),
        creationDateTime = LocalDateTime.now(),
        modificationDateTime = LocalDateTime.now(),
        documentStatus = DocumentStatusConstants.SAVED,
        documentDetails = emptyList(),
        documentOrganizationIds = emptyList(),
        ocrText = ocrText,
        documentNote = documentNote,
        documentPileIds = emptyList(),
        isIncomingPdf = false
    )

    @Test
    fun `invoke should rethrow CancellationException`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flow {
            throw CancellationException("Cancelled")
        }

        assertFailsWith<CancellationException> {
            useCase("doc1")
        }
    }

    @Test
    fun `invoke should return failure when document is not found`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(null)

        val result = useCase("doc1")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is NoSuchElementException)
    }

    @Test
    fun `invoke should return success without initializing engine when no LLM model is active`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf(null)

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { llmEngineProvider.initialize(any()) }
        coVerify(exactly = 0) { llmEngineProvider.release() }
    }

    @Test
    fun `invoke should extract note and details and release engine on success`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any()) } returns """
            NOTE: Electricity invoice for March
            DETAILS:
            Total: 42 EUR
            Vendor: Energy Co
        """.trimIndent()

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify { llmEngineProvider.initialize("/models/qwen3.litertlm") }
        coVerify {
            documentModelRepository.updateDetails(
                "doc1",
                match { details ->
                    details.size == 2 &&
                        details.any { it is StringDetail && it.name == "Total" && it.value == "42 EUR" } &&
                        details.any { it is StringDetail && it.name == "Vendor" && it.value == "Energy Co" }
                }
            )
        }
        coVerify { documentModelRepository.updateNote("doc1", "Electricity invoice for March") }
        coVerify(exactly = 1) { llmEngineProvider.release() }
    }

    @Test
    fun `invoke should still release engine when generation fails`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any()) } throws RuntimeException("Inference error")

        val result = useCase("doc1")

        assertTrue(result.isFailure)
        coVerify(exactly = 1) { llmEngineProvider.release() }
    }
}
