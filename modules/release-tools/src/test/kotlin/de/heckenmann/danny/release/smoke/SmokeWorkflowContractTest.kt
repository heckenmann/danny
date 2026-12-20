/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.release.smoke

import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Preserves release checks, offscreen gates, native process checks, and toolchain contracts. */
class SmokeWorkflowContractTest {
    private val repository = Path.of(System.getProperty("release.tools.repository"))

    private fun read(name: String): String = Files.readString(repository.resolve(name))

    @Test
    fun `release contracts share the complete Kotlin test gate and retain a blocking status`() {
        val workflow = read(".github/workflows/test.yml")
        val jobs =
            Regex("(?ms)^  ([a-z-]+):\\n(.*?)(?=^  [a-z-]+:|\\z)").findAll(workflow).associate {
                it.groupValues[1] to
                    it.groupValues[2]
            }
        val gradleJob = jobs.getValue("test")
        val contracts = jobs.getValue("release-contracts")
        val releaseTasks = listOf(":release-tools:test", ":release-tools:releaseIntegrationTest")
        releaseTasks.forEach { task ->
            assertTrue(gradleJob.contains(task), task)
            assertTrue(workflow.split(task).size == 2, task)
        }
        assertTrue(contracts.contains("needs: test"))
        assertTrue(contracts.contains("if: ${'$'}{{ always() }}"))
        assertTrue(contracts.contains("TEST_RESULT: ${'$'}{{ needs.test.result }}"))
        assertTrue(contracts.contains("test \"${'$'}TEST_RESULT\" = success"))
        assertFalse(contracts.contains("./gradlew"))
        assertTrue(gradleJob.contains("gradle/actions/wrapper-validation"))
        assertTrue(gradleJob.contains("java-version: ${'$'}{{ env.ZULU_JDK_VERSION }}"))
        assertTrue(workflow.contains("ZULU_JDK_VERSION: \"27.0.1.0.3+1\""))
        assertTrue(gradleJob.contains("timeout-minutes: 30"))
    }

    @Test
    fun `only real desktop launches use a virtual display while quality gates remain headless`() {
        for (file in listOf("test.yml", "release.yml")) {
            val workflow = read(".github/workflows/$file")
            val commands = Regex("(?m)^        run: (.*\\./gradlew (?:ktlintCheck|verifyPackages).*)$").findAll(workflow).toList()
            assertTrue(commands.isNotEmpty(), file)
            commands.forEach {
                assertFalse(it.value.lowercase().contains("xvfb"))
                assertTrue(it.value.contains("env -u DISPLAY -u WAYLAND_DISPLAY ./gradlew"))
            }
        }
        val build = read("build.gradle.kts")
        val conventions = read("build-logic/src/main/kotlin/danny.test-conventions.gradle.kts")
        assertTrue(read("settings.gradle.kts").contains("includeBuild(\"build-logic\")"))
        assertTrue(build.contains("pluginManager.apply(\"danny.test-conventions\")"))
        listOf(
            "tasks.withType<Test>().configureEach",
            "jvmArgs(\"-Djava.awt.headless=true\")",
            "environment.remove(\"DISPLAY\")",
            "environment.remove(\"WAYLAND_DISPLAY\")",
            "providers.environmentVariable(\"GITHUB_ACTIONS\")",
            "providers.gradleProperty(\"testLifecycleLogging\")",
            "events(\"started\", \"passed\", \"skipped\", \"failed\")",
            "showStandardStreams = false",
        ).forEach {
            assertTrue(conventions.contains(it), it)
        }
    }

    @Test
    fun `package smoke launches only the desktop jar through the shared readiness harness`() {
        val workflow = read(".github/workflows/test.yml")
        val smoke = workflow.substringAfter("  package-smoke:")
        assertTrue(smoke.contains("find modules/desktop/build/libs"))
        assertTrue(smoke.contains("bash scripts/smoke-release-posix.sh linux jar"))
        assertFalse(smoke.contains("application/build/libs"))
        assertFalse(smoke.contains("require_spring_startup"))
    }

    @Test
    fun `native smoke retains menu dependencies and Windows process tree checks`() {
        val release = read(".github/workflows/release.yml")
        val ubuntu = Regex("(?s)- name: Install Ubuntu desktop runtime dependencies\\n(.*?)(?=\\n      - name:)").find(release)
        assertTrue(ubuntu != null)
        assertTrue(ubuntu.value.contains("gnome-menus"))
        assertTrue(Regex("apt-get install --yes [^\\n]*\\bprocps\\b").containsMatchIn(ubuntu.value))
        val fedora = Regex("(?s)- name: Install Fedora desktop runtime dependencies\\n(.*?)(?=\\n      - name:)").find(release)
        assertTrue(fedora != null)
        assertTrue(Regex("dnf install --assumeyes [^\\n]*\\bprocps-ng\\b").containsMatchIn(fedora.value))
        assertTrue(release.contains("./scripts/test-windows-smoke-processes.ps1"))
        val ci = read(".github/workflows/test.yml")
        assertTrue(ci.contains("name: Windows smoke process contract"))
        assertTrue(ci.contains("./scripts/test-windows-smoke-processes.ps1"))
        val windows = read("scripts/smoke-release-windows.ps1")
        listOf(
            "Get-SmokeProcessIds -RootProcessId ${'$'}app.Id",
            "Close-SmokeWindows -Processes",
            "throw \"The application did not exit cleanly",
            "Remove-SmokeWorkDirectory -Path ${'$'}work",
        ).forEach {
            assertTrue(windows.contains(it))
        }
        val windowsProcessHelpers = read("scripts/windows-smoke-processes.ps1")
        listOf(
            "function Remove-SmokeWorkDirectory",
            "${'$'}attemptLimit = 15",
            "Remove-Item -LiteralPath ${'$'}Path -Recurse -Force -ErrorAction Stop",
            "Start-Sleep -Milliseconds 1000",
            "if (${'$'}attempt -eq ${'$'}attemptLimit) { throw }",
        ).forEach {
            assertTrue(windowsProcessHelpers.contains(it))
        }
        assertTrue(release.contains("bash scripts/smoke-release-posix.sh"))
    }

    @Test
    fun `release tag is applied globally without shell interpolation and native version uses numeric core`() {
        val workflow = read(".github/workflows/release.yml")
        assertTrue(
            workflow
                .substringBefore(
                    "\njobs:",
                ).contains("ORG_GRADLE_PROJECT_releaseTag: ${'$'}{{ github.event_name == 'push' && github.ref_name || '' }}"),
        )
        assertFalse(workflow.contains("expected_tag=\"v${'$'}{gradle_version}\""))
        assertFalse(Regex("run:.*\\${'$'}\\{\\{ github.event.release.tag_name").containsMatchIn(workflow))
        assertTrue(
            Regex(
                "packageVersion\\s*=\\s*project\\.version\\s*\\.toString\\(\\)\\s*\\.substringBefore\\('-'\\)\\s*\\.substringBefore\\('\\+'\\)",
            ).containsMatchIn(read("modules/desktop/build.gradle.kts")),
        )
    }

    @Test
    fun `all builds use the shared toolchain and supported bytecode target`() {
        val catalog = read("gradle/libs.versions.toml")
        assertTrue(catalog.contains("java-toolchain = \"27\""))
        assertTrue(catalog.contains("java-bytecode = \"24\""))
        val desktop = read("modules/desktop/build.gradle.kts")
        listOf(
            "languageVersion.set(JavaLanguageVersion.of(desktopJavaVersion))",
            "jvmToolchain(desktopJavaVersion)",
        ).forEach {
            assertTrue(desktop.contains(it))
        }
        assertTrue(
            Regex(
                "val desktopJavaVersion\\s*=\\s*libs\\s*\\.versions\\s*\\.java\\s*\\.toolchain\\s*\\.get\\(\\)\\s*\\.toInt\\(\\)",
            ).containsMatchIn(desktop),
        )
        assertTrue(desktop.contains("desktopJavaVersion = desktopJavaVersion"))
        val nativeVerification =
            read("build-logic/src/main/kotlin/de/heckenmann/danny/gradle/DesktopNativeVerification.kt")
        assertTrue(nativeVerification.contains("majorVersion == desktopJavaVersion.toString()"))
        assertFalse(desktop.contains("installerVersions"))
        val builds =
            listOf(repository.resolve("application/build.gradle.kts")) +
                Files.list(repository.resolve("modules")).use { paths ->
                    paths.map { it.resolve("build.gradle.kts") }.filter { Files.isRegularFile(it) }.toList()
                }
        builds.forEach { file ->
            val text = Files.readString(file)
            assertFalse(text.contains("jvmToolchain(24)"), file.toString())
            assertFalse(text.contains("JavaLanguageVersion.of(24)"), file.toString())
            if (text.contains("jvmToolchain(")) {
                assertTrue(
                    Regex(
                        "JvmTarget\\s*\\.fromTarget\\(\\s*libs\\.versions\\.java\\.bytecode\\s*\\.get\\(\\),?\\s*\\)",
                    ).containsMatchIn(text),
                    file.toString(),
                )
                assertTrue(text.contains("-Xjdk-release=${'$'}{libs.versions.java.bytecode.get()}"), file.toString())
            }
        }
        Files.list(repository.resolve(".github/workflows")).use { paths ->
            paths.filter { it.toString().endsWith(".yml") }.forEach { file ->
                val text = Files.readString(file)
                assertTrue(Regex("java-version:\\s*\"(\\d+)\"").findAll(text).all { it.groupValues[1] == "27" }, file.toString())
                assertTrue(Regex("distribution:\\s*(\\S+)").findAll(text).all { it.groupValues[1] == "zulu" }, file.toString())
            }
        }
        val build = read("build.gradle.kts")
        val jvmVerification = read("build-logic/src/main/kotlin/danny.jvm-verification.gradle.kts")
        assertTrue(build.contains("id(\"danny.jvm-verification\")"))
        assertTrue(jvmVerification.contains("options.release.set(javaBytecodeVersion)"))
        assertTrue(build.contains("dependsOn(\"verifyJavaToolchains\")"))
    }
}
