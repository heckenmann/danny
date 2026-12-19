/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.gradle

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.util.PatternSet
import org.gradle.work.DisableCachingByDefault
import java.io.File

private const val REPOSITORY_URL = "https://github.com/heckenmann/danny"
private val expectedHeader =
    listOf(
        "/*",
        " * SPDX-FileCopyrightText: 2026 heckenmann",
        " * SPDX-License-Identifier: MIT",
        " * Repository: $REPOSITORY_URL",
        " */",
    )
private val excludedDirectories =
    listOf(".git", ".gradle", ".idea", ".kotlin", "generated", "third-party", "vendor", "vendored")

/** Checks the repository's entire handwritten Kotlin tree, independent of the Git diff. */
@DisableCachingByDefault(because = "Checks source headers without producing an output")
abstract class VerifyKotlinFileHeaders : DefaultTask() {
    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    val kotlinFiles =
        repositoryRoot.map { root ->
            val patterns =
                PatternSet()
                    .include("**/*.kt")
                    .exclude(
                        "build/**",
                        "buildSrc/build/**",
                        "build-logic/build/**",
                        "application/build/**",
                        "modules/*/build/**",
                    ).exclude(excludedDirectories.map { directory -> "**/$directory/**" })
            root.asFileTree.matching(patterns)
        }

    @TaskAction
    fun verifyHeaders() {
        val root = repositoryRoot.get().asFile
        val failures =
            kotlinFiles
                .get()
                .files
                .mapNotNull { source ->
                    val problem = headerProblem(source) ?: return@mapNotNull null
                    "${source.relativeTo(root).invariantSeparatorsPath}: $problem"
                }.sorted()
        if (failures.isNotEmpty()) {
            throw GradleException(
                failures.joinToString(
                    separator = "\n",
                    prefix = "Invalid Kotlin file headers (see docs/build-verification.md):\n",
                ),
            )
        }
    }

    private fun headerProblem(source: File): String? =
        source.useLines { lines ->
            val fileLines = lines.iterator()
            val mismatch = expectedHeader.indexOfFirst { expected -> !fileLines.hasNext() || fileLines.next() != expected }
            when {
                mismatch >= 0 -> "line ${mismatch + 1} must be '${expectedHeader[mismatch]}'"
                fileLines
                    .asSequence()
                    .dropWhile(String::isBlank)
                    .take(expectedHeader.size)
                    .toList() == expectedHeader ->
                    "duplicate SPDX header"
                else -> null
            }
        }
}
