package es.pile.core.data.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds

/**
 * Utility class responsible for safely downloading files over HTTP/HTTPS.
 *
 * Features:
 * - **Atomic file writes**: Downloads to a temporary `.tmp` file and renames it only upon successful completion.
 * - **Redirect handling**: Follows HTTP 3xx redirects automatically up to a maximum limit.
 * - **Retry mechanism**: Retries transient failures with exponential backoff.
 * - **Cooperative cancellation**: Respects coroutine cancellation via [ensureActive].
 * - **Progress reporting**: Emits download progress incrementally (1% granularity to prevent GC churn).
 *
 * @property ioDispatcher The [CoroutineDispatcher] used for executing blocking network and disk I/O operations.
 */
class HttpFileDownloader(
    private val ioDispatcher: CoroutineDispatcher
) {
    /**
     * Downloads a file from the given URL to the specified target file.
     *
     * @param urlString The remote URL to download the file from.
     * @param targetFile The destination [File] where the downloaded content will be saved.
     * @param onProgress A callback invoked with the download progress, ranging from 0.0 to 1.0.
     * @throws CancellationException if the coroutine is canceled during the download.
     * @throws Exception if the download fails after all retry attempts.
     */
    suspend fun downloadFile(
        urlString: String,
        targetFile: File,
        onProgress: (Float) -> Unit
    ) = withContext(ioDispatcher) {
        targetFile.parentFile?.mkdirs()
        val tmpFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        var currentAttempt = 0

        while (currentAttempt < MAX_RETRIES) {
            currentAttempt++
            var connection: HttpURLConnection? = null
            try {
                connection = openConnectionWithRedirects(urlString, currentCoroutineContext())
                val fileLength = connection.contentLengthLong
                var lastReportedPercent = -1

                connection.inputStream.use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var totalBytesRead = 0L
                        var bytesRead: Int

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            currentCoroutineContext().ensureActive()
                            output.write(buffer, 0, bytesRead)
                            totalBytesRead += bytesRead

                            if (fileLength > 0L) {
                                val progress =
                                    (totalBytesRead.toFloat() / fileLength).coerceIn(0f, 1f)
                                val currentPercent = (progress * 100).toInt()
                                if (currentPercent > lastReportedPercent) {
                                    lastReportedPercent = currentPercent
                                    onProgress(progress)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tmpFile.renameTo(targetFile)) {
                    throw IllegalStateException("Failed to rename temporary file to ${targetFile.name}")
                }
                return@withContext
            } catch (e: CancellationException) {
                tmpFile.delete()
                throw e
            } catch (e: NonRetryableHttpException) {
                tmpFile.delete()
                throw e
            } catch (e: Exception) {
                tmpFile.delete()
                if (currentAttempt >= MAX_RETRIES) throw e
                delay((1L shl (currentAttempt - 1)).seconds)
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun openConnectionWithRedirects(initialUrl: String, context: CoroutineContext): HttpURLConnection {
        var currentUrl = URL(initialUrl)
        var redirects = 0

        while (true) {
            context.ensureActive()
            val connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Connection", "close")
            }

            try {
                connection.connect()
                val responseCode = connection.responseCode

                if (responseCode in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect ($responseCode) without Location header")
                    if (++redirects > MAX_REDIRECTS) {
                        throw IllegalStateException("Too many redirects")
                    }
                    connection.disconnect()
                    currentUrl = URL(currentUrl, location)
                    continue
                }

                if (responseCode != HttpURLConnection.HTTP_OK) {
                    val message = "HTTP error $responseCode downloading $currentUrl"
                    if (responseCode in 400..499 && responseCode != 429) {
                        throw NonRetryableHttpException(message)
                    }
                    throw IllegalStateException(message)
                }

                return connection
            } catch (e: Exception) {
                connection.disconnect()
                throw e
            }
        }
    }

    private class NonRetryableHttpException(message: String) : IllegalStateException(message)

    companion object {
        private const val MAX_RETRIES = 3
        private const val MAX_REDIRECTS = 5
        private const val TIMEOUT_MS = 15_000
        private const val BUFFER_SIZE = 64 * 1024
        private const val USER_AGENT = "Pile-Android"
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}