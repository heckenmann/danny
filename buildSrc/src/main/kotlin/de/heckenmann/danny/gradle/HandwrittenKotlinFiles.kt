/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.gradle

import org.gradle.api.file.Directory
import org.gradle.api.file.FileTree
import org.gradle.api.tasks.util.PatternSet

/** Selects repository-wide handwritten Kotlin header inputs, independent of Git status. */
fun Directory.handwrittenKotlinFiles(): FileTree =
    asFileTree.matching(
        PatternSet()
            .include("**/*.kt")
            .exclude("build/**", "buildSrc/build/**", "build-logic/build/**", "application/build/**", "modules/*/build/**")
            .exclude(excludedDirectories.map { directory -> "**/$directory/**" }),
    )

private val excludedDirectories =
    listOf(".git", ".gradle", ".idea", ".kotlin", "generated", "third-party", "vendor", "vendored")
