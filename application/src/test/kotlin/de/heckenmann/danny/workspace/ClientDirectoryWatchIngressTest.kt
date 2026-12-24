/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.knowledge.DirectoryGrantRecord
import de.heckenmann.danny.protocol.ClientDirectoryCapabilityRegistration
import de.heckenmann.danny.protocol.ClientDirectoryFileAccess
import de.heckenmann.danny.protocol.DirectoryChangeEvent
import de.heckenmann.danny.protocol.DirectoryChangeKind
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClientDirectoryWatchIngressTest {
    @Test
    fun onlyPersistedOwnerAndExactConnectionCanPublish() {
        val store = ServerDirectoryWatchLifecycleTest.MemoryStore()
        val registry = ClientDirectoryCapabilityRegistry { "desktop" }
        val ingress = ClientDirectoryWatchIngress(store, registry)
        val registration = ClientDirectoryCapabilityRegistration("grant", "desktop", "same-descriptor")
        val firstAccess = availableAccess()
        registry.register(registration, firstAccess)
        assertNull(ingress.open(registration, firstAccess))
        store.saveDirectoryGrant(
            DirectoryGrantRecord("grant", "grant", null, "CLIENT", "READ_ONLY", "desktop", Instant.EPOCH, Instant.EPOCH),
        )
        assertNull(ingress.open(registration, availableAccess()))
        assertNull(ingress.open(registration.copy(clientId = "other"), firstAccess))
        val first = assertNotNull(ingress.open(registration, firstAccess))
        assertEquals(DirectoryChangeKind.OVERFLOW, ingress.drain("grant").single().kind)
        val change = DirectoryChangeEvent("grant", "folder/file.txt", DirectoryChangeKind.MODIFIED)
        assertTrue(ingress.offer(first, listOf(change)))
        assertEquals(listOf(change), ingress.drain("grant"))

        registry.revokeClient("desktop")
        assertFalse(ingress.offer(first, listOf(change)))
        assertTrue(ingress.drain("grant").isEmpty())
        val nextAccess = availableAccess()
        registry.register(registration.copy(), nextAccess)
        assertNull(ingress.open(registration, firstAccess))
        val next = assertNotNull(ingress.open(registration, nextAccess))
        assertFalse(ingress.offer(first, listOf(change)))
        ingress.close(first)
        assertEquals(DirectoryChangeKind.OVERFLOW, ingress.drain("grant").single().kind)
        assertTrue(ingress.offer(next, listOf(change)))
        store.deleteDirectoryGrant("grant")
        assertTrue(ingress.drain("grant").isEmpty())
        assertFalse(ingress.offer(next, listOf(change)))
    }

    @Test
    fun embeddedOwnerWatchesOnlyLocallyRegisteredRoots(
        @TempDir temp: Path,
    ) {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val protected = Files.createDirectory(temp.resolve("protected")).toRealPath()
        val store = ServerDirectoryWatchLifecycleTest.MemoryStore()
        val registry = ClientDirectoryCapabilityRegistry { "desktop" }
        val ingress = ClientDirectoryWatchIngress(store, registry)
        val registration = ClientDirectoryCapabilityRegistration("grant", "desktop", "capability")
        val adapter = availableAccess()
        store.saveDirectoryGrant(
            DirectoryGrantRecord("grant", "grant", null, "CLIENT", "READ_ONLY", "desktop", Instant.EPOCH, Instant.EPOCH),
        )
        val lifecycle = EmbeddedDirectoryWatchLifecycle(registry, ingress, DannyProtectedDirectoryPolicy(protected, emptySet()))
        try {
            registry.register(registration, adapter)
            lifecycle.start(registration)
            assertTrue(ingress.drain("grant").isEmpty())
            registry.registerLocal(registration, root, adapter)
            lifecycle.start(registration)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
            val marker = root.resolve("file")
            while (System.nanoTime() - deadline < 0) {
                if (ingress.drain("grant").any { it.relativePath == "file" }) break
                Files.writeString(marker, "changed")
                TimeUnit.MILLISECONDS.sleep(50)
            }
            assertTrue(System.nanoTime() - deadline < 0, "Owner-side watch did not deliver the relative path")
            lifecycle.stop("grant")
            assertTrue(ingress.drain("grant").isEmpty())
        } finally {
            lifecycle.shutdown()
        }
    }

    @Test
    fun dispatcherWakesForBothOwnersAndRechecksAccess(
        @TempDir temp: Path,
    ) {
        val root = Files.createDirectory(temp.resolve("grant")).toRealPath()
        val protected = Files.createDirectory(temp.resolve("protected")).toRealPath()
        val signal = DirectoryWatchSignal()
        val store = ServerDirectoryWatchLifecycleTest.MemoryStore()
        val registry = ClientDirectoryCapabilityRegistry { "desktop" }
        val ingress = ClientDirectoryWatchIngress(store, registry, signal)
        val server = ServerDirectoryWatchLifecycle(store, DannyProtectedDirectoryPolicy(protected, emptySet()), signal)
        val dispatcher = DirectoryWatchDispatcher(signal, server, ingress)
        val registration = ClientDirectoryCapabilityRegistration("client", "desktop", "capability")
        val adapter = availableAccess()
        store.saveDirectoryGrant(
            DirectoryGrantRecord("client", "client", null, "CLIENT", "READ_ONLY", "desktop", Instant.EPOCH, Instant.EPOCH),
        )
        store.saveDirectoryGrant(
            DirectoryGrantRecord("server", "server", root.toString(), "SERVER", "READ_ONLY", null, Instant.EPOCH, Instant.EPOCH),
        )
        registry.register(registration, adapter)
        try {
            assertTrue(dispatcher.awaitBatch(0).isEmpty())
            server.restore()
            assertEquals(listOf("server"), dispatcher.awaitBatch(5_000).map { it.grantId })
            val publisher = assertNotNull(ingress.open(registration, adapter))
            assertEquals(listOf("client"), dispatcher.awaitBatch(0).map { it.grantId })
            val change = DirectoryChangeEvent("client", "file", DirectoryChangeKind.MODIFIED)
            assertTrue(ingress.offer(publisher, listOf(change)))
            val batch = dispatcher.awaitBatch(0)
            assertTrue(change in batch.flatMap { it.currentEvents() })
            registry.revokeClient("desktop")
            val replacement = availableAccess()
            registry.register(registration.copy(), replacement)
            val newPublisher = assertNotNull(ingress.open(registration, replacement))
            assertTrue(batch.flatMap { it.currentEvents() }.isEmpty())
            assertEquals(
                DirectoryChangeKind.OVERFLOW,
                dispatcher
                    .awaitBatch(0)
                    .single { it.grantId == "client" }
                    .currentEvents()
                    .single()
                    .kind,
            )
            assertTrue(ingress.offer(newPublisher, listOf(change)))
            store.deleteDirectoryGrant("client")
            assertFalse(dispatcher.awaitBatch(0).any { it.grantId == "client" })
        } finally {
            server.shutdown()
        }
    }

    private fun availableAccess(): ClientDirectoryFileAccess =
        Proxy.newProxyInstance(
            ClientDirectoryFileAccess::class.java.classLoader,
            arrayOf(ClientDirectoryFileAccess::class.java),
        ) { _, method, _ ->
            check(method.name == "isAvailable") { "Watch ingress must not call filesystem operations" }
            true
        } as ClientDirectoryFileAccess
}
