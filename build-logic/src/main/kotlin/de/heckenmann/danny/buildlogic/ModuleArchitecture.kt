/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.buildlogic

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import java.io.File

/**
 * Direct production project dependencies. Bytecode may also link through their allowed
 * transitive closure: projects such as :protocol and :providers deliberately re-export APIs.
 */
internal val expectedModuleDependencies =
    mapOf(
        ":application" to setOf(":providers", ":tools", ":protocol"),
        ":ui" to setOf(":protocol"),
        ":protocol" to setOf(":task-core", ":model-core"),
        ":model-core" to emptySet(),
        ":task-core" to emptySet(),
        ":release-tools" to emptySet(),
        ":quality-rules" to emptySet(),
        ":desktop" to setOf(":ui", ":application", ":protocol"),
        ":agent-core" to emptySet(),
        ":provider-core" to setOf(":agent-core", ":model-core"),
        ":provider-standard" to setOf(":agent-core", ":provider-core"),
        ":provider-openai-codex" to setOf(":agent-core", ":provider-core"),
        ":provider-codex-direct" to setOf(":provider-core", ":provider-standard"),
        ":providers" to setOf(":provider-standard", ":provider-openai-codex", ":provider-codex-direct"),
        ":tool-standard" to setOf(":task-core", ":model-core"),
        ":tool-javascript" to setOf(":agent-core", ":tool-standard"),
        ":tools" to setOf(":tool-standard", ":tool-javascript"),
    )

private const val SHARED_BRANDING_CLASS = "de.heckenmann.danny.branding.ProductNameKt"
private val brandingOwners = setOf(":model-core", ":release-tools")

/** Only ProductName.kt is deliberately shared; retain both independent module owners. */
internal fun classOwnershipAllowed(
    className: String,
    owners: Set<String>,
): Boolean = owners.size == 1 || className == SHARED_BRANDING_CLASS && owners == brandingOwners

private val legacyUiBackendPackages =
    listOf("agent", "config", "error", "knowledge", "server", "todo", "workspace").map { "de.heckenmann.danny.$it" }

/** Returns deterministic diagnostics for additions to and removals from the declared module graph. */
internal fun declaredDependencyViolations(actualDependencies: Map<String, Set<String>>): List<String> =
    expectedModuleDependencies.toSortedMap().flatMap { (module, expected) ->
        val actual = actualDependencies.getValue(module)
        buildList {
            (expected - actual).sorted().forEach { add("$module is missing its declared dependency on $it.") }
            (actual - expected).sorted().forEach { add("$module must not declare a dependency on $it.") }
        }
    }

private fun reachableModules(module: String): Set<String> =
    buildSet {
        val pending = ArrayDeque(listOf(module))
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (add(current)) pending.addAll(expectedModuleDependencies.getValue(current))
        }
    }

private fun packageContains(
    prefix: String,
    className: String,
): Boolean = className.startsWith("$prefix.")

/**
 * Reads classes from their actual build output rather than inferring module ownership from
 * package names. Both the project model and compiled boundary can then catch independently.
 */
internal fun verifyCompiledDependencies(classDirectories: Map<String, Set<File>>): List<String> {
    val owners = mutableMapOf<String, MutableSet<String>>()
    val roots =
        classDirectories.flatMap { (module, directories) ->
            directories.filter(File::isDirectory).onEach { directory ->
                directory.walkTopDown().filter { it.isFile && it.extension == "class" && it.name != "module-info.class" }.forEach { file ->
                    val name =
                        file
                            .relativeTo(directory)
                            .invariantSeparatorsPath
                            .removeSuffix(".class")
                            .replace('/', '.')
                    val producers = owners.getOrPut(name, ::linkedSetOf)
                    producers.add(module)
                    check(classOwnershipAllowed(name, producers)) {
                        "Class $name is produced by multiple modules: $producers."
                    }
                }
            }
        }
    check(owners.isNotEmpty()) { "No production classes were found; verify build output wiring." }
    val classes = ClassFileImporter().importPaths(roots.map(File::toPath))
    val imported = classes.map { it.name }.toSet()
    val missing = owners.keys - imported
    check(missing.isEmpty()) { "Architecture analysis could not import: ${missing.sorted().joinToString()}." }
    return compiledDependencyViolations(classes, owners)
}

/** Applies module edges and the UI's existing external/backend namespace restrictions. */
internal fun compiledDependencyViolations(
    classes: JavaClasses,
    owners: Map<String, Set<String>>,
): List<String> {
    val allowed = expectedModuleDependencies.keys.associateWith(::reachableModules)
    return classes
        .flatMap { source ->
            owners[source.name].orEmpty().flatMap { owner ->
                source.directDependenciesFromSelf.mapNotNull { dependency ->
                    val target = dependency.targetClass
                    val targetOwners = owners[target.name]
                    val forbiddenProject = targetOwners != null && targetOwners.none { it in allowed.getValue(owner) }
                    val forbiddenUiNamespace =
                        owner == ":ui" &&
                            (
                                packageContains("org.springframework", target.name) ||
                                    legacyUiBackendPackages.any { packageContains(it, target.name) }
                            )
                    if (!forbiddenProject && !forbiddenUiNamespace) return@mapNotNull null
                    val location = targetOwners?.let { " (${it.sorted().joinToString()})" }.orEmpty()
                    "$owner must not link to ${target.name}$location: ${dependency.description}"
                }
            }
        }.distinct()
        .sorted()
}
