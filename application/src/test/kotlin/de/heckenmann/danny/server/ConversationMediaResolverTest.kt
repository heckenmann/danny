/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import com.sun.net.httpserver.HttpServer
import de.heckenmann.danny.agent.provider.ServerTrustManagerProvider
import de.heckenmann.danny.knowledge.WorkspaceFileRecord
import de.heckenmann.danny.protocol.ConversationImageResolution
import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.FileReference
import de.heckenmann.danny.protocol.MAX_MARKDOWN_IMAGE_BYTES
import de.heckenmann.danny.protocol.ProjectMetadata
import de.heckenmann.danny.testsupport.TestPng
import de.heckenmann.danny.workspace.FakeWorkspaceFileStore
import de.heckenmann.danny.workspace.UnifiedFileService
import de.heckenmann.danny.workspace.WorkspaceFileService
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.apache.tika.Tika
import org.junit.jupiter.api.io.TempDir
import org.springframework.web.client.RestClient
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.X509TrustManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Verifies server-owned Markdown media validation and source restrictions. */
class ConversationMediaResolverTest {
    private val workspace = mockk<WorkspaceFileService>()

    @TempDir
    lateinit var directory: Path

    @Test
    fun `remote fetcher identifies the application to strict image hosts`() {
        val bytes = pngBytes()
        val userAgent = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/image.png") { exchange ->
            userAgent.set(exchange.requestHeaders.getFirst("User-Agent"))
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = RestClient.builder().build()
            val result =
                SpringConversationImageFetcher(client)
                    .fetch(URI("http://127.0.0.1:${server.address.port}/image.png"))
            assertEquals(200, result.status)
            assertEquals("image/png", result.contentType)
            assertTrue(result.bytes.contentEquals(bytes))
            assertEquals("${ProjectMetadata.DISPLAY_NAME}/0.1 (${ProjectMetadata.REPOSITORY_URL})", userAgent.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `remote image fetcher initializes its client with the server trust manager`() {
        var requested = false
        val provider =
            ServerTrustManagerProvider {
                requested = true
                testTrustManager()
            }

        SpringConversationImageFetcher(serverTrustManagerProvider = provider)

        assertTrue(requested)
    }

    @Test
    fun `remote fetcher reads at most the configured image limit plus one byte`() {
        val bytes = ByteArray(MAX_MARKDOWN_IMAGE_BYTES.toInt() + 1) { 7 }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/bounded.png") { exchange ->
            exchange.responseHeaders.add("Content-Type", "image/png")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val result =
                SpringConversationImageFetcher(RestClient.builder().build())
                    .fetch(URI("http://127.0.0.1:" + server.address.port + "/bounded.png"))

            assertEquals(200, result.status)
            assertEquals(bytes.size, result.bytes.size)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `accepts a validated remote png without following redirects`() {
        val bytes = pngBytes()
        val fetcher =
            ConversationImageFetcher { uri ->
                assertEquals("https", uri.scheme)
                ConversationImageFetchResult(200, "image/png", bytes)
            }

        val result = newResolver(fetcher).resolve("https://93.184.216.34/chart.png")

        val loaded = assertIs<ConversationImageResolution.Loaded>(result)
        assertEquals("image/png", loaded.mimeType)
        assertTrue(loaded.bytes.contentEquals(bytes))
    }

    @Test
    fun `rejects unsafe schemes before invoking the remote fetcher`() {
        var fetchCount = 0
        val resolver =
            newResolver {
                fetchCount++
                ConversationImageFetchResult(200, "image/png", pngBytes())
            }

        val result = resolver.resolve("file:///etc/passwd")

        assertIs<ConversationImageResolution.Rejected>(result)
        assertEquals(0, fetchCount)
    }

    @Test
    fun `rejects private and loopback remote targets before invoking the fetcher`() {
        var fetchCount = 0
        val resolver =
            newResolver {
                fetchCount++
                ConversationImageFetchResult(200, "image/png", pngBytes())
            }

        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("http://127.0.0.1/image.png"))
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("http://192.168.1.10/image.png"))
        assertEquals(0, fetchCount)
    }

    @Test
    fun `rejects client-file sources at the server boundary`() {
        val result =
            newResolver { error("client files must not reach the server fetcher") }
                .resolve("client-file:/tmp/client-image.png")

        assertIs<ConversationImageResolution.Rejected>(result)
    }

    @Test
    fun `rejects redirects mismatched media and oversized payloads`() {
        val bytes = pngBytes()
        val resolver =
            newResolver { uri ->
                when (uri.path) {
                    "/redirect" -> ConversationImageFetchResult(302, "image/png", bytes)
                    "/wrong-type" -> ConversationImageFetchResult(200, "application/octet-stream", bytes)
                    "/declared-jpeg" -> ConversationImageFetchResult(200, "image/jpeg", bytes)
                    else -> ConversationImageFetchResult(200, "image/png", ByteArray(MAX_MARKDOWN_IMAGE_BYTES.toInt() + 1))
                }
            }

        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("https://93.184.216.34/redirect"))
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("https://93.184.216.34/wrong-type"))
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("https://93.184.216.34/declared-jpeg"))
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("https://93.184.216.34/oversized"))
    }

    @Test
    fun `accepts bounded model-generated image data urls`() {
        val bytes = pngBytes()
        val source = "data:image/png;base64,${java.util.Base64.getEncoder().encodeToString(bytes)}"

        val result = newResolver { error("data urls must not invoke the remote fetcher") }.resolve(source)

        val loaded = assertIs<ConversationImageResolution.Loaded>(result)
        assertEquals("image/png", loaded.mimeType)
        assertTrue(loaded.bytes.contentEquals(bytes))
    }

    @Test
    fun `rejects an embedded image whose declared type differs from Tika`() {
        val bytes = pngBytes()
        val source = "data:image/jpeg;base64,${java.util.Base64.getEncoder().encodeToString(bytes)}"

        val result = newResolver { error("data urls must not invoke the remote fetcher") }.resolve(source)

        assertIs<ConversationImageResolution.Rejected>(result)
    }

    @Test
    fun `rejects images with unsafe decoded dimensions`() {
        val oversized =
            pngBytes().also {
                it[16] = 0x00
                it[17] = 0x00
                it[18] = 0x40
                it[19] = 0x00
                it[20] = 0x00
                it[21] = 0x00
                it[22] = 0x40
                it[23] = 0x00
            }
        val resolver =
            newResolver {
                ConversationImageFetchResult(200, "image/png", oversized)
            }

        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("https://93.184.216.34/huge.png"))
    }

    @Test
    fun `loads only registered managed workspace images`() {
        val bytes = pngBytes()
        val record =
            WorkspaceFileRecord(
                id = "image-1",
                relativePath = "imports/plot..final.png",
                originalName = "plot..final.png",
                mimeType = "image/png",
                sizeBytes = bytes.size.toLong(),
                sha256 = "hash",
                extractedText = null,
                importedAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
        every { workspace.requireFileWithoutContent(null, "imports/plot..final.png") } returns record
        every { workspace.requireFileWithoutContent("image-1", null) } returns record
        val path = Files.write(directory.resolve("managed.png"), bytes)
        every { workspace.resolveRangePath(record.id) } returns path

        val result = newResolver { error("remote fetch must not be called") }

        assertIs<ConversationImageResolution.Loaded>(result.resolve("workspace:imports/plot..final.png"))
        assertIs<ConversationImageResolution.Loaded>(result.resolve("workspace-id:image-1"))
        // The ID-based request must not resolve the same name again as a different record.
        verify(exactly = 1) { workspace.requireFileWithoutContent(null, record.relativePath) }
    }

    @Test
    fun `loads server-file sources only from registered managed workspace images`() {
        val bytes = pngBytes()
        val record =
            WorkspaceFileRecord(
                id = "image-2",
                relativePath = "generated/chart.png",
                originalName = "chart.png",
                mimeType = "image/png",
                sizeBytes = bytes.size.toLong(),
                sha256 = "hash",
                extractedText = null,
                importedAt = Instant.EPOCH,
                updatedAt = Instant.EPOCH,
            )
        every { workspace.requireFileWithoutContent(null, "generated/chart.png") } returns record
        val path = Files.write(directory.resolve("managed.png"), bytes)
        every { workspace.resolveRangePath(record.id) } returns path

        val result = newResolver { error("remote fetch must not be called") }

        assertIs<ConversationImageResolution.Loaded>(result.resolve("server-file:generated/chart.png"))
    }

    @Test
    fun `workspace preview validates bounded direct images without hashing oversized files`() {
        val files = WorkspaceFileService(FakeWorkspaceFileStore(), directory.resolve("db/danny").toString())
        val root = files.workspaceRoot()
        Files.write(root.resolve("direct.png"), pngBytes())
        // Bypass managed writes to exercise metadata discovery over genuinely large logical sizes.
        RandomAccessFile(root.resolve("large.png").toFile(), "rw").use { it.setLength(Int.MAX_VALUE.toLong() + 1) }
        val resolver =
            ConversationMediaResolver(
                files,
                UnifiedFileService(files, mockk()),
                ConversationImageFetcher { error("Not a remote URL") },
                Tika(),
            )
        assertIs<ConversationImageResolution.Loaded>(resolver.resolve("workspace:direct.png"))
        assertIs<ConversationImageResolution.Loaded>(resolver.resolve("danny-file:workspace/direct.png"))
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("workspace:large.png"))
        val large = files.requireFileWithoutContent(null, "large.png")
        assertNull(large.sha256)
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("workspace-id:${large.id}"))
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("danny-file:workspace/large.png"))
        assertNull(files.requireFileWithoutContent(large.id, null).sha256)
    }

    @Test
    fun `oversized granted preview closes its read without fetching ranges`() {
        val read = mockk<FileContentRead>()
        every { read.sizeBytes } returns Long.MAX_VALUE
        every { read.close() } returns Unit
        val files = mockk<UnifiedFileService>()
        every { files.openFileRead(FileReference("fixture-grant", "image.png")) } returns read
        val resolver = ConversationMediaResolver(workspace, files, ConversationImageFetcher { error("Not a remote URL") }, Tika())

        // An oversized current snapshot must be rejected before the first byte is requested.
        assertIs<ConversationImageResolution.Rejected>(resolver.resolve("danny-file:fixture-grant/image.png"))
        verify(exactly = 0) { read.readRange(any(), any()) }
        verify(exactly = 1) { read.close() }
    }

    private fun pngBytes(): ByteArray {
        val path = Files.createTempFile("conversation-image-fixture", ".png")
        return try {
            TestPng.write(path, 2, 2)
            Files.readAllBytes(path)
        } finally {
            Files.deleteIfExists(path)
        }
    }

    private fun testTrustManager() =
        object : X509TrustManager {
            override fun checkClientTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
            ) = Unit

            override fun checkServerTrusted(
                chain: Array<out X509Certificate>,
                authType: String,
            ) = Unit

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

    private fun newResolver(fetcher: ConversationImageFetcher): ConversationMediaResolver =
        ConversationMediaResolver(workspace, mockk<UnifiedFileService>(relaxed = true), fetcher, Tika())
}
