/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.artifacts.VersionCatalogsExtension

if (project == rootProject) {
    pluginManager.apply("dev.detekt")
} else {
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        pluginManager.apply("dev.detekt")
        dependencies.add("detektPlugins", rootProject.project(":quality-rules"))
        extensions.configure<DetektExtension> {
            toolVersion =
                rootProject.extensions
                    .getByType<VersionCatalogsExtension>()
                    .named("libs")
                    .findVersion("detekt")
                    .get()
                    .requiredVersion
            config.setFrom(rootProject.layout.projectDirectory.file("config/detekt/unused-code.yml"))
            if (project.path == ":application") {
                config.from(rootProject.layout.projectDirectory.file("config/detekt/autonomous-reactor-calls.yml"))
            }
            basePath.set(rootProject.layout.projectDirectory.asFile)
        }
        // The root Detekt task already handles syntax-only checks.
        tasks.withType<Detekt>().configureEach {
            if (name == "detekt") enabled = false
            if (name == "detektMain") exclude("**/generated/**")
        }
        // The Kotlin JVM plugin gives detektMain each module's compile classpath.
        val productionDetektTask = "${project.path}:detektMain"
        rootProject.tasks.named("sourceQualityCheck") { dependsOn(productionDetektTask) }
        tasks.named("check") {
            dependsOn("detektMain")
        }
    }
}
