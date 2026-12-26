/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.agent.tools

import de.heckenmann.danny.agent.tools.api.ToolResult
import de.heckenmann.danny.agent.tools.api.WorkspaceFileToolPort
import reactor.core.publisher.Mono

/** Keeps the native reactive workspace-file actions outside the command dispatcher. */
internal class WorkspaceFileToolReactiveActions(
    private val workspaceFiles: WorkspaceFileToolPort,
    private val mediaActions: WorkspaceFileToolMediaActions,
) {
    /** Executes the reactive image-analysis action, or returns null for synchronous actions. */
    fun execute(
        inputJson: String,
        context: Map<String, Any>,
    ): Mono<ToolResult>? {
        val input = parseObject(inputJson)
        val action = input.string("action")
        if (action !in setOf("analyzeImage", "analyzeFile")) return null
        return Mono
            .fromCallable {
                trackedToolWork(context) {
                    val id = input.string("id")
                    val path = input.string("path")
                    val record = workspaceFiles.requireFileWithoutContent(id, path)
                    record to input.requiredString("prompt")
                }
            }.flatMap { (record, prompt) ->
                if (action == "analyzeFile") {
                    mediaActions.analyzeFileReactive(record, prompt, context["agentId"] as? String)
                } else {
                    mediaActions.analyzeImageReactive(record, prompt, context["agentId"] as? String)
                }
            }.map { result -> success(TOOL_ID, result.toString()) }
            .onErrorResume { error -> Mono.just(failure(TOOL_ID, error.message ?: error::class.simpleName.orEmpty())) }
    }

    private companion object {
        const val TOOL_ID = "workspace:file"
    }
}
