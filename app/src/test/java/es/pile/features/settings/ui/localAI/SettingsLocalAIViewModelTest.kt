package es.pile.features.settings.ui.localAI

import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.UserSettings
import es.pile.core.domain.models.llm.LlmModel
import es.pile.core.domain.models.llm.LlmModelState
import es.pile.core.domain.models.ocr.OcrModelGroup
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.domain.providers.DeviceLocaleProvider
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.core.domain.repositories.OcrModelRepository
import es.pile.core.domain.repositories.SettingsRepository
import es.pile.core.ui.util.UiText
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsLocalAIViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private val userSettingsFlow = MutableStateFlow(UserSettings(isLocalAiEnabled = true))
    private val ocrGroupsFlow = MutableStateFlow<List<OcrModelGroupState>>(emptyList())
    private val llmModelsFlow = MutableStateFlow<List<LlmModelState>>(emptyList())

    private val settingsRepository: SettingsRepository = mockk(relaxed = true)
    private val ocrModelRepository: OcrModelRepository = mockk(relaxed = true)
    private val llmModelRepository: LlmModelRepository = mockk(relaxed = true)
    private val deviceLocaleProvider: DeviceLocaleProvider = mockk()

    private val latinGroup = OcrModelGroup(id = "latin", languageCodes = listOf("es"), sizeInMb = 10f)
    private val englishGroup = OcrModelGroup(id = "english", languageCodes = listOf("en"), sizeInMb = 10f)
    private val qwenModel = LlmModel(
        id = "qwen3-0.6b",
        name = "Qwen3 0.6B",
        sizeInMb = 600f,
        downloadUrl = "https://example.com/qwen",
        isRecommended = true
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        every { settingsRepository.userSettings } returns userSettingsFlow
        every { ocrModelRepository.ocrModelGroupsState } returns ocrGroupsFlow
        every { llmModelRepository.llmModelsState } returns llmModelsFlow
        every { deviceLocaleProvider.getLanguageCodes() } returns listOf("es")

        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Idle),
            OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Idle)
        )
        llmModelsFlow.value = listOf(
            LlmModelState(qwenModel, isDownloaded = false, isSelected = false, downloadState = DownloadState.Idle)
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() = SettingsLocalAIViewModel(
        settingsRepository = settingsRepository,
        ocrModelRepository = ocrModelRepository,
        llmModelRepository = llmModelRepository,
        deviceLocaleProvider = deviceLocaleProvider
    )

    @Test
    fun `error snackbar is shown only once even when another download progresses`() = runTest {
        val viewModel = createViewModel()
        assertNull(viewModel.state.value.snackbarMessage)

        val errorMsg = UiText.DynamicString("Failed to download")

        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(0.1f)),
            OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(0.1f))
        )
        assertNull(viewModel.state.value.snackbarMessage)

        // Latin fails while English keeps progressing
        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Error(errorMsg)),
            OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(0.2f))
        )
        assertEquals(errorMsg, viewModel.state.value.snackbarMessage)

        viewModel.handleEvent(SettingsLocalAIEvent.OnSnackbarMessageShown)
        assertNull(viewModel.state.value.snackbarMessage)

        // English keeps updating progress while Latin remains in Error
        for (step in 3..10) {
            ocrGroupsFlow.value = listOf(
                OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Error(errorMsg)),
                OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(step / 10f))
            )
            assertNull(viewModel.state.value.snackbarMessage)
        }
    }

    @Test
    fun `retrying a failed model shows snackbar again if it fails again`() = runTest {
        val viewModel = createViewModel()
        val errorMsg = UiText.DynamicString("Network error")

        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Error(errorMsg)),
            OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Idle)
        )
        assertEquals(errorMsg, viewModel.state.value.snackbarMessage)

        viewModel.handleEvent(SettingsLocalAIEvent.OnSnackbarMessageShown)
        assertNull(viewModel.state.value.snackbarMessage)

        // Retry transitions back to Downloading
        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(0f)),
            OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Idle)
        )
        assertNull(viewModel.state.value.snackbarMessage)

        // Fails again -> snackbar shown once again
        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Error(errorMsg)),
            OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Idle)
        )
        assertEquals(errorMsg, viewModel.state.value.snackbarMessage)
    }

    @Test
    fun `llm download error sets snackbar message once`() = runTest {
        val viewModel = createViewModel()
        val llmError = UiText.DynamicString("LLM error")

        llmModelsFlow.value = listOf(
            LlmModelState(qwenModel, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(0.5f))
        )
        assertNull(viewModel.state.value.snackbarMessage)

        llmModelsFlow.value = listOf(
            LlmModelState(qwenModel, isDownloaded = false, isSelected = false, downloadState = DownloadState.Error(llmError))
        )
        assertEquals(llmError, viewModel.state.value.snackbarMessage)

        viewModel.handleEvent(SettingsLocalAIEvent.OnSnackbarMessageShown)
        assertNull(viewModel.state.value.snackbarMessage)
    }

    @Test
    fun `SVM-02 OnUseAIClicked toggles isLocalAiEnabled setting`() = runTest {
        val viewModel = createViewModel()
        viewModel.handleEvent(SettingsLocalAIEvent.OnUseAIClicked)

        io.mockk.coVerify(exactly = 1) { settingsRepository.updateLocalAi(false) }
    }

    @Test
    fun `SVM-03 clicking downloaded OCR group toggles selection without downloading`() = runTest {
        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = true, isSelected = false, downloadState = DownloadState.Idle)
        )
        val viewModel = createViewModel()

        viewModel.handleEvent(SettingsLocalAIEvent.OnOcrModelGroupClicked("latin"))

        io.mockk.coVerify(exactly = 1) { ocrModelRepository.toggleModelGroupSelection("latin") }
        io.mockk.coVerify(exactly = 0) { ocrModelRepository.downloadModel(any()) }
    }

    @Test
    fun `SVM-04 clicking non-downloaded OCR group triggers download`() = runTest {
        val viewModel = createViewModel()

        viewModel.handleEvent(SettingsLocalAIEvent.OnOcrModelGroupClicked("latin"))

        io.mockk.coVerify(exactly = 1) { ocrModelRepository.downloadModel("latin") }
    }

    @Test
    fun `SVM-05 clicking OCR or LLM model while Downloading does not restart download`() = runTest {
        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(0.4f))
        )
        llmModelsFlow.value = listOf(
            LlmModelState(qwenModel, isDownloaded = false, isSelected = false, downloadState = DownloadState.Downloading(0.3f))
        )
        val viewModel = createViewModel()

        viewModel.handleEvent(SettingsLocalAIEvent.OnOcrModelGroupClicked("latin"))
        viewModel.handleEvent(SettingsLocalAIEvent.OnLlmModelClicked("qwen3-0.6b"))

        io.mockk.coVerify(exactly = 0) { ocrModelRepository.downloadModel(any()) }
        io.mockk.coVerify(exactly = 0) { llmModelRepository.downloadModel(any()) }
    }

    @Test
    fun `SVM-06 clicking downloaded LLM model calls selectModel`() = runTest {
        llmModelsFlow.value = listOf(
            LlmModelState(qwenModel, isDownloaded = true, isSelected = false, downloadState = DownloadState.Success)
        )
        val viewModel = createViewModel()

        viewModel.handleEvent(SettingsLocalAIEvent.OnLlmModelClicked("qwen3-0.6b"))

        io.mockk.coVerify(exactly = 1) { llmModelRepository.selectModel("qwen3-0.6b") }
        io.mockk.coVerify(exactly = 0) { llmModelRepository.downloadModel(any()) }
    }

    @Test
    fun `SVM-07 delete dialog dismiss cancels and confirm deletes from matching repository only`() = runTest {
        val viewModel = createViewModel()

        // Dismiss cancels deletion
        viewModel.handleEvent(SettingsLocalAIEvent.OnDeleteAiModel("latin"))
        assertEquals(true, viewModel.state.value.showDeleteAiModelDialog)
        viewModel.handleEvent(SettingsLocalAIEvent.OnDismissDeleteAiModel)
        assertEquals(false, viewModel.state.value.showDeleteAiModelDialog)
        io.mockk.coVerify(exactly = 0) { ocrModelRepository.deleteModel(any()) }

        // Confirm OCR deletion
        viewModel.handleEvent(SettingsLocalAIEvent.OnDeleteAiModel("latin"))
        viewModel.handleEvent(SettingsLocalAIEvent.OnConfirmDeleteAiModel)
        io.mockk.coVerify(exactly = 1) { ocrModelRepository.deleteModel("latin") }
        io.mockk.coVerify(exactly = 0) { llmModelRepository.deleteModel(any()) }

        // Confirm LLM deletion
        viewModel.handleEvent(SettingsLocalAIEvent.OnDeleteAiModel("qwen3-0.6b"))
        viewModel.handleEvent(SettingsLocalAIEvent.OnConfirmDeleteAiModel)
        io.mockk.coVerify(exactly = 1) { llmModelRepository.deleteModel("qwen3-0.6b") }
    }

    @Test
    fun `SVM-08 OnDeleteAllModels deletes only downloaded models`() = runTest {
        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = true, isSelected = true),
            OcrModelGroupState(englishGroup, isDownloaded = false, isSelected = false)
        )
        llmModelsFlow.value = listOf(
            LlmModelState(qwenModel, isDownloaded = true, isSelected = true)
        )
        val viewModel = createViewModel()

        viewModel.handleEvent(SettingsLocalAIEvent.OnShowDeleteAllModelsDialog)
        assertEquals(true, viewModel.state.value.showDeleteAllModelsDialog)
        viewModel.handleEvent(SettingsLocalAIEvent.OnDeleteAllModels)
        assertEquals(false, viewModel.state.value.showDeleteAllModelsDialog)

        io.mockk.coVerify(exactly = 1) { ocrModelRepository.deleteModel("latin") }
        io.mockk.coVerify(exactly = 0) { ocrModelRepository.deleteModel("english") }
        io.mockk.coVerify(exactly = 1) { llmModelRepository.deleteModel("qwen3-0.6b") }
    }

    @Test
    fun `SVM-09 sorts recommended device language OCR group first`() = runTest {
        val ruGroup = OcrModelGroup(id = "eslav", languageCodes = listOf("ru"), sizeInMb = 11f)
        every { deviceLocaleProvider.getLanguageCodes() } returns listOf("ru")
        ocrGroupsFlow.value = listOf(
            OcrModelGroupState(latinGroup, isDownloaded = false, isSelected = false),
            OcrModelGroupState(ruGroup, isDownloaded = false, isSelected = false)
        )
        val viewModel = createViewModel()

        assertEquals("eslav", viewModel.state.value.ocrModelGroupsState.first().group.id)
    }

    @Test
    fun `SVM-10 documents current notification permission rationale dialog behavior`() = runTest {
        val viewModel = createViewModel()
        viewModel.handleEvent(
            SettingsLocalAIEvent.OnPermissionInfoUpdated(isGranted = false, shouldShowRationale = true)
        )
        assertEquals(true, viewModel.state.value.isNotificationPermissionPermanentlyDenied)
    }
}
