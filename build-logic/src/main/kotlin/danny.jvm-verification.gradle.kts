/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.Test

plugins {
    java
}

// Use one JDK for build/test/runtime while keeping Java and Kotlin API/bytecode targets aligned.
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val javaBytecodeVersion =
    catalog
        .findVersion("java-bytecode")
        .get()
        .requiredVersion
        .toInt()
val expectedJdk =
    catalog
        .findVersion("java-toolchain")
        .get()
        .requiredVersion
        .toInt()
java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(expectedJdk))
    }
}
allprojects {
    tasks.withType<JavaCompile>().configureEach {
        options.release.set(javaBytecodeVersion)
    }
}

tasks.register("verifyJavaToolchains") {
    group = "verification"
    description = "Verifies one configured JDK for compilation/tests and the shared Java bytecode release."
    doLast {
        allprojects.forEach { target ->
            target.extensions.findByType<JavaPluginExtension>()?.let { java ->
                check(
                    java.toolchain.languageVersion
                        .get()
                        .asInt() == expectedJdk,
                ) {
                    "${target.path} must use the shared JDK $expectedJdk toolchain"
                }
            }
            target.tasks.withType<JavaCompile>().forEach { compile ->
                check(compile.options.release.get() == javaBytecodeVersion) { "${compile.path} has a different bytecode release" }
                check(
                    compile.javaCompiler
                        .get()
                        .metadata.languageVersion
                        .asInt() == expectedJdk,
                ) {
                    "${compile.path} must compile with JDK $expectedJdk"
                }
            }
            target.tasks.withType<Test>().forEach { test ->
                check(
                    test.javaLauncher
                        .get()
                        .metadata.languageVersion
                        .asInt() == expectedJdk,
                ) {
                    "${test.path} must run with JDK $expectedJdk"
                }
            }
        }
    }
}
