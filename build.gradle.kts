import com.github.jk1.license.importer.XmlReportImporter
import com.github.jk1.license.render.CsvReportRenderer
import com.github.jk1.license.render.ExtendedJsonReportRenderer
import com.github.jk1.license.render.InventoryHtmlReportRenderer
import com.github.jk1.license.render.ReportRenderer
import de.heckenmann.danny.gradle.GenerateBranding
import de.heckenmann.danny.gradle.handwrittenKotlinFiles
import dev.detekt.gradle.Detekt
import dev.detekt.gradle.extensions.DetektExtension
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.tasks.testing.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

plugins {
    base
    id("danny.jvm-verification")
    id("danny.coverage-aggregation")
    id("danny.ktlint-verification")
    id("danny.test-conventions") apply false
    alias(libs.plugins.license.report)
    id("danny.detekt-conventions")
    id("danny.architecture")
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.spring) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Check the selected Kotlin source sets once from the root check lifecycle.
extensions.configure<DetektExtension> {
    toolVersion = libs.versions.detekt.get()
    source.setFrom(
        subprojects.map { module ->
            module.fileTree("src") {
                include("main/kotlin/**/*.kt", "test/kotlin/**/*.kt")
                exclude("**/generated/**")
            }
        },
    )
    config.setFrom(layout.projectDirectory.file("config/detekt/complexity.yml"))
    basePath.set(layout.projectDirectory.asFile)
    baseline = layout.projectDirectory.file("config/detekt/complexity-baseline.xml").asFile
}

dependencies {
    detektPlugins(project(":quality-rules"))
}

tasks.named<Detekt>("detekt") {
    reports {
        checkstyle.required.set(true)
        checkstyle.outputLocation.set(layout.buildDirectory.file("reports/detekt/complexity.xml"))
    }
}

val rootDetektTask = tasks.named<Detekt>("detekt")
project(":quality-rules") {
    tasks.withType<Test>().configureEach {
        val selectedSources = rootDetektTask.get().source.files
        val testSources = project.layout.projectDirectory.dir("src/test/kotlin").asFile
        systemProperty(
            "quality.rules.detekt.test.sources",
            selectedSources.filter { it.startsWith(testSources) }.map { it.relativeTo(testSources).invariantSeparatorsPath }.sorted().joinToString("\n"),
        )
    }
}

licenseReport {
    projects = (listOf(project) + subprojects).toTypedArray()
    buildScriptProjects = (listOf(project) + subprojects).toTypedArray()
    configurations = arrayOf("compileClasspath", "runtimeClasspath", "testRuntimeClasspath", "classpath", "settingsPluginClasspath")
    importers =
        arrayOf(
            XmlReportImporter(
                "Reviewed build-plugin license metadata",
                layout.projectDirectory.file("docs/licensing/build-plugin-license-overrides.xml").asFile,
            ),
        )
    renderers =
        arrayOf<ReportRenderer>(
            CsvReportRenderer(),
            InventoryHtmlReportRenderer(),
            ExtendedJsonReportRenderer("licenses-all.json", false),
        )
}
tasks.named("generateLicenseReport") {
    inputs.file(layout.projectDirectory.file("docs/licensing/build-plugin-license-overrides.xml"))
        .withPropertyName("reviewedBuildPluginLicenseOverrides")
}

val settingsPluginClasspath =
    configurations.create("settingsPluginClasspath") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }
val settingsPluginInventory = layout.buildDirectory.file("dependency-license/settings-plugins.csv").get().asFile
if (settingsPluginInventory.isFile) {
    settingsPluginInventory.readLines().drop(1).filter(String::isNotBlank).forEach { coordinate ->
        require(coordinate.split(':').size == 3) { "Invalid settings plugin coordinate in $settingsPluginInventory" }
        dependencies.add(settingsPluginClasspath.name, coordinate)
    }
}

val pluginClasspathReports =
    allprojects.map { target ->
        target.tasks.register("exportBuildPluginClasspath") {
            val report = target.layout.buildDirectory.file("reports/dependency-license/build-plugins.txt")
            doLast {
                val coordinates =
                    target.buildscript.configurations
                        .getByName("classpath")
                        .incoming.resolutionResult.allComponents
                        .mapNotNull { component ->
                            (component.id as? ModuleComponentIdentifier)?.let { id ->
                                "${id.group}:${id.module}:${id.version}"
                            }
                        }.distinct()
                        .sorted()
                report.get().asFile.apply {
                    parentFile.mkdirs()
                    writeText(coordinates.joinToString("\n", postfix = "\n"))
                }
            }
        }
    }

tasks.register("generateBuildPluginInventory") {
    group = "reporting"
    description = "Reports resolved project and settings build-plugin coordinates with license metadata."
    dependsOn(pluginClasspathReports)
    val report = layout.buildDirectory.file("reports/dependency-license/build-plugins.csv")
    val licenseReportFile = layout.buildDirectory.file("reports/dependency-license/licenses-all.json")
    val settingsInventory = layout.buildDirectory.file("dependency-license/settings-plugins.csv")
    val overridesFile = layout.projectDirectory.file("docs/licensing/build-plugin-license-overrides.xml")
    dependsOn("generateLicenseReport")
    inputs.files(licenseReportFile, settingsInventory, overridesFile)
    doLast {
        val projectsByCoordinate =
            allprojects
                .flatMap { target ->
                    target.layout.buildDirectory
                        .file("reports/dependency-license/build-plugins.txt")
                        .get()
                        .asFile
                        .readLines()
                        .filter(String::isNotBlank)
                        .map { coordinate -> coordinate to target.path }
                }.groupBy({ it.first }, { it.second })
                .mapValues { it.value.toMutableSet() }
                .toMutableMap()
        val settingsFile = settingsInventory.get().asFile
        require(settingsFile.isFile) { "Run with scripts/license-settings.init.gradle.kts to include settings plugins" }
        settingsFile.readLines().drop(1).filter(String::isNotBlank).forEach { coordinate ->
            projectsByCoordinate.getOrPut(coordinate) { mutableSetOf() } += "settings"
        }

        val metadataByCoordinate = mutableMapOf<String, Triple<String, String, String>>()
        val metadataSourceByCoordinate = mutableMapOf<String, String>()
        val licenseReport = groovy.json.JsonSlurper().parse(licenseReportFile.get().asFile) as Map<*, *>
        val dependencies = licenseReport["dependencies"] as? List<*> ?: error("License report has no dependencies array")
        dependencies.forEach { entry ->
            val dependency = entry as? Map<*, *> ?: error("Invalid dependency in license report")
            val licenses = dependency["moduleLicenses"] as? List<*> ?: emptyList<Any>()
            if (licenses.isNotEmpty()) {
                val coordinate = "${dependency["moduleName"]}:${dependency["moduleVersion"]}"
                val names = licenses.mapNotNull { (it as? Map<*, *>)?.get("moduleLicense")?.toString() }
                val urls = licenses.mapNotNull { (it as? Map<*, *>)?.get("moduleLicenseUrl")?.toString() }
                metadataByCoordinate[coordinate] =
                    Triple((dependency["moduleUrls"] as? List<*>)?.firstOrNull()?.toString().orEmpty(), names.joinToString(" OR "), urls.joinToString(" OR "))
                metadataSourceByCoordinate[coordinate] = "POM"
            }
        }
        val overrideDocument = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(overridesFile.asFile)
        val overrideRows = overrideDocument.getElementsByTagName("tr")
        for (rowIndex in 1 until overrideRows.length) {
            val cells = (overrideRows.item(rowIndex) as org.w3c.dom.Element).getElementsByTagName("td")
            if (cells.length != 3) continue
            val artifact = cells.item(0) as org.w3c.dom.Element
            val license = cells.item(2) as org.w3c.dom.Element
            val coordinate = "${artifact.textContent.trim()}:${cells.item(1).textContent.trim()}"
            val sourceUrl = (artifact.getElementsByTagName("a").item(0) as? org.w3c.dom.Element)?.getAttribute("href").orEmpty()
            val licenseName = license.textContent.trim()
            val licenseUrl = (license.getElementsByTagName("a").item(0) as? org.w3c.dom.Element)?.getAttribute("href").orEmpty()
            metadataByCoordinate[coordinate] = Triple(sourceUrl, licenseName, licenseUrl)
            metadataSourceByCoordinate[coordinate] = "reviewed override"
        }

        fun csv(value: String): String = "\"${value.replace("\"", "\"\"")}\""
        val rows =
            projectsByCoordinate.toSortedMap().map { (coordinate, projects) ->
                val (projectUrl, license, licenseUrl) = metadataByCoordinate[coordinate] ?: Triple("", "", "")
                coordinate + "," +
                    listOf(projects.sorted().joinToString(" "), projectUrl, license, licenseUrl, metadataSourceByCoordinate[coordinate].orEmpty())
                        .joinToString(",", transform = ::csv)
            }
        report.get().asFile.apply {
            parentFile.mkdirs()
            writeText((listOf("coordinate,projects,project_url,license,license_url,metadata_source") + rows).joinToString("\n", postfix = "\n"))
        }
    }
}

val dependencyScopeReports =
    allprojects.map { target ->
        target.tasks.register("exportDependencyScopes") {
            val report = target.layout.buildDirectory.file("reports/dependency-license/dependency-scopes.txt")
            doLast {
                val rows =
                    listOf("compileClasspath", "runtimeClasspath", "testRuntimeClasspath")
                        .flatMap { configurationName ->
                            val configuration = target.configurations.findByName(configurationName)
                            configuration
                                ?.incoming
                                ?.resolutionResult
                                ?.allComponents
                                .orEmpty()
                                .mapNotNull { component ->
                                    (component.id as? ModuleComponentIdentifier)?.let { id ->
                                        "${id.group}:${id.module}:${id.version},${target.path},$configurationName"
                                    }
                                }
                        }.distinct()
                        .sorted()
                report.get().asFile.apply {
                    parentFile.mkdirs()
                    writeText(rows.joinToString("\n", postfix = "\n"))
                }
            }
        }
    }

tasks.register("generateDependencyScopeInventory") {
    group = "reporting"
    description = "Lists resolved dependencies by project and classpath scope."
    dependsOn(dependencyScopeReports)
    val report = layout.buildDirectory.file("reports/dependency-license/dependency-scopes.csv")
    doLast {
        val rows =
            allprojects
                .flatMap { target ->
                    target.layout.buildDirectory
                        .file("reports/dependency-license/dependency-scopes.txt")
                        .get()
                        .asFile
                        .readLines()
                        .filter(String::isNotBlank)
                }.distinct()
                .sorted()
        report.get().asFile.apply {
            parentFile.mkdirs()
            writeText((listOf("coordinate,project,configuration") + rows).joinToString("\n", postfix = "\n"))
        }
    }
}

tasks.register("verifyBuildPluginLicenseMetadata") {
    group = "verification"
    description = "Requires license metadata for every resolved external build-plugin coordinate."
    dependsOn("generateLicenseReport", "generateBuildPluginInventory")
    val pluginInventory = layout.buildDirectory.file("reports/dependency-license/build-plugins.csv")
    val licenseReportFile = layout.buildDirectory.file("reports/dependency-license/licenses-all.json")
    val settingsInventory = layout.buildDirectory.file("dependency-license/settings-plugins.csv")
    val overridesFile = layout.projectDirectory.file("docs/licensing/build-plugin-license-overrides.xml")
    inputs.files(pluginInventory, licenseReportFile, settingsInventory, overridesFile)
    doLast {
        val settingsFile = settingsInventory.get().asFile
        require(settingsFile.isFile) { "Run with scripts/license-settings.init.gradle.kts to include settings plugins" }
        val pluginCoordinates =
            (listOf(pluginInventory.get().asFile, settingsFile))
                .flatMap { file ->
                    file.readLines().drop(1).map { it.substringBefore(',').trim() }.filter(String::isNotBlank)
                }.filterNot { it.startsWith(":") }
                .toSet()

        val report = groovy.json.JsonSlurper().parse(licenseReportFile.get().asFile) as Map<*, *>
        val licensedCoordinates = mutableSetOf<String>()
        val metadataByCoordinate = mutableMapOf<String, Pair<String, String>>()
        val dependencies = report["dependencies"] as? List<*> ?: error("License report has no dependencies array")
        dependencies.forEach { entry ->
            val dependency = entry as? Map<*, *> ?: error("Invalid dependency in license report")
            val licenses = dependency["moduleLicenses"] as? List<*>
            val coordinate = "${dependency["moduleName"]}:${dependency["moduleVersion"]}"
            if (!licenses.isNullOrEmpty()) {
                licensedCoordinates += coordinate
                val urls = dependency["moduleUrls"] as? List<*>
                val license = licenses.firstOrNull() as? Map<*, *>
                metadataByCoordinate[coordinate] =
                    (urls?.firstOrNull()?.toString().orEmpty()) to (license?.get("moduleLicenseUrl")?.toString().orEmpty())
            }
        }
        val importedModules = report["importedModules"] as? List<*> ?: emptyList<Any>()
        importedModules.forEach { module ->
            val entries = (module as? Map<*, *>)?.get("dependencies") as? List<*> ?: emptyList<Any>()
            entries.forEach { entry ->
                val dependency = entry as? Map<*, *> ?: error("Invalid imported dependency in license report")
                if (dependency["moduleLicense"]?.toString()?.isNotBlank() == true) {
                    val coordinate = "${dependency["moduleName"]}:${dependency["moduleVersion"]}"
                    licensedCoordinates += coordinate
                    metadataByCoordinate[coordinate] =
                        dependency["moduleUrl"].toString() to dependency["moduleLicenseUrl"].toString()
                }
            }
        }

        val overrideDocument = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(overridesFile.asFile)
        val overrideRows = overrideDocument.getElementsByTagName("tr")
        for (rowIndex in 1 until overrideRows.length) {
            val cells = (overrideRows.item(rowIndex) as org.w3c.dom.Element).getElementsByTagName("td")
            if (cells.length != 3) continue
            val artifact = cells.item(0) as org.w3c.dom.Element
            val license = cells.item(2) as org.w3c.dom.Element
            val coordinate = "${artifact.textContent.trim()}:${cells.item(1).textContent.trim()}"
            licensedCoordinates += coordinate
            metadataByCoordinate[coordinate] =
                (artifact.getElementsByTagName("a").item(0) as? org.w3c.dom.Element)?.getAttribute("href").orEmpty() to
                    (license.getElementsByTagName("a").item(0) as? org.w3c.dom.Element)?.getAttribute("href").orEmpty()
        }

        val missing = pluginCoordinates - licensedCoordinates
        check(missing.isEmpty()) { "Build-plugin coordinates lack reviewed license metadata: ${missing.sorted()}" }

        val missingLicenseUrls = pluginCoordinates.filter { coordinate ->
            metadataByCoordinate[coordinate]?.second.isNullOrBlank()
        }
        check(missingLicenseUrls.isEmpty()) {
            "Build-plugin coordinates lack POM or reviewed license URLs: ${missingLicenseUrls.sorted()}"
        }
    }
}

group = "de.heckenmann.danny"
version =
    libs.versions.danny
        .get()

tasks.register("printProjectVersion") {
    group = "help"
    description = "Prints the Danny version used by Gradle and release packages."
    doLast {
        println(project.version)
    }
}

repositories {
    mavenCentral()
    gradlePluginPortal()
}

val generateBranding =
    tasks.register<GenerateBranding>("generateBranding") {
        group = "build"
        description = "Renders PNG, ICO and ICNS icons from the Danny SVG artwork."
        sourceSvg.set(layout.projectDirectory.file("branding/danny.svg"))
        smallIconSvg.set(layout.projectDirectory.file("branding/danny-small.svg"))
        outputDirectory.set(layout.buildDirectory.dir("generated/danny-branding"))
    }

val verifyGeneratedBranding =
    tasks.register("verifyGeneratedBranding") {
        group = "verification"
        description = "Verifies that the generated icons have valid headers, dimensions and consistent content."
        dependsOn(generateBranding)
        val generated = generateBranding.flatMap { it.outputDirectory }
        inputs.dir(generated)
        doLast {
            val directory = generated.get().asFile
            val uiPng = directory.resolve("ui/icons/danny.png").readBytes()
            val composePng = directory.resolve("compose/drawable/danny.png").readBytes()
            check(uiPng.contentEquals(composePng)) { "Generated UI and Compose PNG icons differ." }
            val pngHeader = ByteBuffer.wrap(uiPng)
            check(
                uiPng.size >= 24 &&
                    uiPng.copyOfRange(0, 8).contentEquals(
                        byteArrayOf(
                            137.toByte(),
                            80,
                            78,
                            71,
                            13,
                            10,
                            26,
                            10,
                        ),
                    ),
            ) { "Generated application icon has an invalid PNG signature." }
            check(pngHeader.getInt(16) == 1024 && pngHeader.getInt(20) == 1024) {
                "Application PNG is not 1024 x 1024."
            }
            val ico = directory.resolve("packaging/danny.ico").readBytes()
            check(ico.size > 118) { "Windows ICO is incomplete." }
            val icoHeader = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN)
            check(icoHeader.short.toInt() == 0 && icoHeader.short.toInt() == 1 && icoHeader.short.toInt() == 7) {
                "Windows ICO has an invalid icon directory."
            }
            val icns = directory.resolve("packaging/danny.icns").readBytes()
            check(icns.size > 8 && icns.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "icns") {
                "macOS ICNS header is missing."
            }
            check(ByteBuffer.wrap(icns).getInt(4) == icns.size) { "macOS ICNS length is invalid." }
        }
    }

// Keep each import policy limited to the source trees that it already governs.
fun registerImportPolicy(
    taskSuffix: String,
    policyFile: String,
    modulePaths: List<String>,
    sourceSets: List<String> = listOf("main"),
    excludeFile: String? = null,
) = tasks.register<Detekt>("detekt${taskSuffix}Imports") {
    description = "Checks the $policyFile architectural import boundary."
    setSource(
        modulePaths.flatMap { modulePath ->
            sourceSets.map { sourceSet ->
                project(modulePath).fileTree("src/$sourceSet") {
                    include("**/*.kt")
                    excludeFile?.let { exclude("**/$it") }
                }
            }
        },
    )
    config.setFrom(layout.projectDirectory.file("config/detekt/$policyFile.yml"))
    basePath.set(layout.projectDirectory.asFile.absolutePath)
    reports.checkstyle.required.set(true)
}

val desktopApiImports =
    registerImportPolicy(
        "DesktopApi",
        "desktop-api-imports",
        listOf(":application", ":ui", ":provider-standard", ":providers", ":provider-openai-codex", ":tool-standard", ":tools"),
        listOf("main", "test"),
    )
val reactorBoundaryImports = registerImportPolicy("ReactorBoundary", "reactor-imports", listOf(":ui", ":protocol"))
val desktopSpringImports =
    registerImportPolicy(
        "DesktopSpring",
        "desktop-spring-imports",
        listOf(":desktop"),
        excludeFile = "DesktopRuntimeBootstrap.kt",
    )

val architectureCheck =
    tasks.register("architectureCheck") {
        group = "verification"
        description = "Checks module dependencies and UI-facing implementation boundaries."
        dependsOn("verifyCompiledArchitecture", "verifyReactorBoundaries", ":application:desktopApiUsageCheck")
        dependsOn(desktopApiImports, desktopSpringImports)
    }

fun registerSourcePolicy(
    name: String,
    policyFile: String,
    sources: () -> Any,
) = tasks.register<Detekt>(name) {
    group = "verification"
    description = "Checks the $policyFile Kotlin source policy."
    setSource(sources())
    config.setFrom(layout.projectDirectory.file("config/detekt/$policyFile.yml"))
    basePath.set(layout.projectDirectory.asFile.absolutePath)
    reports.checkstyle.required.set(true)
}

val kotlinHeaderPolicy =
    registerSourcePolicy("detektKotlinFileHeaders", "kotlin-file-headers") {
        layout.projectDirectory.handwrittenKotlinFiles()
    }

val verifyKotlinFileHeaders =
    tasks.register("verifyKotlinFileHeaders") {
        group = "verification"
        description = "Checks SPDX headers in all handwritten Kotlin sources."
        dependsOn(kotlinHeaderPolicy)
    }

val effectiveKotlinLengthPolicy =
    registerSourcePolicy("detektEffectiveKotlinFileLength", "effective-kotlin-lines") {
        val mainProjects =
            listOf(
                ":application",
                ":ui",
                ":provider-standard",
                ":providers",
                ":provider-openai-codex",
                ":tool-standard",
                ":tools",
                ":task-core",
                ":release-tools",
            )
        val testProjects = mainProjects - ":task-core"
        mainProjects.map { project(it).fileTree("src/main/kotlin") { include("**/*.kt") } } +
            testProjects.map { project(it).fileTree("src/test/kotlin") { include("**/*.kt") } }
    }

val autonomousReactorSourcePolicy =
    registerSourcePolicy("detektAutonomousReactorSources", "autonomous-reactor-sources") {
        val base = file("application/src/main/kotlin/de/heckenmann/danny")
        listOf(fileTree(base.resolve("orchestration")) { include("**/*.kt") }) +
            listOf("SubAgent.kt", "TodoToolCompletion.kt", "SubAgentJobScheduler.kt", "SubAgentExecutionControl.kt")
                .map { base.resolve("agent/$it") }
    }

val desktopGrpcSources =
    registerSourcePolicy("detektDesktopGrpcSources", "desktop-grpc-sources") {
        project(":desktop").fileTree("src/main") { include("**/*.kt") }
    }

val centralizedVersionSources =
    registerSourcePolicy("detektCentralizedVersions", "centralized-versions") {
        listOf(
            "application/build.gradle.kts",
            "modules/ui/build.gradle.kts",
            "modules/protocol/build.gradle.kts",
            "modules/desktop/build.gradle.kts",
            "modules/agent-core/build.gradle.kts",
            "modules/model-core/build.gradle.kts",
            "modules/release-tools/build.gradle.kts",
            "modules/provider-core/build.gradle.kts",
            "modules/providers/build.gradle.kts",
            "modules/provider-openai-codex/build.gradle.kts",
            "modules/provider-codex-direct/build.gradle.kts",
            "modules/providers-bundle/build.gradle.kts",
            "modules/tools/build.gradle.kts",
            "modules/tool-javascript/build.gradle.kts",
            "modules/tools-bundle/build.gradle.kts",
        ).map(rootProject.projectDir::resolve).also { scripts ->
            val missing = scripts.filterNot { it.isFile }
            check(missing.isEmpty()) { "Missing module scripts for the centralized version check: $missing" }
        }
    }

val sourceQualityCheck =
    tasks.register("sourceQualityCheck") {
        group = "verification"
        description = "Checks Kotlin formatting and repository source policies."
        dependsOn(verifyKotlinFileHeaders)
        dependsOn(
            "ktlintCheck",
            ":detekt",
            ":application:locAndPackageSizeCheck",
        )
    }

val buildConsistencyCheck =
    tasks.register("buildConsistencyCheck") {
        group = "verification"
        description = "Checks generated branding, centralized versions, and compiler/toolchain compatibility."
        dependsOn("verifyJavaToolchains")
        dependsOn(
            verifyGeneratedBranding,
            "verifyCentralizedVersions",
            "verifyKtlintCompilerCompatibility",
        )
    }

val documentationCheck =
    tasks.register("documentationCheck") {
        group = "verification"
        description = "Checks required use-case documentation."
        dependsOn(":application:useCaseDocumentationCheck")
    }

tasks.named("check") {
    dependsOn(architectureCheck, sourceQualityCheck, buildConsistencyCheck, documentationCheck)
    dependsOn(
        ":application:check",
        ":ui:check",
        ":protocol:check",
        ":desktop:check",
        ":agent-core:check",
        ":model-core:check",
        ":provider-core:check",
        ":provider-standard:check",
        ":providers:check",
        ":provider-openai-codex:check",
        ":provider-codex-direct:check",
        ":tool-standard:check",
        ":tool-javascript:check",
        ":tools:check",
        ":task-core:check",
        ":release-tools:check",
        ":quality-rules:check",
    )
}

val clientModules = listOf(":ui", ":protocol")

subprojects {
    // Compose UI also requests the older all-platform Skiko bundle. Its native files
    // overwrite the selected host runtime during Compose distribution extraction.
    if (path == ":ui" || path == ":desktop") {
        configurations.configureEach {
            exclude(group = "org.jetbrains.skiko", module = "skiko-awt-runtime-all")
        }
    }
    pluginManager.apply("danny.test-conventions")
    pluginManager.apply("danny.detekt-conventions")
}

tasks.named("build") {
    dependsOn(
        ":application:build",
        ":ui:build",
        ":protocol:build",
        ":desktop:build",
        ":agent-core:build",
        ":model-core:build",
        ":release-tools:build",
        ":quality-rules:build",
        ":provider-core:build",
        ":provider-standard:build",
        ":providers:build",
        ":provider-openai-codex:build",
        ":provider-codex-direct:build",
        ":tool-standard:build",
        ":tool-javascript:build",
        ":tools:build",
        "verifyPackages",
    )
}

tasks.register("verifyPackages") {
    group = "verification"
    description = "Verifies the executable desktop JAR and native launcher."
    dependsOn(
        ":desktop:verifyExecutableJar",
        ":desktop:verifyMacOsNativeDnsResolverAbsent",
        ":desktop:verifyNativeDistributionLauncher",
    )
}

tasks.register("copyAllDependencies") {
    dependsOn(":application:copyAllDependencies")
}

tasks.named("verifyModuleDependencies") {
    dependsOn(desktopGrpcSources)
}

tasks.register("verifyAutonomousReactorContracts") {
    group = "verification"
    description = "Keeps autonomous server execution Reactor-native."
    dependsOn(autonomousReactorSourcePolicy, ":application:detektMain")
}

tasks.register("verifyReactorBoundaries") {
    dependsOn("verifyAutonomousReactorContracts", reactorBoundaryImports)
    group = "verification"
    description = "Prevents Project Reactor from leaking into UI-facing modules."
    dependsOn(
        clientModules.map { modulePath ->
            val moduleProject = project(modulePath)
            moduleProject.tasks.register("verifyReactorBoundary") {
                group = "verification"
                description = "Prevents Project Reactor from leaking into this UI-facing module."
                doLast {
                    val dependencyViolations =
                        listOf("compileClasspath", "runtimeClasspath")
                            .flatMap { configurationName ->
                                moduleProject.configurations
                                    .findByName(configurationName)
                                    ?.incoming
                                    ?.resolutionResult
                                    ?.allComponents
                                    ?.mapNotNull { component -> component.moduleVersion }
                                    ?.filter { module -> module.group == "io.projectreactor" }
                                    ?.map { module ->
                                        "$modulePath:$configurationName resolves ${module.group}:${module.name}:${module.version}"
                                    }.orEmpty()
                            }.distinct()
                    check(dependencyViolations.isEmpty()) {
                        buildString {
                            appendLine("UI-facing modules must not resolve Project Reactor:")
                            appendLine(dependencyViolations.joinToString("\n"))
                        }
                    }
                }
            }
        },
    )
}

tasks.register("verifyCentralizedVersions") {
    group = "verification"
    description = "Prevents inline dependency and plugin versions in main-build module scripts."
    dependsOn(centralizedVersionSources)
}

apply(from = "gradle/test-signatures.gradle.kts")
