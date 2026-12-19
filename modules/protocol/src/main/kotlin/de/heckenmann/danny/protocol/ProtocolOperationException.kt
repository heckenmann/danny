/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

/**
 * Exception carrying an operation error that is safe for a presentation client to render.
 *
 * The original cause is retained for server-side diagnostics, while clients use [error] and
 * never need to inspect the raw exception message.
 */
class ProtocolOperationException(
    val error: UserFacingError,
    cause: Throwable? = null,
    val certificateTrustRequired: Boolean = false,
) : RuntimeException("${error.summary}: ${error.detail}", cause)
