/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.buildlogic

import com.tngtech.archunit.core.importer.ClassFileImporter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class ModuleArchitectureTest {
    @Test
    fun `only the two intended branding owners can share a compiled class`() {
        val branding = "de.heckenmann.danny.branding.ProductNameKt"
        val owners = setOf(":model-core", ":release-tools")

        assertTrue(classOwnershipAllowed(branding, owners))
        assertFalse(classOwnershipAllowed(branding, owners + ":ui"))
        assertFalse(classOwnershipAllowed("de.heckenmann.danny.Other", owners))
    }

    @Test
    fun `the Gradle graph rejects added forbidden edges and missing expected edges`() {
        val altered = expectedModuleDependencies + (":ui" to setOf(":application"))

        assertEquals(
            listOf(":ui is missing its declared dependency on :protocol.", ":ui must not declare a dependency on :application."),
            declaredDependencyViolations(altered),
        )
        assertTrue(declaredDependencyViolations(expectedModuleDependencies).isEmpty())
    }

    @Test
    fun `bytecode catches forbidden inheritance fields parameters returns annotations and construction`() {
        val violations =
            violations(
                UiImportsBackend::class.java to ":ui",
                ProtocolImportsBackend::class.java to ":protocol",
                Backend::class.java to ":application",
                BackendAnnotation::class.java to ":application",
            )
        assertTrue(violations.any { "extends class" in it && "UiImportsBackend" in it }, violations.toString())
        assertTrue(violations.any { "has type" in it && "retainsBackend" in it }, violations.toString())
        assertTrue(violations.any { "parameter of type" in it && "backendMethod" in it }, violations.toString())
        assertTrue(violations.any { "return type" in it && "backendMethod" in it }, violations.toString())
        assertTrue(violations.any { "annotated with" in it && "BackendAnnotation" in it }, violations.toString())
        assertTrue(violations.any { "calls constructor" in it && "ProtocolImportsBackend" in it }, violations.toString())
        assertTrue(violations.any { it.startsWith(":protocol must not link to") }, violations.toString())
    }

    @Test
    fun `UI can use protocol and its public models and application can compose a provider`() {
        val violations =
            violations(
                UiUsesProtocol::class.java to ":ui",
                Wire::class.java to ":protocol",
                Model::class.java to ":model-core",
                ApplicationWiring::class.java to ":application",
                ConcreteProvider::class.java to ":provider-standard",
            )
        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun `providers and tools cannot use layers outside their Gradle graph`() {
        val violations =
            violations(
                Backend::class.java to ":application",
                ProtocolImportsBackend::class.java to ":provider-standard",
                UiImportsBackend::class.java to ":tool-standard",
                BackendAnnotation::class.java to ":application",
            )
        assertTrue(violations.any { it.startsWith(":provider-standard must not link to") }, violations.toString())
        assertTrue(violations.any { it.startsWith(":tool-standard must not link to") }, violations.toString())
    }

    private fun violations(vararg ownership: Pair<Class<*>, String>): List<String> =
        compiledDependencyViolations(
            ClassFileImporter().importClasses(ownership.map { it.first }),
            ownership.associate { it.first.name to setOf(it.second) },
        )

    private open class Backend

    private annotation class BackendAnnotation

    @BackendAnnotation
    private class UiImportsBackend(
        val retainsBackend: Backend,
    ) : Backend() {
        fun backendMethod(value: Backend): Backend = value
    }

    private class ProtocolImportsBackend {
        fun backend(): Backend = Backend()
    }

    private class Model

    private class Wire

    private class UiUsesProtocol(
        val wire: Wire,
        val model: Model,
    )

    private class ConcreteProvider

    private class ApplicationWiring {
        fun provider(): ConcreteProvider = ConcreteProvider()
    }
}
