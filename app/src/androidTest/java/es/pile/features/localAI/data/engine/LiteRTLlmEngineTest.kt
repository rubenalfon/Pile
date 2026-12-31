package es.pile.features.localAI.data.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.ai.edge.litertlm.LiteRtLmJniException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiteRTLlmEngineTest {

    private fun createEngine() = LiteRTLlmEngine(
        InstrumentationRegistry.getInstrumentation().targetContext
    )

    @Test(expected = IllegalStateException::class)
    fun llm01_generateResponseWithoutInitializeThrows() = runBlocking {
        createEngine().generateResponse("Hello")
        Unit
    }

    @Test
    fun llm02_initializeWithMissingModelPathThrows() = runBlocking {
        var threw = false
        try {
            createEngine().initialize("/non_existent_path_12345/missing.litertlm")
        } catch (_: Exception) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun llm13_releaseIsIdempotentWhenNotInitialized() = runBlocking {
        val engine = createEngine()
        engine.release()
        engine.release()
    }

    @Test
    fun llm05_isInputTooLongErrorDetectsKnownMessages() {
        val engine = createEngine()
        assertTrue(engine.isInputTooLongError(RuntimeException("Input token ids are too long")))
        assertTrue(engine.isInputTooLongError(RuntimeException("exceeded MAXIMUM NUMBER OF TOKENS")))
        assertFalse(engine.isInputTooLongError(RuntimeException("Out of memory")))
        assertFalse(engine.isInputTooLongError(RuntimeException()))
    }

    @Test
    fun llm06_isInvalidArgumentErrorDetectsIllegalArgAndJniStatusCode3() {
        val engine = createEngine()
        assertTrue(engine.isInvalidArgumentError(IllegalArgumentException("bad input")))
        assertTrue(engine.isInvalidArgumentError(LiteRtLmJniException("Error Status Code: 3 (bad arg)")))
        assertTrue(engine.isInvalidArgumentError(LiteRtLmJniException("INVALID_ARGUMENT from backend")))
        assertFalse(engine.isInvalidArgumentError(LiteRtLmJniException("Status Code: 13 INTERNAL")))
        assertFalse(engine.isInvalidArgumentError(RuntimeException("Status Code: 3")))
    }

    @Test
    fun llm17_createConversationConfigUsesDefaultWhenNull() {
        val engine = createEngine()
        val defaultConfig = engine.createConversationConfig(null)
        val customConfig = engine.createConversationConfig("Custom prompt")

        assertNotNull(defaultConfig.systemInstruction)
        assertNotNull(customConfig.systemInstruction)
    }
}
