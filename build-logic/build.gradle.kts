import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

repositories {
    gradlePluginPortal()
    mavenCentral()
}

dependencies {
    val ktlintPlugin = libs.plugins.ktlint.get()
    implementation("${ktlintPlugin.pluginId}:${ktlintPlugin.pluginId}.gradle.plugin:${ktlintPlugin.version.requiredVersion}")
}

// Match the project bytecode target while Gradle runs the build on its supported JDK.
val buildLogicJvmTarget = libs.versions.java.bytecode.get()

java {
    sourceCompatibility = JavaVersion.toVersion(buildLogicJvmTarget)
    targetCompatibility = JavaVersion.toVersion(buildLogicJvmTarget)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(buildLogicJvmTarget))
    }
}
