package es.pile.features.localAI.data.workers

import android.content.Context
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import es.pile.features.localAI.domain.engine.LlmInputTooLongException
import es.pile.features.localAI.domain.usecases.ExtractDocumentDetailsUseCase
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import kotlin.test.assertFailsWith

class LlmExtractionWorkerTest {

    private val context: Context = mockk(relaxed = true)
    private val useCase: ExtractDocumentDetailsUseCase = mockk()

    private fun createWorker(inputData: Data, runAttemptCount: Int = 0): LlmExtractionWorker {
        val params = mockk<WorkerParameters>(relaxed = true) {
            every { this@mockk.inputData } returns inputData
            every { this@mockk.runAttemptCount } returns runAttemptCount
        }
        return LlmExtractionWorker(context, params, useCase)
    }

    @Test
    fun `LLMW-01 returns failure when KEY_DOCUMENT_ID is missing`() = runTest {
        val worker = createWorker(Data.EMPTY)

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.failure(), result)
        coVerify(exactly = 0) { useCase(any()) }
    }

    @Test
    fun `LLMW-02 returns success when extraction succeeds`() = runTest {
        coEvery { useCase("doc-1") } returns Result.success(Unit)

        val result = createWorker(LlmExtractionWorker.buildInputData("doc-1")).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `LLMW-03 returns success without retry when document is deleted`() = runTest {
        coEvery { useCase("doc-1") } returns Result.failure(NoSuchElementException("deleted"))

        val result = createWorker(LlmExtractionWorker.buildInputData("doc-1"), runAttemptCount = 0).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `LLMW-04 returns success without retry on LlmInputTooLongException`() = runTest {
        coEvery { useCase("doc-1") } returns Result.failure(LlmInputTooLongException("too long"))

        val result = createWorker(LlmExtractionWorker.buildInputData("doc-1"), runAttemptCount = 0).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `LLMW-05 returns retry on transient failure below MAX_RETRIES`() = runTest {
        coEvery { useCase("doc-1") } returns Result.failure(IOException("io fail"))

        for (attempt in 0..2) {
            val worker = createWorker(LlmExtractionWorker.buildInputData("doc-1"), runAttemptCount = attempt)
            assertEquals(ListenableWorker.Result.retry(), worker.doWork())
        }
    }

    @Test
    fun `LLMW-06 returns success when MAX_RETRIES is reached`() = runTest {
        coEvery { useCase("doc-1") } returns Result.failure(RuntimeException("fatal"))

        val result = createWorker(LlmExtractionWorker.buildInputData("doc-1"), runAttemptCount = 3).doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `LLMW-07 rethrows CancellationException`() = runTest {
        coEvery { useCase("doc-1") } throws CancellationException("cancelled")

        assertFailsWith<CancellationException> {
            createWorker(LlmExtractionWorker.buildInputData("doc-1")).doWork()
        }
    }

    @Test
    fun `LLMW-08 handles unexpected thrown exception based on runAttemptCount`() = runTest {
        coEvery { useCase("doc-1") } throws RuntimeException("unexpected")

        assertEquals(
            ListenableWorker.Result.retry(),
            createWorker(LlmExtractionWorker.buildInputData("doc-1"), runAttemptCount = 2).doWork()
        )
        assertEquals(
            ListenableWorker.Result.success(),
            createWorker(LlmExtractionWorker.buildInputData("doc-1"), runAttemptCount = 3).doWork()
        )
    }

    @Test
    fun `LLMW-09 buildInputData sets KEY_DOCUMENT_ID`() {
        val data = LlmExtractionWorker.buildInputData("doc-99")

        assertEquals("doc-99", data.getString(LlmExtractionWorker.KEY_DOCUMENT_ID))
    }
}
