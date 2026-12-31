package es.pile.features.ocr.data.workers

import android.content.Context
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import es.pile.features.ocr.domain.usecases.UpdateDocumentOcrTextUseCase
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

class OcrWorkerTest {

    private val context: Context = mockk(relaxed = true)
    private val useCase: UpdateDocumentOcrTextUseCase = mockk()

    private fun createWorker(inputData: Data, runAttemptCount: Int = 0): OcrWorker {
        val params = mockk<WorkerParameters>(relaxed = true) {
            every { this@mockk.inputData } returns inputData
            every { this@mockk.runAttemptCount } returns runAttemptCount
        }
        return OcrWorker(context, params, useCase)
    }

    @Test
    fun `OCRW-01 returns failure when DOCUMENT_ID is missing`() = runTest {
        val worker = createWorker(Data.EMPTY)

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.failure(), result)
        coVerify(exactly = 0) { useCase(any()) }
    }

    @Test
    fun `OCRW-02 returns success when useCase succeeds`() = runTest {
        coEvery { useCase("doc1") } returns Result.success(Unit)
        val worker = createWorker(OcrWorker.buildInputData("doc1"))

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `OCRW-03 returns success without retry when document is deleted`() = runTest {
        coEvery { useCase("doc1") } returns Result.failure(NoSuchElementException("missing"))
        val worker = createWorker(OcrWorker.buildInputData("doc1"), runAttemptCount = 0)

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `OCRW-04 returns retry on transient failure below MAX_RETRIES`() = runTest {
        coEvery { useCase("doc1") } returns Result.failure(IOException("transient"))

        for (attempt in 0..2) {
            val worker = createWorker(OcrWorker.buildInputData("doc1"), runAttemptCount = attempt)
            assertEquals(ListenableWorker.Result.retry(), worker.doWork())
        }
    }

    @Test
    fun `OCRW-05 returns success when MAX_RETRIES is reached`() = runTest {
        coEvery { useCase("doc1") } returns Result.failure(RuntimeException("persistent"))
        val worker = createWorker(OcrWorker.buildInputData("doc1"), runAttemptCount = 3)

        val result = worker.doWork()

        assertEquals(ListenableWorker.Result.success(), result)
    }

    @Test
    fun `OCRW-06 rethrows CancellationException`() = runTest {
        coEvery { useCase("doc1") } throws CancellationException("cancelled")
        val worker = createWorker(OcrWorker.buildInputData("doc1"))

        assertFailsWith<CancellationException> {
            worker.doWork()
        }
    }

    @Test
    fun `OCRW-07 handles unexpected thrown exception based on retry count`() = runTest {
        coEvery { useCase("doc1") } throws IllegalStateException("boom")

        assertEquals(
            ListenableWorker.Result.retry(),
            createWorker(OcrWorker.buildInputData("doc1"), runAttemptCount = 1).doWork()
        )
        assertEquals(
            ListenableWorker.Result.success(),
            createWorker(OcrWorker.buildInputData("doc1"), runAttemptCount = 3).doWork()
        )
    }

    @Test
    fun `OCRW-08 buildInputData sets DOCUMENT_ID key`() {
        val data = OcrWorker.buildInputData("doc123")

        assertEquals("doc123", data.getString(OcrWorker.DOCUMENT_ID))
    }
}
