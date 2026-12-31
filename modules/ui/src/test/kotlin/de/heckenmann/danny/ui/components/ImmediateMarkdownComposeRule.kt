/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlin.coroutines.EmptyCoroutineContext

/** Static Markdown parses immediately. Streaming uses a separate asynchronous parser. */
internal class ImmediateMarkdownComposeRule(
    private val delegate: ComposeContentTestRule = createComposeRule(),
) : ComposeContentTestRule by delegate {
    override fun setContent(composable: @Composable () -> Unit) {
        delegate.setContent {
            CompositionLocalProvider(
                LocalMarkdownImmediateParsing provides true,
                LocalMarkdownImageLoadContext provides EmptyCoroutineContext,
                LocalMarkdownImageDecodeContext provides EmptyCoroutineContext,
            ) {
                composable()
            }
        }
    }
}

/** Streaming parses on Dispatchers.Default, which Compose can report as idle before the new chunk is visible. */
internal fun ComposeContentTestRule.awaitStreamingText(text: String) {
    val expected = hasText(text, substring = true)
    waitUntil(5_000) { onAllNodes(expected, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
}
