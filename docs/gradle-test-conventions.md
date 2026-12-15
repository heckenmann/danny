# Gradle test conventions

The root build applies `visual-agent.test-conventions` to each subproject.
The plugin comes from the included `build-logic` build and configures all
Gradle `Test` tasks lazily. It removes display variables, enables AWT headless
mode, and adds test lifecycle logging on GitHub Actions or when
`-PtestLifecycleLogging=true` is set.

Keep test framework selection, tags, worker counts, memory limits, and other
suite-specific dependencies in the owning module. Installer smoke tests that
launch actual desktop windows retain their separate display setup.

New root-project modules inherit the convention. Apply the plugin explicitly
when opting in elsewhere. Build-logic bytecode uses the root version catalog;
the application Kotlin toolchain remains module-owned.

## Formatting

Kotlin modules opt in to `visual-agent.ktlint-conventions`. The convention uses
both KtLint versions from the root catalog and retains the non-Android rule mode.
Existing `ktlintCheck` and `ktlintFormat` task paths, root check wiring, version
constraints, and module-specific task configuration are unchanged.
