import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `kotlin-dsl`
}

repositories {
    gradlePluginPortal()
    mavenCentral()
}

dependencies {
    implementation(libs.archunit)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    implementation("dev.detekt:dev.detekt.gradle.plugin:${libs.versions.detekt.get()}")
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

tasks.test {
    useJUnitPlatform()
}
