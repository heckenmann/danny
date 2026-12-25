/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

import de.heckenmann.danny.gradle.verificationModules
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.testing.Test

plugins {
    java
    jacoco
}

gradle.projectsEvaluated {
    val moduleProjects = verificationModules
    val moduleMainSourceSets =
        moduleProjects.map { modulePath ->
            project(modulePath).extensions.getByType<SourceSetContainer>().getByName("main")
        }
    val moduleTestExecutionData =
        moduleProjects.map { modulePath ->
            project(modulePath).layout.buildDirectory.file("jacoco/test.exec")
        }
    val targetedTests =
        gradle.startParameter.taskRequests
            .flatMap { it.args }
            .any { it == "--tests" || it.startsWith("--tests=") }
    val isolatedApplicationExecutionData =
        project(":application").layout.buildDirectory.file("jacoco/isolatedJupiterTest.exec")
    tasks.named<Test>("test") {
        dependsOn(moduleProjects.map { modulePath -> "$modulePath:test" })
        // Native module test tasks execute every suite once and preserve their classpaths.
        finalizedBy(tasks.jacocoTestReport)
    }
    // Give reporting and verification exactly the same filtered class files.
    val coveredClassFiles =
        files(
            moduleMainSourceSets.map { sourceSet ->
                sourceSet.output.classesDirs.map { classesDir ->
                    fileTree(classesDir) {
                        // Protobuf generates transport implementation classes; coverage belongs
                        // to the handwritten protocol adapters, not generated builders/accessors.
                        exclude("de/heckenmann/danny/protocol/v1/**")
                        // Branding constants are compiled into standalone modules from one source file.
                        exclude("de/heckenmann/danny/branding/ProductNameKt.class")
                        // Remote transfer adapters require live HTTP/FTP/SSH endpoints; their
                        // bounded service orchestration and validation are covered by unit tests.
                        exclude("de/heckenmann/danny/workspace/WorkspaceDownloadTransport*")
                        exclude("de/heckenmann/danny/workspace/WorkspaceScpTransport*")
                    }
                }
            },
        )
    tasks.jacocoTestReport {
        dependsOn(tasks.test)
        executionData(moduleTestExecutionData)
        if (!targetedTests) {
            dependsOn(":application:isolatedJupiterTest")
            executionData(isolatedApplicationExecutionData)
        }
        classDirectories.setFrom(coveredClassFiles)
        reports {
            xml.required.set(true)
            html.required.set(true)
        }
    }
    tasks.jacocoTestCoverageVerification {
        dependsOn(tasks.test)
        executionData(moduleTestExecutionData)
        if (!targetedTests) {
            dependsOn(":application:isolatedJupiterTest")
            executionData(isolatedApplicationExecutionData)
        }
        classDirectories.setFrom(coveredClassFiles)
        violationRules {
            rule {
                limit {
                    counter = "LINE"
                    value = "COVEREDRATIO"
                    minimum = "0.80".toBigDecimal()
                }
            }
        }
    }
}

tasks.named("check") {
    dependsOn(tasks.jacocoTestCoverageVerification)
}
