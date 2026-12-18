/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.config

import de.heckenmann.danny.agent.tools.ToolRegistry
import de.heckenmann.danny.agent.tools.api.ToolId
import de.heckenmann.danny.agent.tools.toReferenceName
import org.springframework.beans.factory.ObjectProvider

/** Resolves registered function names, retaining the portable name contract for standalone adapters. */
internal fun resolveProviderToolName(
    registry: ObjectProvider<ToolRegistry>?,
    id: String,
): String =
    registry
        ?.ifAvailable
        ?.toolDefinitions()
        ?.firstOrNull { it.id.value == id }
        ?.name ?: ToolId(id).toReferenceName()
