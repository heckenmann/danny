import org.gradle.api.tasks.testing.Test

tasks.withType<Test>().configureEach {
    val isNativeMacFolderSmoke =
        project.path == ":ui" &&
            providers.systemProperty("os.name").getOrElse("").startsWith("Mac") &&
            providers.environmentVariable("GITHUB_ACTIONS").getOrElse("") == "true" &&
            providers.environmentVariable("DANNY_NATIVE_MAC_FOLDER_SMOKE").getOrElse("") == "true"
    val isNativeLinuxFolderSmoke =
        project.path == ":ui" &&
            providers.systemProperty("os.name").getOrElse("").startsWith("Linux") &&
            providers.environmentVariable("GITHUB_ACTIONS").getOrElse("") == "true" &&
            providers.environmentVariable("DANNY_NATIVE_LINUX_FOLDER_SMOKE").getOrElse("") == "true"
    // The isolated native dialog smokes need a real window; ordinary Compose tests stay offscreen.
    if (isNativeMacFolderSmoke || isNativeLinuxFolderSmoke) {
        jvmArgs("-Djava.awt.headless=false")
        filter.includeTestsMatching(if (isNativeMacFolderSmoke) "*MacNativeDirectoryPickerSmokeTest" else "*LinuxNativeDirectoryPickerSmokeTest")
    } else {
        jvmArgs("-Djava.awt.headless=true")
        environment.remove("DISPLAY")
        environment.remove("WAYLAND_DISPLAY")
    }
    if (providers.environmentVariable("GITHUB_ACTIONS").getOrElse("false").toBoolean() ||
        providers.gradleProperty("testLifecycleLogging").getOrElse("false").toBoolean()
    ) {
        // Preserve live test identities when a worker stalls before XML reports are finalized (#516).
        testLogging {
            events("started", "passed", "skipped", "failed")
            minGranularity = 2
            showStandardStreams = false
        }
    }
}
