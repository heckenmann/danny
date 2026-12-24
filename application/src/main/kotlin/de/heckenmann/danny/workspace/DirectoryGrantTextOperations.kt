/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import de.heckenmann.danny.protocol.ClientDirectoryFileAccess
import de.heckenmann.danny.protocol.DirectoryAccessMode
import de.heckenmann.danny.protocol.DirectoryGrantOrigin
import de.heckenmann.danny.protocol.FileContentRead
import de.heckenmann.danny.protocol.TextFileWriteIntent
import java.nio.file.Path

private const val MAX_TEXT_BYTES = 256 * 1024

/** Routes revision-checked text mutations through the current filesystem owner. */
internal class DirectoryGrantTextOperations(
    private val requireGrant: (String) -> DirectoryGrant,
    private val clientAccess: (DirectoryGrant) -> ClientDirectoryFileAccess,
    private val authorizeMutationTarget: (String, String) -> Path,
    private val openFileRead: (String, String) -> FileContentRead,
) {
    /** Publishes text under the original grant and the requested precondition. */
    fun publishGrantedText(
        grant: DirectoryGrant,
        relativePath: String,
        content: String,
        intent: TextFileWriteIntent,
    ): String {
        val grantId = grant.id
        require(requireGrant(grantId) == grant) { "ACCESS_DENIED: granted directory changed" }
        require(grant.mode == DirectoryAccessMode.READ_WRITE) { "ACCESS_DENIED: directory is read-only" }
        require(relativePath.isNotBlank()) { "A grant root cannot be replaced" }
        if (grant.origin == DirectoryGrantOrigin.CLIENT) {
            val access = clientAccess(grant)
            if (access is LocalClientDirectoryFileAccess) {
                return access.publishAuthorizedText(relativePath, content, intent) {
                    require(requireGrant(grantId) == grant) { "ACCESS_DENIED: granted directory changed" }
                    if (grant.canonicalRoot == null) {
                        require(clientAccess(grant) === access) { "ACCESS_DENIED: directory capability changed" }
                    }
                }
            }
            return access.publishText(relativePath, content, intent)
        }
        val target =
            TextWriteTarget {
                require(requireGrant(grantId) == grant) { "ACCESS_DENIED: granted directory changed" }
                authorizeMutationTarget(grantId, relativePath)
            }
        val canonicalRoot = Path.of(requireNotNull(grant.canonicalRoot))
        return TextWritePublication(target).publish(content, MAX_TEXT_BYTES, intent) {
            require(it.startsWith(canonicalRoot)) { "ACCESS_DENIED: path escapes granted directory" }
            canonicalRoot.relativize(it).toString().replace('\\', '/')
        }
    }

    /** Replaces exactly one [oldText] occurrence in a grant-relative text file. */
    fun editText(
        grantId: String,
        relativePath: String,
        oldText: String,
        newText: String,
    ): String {
        require(oldText.isNotEmpty()) { "oldText must not be empty" }
        val grant = requireGrant(grantId)
        val observed = openFileRead(grantId, relativePath).use { it.readEditableText(MAX_TEXT_BYTES) }
        val current = observed.text
        val firstIndex = current.indexOf(oldText)
        require(firstIndex >= 0) { "oldText not found" }
        require(current.indexOf(oldText, firstIndex + oldText.length) < 0) { "oldText must occur exactly once" }
        return publishGrantedText(
            grant,
            relativePath,
            current.replaceRange(firstIndex, firstIndex + oldText.length, newText),
            TextFileWriteIntent.Replace(observed.sha256),
        )
    }
}
