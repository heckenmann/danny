/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.AnnotatedToolInput
import de.heckenmann.danny.agent.tools.api.ToolInputAdditionalProperties
import de.heckenmann.danny.agent.tools.api.ToolInputContract

internal val emptyOpenToolInput = AnnotatedToolInput(EmptyOpenToolInput::class.java)
internal val emptyClosedToolInput = AnnotatedToolInput(EmptyClosedToolInput::class.java)

@ToolInputContract(additionalProperties = ToolInputAdditionalProperties.ALLOW)
private class EmptyOpenToolInput

@ToolInputContract(additionalProperties = ToolInputAdditionalProperties.DENY)
private class EmptyClosedToolInput
