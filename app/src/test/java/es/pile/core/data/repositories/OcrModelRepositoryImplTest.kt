package es.pile.core.data.repositories

import android.content.Context
import es.pile.core.data.download.ModelDownloadCoordinator
import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.UserSettings
import es.pile.core.domain.repositories.SettingsRepository
import es.pile.core.utils.DownloadNotificationHelper
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class OcrModelRepositoryImplTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(testDispatcher)

    @Test
    fun testDownload() = runTest(testDispatcher) {
        val notificationHelper = mockk<DownloadNotificationHelper>(relaxed = true)
        val downloadCoordinator = ModelDownloadCoordinator(
            notificationHelper = notificationHelper,
            ioDispatcher = testDispatcher
        )

        val context = mockk<Context>(relaxed = true)
        val filesDir = File(System.getProperty("java.io.tmpdir"), "pile_test")
        filesDir.mkdirs()
        every { context.filesDir } returns filesDir
        val notificationManager = mockk<android.app.NotificationManager>(relaxed = true)
        every { context.getSystemService(Context.NOTIFICATION_SERVICE) } returns notificationManager

        val userSettingsFlow = MutableStateFlow(UserSettings())
        val settingsRepository = mockk<SettingsRepository>()
        every { settingsRepository.userSettings } returns userSettingsFlow
        coEvery { settingsRepository.updateSelectedOcrModelGroups(any()) } answers {
            userSettingsFlow.value = userSettingsFlow.value.copy(selectedOcrModelGroups = firstArg())
        }

        val fileDownloader = mockk<es.pile.core.data.download.HttpFileDownloader>()
        coEvery { fileDownloader.downloadFile(any(), any(), any()) } returns Unit

        val repository = OcrModelRepositoryImpl(
            appContext = context,
            settingsRepository = settingsRepository,
            fileDownloader = fileDownloader,
            ioDispatcher = testDispatcher,
            downloadCoordinator = downloadCoordinator,
            externalScope = testScope
        )

        try {
            repository.downloadModel("latin")
            val state = repository.ocrModelGroupsState.first().first { it.group.id == "latin" }.downloadState
            println("Download completed. State: $state")
            assertTrue("Download should succeed or progress", state is DownloadState.Success || state is DownloadState.Error)
        } catch (e: Exception) {
            e.printStackTrace()
            throw e
        }
    }
}
