/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import java.io.IOException

/** Known failures detected before publishing a completed file. */
internal enum class StagedFileWriteFailure {
    INSUFFICIENT_DISK_SPACE,
    TRANSFER_INTERRUPTED,
    CHECKSUM_MISMATCH,
    DESTINATION_UNAVAILABLE,
}

/** Carries a stable reason without exposing filesystem implementation details. */
internal class StagedFileWriteException(
    /** Failure detected by the writer before publication. */
    val reason: StagedFileWriteFailure,
    cause: Exception? = null,
) : IOException(reason.name, cause)
