/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.model.ObjectFactory
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import javax.inject.Inject

/** Checks actual JVM links in normal production outputs, without loading production classes. */
abstract class VerifyCompiledArchitecture
    @Inject
    constructor(
        private val objects: ObjectFactory,
    ) : DefaultTask() {
        private val modules = linkedMapOf<String, ArchitectureModuleClasses>()

        /** Ownership and bytecode files used as verification inputs. */
        @get:Nested
        val productionModules: List<ArchitectureModuleClasses>
            get() = modules.values.toList()

        /** Adds output files for a production module while retaining the compiler task dependency. */
        fun productionClasses(
            module: String,
            output: Any,
        ) {
            modules.getOrPut(module) { objects.newInstance(ArchitectureModuleClasses::class.java, module) }.directories.from(output)
        }

        /** Imports production bytecode and reports forbidden links with the offending class and location. */
        @TaskAction
        fun verify() {
            val violations = verifyCompiledDependencies(productionModules.associate { it.module to it.directories.files })
            if (violations.isNotEmpty()) {
                throw GradleException(
                    "Compiled architecture violation. Use the owning layer's public API instead:\n${violations.joinToString("\n")}",
                )
            }
        }
    }

/** One module's compiler outputs, kept separate to retain ownership even where packages overlap. */
abstract class ArchitectureModuleClasses
    @Inject
    constructor(
        @get:Input val module: String,
    ) {
        /** Production class directories; test outputs and external dependencies are excluded. */
        @get:InputFiles
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val directories: ConfigurableFileCollection
    }
