package es.pile.features.localAI.data.engine

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LiteRtLmJniException
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import es.pile.features.localAI.domain.engine.LlmEngineProvider
import es.pile.features.localAI.domain.engine.LlmInputTooLongException
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.seconds

class LiteRTLlmEngine(
    private val context: Context
) : LlmEngineProvider {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, THREAD_NAME)
    }
    private val dispatcher = executor.asCoroutineDispatcher()

    private val mutex = Mutex()
    private var engine: Engine? = null
    private var isUsingGpu: Boolean = false

    /**
     * Model path for which the GPU backend proved unusable. Avoids retrying GPU (and paying a full
     * model reload) every time the engine is initialized for the same model.
     */
    private var gpuUnavailableForModel: String? = null

    override suspend fun initialize(modelPath: String): Unit = withContext(dispatcher) {
        mutex.withLock {
            if (engine?.engineConfig?.modelPath == modelPath) return@withLock
            releaseInternal()

            if (gpuUnavailableForModel != modelPath) {
                try {
                    initializeWithBackend(modelPath, useGpu = true)
                    Napier.i("LLM Engine initialized on GPU with model $modelPath")
                    return@withLock
                } catch (e: CancellationException) {
                    throw e
                } catch (gpuError: Exception) {
                    Napier.w("GPU initialization failed for $modelPath, falling back to CPU", gpuError)
                    releaseInternal()
                }
            }

            try {
                initializeWithBackend(modelPath, useGpu = false)
                Napier.i("LLM Engine initialized on CPU with model $modelPath")
            } catch (e: CancellationException) {
                throw e
            } catch (cpuError: Exception) {
                Napier.e("Failed to initialize LLM Engine on CPU", cpuError)
                releaseInternal()
                throw cpuError
            }
            gpuUnavailableForModel = modelPath
        }
    }

    override suspend fun generateResponse(
        prompt: String,
        systemInstruction: String?
    ): String = withContext(dispatcher) {
        mutex.withLock {
            val activeEngine = engine ?: throw IllegalStateException("Engine not initialized")

            try {
                runGeneration(activeEngine, prompt, systemInstruction)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isInputTooLongError(e)) {
                    Napier.w("LLM input exceeded context window: ${e.message}")
                    throw LlmInputTooLongException(e.message ?: "Input exceeds model context window", e)
                }
                if (isInvalidArgumentError(e)) {
                    Napier.e("Invalid LLM generation request; skipping CPU fallback", e)
                    throw e
                }
                if (!isUsingGpu) {
                    Napier.e("Failed to generate LLM response on CPU", e)
                    throw e
                }

                Napier.w("GPU inference failed, falling back to CPU", e)
                val modelPath = activeEngine.engineConfig.modelPath
                releaseInternal()
                initializeWithBackend(modelPath, useGpu = false)

                val cpuEngine = engine ?: throw IllegalStateException("Engine not initialized")
                val response = try {
                    runGeneration(cpuEngine, prompt, systemInstruction)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (cpuError: Exception) {
                    if (isInputTooLongError(cpuError)) {
                        throw LlmInputTooLongException(
                            cpuError.message ?: "Input exceeds model context window",
                            cpuError
                        )
                    }
                    Napier.e("Failed to generate LLM response after CPU fallback", cpuError)
                    throw cpuError
                }
                gpuUnavailableForModel = modelPath
                response
            }
        }
    }

    override suspend fun release(): Unit = withContext(dispatcher) {
        mutex.withLock { releaseInternal() }
    }

    /**
     * Creates and initializes an [Engine]. The engine is stored only after `initialize()` succeeds,
     * so an engine whose initialization threw is never closed.
     */
    private fun initializeWithBackend(modelPath: String, useGpu: Boolean) {
        val config = EngineConfig(
            modelPath = modelPath,
            backend = if (useGpu) Backend.GPU() else Backend.CPU(),
            cacheDir = context.cacheDir.path
        )
        engine = Engine(config).also { it.initialize() }
        isUsingGpu = useGpu
    }

    /**
     * Runs a single, stateless generation on a fresh [com.google.ai.edge.litertlm.Conversation],
     * so no history leaks between prompts. The conversation is always closed afterwards, and never
     * while the native side is still streaming (unless it doesn't stop within [CANCEL_TIMEOUT]).
     */
    private suspend fun runGeneration(
        engine: Engine,
        prompt: String,
        systemInstruction: String?
    ): String =
        engine.createConversation(createConversationConfig(systemInstruction)).use { conversation ->
            val response = StringBuilder()
            val completion = CompletableDeferred<Unit>()

            conversation.sendMessageAsync(
                prompt,
                object : MessageCallback {
                    override fun onMessage(message: Message) {
                        synchronized(response) { response.append(message) }
                    }

                    override fun onDone() {
                        completion.complete(Unit)
                    }

                    override fun onError(throwable: Throwable) {
                        completion.completeExceptionally(throwable)
                    }
                },
                maxOutputToken = MAX_OUTPUT_TOKENS,
                thinkingConfig = ThinkingConfig(enableThinking = false)
            )

            try {
                completion.await()
            } catch (e: CancellationException) {
                conversation.cancelProcess()

                val stopped = withContext(NonCancellable) {
                    withTimeoutOrNull(CANCEL_TIMEOUT) {
                        runCatching { completion.await() }
                    } != null
                }
                if (!stopped) Napier.w("LLM generation did not stop within $CANCEL_TIMEOUT")
                throw e
            }

            synchronized(response) { response.toString() }
        }

    internal fun createConversationConfig(systemInstruction: String?) = ConversationConfig(
        systemInstruction = Contents.of(systemInstruction ?: DEFAULT_SYSTEM_INSTRUCTION),
        samplerConfig = SamplerConfig(topK = 10, topP = 0.95, temperature = 0.2)
    )

    private fun releaseInternal() {
        engine?.close()
        engine = null
        isUsingGpu = false
    }

    internal fun isInputTooLongError(throwable: Throwable): Boolean {
        val message = throwable.message ?: return false
        return message.contains("Input token ids are too long", ignoreCase = true) ||
            message.contains("maximum number of tokens", ignoreCase = true)
    }

    internal fun isInvalidArgumentError(throwable: Throwable): Boolean {
        if (throwable is IllegalArgumentException) return true
        if (throwable !is LiteRtLmJniException) return false
        val message = throwable.message ?: return false
        return message.contains("Status Code: 3", ignoreCase = true) ||
            message.contains("INVALID_ARGUMENT", ignoreCase = true)
    }

    private companion object {
        const val THREAD_NAME = "LiteRT-LM"
        const val DEFAULT_SYSTEM_INSTRUCTION = "You are a helpful assistant for document analysis."
        const val MAX_OUTPUT_TOKENS = 384
        val CANCEL_TIMEOUT = 5.seconds
    }
}
