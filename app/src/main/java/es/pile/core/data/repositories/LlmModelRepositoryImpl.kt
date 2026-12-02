package es.pile.core.data.repositories

import android.content.Context
import es.pile.core.data.download.HttpFileDownloader
import es.pile.core.data.download.ModelDownloadCoordinator
import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.llm.LlmModel
import es.pile.core.domain.models.llm.LlmModelState
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.core.domain.repositories.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class LlmModelRepositoryImpl(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val fileDownloader: HttpFileDownloader,
    private val ioDispatcher: CoroutineDispatcher,
    private val downloadCoordinator: ModelDownloadCoordinator,
    externalScope: CoroutineScope
) : LlmModelRepository {

    private val modelsDir: File by lazy {
        val baseDir = appContext.getExternalFilesDir("llm_models") ?: File(appContext.filesDir, "llm_models")
        baseDir.apply { if (!exists()) mkdirs() }
    }

    private val availableModels = listOf(
        LlmModel(
            id = "qwen3-0.6b",
            name = "Qwen3 0.6B",
            sizeInMb = 686f,
            downloadUrl = "https://huggingface.co/litert-community/Qwen3-0.6B/resolve/main/Qwen3-0.6B.litertlm",
            isRecommended = true
        ),
        LlmModel(
            id = "gemma-4-e2b-it",
            name = "Gemma 4 E2B",
            sizeInMb = 2469f,
            downloadUrl = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
            isRecommended = false
        )
    )

    private val downloadedModels = MutableStateFlow<Set<String>>(emptySet())

    init {
        externalScope.launch(ioDispatcher) {
            val initialSet = availableModels.map { it.id }.filter { modelId ->
                isModelDownloaded(modelId)
            }.toSet()
            downloadedModels.value = initialSet
        }
    }

    private val selectedModelId: Flow<String?> = combine(
        settingsRepository.userSettings,
        downloadedModels
    ) { settings, downloaded ->
        settings.selectedLlmModelId?.takeIf { it in downloaded }
    }.distinctUntilChanged()

    override val activeModelId: Flow<String?> = combine(
        settingsRepository.userSettings,
        selectedModelId
    ) { settings, selectedId ->
        if (!settings.isLocalAiEnabled) null else selectedId
    }.distinctUntilChanged()

    override val llmModelsState: Flow<List<LlmModelState>> = combine(
        downloadedModels,
        selectedModelId,
        downloadCoordinator.downloadStates
    ) { downloaded, selectedId, downloadStates ->
        availableModels.map { model ->
            LlmModelState(
                model = model,
                isDownloaded = downloaded.contains(model.id),
                isSelected = model.id == selectedId,
                downloadState = downloadStates[model.id] ?: DownloadState.Idle
            )
        }
    }

    override suspend fun downloadModel(modelId: String) = withContext(ioDispatcher) {
        val model = availableModels.find { it.id == modelId } ?: return@withContext
        val file = getFileForModel(modelId)

        if (file.exists() && file.length() > 0) {
            downloadCoordinator.markSuccess(modelId)
            downloadedModels.update { it + modelId }
            settingsRepository.updateSelectedLlmModelId(modelId)
            return@withContext
        }

        downloadCoordinator.runDownload(
            id = modelId,
            displayName = model.name,
            onCompleted = {
                downloadedModels.update { it + modelId }
                settingsRepository.updateSelectedLlmModelId(modelId)
            }
        ) { onProgress ->
            fileDownloader.downloadFile(
                urlString = model.downloadUrl,
                targetFile = file,
                onProgress = onProgress
            )
        }
    }

    override suspend fun selectModel(modelId: String) = withContext(ioDispatcher) {
        if (!isModelDownloaded(modelId)) return@withContext
        settingsRepository.updateSelectedLlmModelId(modelId)
    }

    override suspend fun deleteModel(modelId: String) = withContext(ioDispatcher) {
        val file = getFileForModel(modelId)
        if (file.exists()) {
            file.delete()
        }
        downloadCoordinator.clear(modelId)
        downloadedModels.update { it - modelId }

        val currentSettings = settingsRepository.userSettings.first()
        if (currentSettings.selectedLlmModelId == modelId) {
            settingsRepository.updateSelectedLlmModelId(null)
        }
    }

    override suspend fun getModelFilePath(modelId: String): String? = withContext(ioDispatcher) {
        if (isModelDownloaded(modelId)) getFileForModel(modelId).absolutePath else null
    }

    private fun getFileForModel(modelId: String): File {
        return File(modelsDir, "$modelId.litertlm")
    }

    private fun isModelDownloaded(modelId: String): Boolean {
        val file = getFileForModel(modelId)
        return file.exists() && file.length() > 0
    }
}