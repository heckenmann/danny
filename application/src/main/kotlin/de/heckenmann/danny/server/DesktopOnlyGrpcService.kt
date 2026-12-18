/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.server

import io.grpc.BindableService

/** Identifies RPC services that must never be mounted on a network listener. */
interface DesktopOnlyGrpcService : BindableService
