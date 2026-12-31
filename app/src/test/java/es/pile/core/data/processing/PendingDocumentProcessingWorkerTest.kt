package es.pile.core.data.processing

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import es.pile.DocumentModel
import es.pile.core.domain.models.DocumentStatusConstants
import es.pile.core.domain.models.StringDetail
import es.pile.core.domain.models.UserSettings
import es.pile.core.domain.processing.DocumentProcessingService
import es.pile.core.domain.repositories.DocumentModelRepository
import es.pile.core.domain.repositories.SettingsRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import kotlin.test.assertFailsWith

class PendingDocumentProcessingWorkerTest {

    private val context: Context = mockk(relaxed = true)
    private val params: WorkerParameters = mockk(relaxed = true)
    private val documentModelRepository: DocumentModelRepository = mockk()
    private val settingsRepository: SettingsRepository = mockk()
    private val documentProcessingService: DocumentProcessingService = mockk(relaxed = true)
    private val workManager: WorkManager = mockk()

    private fun createWorker() = PendingDocumentProcessingWorker(
        context = context,
        workerParams = params,
        documentModelRepository = documentModelRepository,
        settingsRepository = settingsRepository,
        documentProcessingService = documentProcessingService,
        workManager = workManager
    )

    private fun createDoc(
        id: String,
        imageIds: List<String> = listOf("img1"),
        isIncomingPdf: Boolean = false,
        ocrText: String = "",
        details: List<StringDetail> = emptyList()
    ): DocumentModel {
        val now = LocalDateTime.now()
        return DocumentModel(
            id = id,
            title = "Doc $id",
            imageIds = imageIds,
            creationDateTime = now,
            recordModificationDateTime = now,
            pagesModificationDateTime = now,
            documentStatus = DocumentStatusConstants.SAVED,
            documentDetails = details,
            documentOrganizationIds = emptyList(),
            ocrText = ocrText,
            documentNote = "",
            documentPileIds = emptyList(),
            isIncomingPdf = isIncomingPdf
        )
    }

    @Test
    fun `PEND-01 returns success without scheduling when local AI is disabled`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(
                isLocalAiEnabled = false,
                selectedOcrModelGroups = setOf("latin"),
                selectedLlmModelId = "qwen3-0.6b"
            )
        )

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 0) { documentProcessingService.scheduleDocumentProcessing(any()) }
        verify(exactly = 0) { documentProcessingService.scheduleLlmExtraction(any()) }
    }

    @Test
    fun `PEND-02 returns success without scheduling when no OCR or LLM model is selected`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(
                isLocalAiEnabled = true,
                selectedOcrModelGroups = emptySet(),
                selectedLlmModelId = null
            )
        )

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 0) { documentProcessingService.scheduleDocumentProcessing(any()) }
        verify(exactly = 0) { documentProcessingService.scheduleLlmExtraction(any()) }
    }

    @Test
    fun `PEND-03 schedules full processing for image doc missing OCR`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(
                isLocalAiEnabled = true,
                selectedOcrModelGroups = setOf("latin"),
                selectedLlmModelId = "qwen3-0.6b"
            )
        )
        coEvery { documentModelRepository.getAllDocumentModels() } returns listOf(createDoc("d1"))
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 1) { documentProcessingService.scheduleDocumentProcessing("d1") }
        verify(exactly = 0) { documentProcessingService.scheduleLlmExtraction(any()) }
    }

    @Test
    fun `PEND-04 schedules full processing for incoming PDF with no imageIds`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(isLocalAiEnabled = true, selectedOcrModelGroups = setOf("latin"))
        )
        coEvery { documentModelRepository.getAllDocumentModels() } returns listOf(
            createDoc("pdf1", imageIds = emptyList(), isIncomingPdf = true)
        )
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 1) { documentProcessingService.scheduleDocumentProcessing("pdf1") }
    }

    @Test
    fun `PEND-05 schedules LLM only when OCR exists and details are empty`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(
                isLocalAiEnabled = true,
                selectedOcrModelGroups = setOf("latin"),
                selectedLlmModelId = "qwen3-0.6b"
            )
        )
        coEvery { documentModelRepository.getAllDocumentModels() } returns listOf(
            createDoc("d2", ocrText = "{\"images\":[]}", details = emptyList())
        )
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 0) { documentProcessingService.scheduleDocumentProcessing(any()) }
        verify(exactly = 1) { documentProcessingService.scheduleLlmExtraction("d2") }
    }

    @Test
    fun `PEND-06 skips documents with both OCR text and details populated`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(
                isLocalAiEnabled = true,
                selectedOcrModelGroups = setOf("latin"),
                selectedLlmModelId = "qwen3-0.6b"
            )
        )
        coEvery { documentModelRepository.getAllDocumentModels() } returns listOf(
            createDoc("done", ocrText = "hello", details = listOf(StringDetail("1", "Total", "10")))
        )

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 0) { documentProcessingService.scheduleDocumentProcessing(any()) }
        verify(exactly = 0) { documentProcessingService.scheduleLlmExtraction(any()) }
    }

    @Test
    fun `PEND-07 skips documents that already have queued or running work`() = runTest {
        val enqueuedInfo = mockk<WorkInfo> { every { state } returns WorkInfo.State.ENQUEUED }
        val runningInfo = mockk<WorkInfo> { every { state } returns WorkInfo.State.RUNNING }
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(isLocalAiEnabled = true, selectedOcrModelGroups = setOf("latin"))
        )
        coEvery { documentModelRepository.getAllDocumentModels() } returns listOf(
            createDoc("d1"),
            createDoc("d2")
        )
        every {
            workManager.getWorkInfosByTagFlow(DocumentProcessingServiceImpl.getDocumentTag("d1"))
        } returns flowOf(listOf(enqueuedInfo))
        every {
            workManager.getWorkInfosByTagFlow(DocumentProcessingServiceImpl.getDocumentTag("d2"))
        } returns flowOf(listOf(runningInfo))

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 0) { documentProcessingService.scheduleDocumentProcessing(any()) }
    }

    @Test
    fun `PEND-08 re-schedules document whose previous work is finished`() = runTest {
        val succeededInfo = mockk<WorkInfo> { every { state } returns WorkInfo.State.SUCCEEDED }
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(isLocalAiEnabled = true, selectedOcrModelGroups = setOf("latin"))
        )
        coEvery { documentModelRepository.getAllDocumentModels() } returns listOf(createDoc("d1"))
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(listOf(succeededInfo))

        val result = createWorker().doWork()

        assertEquals(ListenableWorker.Result.success(), result)
        verify(exactly = 1) { documentProcessingService.scheduleDocumentProcessing("d1") }
    }

    @Test
    fun `PEND-09 and PEND-10 respect single enabled model type`() = runTest {
        coEvery { documentModelRepository.getAllDocumentModels() } returns listOf(
            createDoc("no_ocr"),
            createDoc("has_ocr", ocrText = "text")
        )
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())

        // OCR only
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(isLocalAiEnabled = true, selectedOcrModelGroups = setOf("latin"), selectedLlmModelId = null)
        )
        createWorker().doWork()
        verify(exactly = 1) { documentProcessingService.scheduleDocumentProcessing("no_ocr") }
        verify(exactly = 0) { documentProcessingService.scheduleLlmExtraction("has_ocr") }

        // LLM only
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(isLocalAiEnabled = true, selectedOcrModelGroups = emptySet(), selectedLlmModelId = "qwen3-0.6b")
        )
        createWorker().doWork()
        verify(exactly = 1) { documentProcessingService.scheduleDocumentProcessing("no_ocr") } // unchanged
        verify(exactly = 1) { documentProcessingService.scheduleLlmExtraction("has_ocr") }
    }

    @Test
    fun `PEND-11 returns retry when repository throws unexpected error`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(isLocalAiEnabled = true, selectedOcrModelGroups = setOf("latin"))
        )
        coEvery { documentModelRepository.getAllDocumentModels() } throws RuntimeException("DB fail")

        assertEquals(ListenableWorker.Result.retry(), createWorker().doWork())
    }

    @Test
    fun `PEND-12 rethrows CancellationException`() = runTest {
        every { settingsRepository.userSettings } returns flowOf(
            UserSettings(isLocalAiEnabled = true, selectedOcrModelGroups = setOf("latin"))
        )
        coEvery { documentModelRepository.getAllDocumentModels() } throws CancellationException("cancel")

        assertFailsWith<CancellationException> {
            createWorker().doWork()
        }
    }
}
