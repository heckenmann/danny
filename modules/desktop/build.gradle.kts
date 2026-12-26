import de.heckenmann.danny.branding.APP_NAME
import de.heckenmann.danny.gradle.DesktopAppImagePackaging
import de.heckenmann.danny.gradle.DistributionSidecarJar
import de.heckenmann.danny.gradle.GenerateBranding
import de.heckenmann.danny.gradle.PrepareRuntimeLegalMaterials
import de.heckenmann.danny.gradle.auditHash
import de.heckenmann.danny.gradle.registerDistributionArtifactInventory
import de.heckenmann.danny.gradle.registerDistributionLegalResources
import de.heckenmann.danny.gradle.registerLinuxDesktopEntryVerification
import de.heckenmann.danny.gradle.registerNativeDistributionIconVerification
import de.heckenmann.danny.gradle.registerNativeLauncherVerification
import de.heckenmann.danny.gradle.registerReleaseSourceMaterials
import de.heckenmann.danny.gradle.verifyJarProjectLegalMaterials
import de.heckenmann.danny.gradle.verifyNativeProjectLegalMaterials
import de.heckenmann.danny.gradle.verifyPackagedRuntimeLegalMaterials
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.jvm.toolchain.JvmVendorSpec
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jlleitschuh.gradle.ktlint.tasks.BaseKtLintCheckTask
import org.springframework.boot.gradle.tasks.bundling.BootJar
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.concurrent.Callable
import java.util.jar.JarFile

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.spring.boot)
    jacoco
    id("danny.desktop-packaging")
}

// Package and launcher names follow the product name. Upgrade compatibility is declared separately.
val nativeAppName = APP_NAME

// Keep relative application data paths stable when the Compose task is invoked from this module.
tasks.withType<org.gradle.api.tasks.JavaExec>().configureEach {
    // Compose's run task may otherwise reuse a stale UI artifact whose generated
    // classes do not match the desktop sources.
    dependsOn(":ui:jar")
    workingDir(rootProject.projectDir)
    jvmArgs("-Djava.awt.headless=false")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    if (name == "run") {
        systemProperty("spring.output.ansi.enabled", "ALWAYS")
        description = "Builds and runs $APP_NAME through the native launcher for the current operating system."
        dependsOn("runNativeApplication")
        onlyIf { false }
    }
}

group = "de.heckenmann.danny"
version =
    libs.versions.danny
        .get()

repositories {
    google()
    mavenCentral()
    maven { url = uri("https://repo.spring.io/milestone") }
}

dependencies {
    implementation(project(":ui"))
    implementation(project(":protocol"))
    implementation(project(":application"))
    implementation(libs.grpc.inprocess)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.components.resources)
    // Compose does not install Dispatchers.Main; its desktop event loop needs this runtime provider.
    runtimeOnly(libs.coroutines.swing)
    implementation(libs.spring.boot.starter)
    implementation(platform(libs.spring.boot.bom))
    implementation(libs.tika.core)
    implementation(libs.appdirs)
    implementation(libs.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.compose.ui.test.junit4.desktop)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockk)
    testImplementation(project(":application"))
}

// Stage only the renderer and its wire-format classes; the subprocess never needs the desktop application or its configuration.
val pdfRendererProtocol =
    configurations.create("pdfRendererProtocol") {
        isCanBeConsumed = false
        isTransitive = false
    }
val pdfRendererKotlinRuntime =
    configurations.create("pdfRendererKotlinRuntime") {
        isCanBeConsumed = false
        isTransitive = false
    }

dependencies {
    add(pdfRendererProtocol.name, project(":protocol"))
    add(pdfRendererKotlinRuntime.name, libs.kotlin.stdlib)
}

val pdfRendererWorkerJar =
    tasks.register<Jar>("pdfRendererWorkerJar") {
        archiveFileName.set("danny-pdf-renderer.jar")
        from(
            sourceSets.main
                .get()
                .output
                .classesDirs,
        ) {
            include("de/heckenmann/danny/desktop/pdf/PdfiumWorker.class")
            include("de/heckenmann/danny/desktop/pdf/PdfiumDocument*.class")
            include("de/heckenmann/danny/desktop/pdf/PdfMetadataFrame.class")
            include("de/heckenmann/danny/desktop/pdf/PdfRenderFrame.class")
        }
        dependsOn(pdfRendererProtocol)
        from(pdfRendererProtocol.elements.map { entries -> entries.map { zipTree(it.asFile) } }) {
            include("de/heckenmann/danny/protocol/PdfPageSize.class")
            include("de/heckenmann/danny/protocol/PdfTileRequest*.class")
            include("de/heckenmann/danny/protocol/PdfViewerPortKt.class")
        }
    }

val preparePdfRendererRuntime =
    tasks.register<Sync>("preparePdfRendererRuntime") {
        group = "distribution"
        description = "Stages the dedicated PDF raster worker and its Kotlin runtime."
        from(pdfRendererWorkerJar)
        from(pdfRendererKotlinRuntime)
        into(layout.buildDirectory.dir("pdf-renderer-runtime"))
    }

// Only the matching native library and upstream license texts are staged; no archive is shipped to the app.
val pdfiumRelease = "chromium%2F8230"
val pdfiumDigests =
    mapOf(
        "linux-arm64" to "2aa7b6864f8640a3d529ccbb9658c57c43a95eb311e0e6eafcf663dd44ae5842",
        "linux-x64" to "c6574db9540041abed514ec5ab51a764a281b9c36bee764b81397ac39ead63a8",
        "mac-arm64" to "ff40366e606f1e8fc60a1bc263794f386ec6ce0c891f714d87f2e7c38e324110",
        "mac-x64" to "2904d29403216a75542c0aa4e3a93854962f46d1ec5cbbc1dac4dd5a4c817a0d",
        "win-arm64" to "30d2aa5c8f29a75bb3cb4c722c41231b4c81eb0712125f1fc36a19d08e6d5fe9",
        "win-x64" to "87e9e231c61305fb571cd18e2fa19f9d95a2f3604bd2214a82153da9bfaebdfa",
    )
val pdfiumOs =
    providers.systemProperty("os.name").map { name ->
        when {
            name.startsWith("Linux", ignoreCase = true) -> "linux"
            name.startsWith("Mac", ignoreCase = true) -> "mac"
            name.startsWith("Windows", ignoreCase = true) -> "win"
            else -> error("PDFium is not packaged for $name")
        }
    }
val pdfiumPlatform =
    pdfiumOs.zip(providers.systemProperty("os.arch")) { os, arch ->
        val suffix =
            when (arch.lowercase()) {
                "amd64", "x86_64" -> "x64"
                "aarch64", "arm64" -> "arm64"
                else -> error("PDFium is not packaged for $arch")
            }
        "$os-$suffix"
    }
val pdfiumArchive = pdfiumPlatform.flatMap { layout.buildDirectory.file("pdfium-archives/pdfium-$it.tgz") }
val pdfiumDigest = pdfiumPlatform.map { pdfiumDigests.getValue(it) }
val downloadPinnedPdfium =
    tasks.register("downloadPinnedPdfium") {
        group = "distribution"
        description = "Downloads the platform PDFium archive and verifies the pinned SHA-256."
        inputs.property("release", pdfiumRelease)
        inputs.property("sha256", pdfiumDigest)
        outputs.file(pdfiumArchive)
        doLast {
            val archive = pdfiumArchive.get().asFile
            val url = "https://github.com/bblanchon/pdfium-binaries/releases/download/$pdfiumRelease/${archive.name}"
            downloadVerifiedFile(url, archive, pdfiumDigest.get())
        }
    }

val pdfiumNativeResources = layout.buildDirectory.dir("pdfium-native-resources")
val preparePdfiumNativeResources =
    tasks.register("preparePdfiumNativeResources") {
        group = "distribution"
        description = "Stages the verified platform PDFium library and its accompanying licenses."
        dependsOn(downloadPinnedPdfium)
        inputs.file(pdfiumArchive)
        inputs.property("sha256", pdfiumDigest)
        outputs.dir(pdfiumNativeResources)
        doLast {
            val archive = pdfiumArchive.get().asFile
            check(auditHash(archive, "SHA-256") == pdfiumDigest.get()) { "PDFium archive failed verification before extraction." }
            val libraryEntry =
                when (pdfiumOs.get()) {
                    "linux" -> "lib/libpdfium.so"
                    "mac" -> "lib/libpdfium.dylib"
                    else -> "bin/pdfium.dll"
                }
            val destination = pdfiumNativeResources.get().asFile
            project.sync {
                from(tarTree(resources.gzip(archive))) {
                    include(libraryEntry, "licenses/**")
                    includeEmptyDirs = false
                }
                into(destination)
            }
            check(destination.resolve(libraryEntry).isFile) { "PDFium library is missing from the archive." }
            check(destination.resolve("licenses/pdfium.txt").isFile) { "PDFium license is missing from the archive." }
        }
    }

// Stage the exact worker bundle for isolated tests and supported native application images.
val pdfRendererBundle = layout.buildDirectory.dir("pdf-renderer-bundle")
val preparePdfRendererBundle =
    tasks.register<Sync>("preparePdfRendererBundle") {
        group = "distribution"
        description = "Combines only the dedicated renderer JARs, verified platform library, and licenses."
        from(preparePdfRendererRuntime) { rename("kotlin-stdlib-.*[.]jar", "kotlin-stdlib.jar") }
        from(preparePdfiumNativeResources)
        into(pdfRendererBundle)
    }

val desktopDispatcherProbeClasspath = files(sourceSets.main.get().runtimeClasspath, sourceSets.test.get().output)

// Resolve sources from the selected runtime graph, not independently selected versions.
// This is a partial evidence set; JDK/native source obligations remain open in #410.
// Adobe's DNG specification patent license requires this notice in source and documentation:
// This product includes DNG technology under license by Adobe.
val requiredSourceModules =
    setOf(
        "com.h2database:h2",
        "ch.qos.logback:logback-core",
        "ch.qos.logback:logback-classic",
        "net.java.dev.jna:jna",
        "org.jetbrains.skiko:skiko-awt",
        "org.jetbrains.skiko:skiko-platform-awt",
        "org.jetbrains.skiko:skiko-ganesh-awt",
        "org.graalvm.js:js-language",
        "jakarta.annotation:jakarta.annotation-api",
    )
val runtimeSourceMaterials =
    configurations.runtimeClasspath.map { configuration ->
        configuration.incoming
            .artifactView {
                withVariantReselection()
                componentFilter { component ->
                    component is ModuleComponentIdentifier && "${component.group}:${component.module}" in requiredSourceModules
                }
                attributes {
                    attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
                    attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.DOCUMENTATION))
                    attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
                    attribute(DocsType.DOCS_TYPE_ATTRIBUTE, objects.named(DocsType.SOURCES))
                }
            }.files
    }

// Preserve the exact AppImage runtime source inputs used by the pinned binary.
// This is partial evidence: the upstream Alpine image did not pin all APK revisions.
val appImageRuntimeSourceArchives =
    listOf(
        Triple(
            "type2-runtime-dd6cebed.tar.gz",
            "https://codeload.github.com/AppImage/type2-runtime/tar.gz/dd6cebedcbddde9c82f89b011e8e1d40b6e43868",
            "f5fec23be76e50e2445ed2d018bac49b367490fc483c62c4637e99ec705d27ba",
        ),
        Triple(
            "fuse-3.15.0.tar.xz",
            "https://github.com/libfuse/libfuse/releases/download/fuse-3.15.0/fuse-3.15.0.tar.xz",
            "70589cfd5e1cff7ccd6ac91c86c01be340b227285c5e200baa284e401eea2ca0",
        ),
        Triple(
            "squashfuse-0.5.2.tar.gz",
            "https://github.com/vasi/squashfuse/archive/0.5.2.tar.gz",
            "db0238c5981dabbd80ee09ae15387f390091668ca060a7bc38047912491443d3",
        ),
        Triple(
            "musl-1.2.5.tar.gz",
            "https://sources.buildroot.net/musl/musl-1.2.5.tar.gz",
            "a9a118bbe84d8764da0ea0d28b3ab3fae8477fc7e4085d90102b8596fc7c75e4",
        ),
        Triple(
            "alpine-musl-package.tar.gz",
            "https://github.com/alpinelinux/aports/archive/5245849e14d213abe18d589b4b80d65793327940.tar.gz",
            "e63fe34178270d2d8cc74f1bab303ec1868150606e66f6da2c16221e6ec86034",
        ),
        Triple(
            "mimalloc-2.1.7.tar.gz",
            "https://github.com/microsoft/mimalloc/archive/refs/tags/v2.1.7.tar.gz",
            "0eed39319f139afde8515010ff59baf24de9e47ea316a315398e8027d198202d",
        ),
        Triple(
            "alpine-mimalloc-package.tar.gz",
            "https://github.com/alpinelinux/aports/archive/5a1a5dc3216a69e3cd66a57ee07cb5ef01b8be39.tar.gz",
            "6f4f50fca873868e754053c828d8336a531dbca365c678dc75db8111873d87e1",
        ),
        Triple(
            "zstd-1.5.6.tar.gz",
            "https://github.com/facebook/zstd/archive/v1.5.6.tar.gz",
            "30f35f71c1203369dc979ecde0400ffea93c27391bfd2ac5a9715d2173d92ff7",
        ),
        Triple(
            "alpine-zstd-package.tar.gz",
            "https://github.com/alpinelinux/aports/archive/5c2ddf18f193dafdd25ae7391d96c7e30766eecd.tar.gz",
            "cdc49cb68d5358eefcc83955bf285ce50fbcf6b223b271ef71e1008402c201f0",
        ),
        Triple(
            "zlib-1.4.tar.gz",
            "https://github.com/madler/zlib/releases/download/v1.4/zlib-1.4.tar.gz",
            "02dd159783677a749c04adbdd02b55b8a2bcc7e054f51b76b549199a916ad584",
        ),
        Triple(
            "alpine-zlib-package.tar.gz",
            "https://github.com/alpinelinux/aports/archive/d3332621d44c2c4cf52e52217b16674db190212c.tar.gz",
            "050415c464375727d855a14abb0cdf2d549bda3b32ddc3c0017256e552b3ec09",
        ),
    )
val appImageRuntimeSourceDirectory =
    layout.buildDirectory.dir("reports/dependency-license/appimage-runtime-sources")
val appImageRuntimeSourceFiles =
    appImageRuntimeSourceArchives.map { (name, _, _) -> appImageRuntimeSourceDirectory.get().file(name).asFile }
val liberationFontSourceArchive =
    Triple(
        "liberation-fonts-2.1.5.tar.gz",
        "https://github.com/liberationfonts/liberation-fonts/files/7261483/liberation-fonts-2.1.5.tar.gz",
        "fb22c2109dcbb25202aeb6202c0a58fd2e536dbf7c72879c4bbfa2b8a9a75d60",
    )
val liberationFontSourceArchiveFile =
    layout.buildDirectory.file("reports/dependency-license/liberation-font-source/${liberationFontSourceArchive.first}")
val validateRuntimeSourceMaterials =
    tasks.register("validateRuntimeSourceMaterials") {
        group = "verification"
        description = "Fails before downloads when a selected runtime source artifact is unavailable."
        doLast {
            check(runtimeSourceMaterials.get().files.size == requiredSourceModules.size) {
                "Missing required selected-library source artifacts; source evidence is incomplete."
            }
        }
    }
val zuluSourcePackage =
    Triple(
        "zulu27-ca-src_27.0.1.0.3-5_amd64.deb",
        "https://repos.azul.com/zulu/deb/pool/main/z/zulu/27/zulu27-ca-src_27.0.1.0.3-5_amd64.deb",
        "c803bd7fa69e94c8f1a7370e00dd98212480d8648d6e27eed06c27b97bd4b6b4",
    )
val zuluSourcePackageFile =
    layout.buildDirectory.file("reports/dependency-license/zulu-source-package/${zuluSourcePackage.first}")
val prepareZuluSourcePackage =
    tasks.register("prepareZuluSourcePackage") {
        group = "distribution"
        description = "Collects the checksum-pinned supplemental Zulu Java source package."
        inputs.property("sourcePackage", zuluSourcePackage)
        outputs.file(zuluSourcePackageFile)
        doLast {
            downloadVerifiedFile(
                zuluSourcePackage.second,
                zuluSourcePackageFile.get().asFile,
                zuluSourcePackage.third,
            )
        }
    }
val librarySourceMaterialsDirectory =
    layout.buildDirectory.dir("reports/dependency-license/library-source-materials")
val releaseSourceMaterialsDirectory =
    layout.buildDirectory.dir("reports/dependency-license/release-source-materials")
val prepareLiberationFontSourceMaterial =
    tasks.register("prepareLiberationFontSourceMaterial") {
        group = "distribution"
        description = "Collects the checksum-pinned source archive for the embedded Liberation font."
        dependsOn(validateRuntimeSourceMaterials)
        inputs.property("sourceArchive", liberationFontSourceArchive)
        outputs.file(liberationFontSourceArchiveFile)
        doLast {
            downloadVerifiedFile(
                liberationFontSourceArchive.second,
                liberationFontSourceArchiveFile.get().asFile,
                liberationFontSourceArchive.third,
            )
        }
    }
val prepareAppImageRuntimeSourceMaterials =
    tasks.register("prepareAppImageRuntimeSourceMaterials") {
        group = "distribution"
        description = "Collects checksum-pinned, partial AppImage runtime source evidence."
        dependsOn(validateRuntimeSourceMaterials)
        inputs.property("sourceArchives", appImageRuntimeSourceArchives)
        outputs.files(appImageRuntimeSourceFiles)
        doLast {
            appImageRuntimeSourceArchives.zip(appImageRuntimeSourceFiles).forEach { (archive, target) ->
                downloadVerifiedFile(archive.second, target, archive.third)
            }
        }
    }

registerReleaseSourceMaterials(
    runtimeSourceMaterials = runtimeSourceMaterials,
    appImageRuntimeSourceFiles = appImageRuntimeSourceFiles,
    liberationFontSourceArchiveFile = liberationFontSourceArchiveFile,
    zuluSourcePackageFile = zuluSourcePackageFile,
    librarySourceMaterialsDirectory = librarySourceMaterialsDirectory,
    releaseSourceMaterialsDirectory = releaseSourceMaterialsDirectory,
    prepareAppImageRuntimeSourceMaterials = prepareAppImageRuntimeSourceMaterials,
    prepareLiberationFontSourceMaterial = prepareLiberationFontSourceMaterial,
    prepareZuluSourcePackage = prepareZuluSourcePackage,
)

val generateDesktopDispatcherProbeClasspath =
    tasks.register<WriteProperties>("generateDesktopDispatcherProbeClasspath") {
        destinationFile.set(layout.buildDirectory.file("generated/dispatcher-probe/classpath.properties"))
        encoding = "UTF-8"
        property("classpath", Callable { desktopDispatcherProbeClasspath.asPath })
        dependsOn(desktopDispatcherProbeClasspath)
    }

tasks.withType<Test>().configureEach {
    dependsOn(generateDesktopDispatcherProbeClasspath)
    val probeClasspathFile = generateDesktopDispatcherProbeClasspath.flatMap { it.destinationFile }
    jvmArgumentProviders.add(
        org.gradle.process.CommandLineArgumentProvider {
            listOf("-Ddanny.desktop.dispatcherProbeClasspathFile=${probeClasspathFile.get().asFile.absolutePath}")
        },
    )
}

dependencies {
    components {
        // Keep Reactor Netty's optional macOS resolver out of the distribution; outbound HTTP uses the JDK connector.
        listOf(
            "io.projectreactor.netty:reactor-netty-core",
            "io.projectreactor.netty:reactor-netty-http",
        ).forEach { reactorNettyModule ->
            withModule(reactorNettyModule) {
                allVariants {
                    withDependencies {
                        removeIf { dependency ->
                            dependency.group == "io.netty" && dependency.name == "netty-resolver-dns-native-macos"
                        }
                    }
                }
            }
        }
    }
}

val generatedBranding = rootProject.tasks.named<GenerateBranding>("generateBranding")
val generatedBrandingDirectory = generatedBranding.flatMap { task -> task.outputDirectory }
// Compose queries icon paths while configuring run; createDistributable separately requires the generated content.
val generatedIconDirectory = generatedBranding.get().outputDirectory.locationOnly
val generatedUiIcon = generatedIconDirectory.map { dir -> dir.file("ui/icons/danny.png") }
val generatedWindowsIcon = generatedIconDirectory.map { dir -> dir.file("packaging/danny.ico") }
val generatedMacOsIcon = generatedIconDirectory.map { dir -> dir.file("packaging/danny.icns") }

// Compose processes resources from a registered custom directory as one resource set.
// Include the existing splash/onboarding images alongside the build-generated icon,
// otherwise the image loader cannot find the original files at runtime.
val bundledComposeResources = layout.buildDirectory.dir("generated/bundled-compose-resources")
val prepareBundledComposeResources =
    tasks.register<Sync>("prepareBundledComposeResources") {
        group = "build"
        description = "Bundles the existing Compose images together with the generated application icon."
        dependsOn(generatedBranding)
        from(layout.projectDirectory.dir("src/main/composeResources"))
        from(generatedBrandingDirectory.map { dir -> dir.dir("compose") })
        into(bundledComposeResources)
        doFirst {
            val pngSignature = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
            listOf("startup_background_light.png", "startup_background_dark.png").forEach { name ->
                val file = layout.projectDirectory.file("src/main/composeResources/files/$name").asFile
                check(file.isFile && file.inputStream().use { it.readNBytes(8) }.contentEquals(pngSignature)) {
                    "Invalid $name: the splash backgrounds must be PNG files (run git lfs pull if necessary)."
                }
            }
        }
    }

compose.resources {
    customDirectory(
        sourceSetName = "main",
        directoryProvider = prepareBundledComposeResources.map { bundledComposeResources.get() },
    )
}

// JDK-8380634 fixes zero-major macOS app versions in jpackage 27; do not rewrite the release version.
// Kotlin's stable compiler still targets JVM 24, but compilation, tests and native runtime share JDK 27.
val desktopJavaVersion =
    libs.versions.java.toolchain
        .get()
        .toInt()
val desktopJavaHome =
    javaToolchains
        .launcherFor {
            languageVersion.set(JavaLanguageVersion.of(desktopJavaVersion))
            vendor.set(JvmVendorSpec.AZUL)
        }.get()
        .metadata.installationPath.asFile

val prepareRuntimeLegalMaterials =
    tasks.register<PrepareRuntimeLegalMaterials>("prepareRuntimeLegalMaterials") {
        group = "distribution"
        description = "Retains source-JDK legal files and exact public build provenance in native packages."
        jdkHome.set(desktopJavaHome)
        projectLicense.set(rootProject.layout.projectDirectory.file("LICENSE"))
        outputDirectory.set(layout.buildDirectory.dir("generated/runtime-legal-resources"))
    }

// Resolve the exact worker runtime, with stable installed names independent of dependency versions.
val pdfAttachmentSidecars =
    configurations.create("pdfAttachmentSidecars") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
dependencies {
    add(pdfAttachmentSidecars.name, project(path = ":application", configuration = "pdfAttachmentWorkerElements"))
}

val pdfAttachmentArtifacts =
    pdfAttachmentSidecars.incoming.artifacts.resolvedArtifacts.map { artifacts ->
        val declared =
            artifacts.map { artifact ->
                when (val component = artifact.id.componentIdentifier) {
                    is ModuleComponentIdentifier ->
                        "${component.module}.jar" to
                            DistributionSidecarJar("${component.group}:${component.module}:${component.version}", artifact.file)
                    is ProjectComponentIdentifier -> {
                        check(component.projectPath == ":application" && artifact.file.name == "danny-pdf-attachment-worker.jar")
                        artifact.file.name to DistributionSidecarJar("project ':application:pdfAttachmentWorkerJar'", artifact.file)
                    }
                    else -> error("Unrecognized PDF attachment artifact: ${artifact.id}")
                }
            }
        val expectedAliases =
            setOf(
                "annotations.jar",
                "commons-logging.jar",
                "danny-pdf-attachment-worker.jar",
                "fontbox.jar",
                "kotlin-stdlib.jar",
                "pdfbox-io.jar",
                "pdfbox.jar",
            )
        check(declared.size == expectedAliases.size && declared.map { it.first }.toSet() == expectedAliases) {
            "Unexpected PDF attachment runtime; review the installed manifest and inventory."
        }
        declared.toMap()
    }

val prepareDistributionLegalResources = registerDistributionLegalResources(prepareRuntimeLegalMaterials)
prepareDistributionLegalResources.configure {
    if (pdfiumOs.get() in setOf("linux", "mac", "win")) {
        from(preparePdfRendererBundle) { into("${pdfiumOs.get()}/pdf-renderer") }
    }
    if (pdfiumOs.get() == "linux") {
        from(pdfAttachmentSidecars) {
            into("linux/pdf-attachments")
            rename { sourceName ->
                val declarations = pdfAttachmentArtifacts.get()
                declarations.entries.single { (_, artifact) -> artifact.source.name == sourceName }.key
            }
        }
    }
}

compose.desktop {
    application {
        dependsOn("prepareDistributionLegalResources")
        javaHome = desktopJavaHome.absolutePath
        mainClass = "de.heckenmann.danny.desktop.DesktopMain"
        jvmArgs +=
            listOfNotNull(
                "-Djava.awt.headless=false",
                "--enable-native-access=ALL-UNNAMED",
                when {
                    System.getProperty("os.name").contains("win", ignoreCase = true) -> "-Ddanny.package.type=windows-msi"
                    System.getProperty("os.name").contains("mac", ignoreCase = true) -> "-Ddanny.package.type=macos-dmg"
                    else -> null
                },
            )
        nativeDistributions {
            appResourcesRootDir.set(layout.dir(prepareDistributionLegalResources.map { it.destinationDir }))
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm)
            modules(
                "java.compiler",
                "java.instrument",
                "java.net.http",
                "java.prefs",
                "java.rmi",
                "java.scripting",
                "java.security.jgss",
                "java.sql",
                "java.sql.rowset",
                "jdk.crypto.ec",
                "jdk.jfr",
                "jdk.jartool",
                "jdk.management",
                "jdk.net",
                "jdk.security.auth",
                "jdk.unsupported",
            )
            packageName = nativeAppName
            packageVersion =
                project.version
                    .toString()
                    .substringBefore('-')
                    .substringBefore('+')
            macOS {
                bundleID = "de.heckenmann.danny"
                iconFile.set(generatedMacOsIcon)
                dockName = APP_NAME
            }
            windows {
                iconFile.set(generatedWindowsIcon)
                upgradeUuid = "ECA41903-84D6-4670-9E60-6C152F28C8A1"
            }
            linux {
                iconFile.set(generatedUiIcon)
                packageName = "danny"
            }
        }
    }
}

val installPackagedKeytool =
    tasks.register("installPackagedKeytool") {
        group = "distribution"
        description = "Adds the JDK keytool launcher to the trimmed application runtime."
        dependsOn("createRuntimeImage")
        doLast {
            val runtimeHome =
                layout.buildDirectory
                    .dir("compose/tmp/main/runtime")
                    .get()
                    .asFile
            val osName = System.getProperty("os.name")
            val isWindows = osName.startsWith("Windows", ignoreCase = true)
            val launcherName = if (isWindows) "keytool.exe" else "keytool"
            if (pdfiumOs.get() in setOf("linux", "win")) {
                val javaName = if (isWindows) "java.exe" else "java"
                val java = runtimeHome.resolve("bin/$javaName")
                java.parentFile.mkdirs()
                Files.copy(desktopJavaHome.resolve("bin/$javaName").toPath(), java.toPath(), REPLACE_EXISTING)
                check(java.setExecutable(true, false) || java.canExecute()) { "Could not make packaged PDF worker launcher executable." }
                val result =
                    ProcessBuilder(java.absolutePath, "-version")
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start()
                        .waitFor()
                check(result == 0) { "The packaged PDF worker launcher failed with exit code $result." }
            }
            val source = desktopJavaHome.resolve("bin/$launcherName")
            check(source.isFile) { "The configured JDK does not provide $launcherName: $source" }
            val target = runtimeHome.resolve("bin/$launcherName")
            target.parentFile.mkdirs()
            Files.copy(source.toPath(), target.toPath(), REPLACE_EXISTING)
            check(target.setExecutable(true, false) || target.canExecute()) { "Could not make packaged keytool executable: $target" }
            val result =
                ProcessBuilder(target.absolutePath, "-help")
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
                    .waitFor()
            check(result == 0) { "The packaged keytool launcher failed with exit code $result." }
        }
    }

tasks.matching { it.name == "createDistributableImpl" }.configureEach {
    // jpackage must see the launcher before it copies the trimmed runtime into the application image.
    dependsOn(installPackagedKeytool)
}

tasks.matching { it.name == "createDistributable" }.configureEach {
    dependsOn(generatedBranding)
    // A task dependency alone does not invalidate a previously signed app image.
    inputs.dir(prepareDistributionLegalResources.map { it.destinationDir }).withPropertyName("distributionLegalMaterials")
}

val linuxApplicationImage =
    layout.buildDirectory.dir("compose/binaries/main/app/$nativeAppName")
val nativeApplicationImage = layout.buildDirectory.dir("compose/binaries/main/app")
val stageWindowsPdfRendererInApplicationImage =
    tasks.register<Sync>("stageWindowsPdfRendererInApplicationImage") {
        dependsOn("createDistributable")
        from(prepareDistributionLegalResources) {
            include("win/pdf-renderer/**")
        }
        into(layout.buildDirectory.dir("compose/binaries/main/app/$nativeAppName/app/resources"))
    }
tasks.matching { it.name == "packageMsi" }.configureEach {
    dependsOn(stageWindowsPdfRendererInApplicationImage)
}
// Exercise the installed native image, not the developer JDK or build-tree worker.
tasks.test {
    if (providers.environmentVariable("DANNY_TEST_PDF_RENDERER_SANDBOX").orNull == "true") {
        check(pdfiumOs.get() in setOf("linux", "mac", "win")) {
            "The packaged PDF sandbox smoke requires Linux, macOS, or Windows."
        }
        testLogging {
            showStandardStreams = true
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
        dependsOn(if (pdfiumOs.get() == "win") stageWindowsPdfRendererInApplicationImage else "createDistributable")
        inputs.dir(nativeApplicationImage).withPropertyName("pdfSandboxApplicationImage")
        systemProperty("danny.test.pdfApplicationImage", nativeApplicationImage.get().asFile.absolutePath)
    }
}

val linuxJpackageResources = layout.buildDirectory.dir("generated/linux-packaging").get()
val prepareLinuxPackagingResources =
    tasks.register<Sync>("prepareLinuxPackagingResources") {
        inputs.property("displayName", APP_NAME)
        inputs.property("nativeAppName", nativeAppName)
        from(layout.projectDirectory.dir("packaging/linux"))
        into(linuxJpackageResources)
        filesMatching(listOf("*.desktop", "*.desktop.template", "AppRun")) {
            filter { line -> line.replace("@DISPLAY_NAME@", APP_NAME).replace("@NATIVE_NAME@", nativeAppName) }
        }
    }
val linuxPackageOutput =
    layout.buildDirectory.dir("compose/binaries/main/packages")
val developmentLinuxDesktopEntry =
    layout.buildDirectory.file("compose/desktop-integration/danny-development.desktop")

val runNativeApplication =
    tasks.register<Exec>("runNativeApplication") {
        group = "application"
        description = "Runs the current operating system's native $APP_NAME application bundle."
        dependsOn("createDistributable")
        workingDir(rootProject.projectDir)
        // Development runs intentionally opt into repository-local data. Packaged
        // applications do not inherit this Gradle task environment and use the
        // server-side platform data resolver instead.
        environment(
            "DANNY_DB_PATH",
            System.getProperty("danny.db.path")
                ?: rootProject
                    .file("data/danny.db")
                    .absolutePath,
        )
        doFirst {
            val distributionDirectory =
                layout.buildDirectory
                    .dir("compose/binaries/main/app")
                    .get()
                    .asFile
            val appName = nativeAppName
            when {
                System.getProperty("os.name").equals("Mac OS X", ignoreCase = true) ->
                    commandLine(
                        "open",
                        "-W",
                        "--env",
                        "JAVA_TOOL_OPTIONS=-Duser.dir=${rootProject.projectDir.absolutePath}",
                        distributionDirectory.resolve("$appName.app"),
                    )
                System.getProperty("os.name").startsWith("Windows", ignoreCase = true) ->
                    commandLine(distributionDirectory.resolve("$appName/$appName.exe"))
                else -> commandLine(distributionDirectory.resolve("$appName/bin/$appName"))
            }
        }
    }

val packageLinuxDeb =
    tasks.register<Exec>("packageLinuxDeb") {
        group = "distribution"
        description = "Packages the native $APP_NAME application image as a Linux DEB with desktop integration."
        dependsOn("createDistributable")
        dependsOn(prepareLinuxPackagingResources)
        inputs.dir(linuxJpackageResources)
        outputs.dir(linuxPackageOutput)
        onlyIf { System.getProperty("os.name", "").contains("linux", ignoreCase = true) }
        doFirst {
            commandLine(
                desktopJavaHome.resolve("bin/jpackage"),
                "--type",
                "deb",
                "--app-image",
                linuxApplicationImage.get().asFile,
                "--dest",
                linuxPackageOutput.get().asFile,
                "--resource-dir",
                linuxJpackageResources.asFile,
                "--linux-package-name",
                "danny",
                "--linux-shortcut",
            )
        }
    }

val packageLinuxRpm =
    tasks.register<Exec>("packageLinuxRpm") {
        group = "distribution"
        description = "Packages the native $APP_NAME application image as a Linux RPM with desktop integration."
        dependsOn("createDistributable")
        dependsOn(prepareLinuxPackagingResources)
        inputs.dir(linuxJpackageResources)
        outputs.dir(linuxPackageOutput)
        onlyIf { System.getProperty("os.name", "").contains("linux", ignoreCase = true) }
        doFirst {
            commandLine(
                desktopJavaHome.resolve("bin/jpackage"),
                "--type",
                "rpm",
                "--app-image",
                linuxApplicationImage.get().asFile,
                "--dest",
                linuxPackageOutput.get().asFile,
                "--resource-dir",
                linuxJpackageResources.asFile,
                "--linux-package-name",
                "danny",
                "--linux-shortcut",
            )
        }
    }

// Compose 1.12 publishes metadata-only compatibility bridges under the legacy
// org.jetbrains.compose.runtime coordinates alongside AndroidX implementation
// JARs with identical file names. Spring Boot packages dependencies by file
// name, so retain the implementation artifacts and omit only the bridges.
val desktopRuntimeClasspath =
    configurations.runtimeClasspath
        .get()
        .incoming
        .artifactView {
            componentFilter { component ->
                component !is ModuleComponentIdentifier || component.group != "org.jetbrains.compose.runtime"
            }
        }.files

val desktopMainOutput =
    extensions
        .getByType<SourceSetContainer>()
        .getByName("main")
        .output

val desktopBootJar =
    tasks.named<BootJar>("bootJar") {
        manifest.attributes["Enable-Native-Access"] = "ALL-UNNAMED"
        setClasspath(files(desktopMainOutput, desktopRuntimeClasspath))
        from(rootProject.file("LICENSE")) { into("META-INF/danny/legal/danny") }
        from(rootProject.file("docs/licensing/third-party")) { into("META-INF/danny/legal/third-party") }
    }

registerDistributionArtifactInventory(desktopJavaHome, desktopJavaVersion) {
    val root =
        if (pdfiumOs.get() == "win") {
            "$nativeAppName/app/resources/win/pdf-renderer"
        } else {
            "$nativeAppName/lib/app/resources/pdf-renderer"
        }
    val stdlib =
        pdfRendererKotlinRuntime.incoming.artifacts.artifacts
            .single()
    val module = stdlib.id.componentIdentifier as ModuleComponentIdentifier
    val worker = pdfRendererWorkerJar.flatMap { it.archiveFile }.get().asFile
    val renderer =
        mapOf(
            "$root/danny-pdf-renderer.jar" to DistributionSidecarJar("project ':desktop:pdfRendererWorkerJar'", worker),
            "$root/kotlin-stdlib.jar" to DistributionSidecarJar("${module.group}:${module.module}:${module.version}", stdlib.file),
        )
    renderer +
        if (pdfiumOs.get() == "linux") {
            pdfAttachmentArtifacts.get().mapKeys { (alias, _) -> "$nativeAppName/lib/app/resources/pdf-attachments/$alias" }
        } else {
            emptyMap()
        }
}

val stageReleaseJar =
    tasks.register<Copy>("stageReleaseJar") {
        group = "distribution"
        description = "Stages the executable $APP_NAME JAR for a GitHub release."
        dependsOn(desktopBootJar)
        from(desktopBootJar.flatMap { bootJar -> bootJar.archiveFile })
        into(linuxPackageOutput)
        rename { "$APP_NAME-${project.version}.jar" }
    }

extensions.getByType<DesktopAppImagePackaging>().register(
    appName = APP_NAME,
    nativeAppName = nativeAppName,
    linuxApplicationImage = linuxApplicationImage,
    linuxPackageOutput = linuxPackageOutput,
    linuxJpackageResources = linuxJpackageResources,
    prepareLinuxPackagingResources = prepareLinuxPackagingResources,
    generatedBranding = generatedBranding,
    generatedUiIcon = generatedUiIcon,
    appImageRuntimeSourceDirectory = appImageRuntimeSourceDirectory,
    prepareAppImageRuntimeSourceMaterials = prepareAppImageRuntimeSourceMaterials,
    downloadVerifiedFile = ::downloadVerifiedFile,
)

private fun downloadVerifiedFile(
    url: String,
    target: File,
    expectedSha256: String,
) {
    target.parentFile.mkdirs()
    if (target.isFile && auditHash(target, "SHA-256") == expectedSha256) return

    val temporaryFile = Files.createTempFile(target.parentFile.toPath(), target.name, ".download")
    try {
        repeat(sourceDownloadAttempts) { attempt ->
            try {
                val connection = URI(url).toURL().openConnection()
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.getInputStream().use { source ->
                    Files.newOutputStream(temporaryFile).use(source::copyTo)
                }
            } catch (failure: IOException) {
                val retryable =
                    failure is SocketTimeoutException || failure is SocketException || failure is UnknownHostException
                if (!retryable || attempt == sourceDownloadAttempts - 1) {
                    throw IOException(
                        "Could not download ${target.name} from $url (attempt ${attempt + 1}/$sourceDownloadAttempts).",
                        failure,
                    )
                }
                System.err.println("Retrying download of ${target.name} from $url after ${failure.javaClass.simpleName}.")
                Thread.sleep(1_000L * (attempt + 1))
                return@repeat
            }
            val actualSha256 = auditHash(temporaryFile.toFile(), "SHA-256")
            if (actualSha256 == expectedSha256) {
                Files.move(temporaryFile, target.toPath(), REPLACE_EXISTING)
                return
            }
            check(attempt < sourceDownloadAttempts - 1) {
                "Downloaded file checksum mismatch after $sourceDownloadAttempts attempts for $url: " +
                    "expected $expectedSha256 but received $actualSha256."
            }
        }
    } finally {
        Files.deleteIfExists(temporaryFile)
    }
}

private val sourceDownloadAttempts = 3

private fun quoteDesktopExecArgument(value: String): String =
    "\"" +
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("`", "\\`")
            .replace('$'.toString(), "\\" + '$') +
        "\""

val prepareDevelopmentLinuxDesktopEntry =
    tasks.register("prepareDevelopmentLinuxDesktopEntry") {
        group = "application"
        description = "Prepares the temporary Linux desktop entry used while running $APP_NAME from Gradle."
        dependsOn(generatedBranding)
        inputs.file(generatedUiIcon)
        dependsOn(prepareLinuxPackagingResources)
        val template = linuxJpackageResources.file("de.heckenmann.$APP_NAME.development.desktop.template")
        inputs.file(template)
        outputs.file(developmentLinuxDesktopEntry)
        doLast {
            val launcher =
                linuxApplicationImage
                    .get()
                    .asFile
                    .resolve("bin/$nativeAppName")
                    .absolutePath
            val icon = generatedUiIcon.get().asFile.absolutePath
            val desktopEntry = developmentLinuxDesktopEntry.get().asFile
            desktopEntry.parentFile.mkdirs()
            desktopEntry.writeText(
                template.asFile
                    .readText()
                    .replace("@EXECUTABLE@", quoteDesktopExecArgument(launcher))
                    .replace("@ICON@", icon),
            )
        }
    }

val installDevelopmentLinuxDesktopEntry =
    tasks.register<Exec>("installDevelopmentLinuxDesktopEntry") {
        group = "application"
        description = "Registers the temporary $APP_NAME desktop entry so Linux taskbars can identify the native window."
        dependsOn(prepareDevelopmentLinuxDesktopEntry)
        inputs.file(developmentLinuxDesktopEntry)
        outputs.upToDateWhen { false }
        onlyIf { System.getProperty("os.name", "").contains("linux", ignoreCase = true) }
        commandLine("xdg-desktop-menu", "install", "--mode", "user", developmentLinuxDesktopEntry.get().asFile)
    }

val uninstallDevelopmentLinuxDesktopEntry =
    tasks.register<Exec>("uninstallDevelopmentLinuxDesktopEntry") {
        group = "application"
        description = "Removes the temporary $APP_NAME desktop entry after a Gradle development run."
        dependsOn(prepareDevelopmentLinuxDesktopEntry)
        inputs.file(developmentLinuxDesktopEntry)
        outputs.upToDateWhen { false }
        onlyIf { System.getProperty("os.name", "").contains("linux", ignoreCase = true) }
        commandLine("xdg-desktop-menu", "uninstall", "--mode", "user", developmentLinuxDesktopEntry.get().asFile.name)
    }

runNativeApplication.configure {
    dependsOn(installDevelopmentLinuxDesktopEntry)
    finalizedBy(uninstallDevelopmentLinuxDesktopEntry)
}

val verifyNativeDistributionIcons =
    registerNativeDistributionIconVerification(generatedBranding, generatedMacOsIcon, generatedWindowsIcon, generatedUiIcon)

val verifyNativeDistributionLauncher =
    registerNativeLauncherVerification(
        displayName = APP_NAME,
        nativeAppName = nativeAppName,
        desktopJavaVersion = desktopJavaVersion,
        desktopJavaHome = desktopJavaHome,
        verifyPackagedRuntimeLegalMaterials = ::verifyPackagedRuntimeLegalMaterials,
        verifyNativeProjectLegalMaterials = ::verifyNativeProjectLegalMaterials,
    )

tasks.matching { it.name in setOf("packageDmg", "packageMsi", "packageLinuxDeb", "packageLinuxRpm", "packageAppImage") }.configureEach {
    dependsOn(verifyNativeDistributionLauncher)
}

val verifyLinuxDesktopEntry =
    registerLinuxDesktopEntryVerification(APP_NAME, nativeAppName, linuxJpackageResources, prepareLinuxPackagingResources)

springBoot {
    mainClass.set("de.heckenmann.danny.desktop.DesktopMain")
}

val verifyExecutableJar =
    tasks.register("verifyExecutableJar") {
        group = "verification"
        description = "Verifies that the distributable desktop boot JAR has an executable manifest."
        dependsOn(tasks.named("bootJar"))
        doLast {
            val executableJar =
                tasks
                    .named<BootJar>("bootJar")
                    .get()
                    .archiveFile
                    .get()
                    .asFile
            check(executableJar.isFile) { "Executable desktop JAR was not created: $executableJar" }
            JarFile(executableJar).use { archive ->
                verifyJarProjectLegalMaterials(archive, rootProject.projectDir)
                val attributes = archive.manifest.mainAttributes
                check(attributes.getValue("Main-Class") == "org.springframework.boot.loader.launch.JarLauncher") {
                    "Desktop boot JAR must use Spring Boot's JarLauncher as Main-Class"
                }
                check(attributes.getValue("Start-Class") == "de.heckenmann.danny.desktop.DesktopMain") {
                    "Desktop boot JAR must declare DesktopMain as Start-Class"
                }
                check(attributes.getValue("Enable-Native-Access") == "ALL-UNNAMED") {
                    "Desktop boot JAR must authorize the Skia native renderer"
                }
                check(archive.getJarEntry("BOOT-INF/classes/de/heckenmann/danny/desktop/DesktopMain.class") != null) {
                    "Desktop boot JAR must contain its configured start class"
                }
            }
        }
    }

val verifyMacOsNativeDnsResolverAbsent =
    tasks.register("verifyMacOsNativeDnsResolverAbsent") {
        group = "verification"
        description = "Verifies the desktop boot JAR does not bundle the optional macOS Netty DNS resolver."
        dependsOn(tasks.named("bootJar"))
        doLast {
            val executableJar =
                tasks
                    .named<BootJar>("bootJar")
                    .get()
                    .archiveFile
                    .get()
                    .asFile
            JarFile(executableJar).use { archive ->
                val resolverLibraries =
                    archive
                        .entries()
                        .asSequence()
                        .map { entry -> entry.name }
                        .filter { entry -> entry.startsWith("BOOT-INF/lib/netty-resolver-dns-native-macos-") }
                        .toList()
                check(resolverLibraries.isEmpty()) {
                    "Desktop boot JAR must not bundle the optional native Netty DNS resolver: $resolverLibraries"
                }
            }
        }
    }

tasks.named("check") {
    dependsOn(verifyNativeDistributionIcons)
    dependsOn(verifyLinuxDesktopEntry)
}

kotlin {
    jvmToolchain(desktopJavaVersion)
    compilerOptions {
        jvmTarget.set(
            org.jetbrains.kotlin.gradle.dsl.JvmTarget
                .fromTarget(
                    libs.versions.java.bytecode
                        .get(),
                ),
        )
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Werror", "-Xjdk-release=${libs.versions.java.bytecode.get()}")
    }
}

ktlint {
    version.set(
        libs
            .versions
            .ktlint
            .core
            .get(),
    )
    android.set(false)
}

tasks.named<BaseKtLintCheckTask>("runKtlintCheckOverMainSourceSet") {
    setSource(fileTree("src/main/kotlin"))
}

tasks.named<BaseKtLintCheckTask>("runKtlintFormatOverMainSourceSet") {
    setSource(fileTree("src/main/kotlin"))
}
