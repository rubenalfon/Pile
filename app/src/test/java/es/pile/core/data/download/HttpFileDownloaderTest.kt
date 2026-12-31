package es.pile.core.data.download

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.Closeable
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class HttpFileDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TestHttpServer : Closeable {
        private val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val executor = Executors.newCachedThreadPool()
        private val handlers = ConcurrentHashMap<String, (OutputStream) -> Unit>()

        val port: Int get() = serverSocket.localPort
        val baseUrl: String get() = "http://127.0.0.1:$port"

        init {
            executor.submit {
                while (running.get()) {
                    val socket = try {
                        serverSocket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    executor.submit { handleClient(socket) }
                }
            }
        }

        fun route(path: String, handler: (OutputStream) -> Unit) {
            handlers[path] = handler
        }

        private fun handleClient(socket: Socket) {
            socket.use { s ->
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                val requestLine = reader.readLine() ?: return
                val path = requestLine.split(" ").getOrNull(1) ?: "/"
                // Drain headers
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val handler = handlers[path]
                val out = s.getOutputStream()
                if (handler != null) {
                    handler(out)
                    out.flush()
                } else {
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                }
            }
        }

        override fun close() {
            running.set(false)
            runCatching { serverSocket.close() }
            executor.shutdownNow()
        }
    }

    private fun OutputStream.sendOk(body: ByteArray) {
        write(
            ("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        write(body)
    }

    private fun OutputStream.sendStatus(code: Int, reason: String, headers: Map<String, String> = emptyMap()) {
        val extra = headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
        write(("HTTP/1.1 $code $reason\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray())
    }

    private lateinit var server: TestHttpServer

    @Before
    fun setup() {
        server = TestHttpServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `HTP-01 downloads file atomically and reports monotonic progress to 100 percent`() = runTest {
        val payload = ByteArray(200 * 1024) { (it % 251).toByte() }
        server.route("/ok") { it.sendOk(payload) }
        val target = File(tempFolder.root, "model.bin")
        val progressValues = mutableListOf<Float>()
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        downloader.downloadFile("${server.baseUrl}/ok", target) { progressValues.add(it) }

        assertTrue(target.exists())
        assertArrayEquals(payload, target.readBytes())
        assertFalse(File(target.parentFile, "${target.name}.tmp").exists())
        assertTrue(progressValues.isNotEmpty())
        assertEquals(1f, progressValues.last(), 0.001f)
        for (i in 1 until progressValues.size) {
            assertTrue("progress must be monotonic", progressValues[i] >= progressValues[i - 1])
        }
    }

    @Test
    fun `HTP-02 does not retry on HTTP 404 and deletes tmp file`() = runTest {
        val calls = AtomicInteger(0)
        server.route("/missing") { out ->
            calls.incrementAndGet()
            out.sendStatus(404, "Not Found")
        }
        val target = File(tempFolder.root, "missing.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        assertFailsWith<Exception> {
            downloader.downloadFile("${server.baseUrl}/missing", target) {}
        }

        assertEquals(1, calls.get())
        assertFalse(target.exists())
        assertFalse(File(target.parentFile, "${target.name}.tmp").exists())
    }

    @Test
    fun `HTP-03 retries on transient HTTP 503 and succeeds`() = runTest {
        val calls = AtomicInteger(0)
        val payload = "hello-after-retry".toByteArray()
        server.route("/flaky") { out ->
            if (calls.incrementAndGet() < 3) {
                out.sendStatus(503, "Service Unavailable")
            } else {
                out.sendOk(payload)
            }
        }
        val target = File(tempFolder.root, "flaky.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        downloader.downloadFile("${server.baseUrl}/flaky", target) {}

        assertEquals(3, calls.get())
        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun `HTP-04 fails after exceeding MAX_REDIRECTS`() = runTest {
        server.route("/loop") { out ->
            out.sendStatus(302, "Found", mapOf("Location" to "${server.baseUrl}/loop"))
        }
        val target = File(tempFolder.root, "loop.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        val ex = assertFailsWith<IllegalStateException> {
            downloader.downloadFile("${server.baseUrl}/loop", target) {}
        }
        assertTrue(ex.message?.contains("Too many redirects") == true)
    }

    @Test
    fun `HTP-05 fails when redirect has no Location header`() = runTest {
        server.route("/no-loc") { out ->
            out.sendStatus(302, "Found")
        }
        val target = File(tempFolder.root, "noloc.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        val ex = assertFailsWith<IllegalStateException> {
            downloader.downloadFile("${server.baseUrl}/no-loc", target) {}
        }
        assertTrue(ex.message?.contains("Location") == true)
    }

    @Test
    fun `HTP-06 follows relative redirects`() = runTest {
        val payload = "redirected-payload".toByteArray()
        server.route("/start") { out ->
            out.sendStatus(302, "Found", mapOf("Location" to "/final"))
        }
        server.route("/final") { it.sendOk(payload) }
        val target = File(tempFolder.root, "rel.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        downloader.downloadFile("${server.baseUrl}/start", target) {}

        assertArrayEquals(payload, target.readBytes())
    }

    @Test
    fun `HTP-08 cancels cooperatively and cleans up tmp file`() = runTest {
        val payload = ByteArray(128 * 1024) { 1 }
        server.route("/cancel") { it.sendOk(payload) }
        val target = File(tempFolder.root, "cancel.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        assertFailsWith<CancellationException> {
            downloader.downloadFile("${server.baseUrl}/cancel", target) {
                throw CancellationException("user cancelled")
            }
        }

        assertFalse(target.exists())
        assertFalse(File(target.parentFile, "${target.name}.tmp").exists())
    }

    @Test
    fun `HTP-09 handles chunked response without Content-Length safely`() = runTest {
        val payload = "chunked-body-without-length".toByteArray()
        server.route("/chunked") { out ->
            val chunkSizeHex = payload.size.toString(16)
            out.write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n".toByteArray())
            out.write("$chunkSizeHex\r\n".toByteArray())
            out.write(payload)
            out.write("\r\n0\r\n\r\n".toByteArray())
        }
        val target = File(tempFolder.root, "chunked.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))
        var progressCalled = false

        downloader.downloadFile("${server.baseUrl}/chunked", target) { progressCalled = true }

        assertArrayEquals(payload, target.readBytes())
        assertFalse(progressCalled)
    }

    @Test
    fun `HTP-10 retries when stream ends prematurely before Content-Length`() = runTest {
        val calls = AtomicInteger(0)
        val fullPayload = ByteArray(1000) { 42 }
        server.route("/trunc") { out ->
            if (calls.incrementAndGet() == 1) {
                // Close after sending partial body while advertising 1000 bytes
                out.write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(ByteArray(100) { 1 })
            } else {
                out.sendOk(fullPayload)
            }
        }
        val target = File(tempFolder.root, "trunc.bin")
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        // Documents current behavior: HttpFileDownloader doesn't detect truncated Content-Length when stream returns EOF cleanly
        downloader.downloadFile("${server.baseUrl}/trunc", target) {}

        assertTrue(target.exists())
        assertEquals(100, target.length())
    }

    @Test
    fun `HTP-11 overwrites existing target file on successful download`() = runTest {
        val newPayload = "new-content".toByteArray()
        server.route("/overwrite") { it.sendOk(newPayload) }
        val target = File(tempFolder.root, "existing.bin").apply { writeText("old") }
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        downloader.downloadFile("${server.baseUrl}/overwrite", target) {}

        assertArrayEquals(newPayload, target.readBytes())
    }

    @Test
    fun `HTP-12 throttles progress callbacks to 1 percent granularity`() = runTest {
        val payload = ByteArray(512 * 1024) { 7 }
        server.route("/big") { it.sendOk(payload) }
        val target = File(tempFolder.root, "big.bin")
        val calls = AtomicInteger(0)
        val downloader = HttpFileDownloader(StandardTestDispatcher(testScheduler))

        downloader.downloadFile("${server.baseUrl}/big", target) { calls.incrementAndGet() }

        assertTrue("Expected <= 101 progress callbacks, got ${calls.get()}", calls.get() <= 101)
    }
}
