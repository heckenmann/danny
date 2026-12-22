/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.InvalidPathException
import java.nio.file.NoSuchFileException
import java.nio.file.attribute.UserPrincipalNotFoundException

/** Converts owner-side filesystem failures into model-safe, actionable error categories. */
internal fun <T> directoryAttributeOperation(action: () -> T): T =
    try {
        action()
    } catch (_: InvalidPathException) {
        error("INVALID_PATH: provide a valid grant-relative path")
    } catch (_: UserPrincipalNotFoundException) {
        error("UNKNOWN_PRINCIPAL: the filesystem owner could not resolve the requested user")
    } catch (_: AccessDeniedException) {
        error("ACCESS_DENIED: the filesystem owner denied the attribute operation")
    } catch (_: SecurityException) {
        error("ACCESS_DENIED: the filesystem owner denied the attribute operation")
    } catch (_: NoSuchFileException) {
        error("NOT_FOUND: the directory entry no longer exists")
    } catch (_: UnsupportedOperationException) {
        error("UNSUPPORTED: this filesystem does not support the requested attribute operation")
    } catch (failure: FileSystemException) {
        if (failure.reason in setOf("Operation not permitted", "Permission denied")) {
            error("ACCESS_DENIED: the filesystem owner denied the attribute operation")
        }
        error("IO_ERROR: the filesystem attribute operation failed")
    } catch (_: IOException) {
        error("IO_ERROR: the filesystem attribute operation failed")
    }
