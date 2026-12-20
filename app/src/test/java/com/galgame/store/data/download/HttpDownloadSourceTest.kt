package com.galgame.store.data.download

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files

class HttpDownloadSourceTest {

    private lateinit var server: MiniHttpServer

    @Before
    fun startServer() {
        server = MiniHttpServer().also { it.start() }
    }

    @After
    fun stopServer() {
        server.close()
    }

    private fun url(path: String) = "http://127.0.0.1:" + server.port + path

    private fun source() = HttpDownloadSource(
        connectTimeoutMillis = 5_000,
        readTimeoutMillis = 5_000,
        allowedSchemes = setOf("http"),
    )

    @Test
    fun downloadsBytesAndReportsProgress() = runBlocking {
        val dir = Files.createTempDirectory("http-source").toFile()
        val destination = File(dir, "file.zip")
        val progress = mutableListOf<Long>()
        val result = source().download(url("/file.zip"), destination) { received, _ ->
            progress += received
        }
        assertTrue(result is DownloadSourceResult.Success)
        result as DownloadSourceResult.Success
        assertEquals(1024L, result.bytes)
        assertEquals(1024L, destination.length())
        assertTrue(progress.isNotEmpty())
        assertEquals(1024L, progress.last())
    }

    @Test
    fun followsRelativeRedirect() = runBlocking {
        val dir = Files.createTempDirectory("http-source").toFile()
        val destination = File(dir, "file.zip")
        val result = source().download(url("/redirect"), destination) { _, _ -> }
        assertTrue(result is DownloadSourceResult.Success)
        assertEquals(1024L, destination.length())
    }

    @Test
    fun httpErrorIsFailure() = runBlocking {
        val dir = Files.createTempDirectory("http-source").toFile()
        val result = source().download(url("/missing"), File(dir, "file.zip")) { _, _ -> }
        assertTrue(result is DownloadSourceResult.Failure)
        assertTrue((result as DownloadSourceResult.Failure).message.contains("HTTP 404"))
    }

    @Test
    fun htmlResponseIsRejectedAsWebPage() = runBlocking {
        val dir = Files.createTempDirectory("http-source").toFile()
        val result = source().download(url("/page"), File(dir, "file.zip")) { _, _ -> }
        assertTrue(result is DownloadSourceResult.Failure)
        assertTrue((result as DownloadSourceResult.Failure).message.contains("网页"))
    }

    @Test
    fun emptyResponseIsFailure() = runBlocking {
        val dir = Files.createTempDirectory("http-source").toFile()
        val result = source().download(url("/empty"), File(dir, "file.zip")) { _, _ -> }
        assertTrue(result is DownloadSourceResult.Failure)
    }

    @Test
    fun diskWriteFailureIsReported() = runBlocking {
        val dir = Files.createTempDirectory("http-source").toFile()
        val blocker = File(dir, "blocker")
        blocker.writeText("not a directory")
        val result = source().download(url("/file.zip"), File(blocker, "file.zip")) { _, _ -> }
        assertTrue(result is DownloadSourceResult.Failure)
        assertTrue((result as DownloadSourceResult.Failure).message.contains("文件"))
    }

    @Test
    fun productionSourceRejectsHttpBecauseDefaultIsHttps() = runBlocking {
        val dir = Files.createTempDirectory("http-source").toFile()
        val result = HttpDownloadSource().download(url("/file.zip"), File(dir, "file.zip")) { _, _ -> }
        assertTrue(result is DownloadSourceResult.Failure)
        assertTrue((result as DownloadSourceResult.Failure).message.contains("HTTPS"))
    }

    private class MiniHttpServer : Closeable {
        private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        private val thread = Thread { acceptLoop() }
        @Volatile private var closed = false
        val port: Int get() = socket.localPort

        fun start() {
            thread.isDaemon = true
            thread.start()
        }

        override fun close() {
            closed = true
            runCatching { socket.close() }
            thread.join(1_000)
        }

        private fun acceptLoop() {
            while (!closed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: continue
                Thread { handle(client) }.apply { isDaemon = true }.start()
            }
        }

        private fun handle(client: Socket) {
            client.use { socket ->
                val input = socket.getInputStream().bufferedReader()
                val requestLine = input.readLine().orEmpty()
                val path = requestLine.split(' ').getOrNull(1).orEmpty().substringBefore('?')
                while (true) {
                    val line = input.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val output = socket.getOutputStream()
                when (path) {
                    "/file.zip" -> respond(output, 200, "application/octet-stream", ByteArray(1024) { (it % 251).toByte() })
                    "/redirect" -> {
                        output.write("HTTP/1.1 302 Found\r\nLocation: /file.zip\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        output.flush()
                    }
                    "/missing" -> respond(output, 404, "text/plain", ByteArray(0))
                    "/page" -> respond(output, 200, "text/html; charset=utf-8", "<html>not a file</html>".toByteArray())
                    "/empty" -> respond(output, 200, "application/octet-stream", ByteArray(0))
                    else -> respond(output, 404, "text/plain", ByteArray(0))
                }
            }
        }

        private fun respond(output: java.io.OutputStream, code: Int, type: String, body: ByteArray) {
            val reason = if (code == 200) "OK" else "Not Found"
            output.write(
                ("HTTP/1.1 " + code + " " + reason + "\r\n" +
                    "Content-Type: " + type + "\r\n" +
                    "Content-Length: " + body.size + "\r\n" +
                    "Connection: close\r\n\r\n").toByteArray(),
            )
            output.write(body)
            output.flush()
        }
    }
}
