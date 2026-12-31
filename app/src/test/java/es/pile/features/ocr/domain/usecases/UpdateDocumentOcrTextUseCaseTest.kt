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
import java.io.IOException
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

    private fun createDocument(
        id: String = "doc1",
        imageIds: List<String> = emptyList(),
        isIncomingPdf: Boolean = false
    ): DocumentModel {
        val now = LocalDateTime.now()
        return DocumentModel(
            id = id,
            title = "Test",
            imageIds = imageIds,
            creationDateTime = now,
            recordModificationDateTime = now,
            pagesModificationDateTime = now,
            documentStatus = DocumentStatusConstants.SAVED,
            documentDetails = emptyList(),
            documentOrganizationIds = emptyList(),
            ocrText = "",
            documentNote = "",
            documentPileIds = emptyList(),
            isIncomingPdf = isIncomingPdf
        )
    }

    @Test
    fun `UDOC-03 invoke returns success without initializing engine when activeModels is empty`() = runTest {
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(isIncomingPdf = true)
        )
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(emptySet())

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        verify(exactly = 0) { ocrEngine.close() }
        io.mockk.coVerify(exactly = 0) { documentModelRepository.updateOcrText(any(), any()) }
        io.mockk.coVerify(exactly = 0) { pdfRenderHelper.getPageCount(any()) }
    }

    @Test
    fun `UDOC-04 invoke rethrows CancellationException mid-PDF and recycles current bitmap`() = runTest {
        val tempPdf = File.createTempFile("cancel", ".pdf").apply { deleteOnExit() }
        val bitmap: Bitmap = mockk(relaxed = true)

        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(isIncomingPdf = true)
        )
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(setOf("latin"))
        every { fileRepository.getPDFFile(FileRepository.StorageType.PERSISTENT, "doc1") } returns tempPdf
        coEvery { pdfRenderHelper.getPageCount(tempPdf) } returns Result.success(3)
        coEvery { pdfRenderHelper.renderPageToBitmap(tempPdf, 0) } returns bitmap
        coEvery { ocrEngine.runOcr(bitmap, setOf("latin")) } throws CancellationException("cancelled")
        every { ocrEngine.close() } just runs

        assertFailsWith<CancellationException> {
            useCase("doc1")
        }

        verify(exactly = 1) { bitmap.recycle() }
        verify(exactly = 1) { ocrEngine.close() }
        io.mockk.coVerify(exactly = 0) { documentModelRepository.updateOcrText(any(), any()) }
    }

    @Test
    fun `UDOC-05 missing PDF file saves empty DocumentOcrData without throwing`() = runTest {
        val missingPdf = File("/non_existent_path_12345/missing.pdf")
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(isIncomingPdf = true)
        )
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(setOf("latin"))
        every { fileRepository.getPDFFile(FileRepository.StorageType.PERSISTENT, "doc1") } returns missingPdf
        every { ocrEngine.close() } just runs
        coEvery { documentModelRepository.updateOcrText("doc1", any()) } just runs

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        verify(exactly = 1) { ocrEngine.close() }
        io.mockk.coVerify { documentModelRepository.updateOcrText("doc1", "{\"images\":[]}") }
    }

    @Test
    fun `UDOC-06 failed getPageCount saves empty images list without throwing`() = runTest {
        val tempPdf = File.createTempFile("corrupt", ".pdf").apply { deleteOnExit() }
        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(isIncomingPdf = true)
        )
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(setOf("latin"))
        every { fileRepository.getPDFFile(FileRepository.StorageType.PERSISTENT, "doc1") } returns tempPdf
        coEvery { pdfRenderHelper.getPageCount(tempPdf) } returns Result.failure(IOException("bad pdf"))
        every { ocrEngine.close() } just runs
        coEvery { documentModelRepository.updateOcrText("doc1", any()) } just runs

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        io.mockk.coVerify { documentModelRepository.updateOcrText("doc1", "{\"images\":[]}") }
    }

    @Test
    fun `UDOC-07 skips null rendered PDF page and keeps other pages`() = runTest {
        val tempPdf = File.createTempFile("pages", ".pdf").apply { deleteOnExit() }
        val bmp0: Bitmap = mockk(relaxed = true)
        val bmp2: Bitmap = mockk(relaxed = true)
        val jsonSlot = io.mockk.slot<String>()

        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(isIncomingPdf = true)
        )
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(setOf("latin"))
        every { fileRepository.getPDFFile(FileRepository.StorageType.PERSISTENT, "doc1") } returns tempPdf
        coEvery { pdfRenderHelper.getPageCount(tempPdf) } returns Result.success(3)
        coEvery { pdfRenderHelper.renderPageToBitmap(tempPdf, 0) } returns bmp0
        coEvery { pdfRenderHelper.renderPageToBitmap(tempPdf, 1) } returns null
        coEvery { pdfRenderHelper.renderPageToBitmap(tempPdf, 2) } returns bmp2
        coEvery { ocrEngine.runOcr(bmp0, setOf("latin")) } returns OcrResult("Page 0", emptyList())
        coEvery { ocrEngine.runOcr(bmp2, setOf("latin")) } returns OcrResult("Page 2", emptyList())
        every { ocrEngine.close() } just runs
        coEvery { documentModelRepository.updateOcrText("doc1", capture(jsonSlot)) } just runs

        val result = useCase("doc1")

        assertTrue(result.isSuccess)
        assertTrue(jsonSlot.captured.contains("\"id\":\"pdf_page_0\",\"text\":\"Page 0\""))
        assertTrue(jsonSlot.captured.contains("\"id\":\"pdf_page_2\",\"text\":\"Page 2\""))
        verify(exactly = 1) { bmp0.recycle() }
        verify(exactly = 1) { bmp2.recycle() }
    }

    @Test
    fun `UDOC-10 returns failure and closes engine when updateOcrText throws`() = runTest {
        val tempPdf = File.createTempFile("db_err", ".pdf").apply { deleteOnExit() }
        val bitmap: Bitmap = mockk(relaxed = true)

        coEvery { documentModelRepository.getDocumentModelById("doc1") } returns flowOf(
            createDocument(isIncomingPdf = true)
        )
        every { ocrModelRepository.activeModelGroupIds } returns flowOf(setOf("latin"))
        every { fileRepository.getPDFFile(FileRepository.StorageType.PERSISTENT, "doc1") } returns tempPdf
        coEvery { pdfRenderHelper.getPageCount(tempPdf) } returns Result.success(1)
        coEvery { pdfRenderHelper.renderPageToBitmap(tempPdf, 0) } returns bitmap
        coEvery { ocrEngine.runOcr(bitmap, setOf("latin")) } returns OcrResult("Hello", emptyList())
        every { ocrEngine.close() } just runs
        coEvery { documentModelRepository.updateOcrText("doc1", any()) } throws RuntimeException("DB error")

        val result = useCase("doc1")

        assertTrue(result.isFailure)
        verify(exactly = 1) { ocrEngine.close() }
        verify(exactly = 1) { bitmap.recycle() }
    }
}
