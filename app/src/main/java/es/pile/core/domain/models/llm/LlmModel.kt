package es.pile.core.domain.models.llm

/**
 * Represents a downloadable Large Language Model (LLM) for on-device inference.
 *
 * @property id The unique identifier of the model.
 * @property name The display name of the model.
 * @property sizeInMb The estimated size of the model file in megabytes.
 * @property downloadUrl The URL from which the `.litertlm` model file can be downloaded.
 * @property isRecommended Indicates whether this model is recommended for the user's device.
 */
data class LlmModel(
    val id: String,
    val name: String,
    val sizeInMb: Float,
    val downloadUrl: String,
    val isRecommended: Boolean = false
)
