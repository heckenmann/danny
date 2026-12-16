plugins {
    `java-library`
}

group = "de.heckenmann.danny"
version = libs.versions.danny.get()

repositories {
    mavenCentral()
}

dependencies {
    api(project(":provider-standard"))
    api(project(":provider-openai-codex"))
    api(project(":provider-codex-direct"))
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.toolchain.get().toInt()))
    }
}
