/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

import de.heckenmann.danny.gradle.verificationModules
import org.gradle.api.artifacts.VersionCatalogsExtension

tasks.register("verifyKtlintCompilerCompatibility") {
    group = "verification"
    description = "Ensures KtLint resolves the compiler version it was built against."
    dependsOn(
        verificationModules.mapNotNull { modulePath ->
            val moduleProject = project(modulePath)
            val ktlintConfiguration = moduleProject.configurations.findByName("ktlint") ?: return@mapNotNull null
            moduleProject.tasks.register("verifyKtlintCompilerCompatibility") {
                group = "verification"
                description = "Ensures this module resolves the expected KtLint compiler version."
                doLast {
                    val compilerVersion =
                        ktlintConfiguration.incoming.resolutionResult.allComponents
                            .mapNotNull { component -> component.moduleVersion }
                            .firstOrNull { module ->
                                module.group == "org.jetbrains.kotlin" &&
                                    module.name == "kotlin-compiler-embeddable"
                            }?.version
                    val expectedVersion =
                        rootProject.extensions
                            .getByType<VersionCatalogsExtension>()
                            .named("libs")
                            .findVersion("ktlint-kotlin")
                            .get()
                            .requiredVersion
                    check(compilerVersion == expectedVersion) {
                        "$modulePath resolved ${compilerVersion ?: "no compiler"}, expected $expectedVersion"
                    }
                }
            }
        },
    )
}

tasks.register("ktlintCheck") {
    group = "verification"
    description = "Checks Kotlin formatting across modules."
    dependsOn(
        ":application:ktlintCheck",
        ":ui:ktlintCheck",
        ":protocol:ktlintCheck",
        ":desktop:ktlintCheck",
        ":agent-core:ktlintCheck",
        ":model-core:ktlintCheck",
        ":provider-core:ktlintCheck",
        ":provider-standard:ktlintCheck",
        ":provider-openai-codex:ktlintCheck",
        ":provider-codex-direct:ktlintCheck",
        ":tool-standard:ktlintCheck",
        ":tool-javascript:ktlintCheck",
        ":task-core:ktlintCheck",
        ":release-tools:ktlintCheck",
        ":quality-rules:ktlintCheck",
    )
}
