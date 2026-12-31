package es.pile.core.data.download

import es.pile.core.domain.models.DownloadState
import es.pile.core.utils.DownloadNotificationHelper
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class ModelDownloadCoordinatorTest {

    private val notificationHelper: DownloadNotificationHelper = mockk(relaxed = true)
    private val testDispatcher = UnconfinedTestDispatcher()
    private val coordinator = ModelDownloadCoordinator(notificationHelper, testDispatcher)

    @Test
    fun `MDC-01 ignores concurrent download request for the same id`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val invocations = AtomicInteger(0)

        val first = async {
            coordinator.runDownload("latin", "Latin") {
                invocations.incrementAndGet()
                gate.await()
            }
        }
        val second = async {
            coordinator.runDownload("latin", "Latin") {
                invocations.incrementAndGet()
            }
        }
        second.await()
        gate.complete(Unit)
        first.await()

        assertEquals(1, invocations.get())
        assertEquals(DownloadState.Success, coordinator.downloadStates.value["latin"])
    }

    @Test
    fun `MDC-02 tracks concurrent downloads for different ids independently`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()

        val first = async {
            coordinator.runDownload("latin", "Latin") { onProgress ->
                onProgress(0.4f)
                gate.await()
            }
        }
        val second = async {
            coordinator.runDownload("qwen3-0.6b", "Qwen3") { onProgress ->
                onProgress(0.7f)
            }
        }
        second.await()

        assertEquals(DownloadState.Downloading(0.4f), coordinator.downloadStates.value["latin"])
        assertEquals(DownloadState.Success, coordinator.downloadStates.value["qwen3-0.6b"])

        gate.complete(Unit)
        first.await()
        assertEquals(DownloadState.Success, coordinator.downloadStates.value["latin"])
    }

    @Test
    fun `MDC-03 clears state, cancels notification, and rethrows on cancellation`() = runTest(testDispatcher) {
        assertFailsWith<CancellationException> {
            coordinator.runDownload("latin", "Latin") {
                throw CancellationException("stopped")
            }
        }

        assertNull(coordinator.downloadStates.value["latin"])
        verify(exactly = 1) { notificationHelper.cancel("latin".hashCode()) }
    }

    @Test
    fun `MDC-04 runs onCompleted before setting Success and notifies progress and success`() = runTest(testDispatcher) {
        var stateDuringOnCompleted: DownloadState? = null

        coordinator.runDownload(
            id = "latin",
            displayName = "Latin",
            onCompleted = {
                stateDuringOnCompleted = coordinator.downloadStates.value["latin"]
            }
        ) { onProgress ->
            onProgress(0.5f)
        }

        assertTrue(stateDuringOnCompleted is DownloadState.Downloading)
        assertEquals(DownloadState.Success, coordinator.downloadStates.value["latin"])
        verify { notificationHelper.showProgress("latin".hashCode(), any(), 0) }
        verify { notificationHelper.showProgress("latin".hashCode(), any(), 50) }
        verify(exactly = 1) { notificationHelper.showSuccess("latin".hashCode(), any()) }
    }

    @Test
    fun `MDC-05 sets Error state and does not invoke onCompleted on failure`() = runTest(testDispatcher) {
        var completedCalled = false

        coordinator.runDownload(
            id = "latin",
            displayName = "Latin",
            onCompleted = { completedCalled = true }
        ) {
            throw IOException("network down")
        }

        assertTrue(!completedCalled)
        assertTrue(coordinator.downloadStates.value["latin"] is DownloadState.Error)
        verify(exactly = 1) { notificationHelper.showError("latin".hashCode(), any(), any()) }
    }

    @Test
    fun `MDC-06 markSuccess and clear update state map`() {
        coordinator.markSuccess("latin")
        assertEquals(DownloadState.Success, coordinator.downloadStates.value["latin"])

        coordinator.clear("latin")
        assertNull(coordinator.downloadStates.value["latin"])
    }
}
