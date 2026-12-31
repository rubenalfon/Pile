package es.pile.features.localAI.domain.usecases

import es.pile.DocumentModel
import es.pile.core.domain.models.DocumentStatusConstants
import es.pile.core.domain.models.StringDetail
import es.pile.core.domain.models.ocr.DocumentOcrData
import es.pile.core.domain.models.ocr.ImageOcrData
import es.pile.core.domain.providers.DeviceLocaleProvider
import es.pile.core.domain.repositories.DocumentModelRepository
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.features.localAI.domain.engine.LlmEngineProvider
import es.pile.features.localAI.domain.engine.LlmInputTooLongException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class ExtractDocumentDetailsUseCaseTest {

    private val documentModelRepository: DocumentModelRepository = mockk(relaxed = true)
    private val llmModelRepository: LlmModelRepository = mockk()
    private val llmEngineProvider: LlmEngineProvider = mockk(relaxed = true)
    private val deviceLocaleProvider: DeviceLocaleProvider = mockk()
    private val testDispatcher = UnconfinedTestDispatcher()

    private val useCase = ExtractDocumentDetailsUseCase(
        ioDispatcher = testDispatcher,
        documentModelRepository = documentModelRepository,
        llmModelRepository = llmModelRepository,
        llmEngineProvider = llmEngineProvider,
        deviceLocaleProvider = deviceLocaleProvider
    )

    @Before
    fun setup() {
        every { deviceLocaleProvider.getLanguageCodes() } returns listOf("en")
    }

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
        recordModificationDateTime = LocalDateTime.now(),
        pagesModificationDateTime = LocalDateTime.now(),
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
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns """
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
    fun `invoke should instruct LLM to respond in user primary language`() = runTest {
        every { deviceLocaleProvider.getLanguageCodes() } returns listOf("es", "en")
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"

        val promptSlot = slot<String>()
        val systemInstructionSlot = slot<String>()
        coEvery {
            llmEngineProvider.generateResponse(capture(promptSlot), capture(systemInstructionSlot))
        } returns """
            **NOTE:** Factura de electricidad de marzo
            **DETAILS:**
            - **Total:** 42 EUR
            - **Proveedor**: Energy Co
        """.trimIndent()

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        assertTrue(promptSlot.captured.contains("Spanish (español)"))
        assertTrue(systemInstructionSlot.captured.contains("Spanish (español)"))
        coVerify { documentModelRepository.updateNote("doc1", "Factura de electricidad de marzo") }
        coVerify {
            documentModelRepository.updateDetails(
                "doc1",
                match { details ->
                    details.size == 2 &&
                        details.any { it is StringDetail && it.name == "Total" && it.value == "42 EUR" } &&
                        details.any { it is StringDetail && it.name == "Proveedor" && it.value == "Energy Co" }
                }
            )
        }
    }

    @Test
    fun `invoke should fall back to English when device returns no languages`() = runTest {
        every { deviceLocaleProvider.getLanguageCodes() } returns emptyList()
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"

        val promptSlot = slot<String>()
        val systemInstructionSlot = slot<String>()
        coEvery {
            llmEngineProvider.generateResponse(capture(promptSlot), capture(systemInstructionSlot))
        } returns "NOTE: Summary\nDETAILS:\nTotal: 42 EUR"

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        assertTrue(promptSlot.captured.contains("English"))
        assertTrue(systemInstructionSlot.captured.contains("English"))
    }

    @Test
    fun `invoke should clean camelCase keys, trailing periods, placeholders, and cap detail count`() = runTest {
        every { deviceLocaleProvider.getLanguageCodes() } returns listOf("es")
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("gemma-4-e2b-it")
        coEvery { llmModelRepository.getModelFilePath("gemma-4-e2b-it") } returns "/models/gemma.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns """
            DETAILS:
            fechaDeReserva: 15 de marzo de 2026.
            LugarVisita.: Museo del Prado.
            empresa_proveedora: Viajes Sol S.L.
            Teléfono: N/A
            IDReserva: ABC-123.
            Titular: Ana García.
            Recomendaciones: Llegar con calzado cómodo.
            NOTE: Llevar DNI original al entrar
        """.trimIndent()

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify {
            documentModelRepository.updateDetails(
                "doc1",
                match { details ->
                    details.size == 5 &&
                        details.any { (it is StringDetail) && (it.name == "Fecha de reserva") && (it.value == "15 de marzo de 2026") } &&
                        details.any { (it is StringDetail) && (it.name == "Lugar visita") && (it.value == "Museo del Prado") } &&
                        details.any { (it is StringDetail) && (it.name == "Empresa proveedora") && (it.value == "Viajes Sol S.L.") } &&
                        details.any { (it is StringDetail) && (it.name == "ID reserva") && (it.value == "ABC-123") } &&
                        details.any { (it is StringDetail) && (it.name == "Titular") && (it.value == "Ana García") }
                }
            )
        }
        coVerify { documentModelRepository.updateNote("doc1", "Llevar DNI original al entrar") }
    }

    @Test
    fun `invoke should skip updating note when LLM returns NONE`() = runTest {
        every { deviceLocaleProvider.getLanguageCodes() } returns listOf("es")
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(documentNote = "Nota manual existente")
        )
        coEvery { llmModelRepository.activeModelId } returns flowOf("gemma-4-e2b-it")
        coEvery { llmModelRepository.getModelFilePath("gemma-4-e2b-it") } returns "/models/gemma.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns """
            DETAILS:
            Fecha: 15 de marzo de 2026
            Lugar: Madrid
            NOTE: NONE
        """.trimIndent()

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { documentModelRepository.updateDetails("doc1", any()) }
        coVerify(exactly = 0) { documentModelRepository.updateNote(any(), any()) }
    }

    @Test
    fun `invoke should truncate very long OCR text keeping head and tail`() = runTest {
        val longText = "HEADER_INFO " + "a".repeat(20_000) + " FOOTER_TOTAL_99_EUR"
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(ocrText = longText)
        )
        coEvery { llmModelRepository.activeModelId } returns flowOf("gemma-4-e2b-it")
        coEvery { llmModelRepository.getModelFilePath("gemma-4-e2b-it") } returns "/models/gemma.litertlm"

        val promptSlot = slot<String>()
        coEvery { llmEngineProvider.generateResponse(capture(promptSlot), any()) } returns """
            DETAILS:
            Total: 99 EUR
            NOTE: NONE
        """.trimIndent()

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        assertTrue(promptSlot.captured.contains("HEADER_INFO"))
        assertTrue(promptSlot.captured.contains("FOOTER_TOTAL_99_EUR"))
        assertTrue(promptSlot.captured.contains("[...]"))
        assertTrue(promptSlot.captured.length < 8_000)
    }

    @Test
    fun `invoke should retry with shorter text when engine reports input too long`() = runTest {
        val longText = "START " + "x".repeat(5_500) + " END"
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(ocrText = longText)
        )
        coEvery { llmModelRepository.activeModelId } returns flowOf("gemma-4-e2b-it")
        coEvery { llmModelRepository.getModelFilePath("gemma-4-e2b-it") } returns "/models/gemma.litertlm"

        val capturedPrompts = mutableListOf<String>()
        coEvery { llmEngineProvider.generateResponse(capture(capturedPrompts), any()) } answers {
            if (capturedPrompts.size == 1) {
                throw LlmInputTooLongException("Input token ids are too long")
            }
            "DETAILS:\nTotal: 42 EUR\nNOTE: NONE"
        }

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        assertTrue(capturedPrompts.size == 2)
        assertTrue(capturedPrompts[1].length < capturedPrompts[0].length)
        coVerify(exactly = 1) { llmEngineProvider.initialize("/models/gemma.litertlm") }
        coVerify(exactly = 1) { llmEngineProvider.release() }
    }

    @Test
    fun `invoke should still release engine when generation fails`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } throws RuntimeException("Inference error")

        val result = useCase("doc1")

        assertTrue(result.isFailure)
        coVerify(exactly = 1) { llmEngineProvider.release() }
    }

    @Test
    fun `EXT-04 exhausts truncation retries and returns failure while releasing engine`() = runTest {
        val longText = "START " + "x".repeat(6_000) + " END"
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(ocrText = longText)
        )
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } throws
            LlmInputTooLongException("Input token ids are too long")

        val result = useCase("doc1")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is LlmInputTooLongException)
        coVerify(atMost = 4) { llmEngineProvider.generateResponse(any(), any()) }
        coVerify(exactly = 1) { llmEngineProvider.release() }
    }

    @Test
    fun `EXT-06 skips engine initialization when ocrText is blank or JSON has empty pages`() = runTest {
        val emptyJson = Json.encodeToString(
            DocumentOcrData(images = listOf(ImageOcrData(id = "p1", text = "   ")))
        )
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(ocrText = "   ")
        )
        assertTrue(useCase("doc1").isSuccess)

        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(ocrText = emptyJson)
        )
        assertTrue(useCase("doc1").isSuccess)

        coVerify(exactly = 0) { llmEngineProvider.initialize(any()) }
        coVerify(exactly = 0) { llmEngineProvider.release() }
    }

    @Test
    fun `EXT-07 returns success without initializing engine when model file path is null`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns null

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { llmEngineProvider.initialize(any()) }
        coVerify(exactly = 0) { llmEngineProvider.release() }
    }

    @Test
    fun `EXT-10 treats response without headers as note only`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns "Free-form summary note"

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { documentModelRepository.updateDetails(any(), any()) }
        coVerify(exactly = 1) { documentModelRepository.updateNote("doc1", "Free-form summary note") }
    }

    @Test
    fun `EXT-11 handles DETAILS header only without calling updateNote`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns "DETAILS:\nTotal: 10 EUR"

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { documentModelRepository.updateDetails("doc1", any()) }
        coVerify(exactly = 0) { documentModelRepository.updateNote(any(), any()) }
    }

    @Test
    fun `EXT-12 handles NOTE header only without calling updateDetails`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns "NOTE: Expires tomorrow"

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify(exactly = 0) { documentModelRepository.updateDetails(any(), any()) }
        coVerify(exactly = 1) { documentModelRepository.updateNote("doc1", "Expires tomorrow") }
    }

    @Test
    fun `EXT-13 deduplicates detail keys case-insensitively keeping first occurrence`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns """
            DETAILS:
            total: 10 EUR
            Total: 20 EUR
            TOTAL: 30 EUR
            NOTE: NONE
        """.trimIndent()

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify {
            documentModelRepository.updateDetails(
                "doc1",
                match { details ->
                    details.size == 1 &&
                        details[0] is StringDetail &&
                        (details[0] as StringDetail).value == "10 EUR"
                }
            )
        }
    }

    @Test
    fun `EXT-16 ignores known empty note placeholders case-insensitively`() = runTest {
        val placeholders = listOf("NONE", "Ninguna", "no aplica", "aucune", "keine", "nessuna", "nenhuma", "n/a")
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"

        for (placeholder in placeholders) {
            coEvery { llmEngineProvider.generateResponse(any(), any()) } returns "NOTE: $placeholder."
            assertTrue(useCase("doc1").isSuccess)
        }

        coVerify(exactly = 0) { documentModelRepository.updateNote(any(), any()) }
    }

    @Test
    fun `EXT-17 rethrows CancellationException during generation and still releases engine`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } throws CancellationException("cancelled")

        assertFailsWith<CancellationException> {
            useCase("doc1")
        }

        coVerify(exactly = 1) { llmEngineProvider.release() }
    }

    @Test
    fun `EXT-18 normalizes acronyms and snake_case keys cleanly`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(createDocument())
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns """
            DETAILS:
            IBANNumber: ES12 3456
            VATRate: 21%
            fecha_emision: 2026-01-01
            NOTE: NONE
        """.trimIndent()

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify {
            documentModelRepository.updateDetails(
                "doc1",
                match { details ->
                    details.size == 3 &&
                        details.any { it is StringDetail && it.name == "IBAN number" && it.value == "ES12 3456" } &&
                        details.any { it is StringDetail && it.name == "VAT rate" && it.value == "21%" } &&
                        details.any { it is StringDetail && it.name == "Fecha emision" && it.value == "2026-01-01" }
                }
            )
        }
    }

    @Test
    fun `EXT-02 appends note with separator when document already has an existing note`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(documentNote = "Manual note")
        )
        coEvery { llmModelRepository.activeModelId } returns flowOf("qwen3-0.6b")
        coEvery { llmModelRepository.getModelFilePath("qwen3-0.6b") } returns "/models/qwen3.litertlm"
        coEvery { llmEngineProvider.generateResponse(any(), any()) } returns "NOTE: Bring ID"

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        coVerify(exactly = 1) { documentModelRepository.updateNote("doc1", "Manual note\n\n---\n\nBring ID") }
    }
}
