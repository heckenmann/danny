<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileMigrationFailure.kt
package de.heckenmann.danny.config

import de.heckenmann.danny.protocol.ProjectMetadata.DISPLAY_NAME
import de.heckenmann.danny.protocol.ProjectMetadata.LEGACY_PROFILE_NAME
=======
package de.heckenmann.visualagent.config
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileMigrationFailure.kt

/** Identifies profile migration failures without exposing file names or stored settings. */
class DannyProfileMigrationFailure(
    val kind: Kind,
    cause: Throwable? = null,
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileMigrationFailure.kt
) : IllegalStateException("$DISPLAY_NAME profile migration failed: $kind", cause) {
=======
) : IllegalStateException("Danny profile migration failed: $kind", cause) {
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileMigrationFailure.kt
    /** Reason the first-launch profile copy could not finish. */
    enum class Kind {
        /** Another Danny instance holds the migration lock. */
        IN_PROGRESS,

<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileMigrationFailure.kt
        /** The previous application still owns the legacy database lock. */
=======
        /** Visual Agent still owns the legacy database lock. */
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileMigrationFailure.kt
        LEGACY_RUNNING,

        /** An existing Danny profile was left unchanged. */
        TARGET_EXISTS,

        /** An unknown staging entry was left unchanged. */
        STAGING_CONFLICT,

        /** The old profile could not be copied or verified. */
        COPY_FAILED,
    }

    /** Returns an actionable startup message without private paths. */
    fun userMessage(): String =
        when (kind) {
<<<<<<< HEAD:application/src/main/kotlin/de/heckenmann/danny/config/DannyProfileMigrationFailure.kt
            Kind.IN_PROGRESS -> "Another $DISPLAY_NAME window is migrating this profile. Wait for it to finish or close it before retrying."
            Kind.LEGACY_RUNNING -> "Close $LEGACY_PROFILE_NAME completely, then retry. The original profile was not changed."
            Kind.TARGET_EXISTS -> "$DISPLAY_NAME already has a profile. Back up both profiles and resolve the conflict before retrying."
            Kind.STAGING_CONFLICT -> "$DISPLAY_NAME found an unrecognized migration directory. Keep both profiles and check the logs."
            Kind.COPY_FAILED -> "$DISPLAY_NAME could not copy the profile. Check free disk space and profile permissions before retrying."
=======
            Kind.IN_PROGRESS -> "Another Danny window is migrating this profile. Wait for it to finish or close it before retrying."
            Kind.LEGACY_RUNNING -> "Close Visual Agent completely, then retry. The original profile was not changed."
            Kind.TARGET_EXISTS -> "Danny already has a profile. Back up both profiles and resolve the conflict before retrying."
            Kind.STAGING_CONFLICT -> "Danny found an unrecognized migration directory. Keep both profiles and check the migration logs."
            Kind.COPY_FAILED -> "Danny could not copy the profile. Check free disk space and profile permissions before retrying."
>>>>>>> codex/issue-58-remote-backup:application/src/main/kotlin/de/heckenmann/visualagent/config/DannyProfileMigrationFailure.kt
        }

    /** Locates safe diagnostics across startup layers. */
    companion object {
        /** Finds the safe migration error even when Spring wraps runtime startup failures. */
        fun from(failure: Throwable): DannyProfileMigrationFailure? =
            generateSequence(failure, Throwable::cause).filterIsInstance<DannyProfileMigrationFailure>().firstOrNull()
    }
}
