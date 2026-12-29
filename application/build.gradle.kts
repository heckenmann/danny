import de.heckenmann.danny.branding.APP_NAME
import org.gradle.language.jvm.tasks.ProcessResources
import java.nio.file.Files
import kotlin.io.path.extension

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.ktlint)
    jacoco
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

// Keep the isolated worker classpath independent from the application and its service dependencies.
val pdfAttachmentRuntime =
    configurations.create("pdfAttachmentRuntime") {
        isCanBeConsumed = false
        isCanBeResolved = true
    }

dependencies {
    implementation(libs.reactor.netty.http)
    implementation(libs.kotlin.stdlib)
    implementation(libs.kotlin.reflect)
    implementation(project(":providers"))
    implementation(project(":tools"))
    implementation(project(":protocol"))

    // Spring Boot & AI
    implementation(platform(libs.spring.boot.bom))
    implementation(platform(libs.grpc.bom))
    implementation(platform(libs.protobuf.bom))
    implementation(platform(libs.coroutines.bom))
    implementation(libs.spring.boot.starter)
    implementation(libs.snakeyaml)
    implementation(libs.spring.boot.starter.restclient)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.grpc.inprocess)
    implementation(libs.spring.data.r2dbc)
    implementation(libs.spring.r2dbc)
    implementation(libs.h2)
    implementation(platform(libs.spring.ai.bom))
    implementation(libs.spring.ai.ollama)
    implementation(libs.spring.ai.openai)
    runtimeOnly(libs.r2dbc.h2)
    implementation(libs.appdirs)
    implementation(libs.jnr.posix)

    // Kotlinx Coroutines
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.reactor)

    // JSON Serialization
    implementation(libs.serialization.json)
    implementation(libs.graal.polyglot)
    implementation(libs.graal.js)

    // Workspace document analysis
    implementation(libs.pdfbox)
    add(pdfAttachmentRuntime.name, libs.pdfbox)
    add(pdfAttachmentRuntime.name, libs.kotlin.stdlib)
    implementation(libs.tika.core)
    implementation(libs.odfdom)
    implementation(libs.poi.ooxml)
    implementation(libs.commons.compress)
    implementation(libs.skiko)
    val skikoPlatform =
        when {
            System.getProperty("os.name").startsWith("Mac", ignoreCase = true) -> "macos"
            System.getProperty("os.name").startsWith("Windows", ignoreCase = true) -> "windows"
            System.getProperty("os.name").startsWith("Linux", ignoreCase = true) -> "linux"
            else -> error("Unsupported Skia runtime operating system")
        }
    val skikoArch =
        when (System.getProperty("os.arch")) {
            "aarch64", "arm64" -> "arm64"
            "amd64", "x86_64" -> "x64"
            else -> error("Unsupported Skia runtime architecture")
        }
    runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-$skikoPlatform-$skikoArch:${libs.versions.skiko.get()}")
    implementation(libs.apache.httpclient5)
    implementation(libs.commons.net)
    implementation(libs.mina.sshd.scp)
    implementation(libs.spring.integration.sftp)

    // Kotlin logging (wrapper for SLF4J)
    implementation(libs.kotlin.logging)

    // Ensure compatible Logback is available at runtime (Spring Boot logging expects it)
    implementation(libs.logback.classic)
    implementation(libs.logback.core)

    // Test
    testImplementation(libs.kotlin.test)
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.mockk)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.reactor.test)
}

val testMaxParallelForks =
    providers
        .gradleProperty("testMaxParallelForks")
        .map { value ->
            value.toIntOrNull()?.takeIf { it > 0 }
                ?: error("testMaxParallelForks must be a positive integer")
        }.getOrElse(minOf(4, maxOf(1, Runtime.getRuntime().availableProcessors() / 2)))

tasks.test {
    useJUnitPlatform()
    maxParallelForks = testMaxParallelForks
    filter {
        isFailOnNoMatchingTests = false
    }
    workingDir = rootProject.projectDir
    systemProperty("danny.ollama.smoke", System.getProperty("danny.ollama.smoke", "false"))
    systemProperty("danny.codex.smoke", System.getProperty("danny.codex.smoke", "false"))
    System.getProperties().stringPropertyNames().filter { it.startsWith("danny.taskEval.") }.forEach { key ->
        systemProperty(key, System.getProperty(key))
    }
    jvmArgs("-Xshare:off", "-Xmx2g", "-Dkotlinx.coroutines.debug=off", "--enable-native-access=ALL-UNNAMED")
    // The root coverage gate consumes this execution data alongside current classes.
    outputs.cacheIf { false }
}

val jacocoExcludedClasses = emptyList<String>()

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    dependsOn(":tool-standard:test")
    executionData(
        layout.buildDirectory.file("jacoco/test.exec"),
        project(":tool-standard").layout.buildDirectory.file("jacoco/test.exec"),
    )
    classDirectories.setFrom(
        files(
            classDirectories.files.map {
                fileTree(it) {
                    exclude(jacocoExcludedClasses)
                }
            },
            fileTree(project(":tool-standard").layout.buildDirectory.dir("classes/kotlin/main")) {
                exclude(jacocoExcludedClasses)
            },
        ),
    )
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    dependsOn(":tool-standard:test")
    executionData(
        layout.buildDirectory.file("jacoco/test.exec"),
        project(":tool-standard").layout.buildDirectory.file("jacoco/test.exec"),
    )
    classDirectories.setFrom(
        files(
            classDirectories.files.map {
                fileTree(it) {
                    exclude(jacocoExcludedClasses)
                }
            },
            fileTree(project(":tool-standard").layout.buildDirectory.dir("classes/kotlin/main")) {
                exclude(jacocoExcludedClasses)
            },
        ),
    )
    violationRules {
        rule {
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

tasks.named<ProcessResources>("processResources") {
    from(rootProject.file("LICENSE")) { into("META-INF/danny/legal/danny") }
    from(rootProject.file("docs/licensing/third-party")) { into("META-INF/danny/legal/third-party") }
}

kotlin {
    jvmToolchain(
        libs.versions.java.toolchain
            .get()
            .toInt(),
    )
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

tasks.register<Copy>("copyAllDependencies") {
    from(configurations.compileClasspath, configurations.runtimeClasspath)
    into(rootProject.projectDir.resolve("lib"))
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

val generatedUseCaseResources = layout.buildDirectory.dir("generated/usecase-resources")

val generatedBuildMetadata = layout.buildDirectory.dir("generated/danny-build-metadata")

val generateBuildMetadata =
    tasks.register("generateBuildMetadata") {
        group = "build setup"
        description = "Generates runtime metadata derived from the Gradle project version."
        inputs.property("applicationVersion", project.version.toString())
        outputs.dir(generatedBuildMetadata)
        doLast {
            val versionFile = generatedBuildMetadata.get().file("danny-version.txt").asFile
            versionFile.parentFile.mkdirs()
            versionFile.writeText(project.version.toString())
        }
    }

val generateUseCaseResources =
    tasks.register("generateUseCaseResources") {
        group = "documentation"
        description = "Packages documented $APP_NAME use cases as runtime resources."
        val sourceDir = rootProject.layout.projectDirectory.dir("docs/usecases")
        val outputDir = generatedUseCaseResources
        inputs.dir(sourceDir)
        outputs.dir(outputDir)
        doLast {
            val targetDir = outputDir.get().dir("usecases").asFile
            targetDir.deleteRecursively()
            targetDir.mkdirs()
            val discoveredUseCaseFiles =
                sourceDir.asFile.listFiles { file ->
                    file.isFile && Regex("""uc_\d{7}_[a-z0-9_]+\.md""").matches(file.name)
                }
            val useCaseFiles = discoveredUseCaseFiles?.sortedBy { it.name }.orEmpty()
            useCaseFiles.forEach { file ->
                file.copyTo(targetDir.resolve(file.name), overwrite = true)
            }
            targetDir.resolve("index.txt").writeText(useCaseFiles.joinToString("\n") { it.name })
        }
    }

tasks.named<ProcessResources>("processResources") {
    dependsOn(generateBuildMetadata)
    from(generatedBuildMetadata)
    dependsOn(generateUseCaseResources)
    from(generatedUseCaseResources)
}

tasks.register("useCaseDocumentationCheck") {
    group = "verification"
    description = "Checks that every use-case document includes required traceability sections."
    doLast {
        val useCaseRoot = rootProject.projectDir.toPath().resolve("docs/usecases")
        if (!Files.exists(useCaseRoot)) return@doLast
        val violations = mutableListOf<String>()
        Files.walk(useCaseRoot).use { stream ->
            stream
                .filter { Files.isRegularFile(it) && Regex("""uc_\d{7}_[a-z0-9_]+\.md""").matches(it.fileName.toString()) }
                .forEach { file ->
                    val content = Files.readString(file)
                    if (!content.contains("\n## Tool Calls\n")) {
                        violations += "${file.toAbsolutePath()} missing '## Tool Calls' section"
                    }
                    if (!Regex("""(?s)## Tool Calls\s+\n-.+?\n\n## Code Entry Points""").containsMatchIn(content)) {
                        violations += "${file.toAbsolutePath()} missing documented tool-call bullet before code entry points"
                    }
                }
        }
        if (violations.isNotEmpty()) {
            error(
                buildString {
                    appendLine("Use-case documentation check failed with ${violations.size} violation(s):")
                    violations.forEach { appendLine(it) }
                },
            )
        }
    }
}

tasks.named("build") {
    dependsOn("ktlintFormat")
}

tasks.register("locAndPackageSizeCheck") {
    group = "verification"
    description = "Checks the existing per-file Kotlin line limit through Detekt."
    dependsOn(":detektEffectiveKotlinFileLength")
}

tasks.named("check") {
    dependsOn("locAndPackageSizeCheck")
    dependsOn("desktopApiUsageCheck")
    dependsOn("useCaseDocumentationCheck")
    dependsOn("jacocoTestCoverageVerification")
}

tasks.register("desktopApiUsageCheck") {
    group = "verification"
    description = "Checks desktop API boundaries in Kotlin, other sources, and the root build scripts."
    dependsOn(":detektDesktopApiImports")
    doLast {
        val forbidden =
            listOf(
                "java." + "aw" + "t",
                "javax." + "swing",
                "swing" + "utilities",
                "j" + "frame",
                "j" + "panel",
                "j" + "component",
                "javax." + "image" + "io",
                "swing" + "fxutils",
                "buffered" + "image",
                "image" + "io",
                "pdfbox." + "rendering",
                "org." + "open" + "jfx",
                "java" + "fx-controls",
                "java" + "fx-fxml",
                "java" + "fx-graphics",
                "java" + "fx-base",
                "java" + "fx-swing",
                "open" + "jfx",
                "java" + "fx",
                "apple." + "aw" + "t",
            )
        val violations = mutableListOf<String>()
        val checkedRoots =
            listOf(
                projectDir.toPath().resolve("src/main"),
                projectDir.toPath().resolve("src/test"),
                rootProject.projectDir.toPath().resolve("modules/ui/src/main"),
                rootProject.projectDir.toPath().resolve("modules/ui/src/test"),
                rootProject.projectDir.toPath().resolve("modules/providers/src/main"),
                rootProject.projectDir.toPath().resolve("modules/providers/src/test"),
                rootProject.projectDir.toPath().resolve("modules/provider-openai-codex/src/main"),
                rootProject.projectDir.toPath().resolve("modules/provider-openai-codex/src/test"),
                rootProject.projectDir.toPath().resolve("modules/tools/src/main"),
                rootProject.projectDir.toPath().resolve("modules/tools/src/test"),
            )
        val checkedFiles =
            listOf(
                rootProject.projectDir.toPath().resolve("build.gradle.kts"),
                rootProject.projectDir.toPath().resolve("settings.gradle.kts"),
            )

        fun isAllowedBuildConfigurationLine(line: String): Boolean =
            line.trim() in setOf("jvmArgs(\"-Djava.awt.headless=false\")", "jvmArgs(\"-Djava.awt.headless=true\")")

        checkedRoots
            .filter { Files.exists(it) }
            .forEach { root ->
                Files.walk(root).use { stream ->
                    stream
                        .filter { Files.isRegularFile(it) }
                        .filter { it.extension in setOf("java", "properties", "md") }
                        .forEach { file ->
                            Files.readAllLines(file).forEachIndexed { index, line ->
                                val lower = line.lowercase()
                                forbidden
                                    .filter(lower::contains)
                                    .forEach { token ->
                                        violations += "${file.toAbsolutePath()}:${index + 1} forbidden token '$token'"
                                    }
                            }
                        }
                }
            }
        checkedFiles
            .filter { Files.exists(it) }
            .forEach { file ->
                Files.readAllLines(file).forEachIndexed { index, line ->
                    if (isAllowedBuildConfigurationLine(line)) return@forEachIndexed
                    val lower = line.lowercase()
                    forbidden
                        .filter(lower::contains)
                        .forEach { token ->
                            violations += "${file.toAbsolutePath()}:${index + 1} forbidden token '$token'"
                        }
                }
            }
        if (violations.isNotEmpty()) {
            error(
                buildString {
                    appendLine("Desktop API usage check failed with ${violations.size} violation(s):")
                    violations.forEach { appendLine(it) }
                },
            )
        }
    }
}

// Package only the subprocess protocol and parser; do not copy credentials, resources, or the host application JAR.
val pdfAttachmentWorkerJar =
    tasks.register<Jar>("pdfAttachmentWorkerJar") {
        archiveFileName.set("danny-pdf-attachment-worker.jar")
        from(
            sourceSets.main
                .get()
                .output
                .classesDirs,
        ) {
            include("de/heckenmann/danny/workspace/pdf/PdfAttachmentCatalog*.class")
            include("de/heckenmann/danny/workspace/pdf/PdfAttachmentInfo.class")
            include("de/heckenmann/danny/workspace/pdf/PdfAttachmentFrames*.class")
            include("de/heckenmann/danny/workspace/pdf/PdfAttachmentWorker*.class")
        }
    }

// Expose the isolated parser and its runtime only, not the application classpath.
configurations.create("pdfAttachmentWorkerElements") {
    isCanBeConsumed = true
    isCanBeResolved = false
    extendsFrom(pdfAttachmentRuntime)
    outgoing.artifact(pdfAttachmentWorkerJar)
}

val pdfAttachmentRuntimeDirectory = layout.buildDirectory.dir("pdf-attachment-runtime")
val preparePdfAttachmentRuntime =
    tasks.register<Sync>("preparePdfAttachmentRuntime") {
        from(pdfAttachmentWorkerJar)
        from(pdfAttachmentRuntime)
        into(pdfAttachmentRuntimeDirectory)
    }

tasks.test {
    dependsOn(preparePdfAttachmentRuntime)
    systemProperty("danny.test.pdfAttachmentRuntime", pdfAttachmentRuntimeDirectory.get().asFile.absolutePath)
    providers.environmentVariable("DANNY_TEST_PDF_ATTACHMENT_IMAGE").orNull?.let { image ->
        // Never reuse a previous smoke result against a different installed image.
        inputs.dir(image).withPropertyName("pdfAttachmentApplicationImage")
    }
}
