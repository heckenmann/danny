/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.gradle

import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import java.io.File

/** Registers the existing platform-specific native launcher and embedded-runtime verification. */
fun Project.registerNativeLauncherVerification(
    displayName: String,
    nativeAppName: String,
    desktopJavaVersion: Int,
    desktopJavaHome: File,
    verifyPackagedRuntimeLegalMaterials: (File, File, File, File, Set<String>) -> Map<String, String>,
    verifyNativeProjectLegalMaterials: (File, File) -> Unit,
): TaskProvider<Task> =
    tasks.register("verifyNativeDistributionLauncher") {
        group = "verification"
        description = "Verifies the current platform distribution contains a native $displayName launcher."
        dependsOn("createDistributable")
        doLast {
            val distributionDirectory =
                layout.buildDirectory
                    .dir("compose/binaries/main/app")
                    .get()
                    .asFile
            val appName = nativeAppName
            val osName = System.getProperty("os.name", "")
            val launcher =
                when {
                    osName.equals("Mac OS X", ignoreCase = true) ->
                        distributionDirectory.resolve("$appName.app/Contents/MacOS/$appName")
                    osName.startsWith("Windows", ignoreCase = true) -> distributionDirectory.resolve("$appName/$appName.exe")
                    else -> distributionDirectory.resolve("$appName/bin/$appName")
                }
            check(launcher.isFile && launcher.canExecute()) { "Native distribution launcher is missing or not executable: $launcher" }
            if (osName.equals("Mac OS X", ignoreCase = true)) {
                val launcherConfig = distributionDirectory.resolve("$appName.app/Contents/app/$appName.cfg")
                check(launcherConfig.isFile && "-Xdock:name=$displayName" in launcherConfig.readText()) {
                    "Native macOS launcher must use $displayName as its Dock name."
                }
            }
            val runtimeHome =
                when {
                    osName.equals("Mac OS X", ignoreCase = true) ->
                        distributionDirectory.resolve("$appName.app/Contents/runtime/Contents/Home")
                    osName.startsWith("Windows", ignoreCase = true) -> distributionDirectory.resolve("$appName/runtime")
                    else -> distributionDirectory.resolve("$appName/lib/runtime")
                }
            val keytool = runtimeHome.resolve("bin/${if (osName.startsWith("Windows", ignoreCase = true)) "keytool.exe" else "keytool"}")
            check(keytool.isFile && keytool.canExecute()) { "Native distribution keytool is missing or not executable: $keytool" }
            val runtimeVersion =
                runtimeHome
                    .resolve("release")
                    .readLines()
                    .first { it.startsWith("JAVA_VERSION=") }
                    .substringAfter('=')
                    .trim('"')
            check(JavaVersion.toVersion(runtimeVersion).majorVersion == desktopJavaVersion.toString()) {
                "Native distribution runtime $runtimeVersion does not match project toolchain $desktopJavaVersion."
            }
            val resources =
                when {
                    osName.equals("Mac OS X", ignoreCase = true) -> distributionDirectory.resolve("$appName.app/Contents/app/resources")
                    osName.startsWith("Windows", ignoreCase = true) -> distributionDirectory.resolve("$appName/app/resources")
                    else -> distributionDirectory.resolve("$appName/lib/app/resources")
                }
            val expectedModules =
                file("packaging/runtime-modules.txt")
                    .readLines()
                    .filter(String::isNotBlank)
                    .toSet()
            val provenance =
                verifyPackagedRuntimeLegalMaterials(
                    resources,
                    runtimeHome,
                    desktopJavaHome,
                    rootProject.file("LICENSE"),
                    expectedModules,
                )
            verifyNativeProjectLegalMaterials(resources, rootProject.projectDir)
            layout.buildDirectory.file("reports/dependency-license/runtime-provenance.properties").get().asFile.apply {
                parentFile.mkdirs()
                writeText(provenance.entries.joinToString("\n", postfix = "\n") { (key, value) -> "$key=$value" })
            }
        }
    }

/** Registers the existing ICNS, ICO, and PNG native distribution icon checks. */
fun Project.registerNativeDistributionIconVerification(
    generatedBranding: TaskProvider<out Task>,
    generatedMacOsIcon: Provider<RegularFile>,
    generatedWindowsIcon: Provider<RegularFile>,
    generatedUiIcon: Provider<RegularFile>,
): TaskProvider<Task> =
    tasks.register("verifyNativeDistributionIcons") {
        group = "verification"
        description = "Verifies that every native distribution has its required platform icon."
        dependsOn(generatedBranding)
        inputs.files(generatedMacOsIcon, generatedWindowsIcon, generatedUiIcon)
        doLast {
            verifyIconFile(generatedMacOsIcon.get().asFile, byteArrayOf(0x69, 0x63, 0x6e, 0x73))
            verifyIconFile(generatedWindowsIcon.get().asFile, byteArrayOf(0, 0, 1, 0))
            verifyIconFile(
                generatedUiIcon.get().asFile,
                byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10),
            )
        }
    }

private fun verifyIconFile(
    icon: File,
    signature: ByteArray,
) {
    check(icon.isFile && icon.length() >= signature.size) { "Native distribution icon is missing or incomplete: $icon" }
    check(icon.inputStream().use { input -> input.readNBytes(signature.size).contentEquals(signature) }) {
        "Native distribution icon has an unexpected file format: $icon"
    }
}

/** Registers the existing Linux desktop-entry checks without changing launcher identity. */
fun Project.registerLinuxDesktopEntryVerification(
    displayName: String,
    nativeAppName: String,
    linuxJpackageResources: Directory,
    prepareLinuxPackagingResources: TaskProvider<out Task>,
): TaskProvider<Task> =
    tasks.register("verifyLinuxDesktopEntry") {
        group = "verification"
        description = "Verifies the $displayName desktop label and compatible Linux launcher identity."
        dependsOn(prepareLinuxPackagingResources)
        val desktopEntry = linuxJpackageResources.file("$nativeAppName.desktop")
        inputs.file(desktopEntry)
        doLast {
            val entry = desktopEntry.asFile.readText()
            check("Name=$displayName" in entry.lineSequence()) { "Linux desktop entry must display $displayName." }
            check("Exec=APPLICATION_LAUNCHER" in entry) { "Linux desktop entry must use jpackage's native launcher." }
            check("Icon=APPLICATION_ICON" in entry) { "Linux desktop entry must use jpackage's application icon." }
            check("StartupNotify=true" in entry) { "Linux desktop entry must enable startup notification." }
            check("StartupWMClass=de-heckenmann-danny-desktop-DesktopMain" in entry) {
                "Linux desktop entry must match the X11 class created by DesktopMain."
            }
        }
    }
