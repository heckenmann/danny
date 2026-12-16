plugins {
    `java-library`
}

group = "de.heckenmann.danny"
version = libs.versions.danny.get()

repositories {
    mavenCentral()
}

dependencies {
    api(project(":tool-standard"))
    api(project(":tool-javascript"))
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.java.toolchain.get().toInt()))
    }
}
