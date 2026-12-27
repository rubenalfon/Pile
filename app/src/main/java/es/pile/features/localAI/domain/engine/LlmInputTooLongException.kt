package es.pile.features.localAI.domain.engine

/**
 * Thrown when the prompt sent to [LlmEngineProvider] exceeds the loaded model's maximum input
 * token window.
 */
class LlmInputTooLongException(
    message: String,
    cause: Throwable? = null,
) : IllegalArgumentException(message, cause)
