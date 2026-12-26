/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.gradle

import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.jvm.tasks.Jar
import org.gradle.kotlin.dsl.named
import java.io.File
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** Declares the exact source file and component identity of an independently installed worker JAR. */
data class DistributionSidecarJar(
    val coordinate: String,
    val source: File,
)

/** Registers the inventory mapping the native package's actual JARs to resolved desktop runtime artifacts. */
fun Project.registerDistributionArtifactInventory(
    desktopJavaHome: File,
    desktopJavaVersion: Int,
    sidecarJars: () -> Map<String, DistributionSidecarJar> = { emptyMap() },
) {
    tasks.register("generateDistributionArtifactInventory") {
        group = "reporting"
        description = "Maps packaged JAR names to resolved desktop runtime artifacts."
        dependsOn("verifyNativeDistributionLauncher")
        val report = layout.buildDirectory.file("reports/dependency-license/packaged-artifacts.csv")
        outputs.file(report)
        // Always resolve the actual runtime and inspect the freshly built native image.
        outputs.upToDateWhen { false }
        doLast {
            val runtimeArtifacts =
                configurations
                    .getByName("runtimeClasspath")
                    .incoming.artifacts.artifacts
                    .filter { artifact -> artifact.file.isFile && artifact.file.extension == "jar" }
            val artifactsByPackagingHash =
                runtimeArtifacts.groupBy { artifact -> auditPackagingHash(artifact.file) }
            val projectJar =
                tasks
                    .named<Jar>("jar")
                    .get()
                    .archiveFile
                    .get()
                    .asFile
            val bundledJdkJar = desktopJavaHome.resolve("lib/jrt-fs.jar")
            val packageRoot =
                layout.buildDirectory
                    .dir("compose/binaries/main/app")
                    .get()
                    .asFile
            val declaredSidecars = sidecarJars()
            for ((relativePath, declared) in declaredSidecars) {
                val packaged = packageRoot.resolve(relativePath)
                check(packaged.isFile && declared.source.isFile) { "Declared worker JAR is missing: $relativePath" }
                check(auditHash(packaged, "SHA-256") == auditHash(declared.source, "SHA-256")) {
                    "Packaged worker JAR differs from its declared artifact: $relativePath"
                }
            }
            val rows =
                packageRoot
                    .walkTopDown()
                    .filter { file -> file.isFile && file.extension == "jar" }
                    .map { file ->
                        val packagedPath = file.relativeTo(packageRoot).invariantSeparatorsPath
                        val sidecar = declaredSidecars[packagedPath]
                        if (sidecar != null) {
                            val hash = auditHash(sidecar.source, "SHA-256")
                            return@map "$packagedPath,${sidecar.coordinate},${sidecar.source.name},$hash,$hash"
                        }
                        val packagingHash = file.name.removeSuffix(".jar").substringAfterLast('-')
                        val artifacts =
                            artifactsByPackagingHash[packagingHash].orEmpty().filter { artifact ->
                                file.name == "${artifact.file.name.removeSuffix(".jar")}-$packagingHash.jar"
                            }
                        val transformedArtifactCandidates =
                            if (artifacts.isEmpty()) {
                                // Compose removes the host-native entry from platform JARs, changing their content hash.
                                runtimeArtifacts.filter { candidate ->
                                    val packagedPrefix = "${candidate.file.name.removeSuffix(".jar")}-"
                                    val packagedSuffix = file.name.removePrefix(packagedPrefix).removeSuffix(".jar")
                                    file.name.startsWith(packagedPrefix) && packagedSuffix.matches(Regex("[0-9a-f]{1,32}"))
                                }
                            } else {
                                emptyList()
                            }
                        val artifact = (artifacts.ifEmpty { transformedArtifactCandidates }).singleOrNull()
                        val component = artifact?.id?.componentIdentifier
                        val packagedPrefix = "${projectJar.nameWithoutExtension}-"
                        val packagedSuffix = file.name.removePrefix(packagedPrefix).removeSuffix(".jar")
                        val isProjectJar =
                            file.name.startsWith(packagedPrefix) && packagedSuffix.matches(Regex("[0-9a-f]{1,32}"))
                        val isBundledJdkJar =
                            file.name == "jrt-fs.jar" && file.invariantSeparatorsPath.contains("/runtime/")
                        val resolvedFile =
                            artifact?.file
                                ?: when {
                                    isProjectJar -> projectJar
                                    isBundledJdkJar -> bundledJdkJar
                                    else -> null
                                }
                        val coordinate =
                            if (component is ModuleComponentIdentifier) {
                                "${component.group}:${component.module}:${component.version}"
                            } else if (artifact != null) {
                                component?.displayName ?: "UNMATCHED"
                            } else if (isProjectJar) {
                                "project ':desktop'"
                            } else if (isBundledJdkJar) {
                                "bundled-jdk:$desktopJavaVersion:jrt-fs"
                            } else {
                                if (artifacts.size > 1 || transformedArtifactCandidates.size > 1) "AMBIGUOUS" else "UNMATCHED"
                            }
                        val sourceHash = resolvedFile?.takeIf(File::isFile)?.let { auditHash(it, "SHA-256") }.orEmpty()
                        val packageHash = auditHash(file, "SHA-256")
                        "${file.relativeTo(
                            packageRoot,
                        ).invariantSeparatorsPath},$coordinate,${resolvedFile?.name.orEmpty()},$sourceHash,$packageHash"
                    }.sorted()
                    .toList()
            val unresolvedArtifacts = rows.filter { row -> ",UNMATCHED," in row || ",AMBIGUOUS," in row }
            check(unresolvedArtifacts.isEmpty()) {
                "Unable to map packaged JARs to unique resolved runtime artifacts:\n${unresolvedArtifacts.joinToString("\n")}"
            }
            report.get().asFile.apply {
                parentFile.mkdirs()
                writeText(
                    (
                        listOf(
                            "packagePath,coordinate,resolvedFile,resolvedArtifactSha256,packageSha256",
                        ) + rows
                    ).joinToString("\n", postfix = "\n"),
                )
            }
        }
    }
}

// Compose encodes each MD5 byte without zero-padding when naming packaged JARs.
private fun auditPackagingHash(file: File): String =
    auditDigest(file, "MD5").joinToString(separator = "") { byte -> (byte.toInt() and 0xff).toString(16) }

/** Computes the hex digest used in release evidence and pinned source downloads. */
fun auditHash(
    file: File,
    algorithm: String,
): String = auditDigest(file, algorithm).joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }

private fun auditDigest(
    file: File,
    algorithm: String,
): ByteArray {
    val digest = MessageDigest.getInstance(algorithm)
    DigestInputStream(file.inputStream(), digest).use { input ->
        input.transferTo(OutputStream.nullOutputStream())
    }
    return digest.digest()
}
