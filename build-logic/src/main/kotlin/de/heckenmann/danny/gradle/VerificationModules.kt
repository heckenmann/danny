/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.gradle

/** Modules shared by the root coverage and compiler compatibility checks. */
internal val verificationModules =
    listOf(
        ":application",
        ":ui",
        ":protocol",
        ":desktop",
        ":agent-core",
        ":model-core",
        ":provider-core",
        ":provider-standard",
        ":provider-openai-codex",
        ":provider-codex-direct",
        ":providers",
        ":tool-standard",
        ":tool-javascript",
        ":tools",
        ":task-core",
        ":release-tools",
        ":quality-rules",
    )
