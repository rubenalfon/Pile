package es.pile.core.data.repositories

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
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
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class OcrModelRepositoryImplTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    private lateinit var filesDir: File
    private lateinit var context: Context
    private lateinit var userSettingsFlow: MutableStateFlow<UserSettings>
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var fileDownloader: HttpFileDownloader
    private lateinit var downloadCoordinator: ModelDownloadCoordinator

    @Before
    fun setup() {
        filesDir = tempFolder.newFolder("files")
        val localeList = mockk<LocaleList> {
            every { size() } returns 0
        }
        val configMock = mockk<Configuration>(relaxed = true) {
            every { locales } returns localeList
        }
        val resources = mockk<Resources>(relaxed = true) {
            every { configuration } returns configMock
        }
        context = mockk(relaxed = true) {
            every { this@mockk.filesDir } returns this@OcrModelRepositoryImplTest.filesDir
            every { this@mockk.resources } returns resources
        }
        userSettingsFlow = MutableStateFlow(UserSettings(isLocalAiEnabled = true))
        settingsRepository = mockk {
            every { userSettings } returns userSettingsFlow
            coEvery { updateSelectedOcrModelGroups(any()) } answers {
                userSettingsFlow.value = userSettingsFlow.value.copy(selectedOcrModelGroups = firstArg())
            }
        }
        fileDownloader = mockk {
            coEvery { downloadFile(any(), any(), any()) } answers {
                val targetFile = secondArg<File>()
                targetFile.parentFile?.mkdirs()
                targetFile.writeBytes(byteArrayOf(1, 2, 3, 4))
                thirdArg<(Float) -> Unit>()(1f)
            }
        }
        downloadCoordinator = ModelDownloadCoordinator(
            notificationHelper = mockk<DownloadNotificationHelper>(relaxed = true),
            ioDispatcher = testDispatcher
        )
    }

    private fun createRepository() = OcrModelRepositoryImpl(
        appContext = context,
        settingsRepository = settingsRepository,
        fileDownloader = fileDownloader,
        ioDispatcher = testDispatcher,
        downloadCoordinator = downloadCoordinator,
        externalScope = testScope
    )

    @Test
    fun `OMR-01 and OMR-02 downloadModel downloads det, rec, and dict and selects group`() = runTest(testDispatcher) {
        val repository = createRepository()

        repository.downloadModel("latin")

        val state = repository.ocrModelGroupsState.first().first { it.group.id == "latin" }
        assertEquals(DownloadState.Success, state.downloadState)
        assertTrue(state.isDownloaded)
        assertTrue(state.isSelected)
        coVerify(exactly = 3) { fileDownloader.downloadFile(any(), any(), any()) }
        coVerify { fileDownloader.downloadFile(match { it.endsWith("det.onnx") }, any(), any()) }
        coVerify { fileDownloader.downloadFile(match { it.endsWith("latin/rec.onnx") }, any(), any()) }
        coVerify { fileDownloader.downloadFile(match { it.endsWith("latin/dict.txt") }, any(), any()) }
    }

    @Test
    fun `OMR-03 second model download reuses existing shared det onnx`() = runTest(testDispatcher) {
        val repository = createRepository()

        repository.downloadModel("latin")
        repository.downloadModel("english")

        coVerify(exactly = 5) { fileDownloader.downloadFile(any(), any(), any()) }
    }

    @Test
    fun `OMR-04 and OMR-05 deleteModel preserves det when other model exists and removes it for last model`() =
        runTest(testDispatcher) {
            val repository = createRepository()
            val modelsDir = File(filesDir, "ocr_models")
            val detFile = File(modelsDir, "det.onnx")

            repository.downloadModel("latin")
            repository.downloadModel("english")

            repository.deleteModel("latin")
            assertTrue("det.onnx must remain while english is still downloaded", detFile.exists())
            assertFalse(File(modelsDir, "latin_rec.onnx").exists())
            assertFalse(File(modelsDir, "latin_dict.txt").exists())
            assertFalse("latin" in userSettingsFlow.value.selectedOcrModelGroups)

            repository.deleteModel("english")
            assertFalse("det.onnx must be deleted once last model is removed", detFile.exists())
            assertTrue(userSettingsFlow.value.selectedOcrModelGroups.isEmpty())
        }

    @Test
    fun `OMR-06 downloadModel throws IllegalArgumentException for unsupported id`() = runTest(testDispatcher) {
        val repository = createRepository()

        assertFailsWith<IllegalArgumentException> {
            repository.downloadModel("klingon")
        }
    }

    @Test
    fun `OMR-07 activeModelGroupIds is empty when local AI is disabled`() = runTest(testDispatcher) {
        val repository = createRepository()
        repository.downloadModel("latin")
        assertEquals(setOf("latin"), repository.activeModelGroupIds.first())

        userSettingsFlow.value = userSettingsFlow.value.copy(isLocalAiEnabled = false)
        assertEquals(emptySet<String>(), repository.activeModelGroupIds.first())
    }

    @Test
    fun `OMR-08 and OMR-09 toggleModelGroupSelection ignores non-downloaded and toggles downloaded`() =
        runTest(testDispatcher) {
            val repository = createRepository()

            repository.toggleModelGroupSelection("latin")
            assertTrue(userSettingsFlow.value.selectedOcrModelGroups.isEmpty())

            repository.downloadModel("latin")
            assertTrue("latin" in userSettingsFlow.value.selectedOcrModelGroups)

            repository.toggleModelGroupSelection("latin")
            assertFalse("latin" in userSettingsFlow.value.selectedOcrModelGroups)

            repository.toggleModelGroupSelection("latin")
            assertTrue("latin" in userSettingsFlow.value.selectedOcrModelGroups)
        }

    @Test
    fun `OMR-10 and OMR-11 getModelFiles returns null when a file is missing or zero bytes`() =
        runTest(testDispatcher) {
            val repository = createRepository()
            val modelsDir = File(filesDir, "ocr_models").apply { mkdirs() }
            File(modelsDir, "det.onnx").writeBytes(byteArrayOf(1, 2))
            File(modelsDir, "latin_rec.onnx").writeBytes(byteArrayOf(3, 4))
            // dict.txt missing
            assertNull(repository.getModelFiles("latin"))

            // dict.txt exists but 0 bytes
            val dict = File(modelsDir, "latin_dict.txt").apply { createNewFile() }
            assertNull(repository.getModelFiles("latin"))

            // All non-empty
            dict.writeText("a\nb")
            assertNotNull(repository.getModelFiles("latin"))
        }
}
