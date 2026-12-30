
import de.heckenmann.danny.gradle.GenerateBranding

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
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
}

// Keep all three native libraries on the same host and Skiko version.
val skikoHostOs =
    providers.systemProperty("os.name").map { name ->
        when {
            name.startsWith("Windows", ignoreCase = true) -> "windows"
            name.startsWith("Mac", ignoreCase = true) -> "macos"
            name.startsWith("Linux", ignoreCase = true) -> "linux"
            else -> error("Unsupported Skiko desktop operating system: " + name)
        }
    }
val skikoHostArch =
    providers.systemProperty("os.arch").map { arch ->
        when (arch.lowercase()) {
            "amd64", "x86_64" -> "x64"
            "aarch64", "arm64" -> "arm64"
            else -> error("Unsupported Skiko desktop architecture: " + arch)
        }
    }

dependencies {
    implementation(project(":protocol"))
    implementation(compose.desktop.currentOs)
    // Skiko 0.158 moved the desktop dispatcher and view implementation into this module.
    runtimeOnly(libs.skiko.platform.awt)
    runtimeOnly(libs.skiko.ganesh.awt)
    val skikoRuntimeSuffix = skikoHostOs.get() + "-" + skikoHostArch.get() + ":" + libs.versions.skiko.get()
    runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-" + skikoRuntimeSuffix)
    runtimeOnly("org.jetbrains.skiko:skiko-platform-awt-runtime-" + skikoRuntimeSuffix)
    runtimeOnly("org.jetbrains.skiko:skiko-ganesh-awt-runtime-" + skikoRuntimeSuffix)
    implementation(libs.compose.components.resources)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.cmp.clipboard)
    implementation(libs.reorderable)
    implementation(libs.wwind.table) {
        // Keep Danny’s existing Logback backend as the only SLF4J provider.
        exclude(group = "org.slf4j", module = "slf4j-log4j12")
    }
    implementation(libs.kotlinx.immutable)
    implementation(libs.drawbox)
    implementation(libs.color.picker.material3)
    implementation(libs.filekit.dialogs.compose)
    implementation(libs.coroutines.core)
    implementation(libs.serialization.json)
    implementation(libs.commonmark)
    implementation(libs.commonmark.autolink)
    implementation(libs.commonmark.gfm.tables)
    implementation(libs.commonmark.gfm.strikethrough)
    implementation(libs.markdown.renderer)
    implementation(libs.markdown.renderer.m3)
    // Match FileKit's runtime JNA for the opt-in macOS dialog test driver.
    testCompileOnly(libs.jna)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.vintage.engine)
    testImplementation(libs.mockk)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.compose.ui.test.junit4.desktop)
}

compose.resources {
    // The SVG is a JVM classpath resource; only the decoder is used here.
    generateResClass = never
}

tasks.test {
    useJUnitPlatform()
    // Bound the lifetime of offscreen Compose and MockK state retained by a test JVM.
    // Run each batch in a fresh process without dropping tests or parallelizing the UI worker.
    forkEvery = 16
    maxHeapSize = "1536m"
    filter {
        isFailOnNoMatchingTests = false
    }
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

val generatedBranding = rootProject.tasks.named<GenerateBranding>("generateBranding")
tasks.processResources {
    from(rootProject.layout.projectDirectory.files("branding/danny.svg", "branding/danny-wordmark.svg")) {
        into("icons")
    }
    from(rootProject.layout.projectDirectory.file("branding/danny.svg")) {
        into("icons")
        rename { "danny-mark.svg" }
        filter { line: String ->
            if (line.trimStart().startsWith("<rect ")) {
                ""
            } else {
                line.replace(
                    """viewBox="0 0 512 512"""",
                    """width="370" height="320" viewBox="60 90 370 320"""",
                )
            }
        }
    }
}
sourceSets.named("main") {
    resources.srcDir(generatedBranding.flatMap { task -> task.outputDirectory }.map { dir -> dir.dir("ui") })
}
