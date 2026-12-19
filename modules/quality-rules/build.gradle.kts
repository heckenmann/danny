plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.ktlint)
    jacoco
}

group = "de.heckenmann.danny"
version =
    libs.versions.danny
        .get()

repositories {
    mavenCentral()
}

dependencies {
    compileOnly(libs.detekt.api)
    compileOnly(libs.detekt.rules.style)
    testImplementation(libs.detekt.test)
    testRuntimeOnly(libs.detekt.rules.style)
    testRuntimeOnly(libs.detekt.psi.utils)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
}

tasks.test {
    useJUnitPlatform()
    filter { isFailOnNoMatchingTests = false }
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
        libs.versions.ktlint.core
            .get(),
    )
    android.set(false)
}
