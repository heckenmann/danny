<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
package de.heckenmann.danny.config
=======
package de.heckenmann.visualagent.config
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt

import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption.COPY_ATTRIBUTES
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttribute
=======
import java.nio.file.attribute.BasicFileAttributes
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
import java.nio.file.attribute.PosixFilePermissions
import java.security.DigestInputStream
import java.security.MessageDigest

<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
private const val STORE_FILE = "${ServerDataPathResolver.LEGACY_DATABASE_FILE}.mv.db"

private class OwnerOnlyAclAttribute(
    private val acl: List<AclEntry>,
) : FileAttribute<List<AclEntry>> {
    override fun name(): String = "acl:acl"

    override fun value(): List<AclEntry> = acl
}

/** Stages and verifies a legacy profile before installing it at a new default location. */
class DannyProfileDirectoryMigration(
    private val serverProfile: Boolean = true,
    private val copy: ((Path, Path) -> Unit)? = null,
=======
/** Stages and verifies a legacy profile before installing it at a new default location. */
class DannyProfileDirectoryMigration(
    private val copy: (Path, Path) -> Unit = ::copyAndVerifyProfile,
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
) {
    /** Keeps the legacy profile. A successfully installed target is never populated twice. */
    fun migrate(
        legacy: Path,
        target: Path,
    ) {
        require(legacy.isAbsolute && target.isAbsolute && legacy != target)
        require(!target.startsWith(legacy) && !legacy.startsWith(target))
        val parent = requireNotNull(target.parent)
        val staging = parent.resolve(".${target.fileName}-profile-staging-v1")
        if (Files.notExists(legacy, NOFOLLOW_LINKS) && Files.notExists(staging, NOFOLLOW_LINKS)) return
        val lockPath = parent.resolve(".${target.fileName}-profile-migration.lock")
        try {
            Files.createDirectories(parent)
            FileChannel.open(lockPath, CREATE, WRITE, NOFOLLOW_LINKS).use { channel ->
                lockOrFail(channel, DannyProfileMigrationFailure.Kind.IN_PROGRESS).use {
                    migrateLocked(legacy, target, staging)
                }
            }
        } catch (failure: DannyProfileMigrationFailure) {
            throw failure
        } catch (failure: Exception) {
            throw DannyProfileMigrationFailure(DannyProfileMigrationFailure.Kind.COPY_FAILED, failure)
        }
    }

    private fun migrateLocked(
        legacy: Path,
        target: Path,
        staging: Path,
    ) {
        clearInterruptedStage(staging)
        if (Files.notExists(legacy, NOFOLLOW_LINKS)) return
        if (Files.isDirectory(target, NOFOLLOW_LINKS) && Files.isRegularFile(target.resolve(COMPLETED_MARKER), NOFOLLOW_LINKS)) {
            return
        }
        if (!Files.notExists(target, NOFOLLOW_LINKS)) {
            throw DannyProfileMigrationFailure(DannyProfileMigrationFailure.Kind.TARGET_EXISTS)
        }
        check(Files.isDirectory(legacy, NOFOLLOW_LINKS)) { "The legacy profile is not a regular directory." }
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
        val database = legacy.resolve(STORE_FILE)
        if (serverProfile && !Files.notExists(database, NOFOLLOW_LINKS)) {
            check(Files.isRegularFile(database, NOFOLLOW_LINKS))
            FileChannel.open(database, READ, WRITE, NOFOLLOW_LINKS).use { channel ->
                lockOrFail(channel, DannyProfileMigrationFailure.Kind.LEGACY_RUNNING).use {
                    install(legacy, target, staging, channel)
                }
            }
        } else {
            install(legacy, target, staging, null)
        }
    }

    private fun install(
        legacy: Path,
        target: Path,
        staging: Path,
        database: FileChannel?,
    ) {
=======
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
        createPrivateDirectory(staging)
        val payload = staging.resolve(PAYLOAD)
        try {
            Files.createFile(staging.resolve(STAGING_MARKER))
            createPrivateDirectory(payload)
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
            if (copy != null) copy(legacy, payload) else copyAndVerifyProfile(legacy, payload, database)
=======
            copy(legacy, payload)
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
            Files.writeString(payload.resolve(COMPLETED_MARKER), "1\n", CREATE_NEW, WRITE)
            Files.move(payload, target)
        } catch (failure: Exception) {
            runCatching { clearInterruptedStage(staging) }.onFailure(failure::addSuppressed)
            throw failure
        }
        clearInterruptedStage(staging)
    }

    private fun clearInterruptedStage(staging: Path) {
        if (Files.notExists(staging, NOFOLLOW_LINKS)) return
        if (!Files.isDirectory(staging, NOFOLLOW_LINKS)) {
            throw DannyProfileMigrationFailure(DannyProfileMigrationFailure.Kind.STAGING_CONFLICT)
        }
        val marker = staging.resolve(STAGING_MARKER)
        val payload = staging.resolve(PAYLOAD)
        val entries = Files.newDirectoryStream(staging).use { it.toSet() }
        val owned =
            Files.isRegularFile(marker, NOFOLLOW_LINKS) &&
                entries.all { it == marker || it == payload }
        if (entries.isNotEmpty() && !owned) {
            throw DannyProfileMigrationFailure(DannyProfileMigrationFailure.Kind.STAGING_CONFLICT)
        }
        if (owned) {
            if (!Files.notExists(payload, NOFOLLOW_LINKS)) deleteStaging(payload)
            Files.delete(marker)
        }
        Files.delete(staging)
    }

    private companion object {
        const val COMPLETED_MARKER = ".danny-profile-migrated-v1"
        const val STAGING_MARKER = ".danny-owned-stage"
        const val PAYLOAD = "profile"
    }
}

private fun copyAndVerifyProfile(
    source: Path,
    staging: Path,
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
    database: FileChannel?,
) {
    val store = source.resolve(STORE_FILE)
=======
) {
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
    Files.walkFileTree(
        source,
        /** Copies regular profile files without following symbolic links. */
        object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(
                dir: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
                if (dir != source) createPrivateDirectory(staging.resolve(source.relativize(dir)))
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(
                dir: Path,
                exc: IOException?,
            ): FileVisitResult {
                if (exc != null) throw exc
                if (dir != source) {
                    val destination = staging.resolve(source.relativize(dir))
                    Files.setLastModifiedTime(destination, Files.getLastModifiedTime(dir, NOFOLLOW_LINKS))
                    if (Files.getFileStore(destination).supportsFileAttributeView("posix")) {
                        Files.setPosixFilePermissions(destination, Files.getPosixFilePermissions(dir, NOFOLLOW_LINKS))
                    }
                }
=======
                if (dir != source) Files.copy(dir, staging.resolve(source.relativize(dir)), COPY_ATTRIBUTES, NOFOLLOW_LINKS)
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(
                file: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
                check(attrs.isRegularFile) { "A legacy profile entry is not a regular file." }
                val destination = staging.resolve(source.relativize(file))
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
                if (database != null && file == store) {
                    copyLockedH2Store(database, staging.resolve("${ServerDataPathResolver.DATABASE_FILE}.mv.db"))
=======
                if (file.fileName.toString().endsWith(".mv.db")) {
                    copyLockedH2Store(file, destination)
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
                } else {
                    Files.copy(file, destination, COPY_ATTRIBUTES, NOFOLLOW_LINKS)
                    check(Files.mismatch(file, destination) == -1L) { "A staged profile file could not be verified." }
                }
                return FileVisitResult.CONTINUE
            }
        },
    )
}

/** Copies an offline MVStore through the same file handle that holds its exclusive lock. */
private fun copyLockedH2Store(
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
    channel: FileChannel,
    target: Path,
) {
    val digest = MessageDigest.getInstance("SHA-256")
    val input = DigestInputStream(Channels.newInputStream(channel), digest)
    Files.newOutputStream(target, CREATE_NEW, WRITE).use { output -> input.copyTo(output) }
    val expected = digest.digest()
    Files.newInputStream(target).use { bytes ->
        DigestInputStream(bytes, digest).transferTo(java.io.OutputStream.nullOutputStream())
    }
    check(expected.contentEquals(digest.digest())) { "The staged database could not be verified." }
=======
    source: Path,
    target: Path,
) {
    FileChannel.open(source, READ, WRITE, NOFOLLOW_LINKS).use { channel ->
        val lock = lockOrFail(channel, DannyProfileMigrationFailure.Kind.LEGACY_RUNNING)
        lock.use {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = DigestInputStream(Channels.newInputStream(channel), digest)
            Files.newOutputStream(target, CREATE_NEW, WRITE).use { output -> input.copyTo(output) }
            val expected = digest.digest()
            Files.newInputStream(target).use { bytes ->
                DigestInputStream(bytes, digest).transferTo(java.io.OutputStream.nullOutputStream())
            }
            check(expected.contentEquals(digest.digest())) { "The staged database could not be verified." }
        }
    }
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
}

private fun lockOrFail(
    channel: FileChannel,
    kind: DannyProfileMigrationFailure.Kind,
): FileLock {
    val lock =
        try {
            channel.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        }
    return lock ?: throw DannyProfileMigrationFailure(kind)
}

private fun createPrivateDirectory(path: Path) {
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
    val parent = requireNotNull(path.parent)
    val store = Files.getFileStore(parent)
    if (store.supportsFileAttributeView("posix")) {
        Files.createDirectory(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    } else {
        require(store.supportsFileAttributeView("acl")) { "Profile migration requires private directory permissions" }
        val owner = Files.getOwner(parent, NOFOLLOW_LINKS)
        val acl =
            listOf(
                AclEntry
                    .newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(owner)
                    .setPermissions(AclEntryPermission.entries.toSet())
                    .build(),
            )
        Files.createDirectory(path, OwnerOnlyAclAttribute(acl))
=======
    if (Files.getFileStore(requireNotNull(path.parent)).supportsFileAttributeView("posix")) {
        Files.createDirectory(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
    } else {
        Files.createDirectory(path)
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
    }
}

private fun deleteStaging(path: Path) {
    Files.walkFileTree(
        path,
        /** Removes only the private staging tree. */
        object : SimpleFileVisitor<Path>() {
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileDirectoryMigration.kt
            override fun preVisitDirectory(
                dir: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
                if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
                    Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
                }
                return FileVisitResult.CONTINUE
            }

=======
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileDirectoryMigration.kt
            override fun visitFile(
                file: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }

            override fun postVisitDirectory(
                dir: Path,
                exc: IOException?,
            ): FileVisitResult {
                if (exc != null) throw exc
                Files.delete(dir)
                return FileVisitResult.CONTINUE
            }
        },
    )
}
