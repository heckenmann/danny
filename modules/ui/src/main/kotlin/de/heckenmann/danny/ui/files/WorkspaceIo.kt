/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.files

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Dispatches one blocking workspace operation while preserving coroutine cancellation. */
internal suspend fun <T> workspaceIo(operation: () -> T): Result<T> =
    try {
        Result.success(withContext(Dispatchers.IO) { operation() })
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }
