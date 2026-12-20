/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import de.heckenmann.danny.agent.provider.ProviderCatalogConflictException
import de.heckenmann.danny.error.ErrorMessageMapper
import de.heckenmann.danny.protocol.ProtocolErrorCategory
import de.heckenmann.danny.protocol.ProtocolOperationException
import de.heckenmann.danny.protocol.UserFacingError
import de.heckenmann.danny.protocol.providerCatalogConflictError
import kotlin.coroutines.cancellation.CancellationException

/** Converts application failures into safe protocol exceptions at the server boundary. */
internal fun Throwable.toProtocolOperationException(): ProtocolOperationException {
    if (this is ProtocolOperationException) return this
    if (this is ProviderCatalogConflictException) return ProtocolOperationException(providerCatalogConflictError, cause = this)
    val mapped = ErrorMessageMapper.map(this)
    return ProtocolOperationException(
        error =
            UserFacingError(
                category = ProtocolErrorCategory.valueOf(mapped.category.name),
                summary = mapped.summary,
                detail = mapped.detail,
                retryable = mapped.retryable,
            ),
        cause = this,
    )
}

/** Executes one protocol operation and exposes only a user-safe failure to the client. */
internal inline fun <T> protocolBoundary(block: () -> T): T =
    try {
        block()
    } catch (error: ProtocolOperationException) {
        throw error
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        throw error.toProtocolOperationException()
    }
