package es.pile.core.domain.repositories

import es.pile.core.domain.models.llm.LlmModelState
import kotlinx.coroutines.flow.Flow

/**
 * Repository responsible for managing the state and downloads of Large Language Models (LLMs).
 * It acts as the single source of truth for which LLMs are available, downloaded, and currently active.
 */
interface LlmModelRepository {
    /**
     * A reactive flow observing the states of all supported LLMs.
     */
    val llmModelsState: Flow<List<LlmModelState>>

    /**
     * The ID of the currently active LLM for local AI features.
     * This will emit a non-null ID only if local AI is enabled in settings and a model is selected.
     */
    val activeModelId: Flow<String?>

    /**
     * Triggers the download process for a specific LLM model by its [modelId].
     * If the model is already downloaded or downloading, this might be a no-op.
     *
     * @param modelId The unique identifier of the [es.pile.core.domain.models.llm.LlmModel] to download.
     */
    suspend fun downloadModel(modelId: String)

    /**
     * Selects a model to be the active one for local AI features.
     * The model should ideally be downloaded before selection, though implementations may allow
     * selecting a pending model.
     *
     * @param modelId The unique identifier of the model to select.
     */
    suspend fun selectModel(modelId: String)

    /**
     * Deletes a previously downloaded LLM model from the device storage to free up space.
     * If the deleted model was the currently selected one, the selection may be cleared.
     *
     * @param modelId The unique identifier of the model to delete.
     */
    suspend fun deleteModel(modelId: String)

    /**
     * Returns the absolute path on the device's file system to the `.litertlm` file for the given [modelId],
     * if it is downloaded. Otherwise, returns null.
     */
    suspend fun getModelFilePath(modelId: String): String?
}
