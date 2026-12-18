/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.config

import de.heckenmann.danny.config.AppConfigBean
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.util.Properties
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class AppConfigExportTest {
    @Test
    fun `configuration export contains session settings but excludes api key`() {
        val file = Files.createTempFile("danny-config", ".properties").toFile()
        try {
            AppConfig.instance.exportTo(file)
            val properties = Properties().apply { file.inputStream().use(::load) }

            assertEquals(AppConfig.instance.maxParallelSubAgents.toString(), properties["session.max.parallel.sub.agents"])
            assertEquals(AppConfig.instance.uiThemeMode.name, properties["ui.theme.mode"])
            assertFalse(properties.containsKey("openai.api.key"))
            assertFalse(properties.containsKey("ollama.api.key"))
        } finally {
            file.delete()
        }
    }
}
