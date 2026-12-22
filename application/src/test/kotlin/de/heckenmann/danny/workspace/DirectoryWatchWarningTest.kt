/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.workspace

import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/** Uses a fake monotonic clock to verify that recurring watcher failures cannot flood logs. */
class DirectoryWatchWarningTest {
    @Test
    fun emitsOnlyOncePerWindowAcrossRepeatedFailures() {
        var now = 0L
        var warnings = 0
        val diagnostic = DirectoryWatchWarning({ now }) { warnings++ }
        diagnostic.report()
        repeat(1000) { diagnostic.report() }
        assertEquals(1, warnings)
        now += TimeUnit.SECONDS.toNanos(29)
        diagnostic.report()
        assertEquals(1, warnings)
        now += TimeUnit.SECONDS.toNanos(1)
        diagnostic.report()
        repeat(1000) { diagnostic.report() }
        assertEquals(2, warnings)
    }
}
