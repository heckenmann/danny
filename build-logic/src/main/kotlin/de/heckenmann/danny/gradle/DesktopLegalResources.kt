/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.gradle

import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.Directory
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.register
import java.io.File

/** Registers the signed distribution's existing combined runtime and third-party legal input. */
fun Project.registerDistributionLegalResources(runtimeLegalMaterials: TaskProvider<out Task>): TaskProvider<Sync> =
    tasks.register<Sync>("prepareDistributionLegalResources") {
        group = "distribution"
        description = "Combines runtime and curated third-party legal texts before native signing."
        into(layout.buildDirectory.dir("generated/distribution-legal-resources"))
        from(runtimeLegalMaterials)
        from(rootProject.layout.projectDirectory.dir("docs/licensing/third-party")) {
            into("common/legal/third-party")
        }
    }

/** Registers partial library evidence and the distinct complete release source archive input. */
fun Project.registerReleaseSourceMaterials(
    runtimeSourceMaterials: Provider<FileCollection>,
    appImageRuntimeSourceFiles: List<File>,
    liberationFontSourceArchiveFile: Provider<RegularFile>,
    zuluSourcePackageFile: Provider<RegularFile>,
    librarySourceMaterialsDirectory: Provider<Directory>,
    releaseSourceMaterialsDirectory: Provider<Directory>,
    prepareAppImageRuntimeSourceMaterials: TaskProvider<out Task>,
    prepareLiberationFontSourceMaterial: TaskProvider<out Task>,
    prepareZuluSourcePackage: TaskProvider<out Task>,
) {
    tasks.register<Sync>("prepareLibrarySourceMaterials") {
        group = "distribution"
        description = "Collects partial source evidence for selected runtime libraries; does not approve redistribution."
        dependsOn(prepareAppImageRuntimeSourceMaterials, prepareLiberationFontSourceMaterial)
        from(runtimeSourceMaterials) { into("archives") }
        from(appImageRuntimeSourceFiles) { into("archives/appimage-runtime") }
        from(liberationFontSourceArchiveFile) { into("archives/liberation-fonts") }
        from(rootProject.layout.projectDirectory.dir("docs/licensing/third-party")) { into("legal") }
        from(rootProject.layout.projectDirectory.file("docs/licensing/source-delivery.md"))
        into(librarySourceMaterialsDirectory)
        duplicatesStrategy = DuplicatesStrategy.FAIL
    }

    tasks.register<Sync>("prepareReleaseSourceMaterials") {
        group = "distribution"
        description = "Adds the supplemental pinned Zulu source package once for the release review archive."
        dependsOn("prepareLibrarySourceMaterials", prepareZuluSourcePackage)
        from(librarySourceMaterialsDirectory)
        from(zuluSourcePackageFile) { into("archives/zulu-jdk") }
        into(releaseSourceMaterialsDirectory)
    }
}
