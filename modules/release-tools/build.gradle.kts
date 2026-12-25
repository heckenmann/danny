plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
    jacoco
}

application {
    mainClass.set("de.heckenmann.danny.release.ReleaseToolsMainKt")
}

tasks.named<JavaExec>("run") {
    // Gradle also selects this task when running `./gradlew run` from the repository root.
    onlyIf("The release CLI was given arguments") { !args.isNullOrEmpty() }
}

group = "de.heckenmann.danny"
version =
    libs.versions.danny
        .get()

repositories {
    mavenCentral()
}

dependencies {
    implementation(platform(libs.spring.boot.bom))
    implementation(libs.jackson.core)
    implementation(libs.commons.compress)
    implementation(libs.commons.csv)
    implementation(libs.serialization.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit.jupiter)
    testImplementation(gradleTestKit())
    testImplementation(libs.xz)
}

// Contract tests inspect repository files beyond their compiled test classpath.
// Git excludes generated build/cache data while including newly added source files.
val contractRepository = rootProject.projectDir
val repositoryContractPaths =
    providers
        .exec {
            workingDir(contractRepository)
            commandLine("git", "ls-files", "--cached", "--others", "--exclude-standard", "-z")
        }.standardOutput.asText
        .map { names -> names.split('\u0000').filter(String::isNotEmpty) }

// These fixtures run isolated Gradle builds and inspect the real desktop source package.
// App and UI implementation sources do not participate, but their build declarations do.
val releaseIntegrationRepositoryFiles =
    repositoryContractPaths.map { paths ->
        paths
            .filter { path ->
                path.startsWith("buildSrc/") ||
                    path.startsWith("build-logic/") ||
                    path.startsWith("gradle/") ||
                    path.startsWith("docs/licensing/") ||
                    path.startsWith("scripts/") ||
                    path.startsWith(".github/") ||
                    path.endsWith(".gradle.kts") ||
                    path.endsWith(".gradle") ||
                    path.endsWith("gradle.properties") ||
                    path in setOf(".gitattributes", ".gitignore", "LICENSE", "NOTICE", "gradlew", "gradlew.bat")
            }.map(contractRepository::resolve)
    }

tasks.test {
    // Includes repository-wide language and workflow policy checks.
    inputs
        .files(repositoryContractPaths.map { paths -> paths.map(contractRepository::resolve) })
        .withPropertyName("repositoryContracts")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    dependsOn(tasks.installDist)
    systemProperty(
        "release.tools.launcher",
        layout.buildDirectory
            .file("install/release-tools/bin/release-tools")
            .get()
            .asFile.absolutePath,
    )
    systemProperty("release.tools.repository", rootProject.projectDir.absolutePath)
    useJUnitPlatform { excludeTags("release-integration") }
    filter { isFailOnNoMatchingTests = false }
}

val releaseIntegrationTest =
    tasks.register<Test>("releaseIntegrationTest") {
        description = "Verifies real release source preparation and Gradle task failure contracts."
        group = "verification"
        testClassesDirs =
            sourceSets.test
                .get()
                .output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
        dependsOn(":desktop:prepareReleaseSourceMaterials")

        inputs
            .files(releaseIntegrationRepositoryFiles)
            .withPropertyName("releaseIntegrationRepositoryFiles")
            .withPathSensitivity(PathSensitivity.RELATIVE)
        // The fixtures read these generated files; execution order alone does not fingerprint them.
        val desktopReports = project(":desktop").layout.buildDirectory.dir("reports/dependency-license")
        inputs
            .files(
                rootProject.layout.projectDirectory.file("buildSrc/build/libs/buildSrc.jar"),
                desktopReports.map { it.dir("library-source-materials") },
                desktopReports.map { it.dir("release-source-materials") },
            ).withPropertyName("releaseIntegrationGeneratedFixtures")
            .withPathSensitivity(PathSensitivity.RELATIVE)
        // Offline TestKit builds inspect the desktop packager's runtime inputs.
        // Resolve external JARs online here without building or copying project JARs.
        inputs
            .files(
                provider {
                    project(":desktop")
                        .configurations
                        .getByName("runtimeClasspath")
                        .incoming
                        .artifactView {
                            componentFilter { it is org.gradle.api.artifacts.component.ModuleComponentIdentifier }
                        }.files
                },
            ).withPropertyName("desktopRuntimeArtifacts")
            .withPathSensitivity(PathSensitivity.NAME_ONLY)
        systemProperty("release.tools.repository", rootProject.projectDir.absolutePath)
        systemProperty("release.tools.gradle.home", gradle.gradleUserHomeDir.absolutePath)
        systemProperty(
            "release.tools.testkit",
            layout.buildDirectory
                .dir("test-kit")
                .get()
                .asFile.absolutePath,
        )
        useJUnitPlatform { includeTags("release-integration") }
        filter { isFailOnNoMatchingTests = false }
        shouldRunAfter(tasks.test)
    }

tasks.check { dependsOn(releaseIntegrationTest) }

kotlin {
    sourceSets.named("main") { kotlin.srcDir("../../gradle/branding") }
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
