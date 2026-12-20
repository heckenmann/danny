import de.heckenmann.danny.buildlogic.VerifyCompiledArchitecture
import de.heckenmann.danny.buildlogic.declaredDependencyViolations
import de.heckenmann.danny.buildlogic.expectedModuleDependencies
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceSetContainer

// Preserve the production Gradle model check, including the tooling-only Detekt edge exemption.
tasks.register("verifyModuleDependencies") {
    group = "verification"
    description = "Verifies the directed dependency graph between Danny modules."
    doLast {
        val actual =
            expectedModuleDependencies.keys.associateWith { module ->
                project(module)
                    .configurations
                    .filterNot { it.name.contains("test", ignoreCase = true) }
                    .flatMap { configuration ->
                        configuration.dependencies
                            .withType(ProjectDependency::class.java)
                            .filterNot { configuration.name == "detektPlugins" && it.path == ":quality-rules" }
                            .map { it.path }
                    }.toSet()
            }
        val violations = declaredDependencyViolations(actual)
        check(violations.isEmpty()) { "Module dependency graph violation:\n${violations.joinToString("\n")}" }
    }
}

val verifyCompiledArchitecture =
    tasks.register<VerifyCompiledArchitecture>("verifyCompiledArchitecture") {
        group = "verification"
        description = "Checks compiled production dependencies between Danny layers."
        dependsOn("verifyModuleDependencies")
        dependsOn(gradle.includedBuild("danny-build-logic").task(":test"))
    }

gradle.projectsEvaluated {
    expectedModuleDependencies.keys.forEach { module ->
        val classes =
            project(
                module,
            ).extensions.getByType<SourceSetContainer>().getByName(SourceSet.MAIN_SOURCE_SET_NAME).output.classesDirs
        verifyCompiledArchitecture.configure { productionClasses(module, classes) }
    }
}
