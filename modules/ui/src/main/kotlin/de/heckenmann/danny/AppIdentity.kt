/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny

import de.heckenmann.danny.protocol.ProjectMetadata
import java.net.URL

/**
 * Central application identity used by Compose Desktop, macOS desktop integration, and build-time launch settings.
 *
 * Keeping the display name and icon path in one place avoids the common macOS fallback where the menu bar and
 * Dock show the generic JVM identity instead of the actual application name.
 */
object AppIdentity {
    /**
     * Human-readable application name shown in native menus, window titles, and the Dock.
     */
    const val DISPLAY_NAME: String = ProjectMetadata.DISPLAY_NAME

    /**
     * Classpath resource path for the application icon.
     */
    const val ICON_RESOURCE: String = "/icons/danny.png"

    /**
     * Legacy JVM system property used by older macOS Java integrations for the About menu name.
     */
    const val MAC_ABOUT_NAME_PROPERTY: String = "com.apple.mrj.application.apple.menu.about.name"

    /** Enable presentation within the native Windows resize step on Direct3D. */
    const val WINDOWS_D3D_RESIZE_PROPERTY: String = "skiko.rendering.windows.direct3DSynchronousLiveResize"

    /** Skiko opt-in for rendering synchronously during macOS Metal live window resize. */
    const val MAC_METAL_SYNCHRONOUS_LIVE_RESIZE_PROPERTY: String = "skiko.rendering.macos.metalSynchronousLiveResize"

    /**
     * Resolve the classpath URL for the configured application icon.
     *
     * @return Icon URL, or null when the resource is missing from the classpath
     */
    fun iconUrl(): URL? = AppIdentity::class.java.getResource(ICON_RESOURCE)

    /**
     * Set JVM desktop identity properties before Compose initializes native desktop integration.
     *
     * This is intentionally safe to call more than once.
     */
    fun configureProcessProperties(osName: String = System.getProperty("os.name", "")) {
        System.setProperty(MAC_ABOUT_NAME_PROPERTY, DISPLAY_NAME)
        if (osName.startsWith("Windows", ignoreCase = true) && System.getProperty(WINDOWS_D3D_RESIZE_PROPERTY) == null) {
            System.setProperty(WINDOWS_D3D_RESIZE_PROPERTY, "true")
        }
        if (isMacOs(osName) && System.getProperty(MAC_METAL_SYNCHRONOUS_LIVE_RESIZE_PROPERTY) == null) {
            System.setProperty(MAC_METAL_SYNCHRONOUS_LIVE_RESIZE_PROPERTY, "true")
        }
    }

    /**
     * Detect whether the current runtime is macOS.
     *
     * @param osName Operating system name to inspect; defaults to the current JVM property
     * @return true when the operating system name represents macOS
     */
    fun isMacOs(osName: String = System.getProperty("os.name", "")): Boolean = osName.contains("mac", ignoreCase = true)
}
