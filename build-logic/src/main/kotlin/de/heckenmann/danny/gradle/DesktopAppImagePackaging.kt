/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.gradle

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Exec
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import java.io.File

/** Configures the existing portable Linux distribution without changing Compose package configuration. */
open class DesktopAppImagePackaging(
    private val project: Project,
) {
    /** Registers the AppImage preparation, package, and runtime verification tasks. */
    fun register(
        appName: String,
        nativeAppName: String,
        linuxApplicationImage: Provider<Directory>,
        linuxPackageOutput: Provider<Directory>,
        linuxJpackageResources: Directory,
        prepareLinuxPackagingResources: TaskProvider<out Task>,
        generatedBranding: TaskProvider<out Task>,
        generatedUiIcon: Provider<RegularFile>,
        appImageRuntimeSourceDirectory: Provider<Directory>,
        prepareAppImageRuntimeSourceMaterials: TaskProvider<out Task>,
        downloadVerifiedFile: (String, File, String) -> Unit,
    ) {
        with(project) {
            val appImageDirectory =
                layout.buildDirectory.dir("appimage/$nativeAppName.AppDir")
            val appImageToolVersion = "1.9.1"
            val appImageTool =
                layout.buildDirectory.file("appimage/tools/appimagetool-$appImageToolVersion-x86_64.AppImage")
            val appImageOutput =
                linuxPackageOutput.map { output -> output.file("$appName-${project.version}-x86_64.AppImage") }
            val appImageToolDownloadUrl =
                "https://github.com/AppImage/appimagetool/releases/download/$appImageToolVersion/appimagetool-x86_64.AppImage"
            val appImageToolSha256 = "ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0"
            val appImageRuntimeSourceCommit = "dd6cebedcbddde9c82f89b011e8e1d40b6e43868"
            val appImageRuntime =
                layout.buildDirectory.file("appimage/tools/runtime-${appImageRuntimeSourceCommit.take(8)}-x86_64")

            val downloadAppImageTool =
                tasks.register("downloadAppImageTool") {
                    group = "distribution"
                    description = "Downloads the official appimagetool used to create the portable Linux package."
                    outputs.file(appImageTool)
                    onlyIf {
                        System.getProperty("os.name", "").contains("linux", ignoreCase = true) &&
                            System.getProperty("os.arch", "").equals("amd64", ignoreCase = true)
                    }
                    doLast {
                        val target = appImageTool.get().asFile
                        downloadVerifiedFile(appImageToolDownloadUrl, target, appImageToolSha256)
                        check(target.setExecutable(true)) { "Could not make appimagetool executable: $target" }
                    }
                }

            val buildAppImageRuntime =
                tasks.register<Exec>("buildAppImageRuntime") {
                    group = "distribution"
                    description = "Builds the AppImage Type 2 runtime embedded in the portable Linux package from retained sources."
                    dependsOn(prepareAppImageRuntimeSourceMaterials)
                    val sourceArchive = appImageRuntimeSourceDirectory.get().file("type2-runtime-dd6cebed.tar.gz")
                    val buildScript = rootProject.layout.projectDirectory.file("scripts/verify-appimage-runtime-build.sh")
                    inputs.file(sourceArchive)
                    inputs.file(buildScript)
                    outputs.file(appImageRuntime)
                    onlyIf {
                        System.getProperty("os.name", "").contains("linux", ignoreCase = true) &&
                            System.getProperty("os.arch", "").equals("amd64", ignoreCase = true)
                    }
                    doFirst {
                        commandLine(
                            "bash",
                            buildScript.asFile,
                            sourceArchive.asFile,
                            appImageRuntime.get().asFile,
                        )
                    }
                }

            val prepareAppImage =
                tasks.register("prepareAppImage") {
                    group = "distribution"
                    description = "Prepares the portable $appName AppDir from the native application image."
                    dependsOn("createDistributable", generatedBranding)
                    dependsOn(prepareLinuxPackagingResources)
                    val desktopEntry = linuxJpackageResources.file("de.heckenmann.$appName.desktop")
                    val appRun = linuxJpackageResources.file("AppRun")
                    inputs.dir(linuxApplicationImage)
                    inputs.file(desktopEntry)
                    inputs.file(appRun)
                    inputs.file(generatedUiIcon)
                    outputs.dir(appImageDirectory)
                    onlyIf {
                        System.getProperty("os.name", "").contains("linux", ignoreCase = true) &&
                            System.getProperty("os.arch", "").equals("amd64", ignoreCase = true)
                    }
                    doLast {
                        val appDir = appImageDirectory.get().asFile
                        delete(appDir)
                        copy {
                            from(linuxApplicationImage)
                            into(appDir.resolve("usr/lib/danny"))
                        }
                        copy {
                            from(desktopEntry)
                            into(appDir)
                            filter { line -> line.replace("APPLICATION_VERSION", project.version.toString()) }
                        }
                        copy {
                            from(appRun)
                            from(generatedUiIcon)
                            into(appDir)
                            rename("danny.png", "de.heckenmann.$appName.png")
                        }
                        val appRunTarget = appDir.resolve("AppRun")
                        check(appRunTarget.setExecutable(true)) { "Could not make AppRun executable: $appRunTarget" }
                    }
                }

            val packageAppImage =
                tasks.register<Exec>("packageAppImage") {
                    group = "distribution"
                    description = "Packages $appName as a portable Linux AppImage."
                    dependsOn(downloadAppImageTool, buildAppImageRuntime, prepareAppImage)
                    inputs.dir(appImageDirectory)
                    inputs.file(appImageTool)
                    inputs.file(appImageRuntime)
                    outputs.file(appImageOutput)
                    onlyIf {
                        System.getProperty("os.name", "").contains("linux", ignoreCase = true) &&
                            System.getProperty("os.arch", "").equals("amd64", ignoreCase = true)
                    }
                    environment("APPIMAGE_EXTRACT_AND_RUN", "1")
                    environment("ARCH", "x86_64")
                    doFirst {
                        commandLine(
                            appImageTool.get().asFile,
                            "--runtime-file",
                            appImageRuntime.get().asFile,
                            appImageDirectory.get().asFile,
                            appImageOutput.get().asFile,
                        )
                    }
                }

            tasks.register<Exec>("verifyAppImageRuntimeInPackage") {
                group = "verification"
                description = "Verifies the AppImage embeds the runtime built from retained source materials."
                dependsOn(packageAppImage)
                dependsOn(":release-tools:installDist")
                val verificationScript = rootProject.layout.projectDirectory.file("scripts/release-tools.sh")
                inputs.file(appImageRuntime)
                inputs.file(appImageOutput)
                inputs.file(verificationScript)
                onlyIf {
                    System.getProperty("os.name", "").contains("linux", ignoreCase = true) &&
                        System.getProperty("os.arch", "").equals("amd64", ignoreCase = true)
                }
                doFirst {
                    commandLine(
                        "bash",
                        verificationScript.asFile,
                        "verify-appimage-runtime",
                        appImageRuntime.get().asFile,
                        appImageOutput.get().asFile,
                    )
                }
            }
        }
    }
}
