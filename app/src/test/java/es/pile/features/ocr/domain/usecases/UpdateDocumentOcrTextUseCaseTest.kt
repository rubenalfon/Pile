package es.pile.features.ocr.domain.usecases

import android.graphics.Bitmap
import es.pile.DocumentModel
import es.pile.core.data.util.PdfRenderHelper
import es.pile.core.domain.models.DocumentStatusConstants
import es.pile.core.domain.models.ocr.OcrResult
import es.pile.core.domain.repositories.DocumentModelRepository
import es.pile.core.domain.repositories.FileRepository
import es.pile.core.domain.repositories.OcrModelRepository
import es.pile.features.ocr.data.engine.OnnxOcrEngine
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateDocumentOcrTextUseCaseTest {

    private val documentModelRepository: DocumentModelRepository = mockk()
    private val fileRepository: FileRepository = mockk()
    private val pdfRenderHelper: PdfRenderHelper = mockk()
    private val ocrEngine: OnnxOcrEngine = mockk()
    private val ocrModelRepository: OcrModelRepository = mockk()
    private val testDispatcher = UnconfinedTestDispatcher()

    private val useCase = UpdateDocumentOcrTextUseCase(
        testDispatcher,
        documentModelRepository,
        fileRepository,
        pdfRenderHelper,
        ocrEngine,
        ocrModelRepository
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
    fun `invoke should return failure result when document is not found`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(null)

        val result = useCase("doc1")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is NoSuchElementException)
    }

    @Test
    fun `invoke should close ocrEngine after successful PDF processing`() = runTest {
        val now = LocalDateTime.now()
        val document = DocumentModel(
            id = "doc1",
            title = "Test",
            imageIds = emptyList(),
            creationDateTime = now,
            recordModificationDateTime = now,
            pagesModificationDateTime = now,
            documentStatus = DocumentStatusConstants.SAVED,
            documentDetails = emptyList(),
            documentOrganizationIds = emptyList(),
            ocrText = "",
            documentNote = "",
            documentPileIds = emptyList(),
            isIncomingPdf = true
        )
        val tempPdf = File.createTempFile("test", ".pdf").apply { deleteOnExit() }
        val bitmap: Bitmap = mockk(relaxed = true)

        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(document)
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(setOf("latin"))
        every { fileRepository.getPDFFile(FileRepository.StorageType.PERSISTENT, "doc1") } returns tempPdf
        coEvery { pdfRenderHelper.getPageCount(tempPdf) } returns Result.success(1)
        coEvery { pdfRenderHelper.renderPageToBitmap(tempPdf, 0) } returns bitmap
        coEvery { ocrEngine.runOcr(bitmap, setOf("latin")) } returns OcrResult("Hello", emptyList())
        every { ocrEngine.close() } just runs
        coEvery { documentModelRepository.updateOcrText("doc1", any()) } just runs

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        verify(exactly = 1) { ocrEngine.close() }
        verify(exactly = 1) { bitmap.recycle() }
    }

    @Test
    fun `invoke should close ocrEngine even when runOcr throws`() = runTest {
        val now = LocalDateTime.now()
        val document = DocumentModel(
            id = "doc1",
            title = "Test",
            imageIds = emptyList(),
            creationDateTime = now,
            recordModificationDateTime = now,
            pagesModificationDateTime = now,
            documentStatus = DocumentStatusConstants.SAVED,
            documentDetails = emptyList(),
            documentOrganizationIds = emptyList(),
            ocrText = "",
            documentNote = "",
            documentPileIds = emptyList(),
            isIncomingPdf = true
        )
        val tempPdf = File.createTempFile("test", ".pdf").apply { deleteOnExit() }
        val bitmap: Bitmap = mockk(relaxed = true)

        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(document)
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(setOf("latin"))
        every { fileRepository.getPDFFile(FileRepository.StorageType.PERSISTENT, "doc1") } returns tempPdf
        coEvery { pdfRenderHelper.getPageCount(tempPdf) } returns Result.success(1)
        coEvery { pdfRenderHelper.renderPageToBitmap(tempPdf, 0) } returns bitmap
        coEvery { ocrEngine.runOcr(bitmap, setOf("latin")) } throws RuntimeException("ONNX error")
        every { ocrEngine.close() } just runs

        val result = useCase("doc1")

        assertTrue(result.isFailure)
        verify(exactly = 1) { ocrEngine.close() }
        verify(exactly = 1) { bitmap.recycle() }
    }
}
