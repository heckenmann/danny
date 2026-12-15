import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    id("org.jlleitschuh.gradle.ktlint")
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

ktlint {
    version.set(catalog.findVersion("ktlint-core").get().requiredVersion)
    android.set(false)
}
