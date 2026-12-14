package de.heckenmann.visualagent.config

import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.FileChannel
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
import java.nio.file.attribute.BasicFileAttributes
import java.security.DigestInputStream
import java.security.MessageDigest

/** Stages and verifies a legacy profile before installing it at a new default location. */
class DannyProfileDirectoryMigration(
    private val copy: (Path, Path) -> Unit = ::copyAndVerifyProfile,
) {
    /** Keeps the legacy profile. A successfully installed target is never populated twice. */
    fun migrate(
        legacy: Path,
        target: Path,
    ) {
        require(legacy.isAbsolute && target.isAbsolute && legacy != target)
        require(!target.startsWith(legacy) && !legacy.startsWith(target))
        if (Files.notExists(legacy, NOFOLLOW_LINKS)) return
        val parent = requireNotNull(target.parent)
        Files.createDirectories(parent)
        val lockPath = parent.resolve(".${target.fileName}-profile-migration.lock")
        FileChannel.open(lockPath, CREATE, WRITE, NOFOLLOW_LINKS).use { channel ->
            val lock = checkNotNull(channel.tryLock()) { "Another Danny profile migration is already running." }
            lock.use { migrateLocked(legacy, target, parent) }
        }
    }

    private fun migrateLocked(
        legacy: Path,
        target: Path,
        parent: Path,
    ) {
        if (Files.isDirectory(target, NOFOLLOW_LINKS) && Files.isRegularFile(target.resolve(COMPLETED_MARKER), NOFOLLOW_LINKS)) {
            return
        }
        check(Files.notExists(target, NOFOLLOW_LINKS)) {
            "The Danny profile already exists. Neither profile was overwritten."
        }
        check(Files.isDirectory(legacy, NOFOLLOW_LINKS)) { "The legacy profile is not a regular directory." }
        val staging = Files.createTempDirectory(parent, ".${target.fileName}-profile-pending-")
        try {
            copy(legacy, staging)
            Files.writeString(staging.resolve(COMPLETED_MARKER), "1\n", CREATE_NEW, WRITE)
            Files.move(staging, target)
        } catch (failure: Exception) {
            runCatching { deleteStaging(staging) }.onFailure(failure::addSuppressed)
            throw IllegalStateException("Could not migrate the Visual Agent profile. Its original files were kept.", failure)
        }
    }

    private companion object {
        const val COMPLETED_MARKER = ".danny-profile-migrated-v1"
    }
}

private fun copyAndVerifyProfile(
    source: Path,
    staging: Path,
) {
    Files.walkFileTree(
        source,
        /** Copies regular profile files without following symbolic links. */
        object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(
                dir: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
                if (dir != source) Files.copy(dir, staging.resolve(source.relativize(dir)), COPY_ATTRIBUTES, NOFOLLOW_LINKS)
                return FileVisitResult.CONTINUE
            }

            override fun visitFile(
                file: Path,
                attrs: BasicFileAttributes,
            ): FileVisitResult {
                check(attrs.isRegularFile) { "A legacy profile entry is not a regular file." }
                val destination = staging.resolve(source.relativize(file))
                if (file.fileName.toString().endsWith(".mv.db")) {
                    copyLockedH2Store(file, destination)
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
    source: Path,
    target: Path,
) {
    FileChannel.open(source, READ, WRITE, NOFOLLOW_LINKS).use { channel ->
        val lock = checkNotNull(channel.tryLock()) { "Close the previous Visual Agent instance before upgrading." }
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
}

private fun deleteStaging(path: Path) {
    Files.walkFileTree(
        path,
        /** Removes only the private staging tree. */
        object : SimpleFileVisitor<Path>() {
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
