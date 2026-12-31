package es.pile.core.data.repositories

import android.content.Context
import es.pile.core.data.download.HttpFileDownloader
import es.pile.core.data.download.ModelDownloadCoordinator
import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.UserSettings
import es.pile.core.domain.repositories.SettingsRepository
import es.pile.core.utils.DownloadNotificationHelper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LlmModelRepositoryImplTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var externalDir: File
    private lateinit var internalDir: File
    private lateinit var context: Context
    private lateinit var userSettingsFlow: MutableStateFlow<UserSettings>
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var fileDownloader: HttpFileDownloader
    private lateinit var downloadCoordinator: ModelDownloadCoordinator

    @Before
    fun setup() {
        externalDir = tempFolder.newFolder("external_llm")
        internalDir = tempFolder.newFolder("internal_files")
        context = mockk(relaxed = true) {
            every { getExternalFilesDir("llm_models") } returns externalDir
            every { filesDir } returns internalDir
        }
        userSettingsFlow = MutableStateFlow(UserSettings(isLocalAiEnabled = true))
        settingsRepository = mockk {
            every { userSettings } returns userSettingsFlow
            coEvery { updateSelectedLlmModelId(any()) } answers {
                userSettingsFlow.value = userSettingsFlow.value.copy(selectedLlmModelId = firstArg())
            }
        }
        fileDownloader = mockk {
            coEvery { downloadFile(any(), any(), any()) } answers {
                val targetFile = secondArg<File>()
                targetFile.parentFile?.mkdirs()
                targetFile.writeBytes(byteArrayOf(1, 2, 3))
                thirdArg<(Float) -> Unit>()(1f)
            }
        }
        downloadCoordinator = ModelDownloadCoordinator(
            notificationHelper = mockk<DownloadNotificationHelper>(relaxed = true),
            ioDispatcher = testDispatcher
        )
    }

    private fun createRepository() = LlmModelRepositoryImpl(
        appContext = context,
        settingsRepository = settingsRepository,
        fileDownloader = fileDownloader,
        ioDispatcher = testDispatcher,
        downloadCoordinator = downloadCoordinator,
        externalScope = testScope
    )

    @Test
    fun `LMR-01 scans existing non-empty model file on initialization`() = runTest(testDispatcher) {
        File(externalDir, "qwen3-0.6b.litertlm").writeBytes(byteArrayOf(9, 8, 7))
        val repository = createRepository()

        val qwenState = repository.llmModelsState.first().first { it.model.id == "qwen3-0.6b" }
        assertTrue(qwenState.isDownloaded)
    }

    @Test
    fun `LMR-02 activeModelId is null when local AI is disabled`() = runTest(testDispatcher) {
        val repository = createRepository()
        repository.downloadModel("qwen3-0.6b")
        assertEquals("qwen3-0.6b", repository.activeModelId.first())

        userSettingsFlow.value = userSettingsFlow.value.copy(isLocalAiEnabled = false)
        assertNull(repository.activeModelId.first())
    }

    @Test
    fun `LMR-03 activeModelId is null when selected model file is missing from disk`() = runTest(testDispatcher) {
        userSettingsFlow.value = UserSettings(isLocalAiEnabled = true, selectedLlmModelId = "qwen3-0.6b")
        val repository = createRepository()

        assertNull(repository.activeModelId.first())
    }

    @Test
    fun `LMR-04 downloadModel saves file and auto-selects model`() = runTest(testDispatcher) {
        val repository = createRepository()

        repository.downloadModel("qwen3-0.6b")

        val qwenState = repository.llmModelsState.first().first { it.model.id == "qwen3-0.6b" }
        assertTrue(qwenState.isDownloaded)
        assertTrue(qwenState.isSelected)
        assertEquals(DownloadState.Success, qwenState.downloadState)
        assertEquals("qwen3-0.6b", repository.activeModelId.first())
    }

    @Test
    fun `LMR-05 downloadModel skips HTTP call when non-empty file already exists`() = runTest(testDispatcher) {
        File(externalDir, "qwen3-0.6b.litertlm").writeBytes(byteArrayOf(1, 2, 3))
        val repository = createRepository()

        repository.downloadModel("qwen3-0.6b")

        coVerify(exactly = 0) { fileDownloader.downloadFile(any(), any(), any()) }
        assertEquals("qwen3-0.6b", userSettingsFlow.value.selectedLlmModelId)
    }

    @Test
    fun `LMR-06 downloadModel is a no-op for unknown model id`() = runTest(testDispatcher) {
        val repository = createRepository()

        repository.downloadModel("unknown-model")

        coVerify(exactly = 0) { fileDownloader.downloadFile(any(), any(), any()) }
    }

    @Test
    fun `LMR-07 selectModel ignores models that are not downloaded`() = runTest(testDispatcher) {
        val repository = createRepository()

        repository.selectModel("gemma-4-e2b-it")

        assertNull(userSettingsFlow.value.selectedLlmModelId)
    }

    @Test
    fun `LMR-08 and LMR-09 deleteModel clears selection only when deleting the selected model`() =
        runTest(testDispatcher) {
            val repository = createRepository()
            repository.downloadModel("qwen3-0.6b")
            repository.downloadModel("gemma-4-e2b-it")
            assertEquals("gemma-4-e2b-it", userSettingsFlow.value.selectedLlmModelId)

            // Delete non-selected model
            repository.deleteModel("qwen3-0.6b")
            assertFalse(File(externalDir, "qwen3-0.6b.litertlm").exists())
            assertEquals("gemma-4-e2b-it", userSettingsFlow.value.selectedLlmModelId)

            // Delete selected model
            repository.deleteModel("gemma-4-e2b-it")
            assertFalse(File(externalDir, "gemma-4-e2b-it.litertlm").exists())
            assertNull(userSettingsFlow.value.selectedLlmModelId)
        }

    @Test
    fun `LMR-10 falls back to internal filesDir when getExternalFilesDir returns null`() = runTest(testDispatcher) {
        every { context.getExternalFilesDir("llm_models") } returns null
        val repository = createRepository()

        repository.downloadModel("qwen3-0.6b")

        assertTrue(File(internalDir, "llm_models/qwen3-0.6b.litertlm").exists())
        assertNotNull(repository.getModelFilePath("qwen3-0.6b"))
    }

    @Test
    fun `LMR-11 getModelFilePath returns null for zero-byte file`() = runTest(testDispatcher) {
        File(externalDir, "qwen3-0.6b.litertlm").createNewFile()
        val repository = createRepository()

        assertNull(repository.getModelFilePath("qwen3-0.6b"))
    }
}
