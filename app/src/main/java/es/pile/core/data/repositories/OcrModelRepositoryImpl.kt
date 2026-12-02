package es.pile.core.data.repositories

import android.content.Context
import es.pile.core.data.download.HttpFileDownloader
import es.pile.core.data.download.ModelDownloadCoordinator
import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.ocr.OcrModelConfig
import es.pile.core.domain.models.ocr.OcrModelFiles
import es.pile.core.domain.models.ocr.OcrModelGroup
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.domain.repositories.OcrModelRepository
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

/**
 * Implementation of [OcrModelRepository] managing local ONNX model files and downloading assets from remote storage.
 *
 * @property appContext The application context used to resolve local storage directories.
 * @property settingsRepository Repository to read and persist user settings such as selected OCR models.
 * @property fileDownloader Infrastructure class to download files.
 * @property ioDispatcher Coroutine dispatcher for performing IO operations.
 * @property downloadCoordinator Coordinator for model downloads.
 * @property externalScope Coroutine scope for performing background tasks.
 */
class OcrModelRepositoryImpl(
    private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val fileDownloader: HttpFileDownloader,
    private val ioDispatcher: CoroutineDispatcher,
    private val downloadCoordinator: ModelDownloadCoordinator,
    externalScope: CoroutineScope
) : OcrModelRepository {

    private val modelsDir = File(appContext.filesDir, MODELS_DIR).apply {
        if (!exists()) mkdirs()
    }

    /**
     * Internal state flow caching the physical presence of model files on disk.
     * Initialized on creation and updated upon successful downloads or deletions.
     */
    private val downloadedModels = MutableStateFlow<Set<String>>(emptySet())

    init {
        externalScope.launch(ioDispatcher) {
            val initialSet = getSupportedModelGroups().map { it.id }.filter { modelId ->
                isModelDownloaded(modelId)
            }.toSet()
            downloadedModels.value = initialSet
        }
    }

    override val ocrModelGroupsState: Flow<List<OcrModelGroupState>> = combine(
        downloadedModels,
        downloadCoordinator.downloadStates,
        settingsRepository.userSettings
    ) { downloaded, downloads, userSettings ->
        val selectedIds = userSettings.selectedOcrModelGroups

        getSupportedModelGroups().map { group ->
            OcrModelGroupState(
                group = group,
                isDownloaded = downloaded.contains(group.id),
                isSelected = selectedIds.contains(group.id) && downloaded.contains(group.id),
                downloadState = downloads[group.id] ?: DownloadState.Idle
            )
        }
    }

    override val activeModelGroupIds: Flow<Set<String>> = combine(
        settingsRepository.userSettings,
        ocrModelGroupsState
    ) { userSettings, groups ->
        if (!userSettings.isLocalAiEnabled) {
            emptySet()
        } else {
            groups.asSequence()
                .filter { it.isDownloaded && it.isSelected }
                .map { it.group.id }
                .toSet()
        }
    }.distinctUntilChanged()

    override fun getSupportedModelGroups(): List<OcrModelGroup> = OcrModelConfig.SUPPORTED_MODELS

    override suspend fun getModelFiles(modelGroupId: String): OcrModelFiles? =
        withContext(ioDispatcher) {
            if (!isModelDownloaded(modelGroupId)) return@withContext null

            return@withContext OcrModelFiles(
                detectorFile = getDetectorFile(),
                recognizerFile = getRecognizerFile(modelGroupId),
                dictionaryFile = getDictionaryFile(modelGroupId)
            )
        }

    override suspend fun toggleModelGroupSelection(modelGroupId: String) {
        withContext(ioDispatcher) {
            if (!isModelDownloaded(modelGroupId)) return@withContext
            val currentSettings = settingsRepository.userSettings.first()
            val currentSelected = currentSettings.selectedOcrModelGroups
            val newSelected = if (modelGroupId in currentSelected) {
                currentSelected - modelGroupId
            } else {
                currentSelected + modelGroupId
            }
            settingsRepository.updateSelectedOcrModelGroups(newSelected)
        }
    }

    override suspend fun downloadModel(modelGroupId: String) = withContext(ioDispatcher) {
        val group = OcrModelConfig.SUPPORTED_MODELS.find { it.id == modelGroupId }
        requireNotNull(group) { "Model group id $modelGroupId is not supported" }

        val deviceLanguageCodes = List(appContext.resources.configuration.locales.size()) { i ->
            appContext.resources.configuration.locales.get(i).language
        }
        val displayName = group.getDisplayName(deviceLanguageCodes)

        val filesToDownload = buildList {
            val detFile = getDetectorFile()
            if (!detFile.exists() || detFile.length() == 0L) add(baseDetUrl to detFile)

            val recFile = getRecognizerFile(modelGroupId)
            if (!recFile.exists() || recFile.length() == 0L) add(getRecUrl(modelGroupId) to recFile)

            val dictFile = getDictionaryFile(modelGroupId)
            if (!dictFile.exists() || dictFile.length() == 0L) add(getDictUrl(modelGroupId) to dictFile)
        }

        if (filesToDownload.isEmpty()) {
            downloadCoordinator.markSuccess(modelGroupId)
            downloadedModels.update { it + modelGroupId }
            val currentSettings = settingsRepository.userSettings.first()
            settingsRepository.updateSelectedOcrModelGroups(
                currentSettings.selectedOcrModelGroups + modelGroupId
            )
            return@withContext
        }

        downloadCoordinator.runDownload(
            id = modelGroupId,
            displayName = displayName,
            onCompleted = {
                downloadedModels.update { it + modelGroupId }
                val currentSettings = settingsRepository.userSettings.first()
                settingsRepository.updateSelectedOcrModelGroups(
                    currentSettings.selectedOcrModelGroups + modelGroupId
                )
            }
        ) { onProgress ->
            val totalFiles = filesToDownload.size
            filesToDownload.forEachIndexed { index, (urlString, targetFile) ->
                fileDownloader.downloadFile(
                    urlString = urlString,
                    targetFile = targetFile,
                    onProgress = { fileProgress ->
                        val overallProgress = (index + fileProgress) / totalFiles
                        onProgress(overallProgress)
                    }
                )
            }
        }
    }

    override suspend fun deleteModel(modelGroupId: String) = withContext(ioDispatcher) {
        if (getSupportedModelGroups().none { it.id == modelGroupId }) return@withContext
        getRecognizerFile(modelGroupId).delete()
        getDictionaryFile(modelGroupId).delete()
        downloadCoordinator.clear(modelGroupId)
        downloadedModels.update { it - modelGroupId }

        val currentSettings = settingsRepository.userSettings.first()
        if (modelGroupId in currentSettings.selectedOcrModelGroups) {
            settingsRepository.updateSelectedOcrModelGroups(currentSettings.selectedOcrModelGroups - modelGroupId)
        }

        if (downloadedModels.value.isEmpty()) {
            val detFile = getDetectorFile()
            if (detFile.exists()) {
                detFile.delete()
            }
        }
    }

    private fun isModelDownloaded(modelPrefix: String): Boolean {
        val detFile = getDetectorFile()
        val recFile = getRecognizerFile(modelPrefix)
        val dictFile = getDictionaryFile(modelPrefix)
        return detFile.exists() && detFile.length() > 0 &&
                recFile.exists() && recFile.length() > 0 &&
                dictFile.exists() && dictFile.length() > 0
    }

    private fun getDetectorFile() = File(modelsDir, DETECTOR_FILE_NAME)
    private fun getRecognizerFile(modelPrefix: String) =
        File(modelsDir, "${modelPrefix}_$RECOGNIZER_FILE_SUFFIX")

    private fun getDictionaryFile(modelPrefix: String) =
        File(modelsDir, "${modelPrefix}_$DICTIONARY_FILE_SUFFIX")

    private val baseDetUrl =
        "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/detection/v3/$DETECTOR_FILE_NAME"

    private fun getRecUrl(modelPrefix: String) =
        "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/$modelPrefix/$RECOGNIZER_FILE_SUFFIX"

    private fun getDictUrl(modelPrefix: String) =
        "https://huggingface.co/monkt/paddleocr-onnx/resolve/main/languages/$modelPrefix/$DICTIONARY_FILE_SUFFIX"

    companion object {
        private const val MODELS_DIR = "ocr_models"
        private const val DETECTOR_FILE_NAME = "det.onnx"
        private const val RECOGNIZER_FILE_SUFFIX = "rec.onnx"
        private const val DICTIONARY_FILE_SUFFIX = "dict.txt"
    }
}