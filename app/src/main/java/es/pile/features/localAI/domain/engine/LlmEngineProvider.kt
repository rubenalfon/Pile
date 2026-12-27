package es.pile.features.localAI.domain.engine

/**
 * Provider responsible for managing the lifecycle of an on-device Large Language Model engine.
 * It provides a simple interface to execute prompts and retrieve results asynchronously.
 */
interface LlmEngineProvider {
    /**
     * Initializes the engine with the model file located at [modelPath].
     * The initialization process can be time-consuming (e.g., allocating memory, loading weights)
     * and will suspend until it's ready. If the engine was already initialized with the same path,
     * this might be a no-op.
     *
     * @param modelPath The absolute path to the `.litertlm` model file.
     */
    suspend fun initialize(modelPath: String)

    /**
     * Sends a text prompt to the initialized model and waits for the complete generated reply.
     *
     * @param prompt The input text to process.
     * @param systemInstruction Optional system instruction to steer the model's behavior for this
     *   generation. If null, the engine uses its default system instruction.
     * @return The generated text response from the model.
     * @throws IllegalStateException If the engine has not been initialized yet.
     */
    suspend fun generateResponse(
        prompt: String,
        systemInstruction: String? = null
    ): String

    /**
     * Releases all resources associated with the engine.
     * After this call, [initialize] must be called again before generating new responses.
     */
    suspend fun release()
}
