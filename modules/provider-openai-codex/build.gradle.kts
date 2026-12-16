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
    mavenCentral()
}

dependencies {
    api(project(":agent-core"))
    api(project(":provider-core"))
    implementation(libs.kotlin.stdlib)
    implementation(platform(libs.spring.boot.bom))
    implementation(libs.spring.boot.starter)
    implementation(platform(libs.spring.ai.bom))
    implementation(libs.spring.ai.model)
    implementation(libs.spring.context)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.reactor)
    implementation(libs.serialization.json)
    implementation(libs.kotlin.logging)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.mockk)
    testImplementation(libs.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
    filter {
        isFailOnNoMatchingTests = false
    }
    systemProperty("danny.codex.smoke", System.getProperty("danny.codex.smoke", "false"))
    systemProperty("danny.codex.smoke.executable", System.getProperty("danny.codex.smoke.executable", ""))
    systemProperty("danny.codex.smoke.model", System.getProperty("danny.codex.smoke.model", ""))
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
