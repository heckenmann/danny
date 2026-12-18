/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import de.heckenmann.danny.branding.APP_NAME
import de.heckenmann.danny.branding.LEGACY_APP_NAME

/** Canonical public identity and links for the project. */
object ProjectMetadata {
    /** Application name used by the UI and bundled legal notices. */
    const val DISPLAY_NAME: String = APP_NAME

    /** Stable directory identifiers, independent of future display name changes. */
    const val PROFILE_NAME = APP_NAME
    const val LEGACY_PROFILE_NAME = LEGACY_APP_NAME
    const val PROFILE_VENDOR = "de.heckenmann"

    /** Repository owner name shown in project information. */
    const val PROJECT_OWNER: String = "heckenmann"

    /** Stable GitHub repository slug retained after the display-name change. */
    const val REPOSITORY_NAME: String = "visual-agent"

    /** Public profile for the repository owner. */
    const val OWNER_URL: String = "https://github.com/$PROJECT_OWNER"

    /** Short public description of the project. */
    const val DESCRIPTION: String =
        "A workspace for you and your AI specialists."

    /** Canonical GitHub repository URL. */
    const val REPOSITORY_URL: String = "https://github.com/$PROJECT_OWNER/$REPOSITORY_NAME"

    /** GitHub issue tracker URL. */
    const val ISSUES_URL: String = "$REPOSITORY_URL/issues"

    /** GitHub release and changelog URL. */
    const val RELEASES_URL: String = "$REPOSITORY_URL/releases"

    /** Project README URL. */
    const val README_URL: String = "$REPOSITORY_URL/blob/master/README.md"

    /** Project Code of Conduct URL. */
    const val CODE_OF_CONDUCT_URL: String = "$REPOSITORY_URL/blob/master/CODE_OF_CONDUCT.md"

    /** Links to primary project resources shown in the About panel. */
    fun projectLinks(): List<ProjectResourceLink> =
        listOf(
            ProjectResourceLink("Repository", REPOSITORY_URL),
            ProjectResourceLink("Project owner", OWNER_URL),
            ProjectResourceLink("Issue tracker", ISSUES_URL),
            ProjectResourceLink("Releases and changelog", RELEASES_URL),
            ProjectResourceLink("README and documentation", README_URL),
        )

    /** Community documents that currently exist in the repository. */
    fun communityLinks(): List<ProjectResourceLink> = listOf(ProjectResourceLink("Code of Conduct", CODE_OF_CONDUCT_URL))
}

/** A public project resource that can be opened from the About panel. */
data class ProjectResourceLink(
    /** Short user-facing resource name. */
    val title: String,
    /** Canonical HTTPS URL. */
    val url: String,
)
