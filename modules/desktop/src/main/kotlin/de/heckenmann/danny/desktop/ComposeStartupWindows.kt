/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.awt.toAwtColor
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.WindowDecoration
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import de.heckenmann.danny.desktop.generated.resources.Res
import de.heckenmann.danny.desktop.generated.resources.danny
import de.heckenmann.danny.protocol.ApplicationPort
import de.heckenmann.danny.protocol.LayoutSize
import de.heckenmann.danny.protocol.LayoutWindowState
import de.heckenmann.danny.protocol.OnboardingState
import de.heckenmann.danny.protocol.OnboardingStatus
import de.heckenmann.danny.protocol.ProjectMetadata
import de.heckenmann.danny.protocol.ThemeMode
import de.heckenmann.danny.protocol.WorkspaceLayoutSnapshot
import de.heckenmann.danny.ui.application.ComposeApplicationDependencies
import de.heckenmann.danny.ui.application.DannyComposeApp
import de.heckenmann.danny.ui.application.StartupPhase
import de.heckenmann.danny.ui.application.StartupStatus
import de.heckenmann.danny.ui.application.WorkspaceLayoutPersistenceCoordinator
import de.heckenmann.danny.ui.components.LocalManipulationPointerIcons
import de.heckenmann.danny.ui.onboarding.ComposeOnboardingWizard
import de.heckenmann.danny.ui.theme.DannyTheme
import de.heckenmann.danny.ui.theme.dannyDarkColorScheme
import de.heckenmann.danny.ui.theme.dannyLightColorScheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.slf4j.LoggerFactory

/** Identifies which native window the desktop host must currently render. */
internal enum class StartupWindowMode {
    /** The server is still starting or startup failed. */
    SPLASH,

    /** The server is ready and the persisted workspace can be shown. */
    MAIN,

    /** The connected server requires provider/model setup before the workspace may open. */
    ONBOARDING,
}

/**
 * Selects the startup window without allowing a partially initialized main window.
 *
 * @param status Current server bootstrap status
 * @param dependencies Protocol dependencies loaded from the server
 * @return The only window that may be created for the current startup state
 */
internal fun startupWindowMode(
    status: StartupStatus,
    dependencies: ComposeApplicationDependencies?,
    onboarding: OnboardingState? = null,
    manualOnboardingRequested: Boolean = false,
    skipAutomaticOnboarding: Boolean = false,
): StartupWindowMode =
    when {
        status.phase != StartupPhase.READY || dependencies == null -> StartupWindowMode.SPLASH
        manualOnboardingRequested || (!skipAutomaticOnboarding && onboarding?.status == OnboardingStatus.NOT_STARTED) ->
            StartupWindowMode.ONBOARDING
        else -> StartupWindowMode.MAIN
    }

/** Renders the independent, centered, frameless startup window. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ComposeStartupSplashWindow(
    status: StartupStatus,
    onRetry: () -> Unit,
    onCloseRequest: () -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    retryLabel: String = "Retry",
) {
    val applicationIcon = painterResource(Res.drawable.danny)
    val windowState =
        rememberWindowState(
            width = DEFAULT_SPLASH_WIDTH,
            height = DEFAULT_SPLASH_HEIGHT,
            position = WindowPosition.Aligned(Alignment.Center),
        )
    StartupWindow(
        mode = StartupWindowMode.SPLASH,
        onCloseRequest = onCloseRequest,
        title = "$STARTUP_WINDOW_TITLE – Starting",
        icon = applicationIcon,
        state = windowState,
        decoration = WindowDecoration.Undecorated(),
        resizable = false,
    ) {
        ComposeStartupSplash(
            status = status,
            onRetry = onRetry,
            retryLabel = retryLabel,
            themeMode = themeMode,
            onCloseRequest = onCloseRequest,
        )
    }
}

/** Renders the explicit provider/model onboarding phase for the connected Danny server. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ComposeOnboardingWindow(
    applicationPort: ApplicationPort,
    automatic: Boolean,
    onFinished: () -> Unit,
    onCloseRequest: () -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    windowHost: @Composable (Boolean, () -> Unit, @Composable () -> Unit) -> Unit = ::NativeOnboardingWindow,
) {
    var skipRequested by remember { mutableStateOf(false) }
    windowHost(automatic, { if (automatic) skipRequested = true else onCloseRequest() }) {
        val darkTheme = startupDarkTheme(themeMode)
        DannyTheme(darkTheme, DEFAULT_STARTUP_FONT_SIZE) {
            ComposeOnboardingBackground(darkTheme) {
                ComposeOnboardingWizard(
                    onboarding = applicationPort.onboarding,
                    providers = applicationPort.providers,
                    terminalConsent = applicationPort.serverTerminalConsent,
                    certificates = applicationPort.certificates,
                    automatic = automatic,
                    onFinished = onFinished,
                    skipRequested = skipRequested,
                    onSkipRequestHandled = { skipRequested = false },
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NativeOnboardingWindow(
    automatic: Boolean,
    onCloseRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    StartupWindow(
        mode = StartupWindowMode.ONBOARDING,
        observeStartup = automatic,
        onCloseRequest = onCloseRequest,
        title = "$STARTUP_WINDOW_TITLE – Setup",
        icon = painterResource(Res.drawable.danny),
        resizable = false,
        state =
            rememberWindowState(
                width = DEFAULT_SPLASH_WIDTH,
                height = DEFAULT_SPLASH_HEIGHT,
                position = WindowPosition.Aligned(Alignment.Center),
            ),
    ) { content() }
}

/** Renders the main window with its own state and independent lifecycle. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ComposeMainWindow(
    themeMode: ThemeMode,
    dependencies: ComposeApplicationDependencies,
    persistedLayout: WorkspaceLayoutSnapshot,
    persistedWindows: List<LayoutWindowState>,
    onCloseApplication: suspend (WindowState, WorkspaceLayoutPersistenceCoordinator) -> Unit,
    onRunOnboarding: () -> Unit,
    observeStartup: Boolean,
) {
    val applicationIcon = painterResource(Res.drawable.danny)
    val scope = rememberCoroutineScope()
    val layoutPersistence =
        remember(dependencies.applicationPort.layout) {
            WorkspaceLayoutPersistenceCoordinator(dependencies.applicationPort.layout)
        }
    val initialStage = persistedLayout.stage
    val initialPosition = persistedLayout.stagePosition
    var geometryRestored by remember { mutableStateOf(false) }
    val windowState =
        rememberWindowState(
            width = initialStage?.width?.dp ?: DEFAULT_MAIN_WINDOW_WIDTH,
            height = initialStage?.height?.dp ?: DEFAULT_MAIN_WINDOW_HEIGHT,
            position =
                initialPosition?.let { WindowPosition.Absolute(it.x.dp, it.y.dp) }
                    ?: WindowPosition.Aligned(Alignment.Center),
        )
    val requestClose: () -> Unit = { scope.launch { onCloseApplication(windowState, layoutPersistence) } }
    StartupWindow(
        mode = StartupWindowMode.MAIN,
        initialBackground = if (startupDarkTheme(themeMode)) dannyDarkColorScheme().background else dannyLightColorScheme().background,
        observeStartup = observeStartup,
        visible = geometryRestored,
        onCloseRequest = requestClose,
        title = STARTUP_WINDOW_TITLE,
        icon = applicationIcon,
        state = windowState,
    ) {
        LaunchedEffect(persistedLayout) {
            restoreMainWindowGeometry(windowState, persistedLayout, currentScreenBounds())
            geometryRestored = true
        }
        LaunchedEffect(geometryRestored) {
            if (geometryRestored &&
                DesktopStartupSmokeSupport.autoStartRequested(System.getProperty(DesktopStartupSmokeSupport.AUTO_START_PROPERTY))
            ) {
                LoggerFactory
                    .getLogger("de.heckenmann.danny.desktop.ComposeStartupHost")
                    .info(DesktopStartupSmokeSupport.READY_LOG_MARKER)
            }
        }
        CompositionLocalProvider(LocalManipulationPointerIcons provides desktopManipulationPointerIcons) {
            DesktopWorkspaceApplicationChooser {
                DannyComposeApp(
                    deps = dependencies,
                    onCloseApplication = requestClose,
                    persistedWindows = persistedWindows,
                    onRunOnboarding = onRunOnboarding,
                    layoutPersistence = layoutPersistence,
                    onWindowBackgroundChanged = { color ->
                        val background = color.toAwtColor()
                        if (window.background != background) window.background = background
                    },
                )
            }
        }
    }
}

/** Applies persisted main-window geometry and corrects positions outside the current screen. */
internal fun restoreMainWindowGeometry(
    windowState: WindowState,
    persistedLayout: WorkspaceLayoutSnapshot,
    screenBounds: ScreenBounds?,
) {
    persistedLayout.stage?.let { stage ->
        windowState.size = DpSize(stage.width.dp, stage.height.dp)
    }
    persistedLayout.stagePosition?.let { position ->
        val size = windowState.size
        val restored =
            screenBounds?.let { bounds ->
                clampWindowPosition(
                    position,
                    LayoutSize(size.width.value.toDouble(), size.height.value.toDouble()),
                    bounds,
                )
            } ?: position
        windowState.position = WindowPosition.Absolute(restored.x.dp, restored.y.dp)
    }
}

/** Current screen bounds exposed by Compose's desktop window host. */
private fun FrameWindowScope.currentScreenBounds(): ScreenBounds? {
    val configuration = window.graphicsConfiguration ?: return null
    val transform = configuration.defaultTransform
    val bounds = configuration.bounds
    return ScreenBounds(
        x = bounds.x / transform.scaleX,
        y = bounds.y / transform.scaleY,
        width = bounds.width / transform.scaleX,
        height = bounds.height / transform.scaleY,
    )
}

/** Applies the startup theme and renders the local startup splash surface. */
@Composable
internal fun ComposeStartupSplash(
    status: StartupStatus,
    onRetry: () -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onCloseRequest: () -> Unit = {},
    retryLabel: String = "Retry",
) {
    val darkTheme = startupDarkTheme(themeMode)
    DannyTheme(darkTheme, DEFAULT_STARTUP_FONT_SIZE) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            ComposeStartupSplashPresentation(
                status = status,
                onRetry = onRetry,
                retryLabel = retryLabel,
                darkTheme = darkTheme,
                onCloseRequest = onCloseRequest,
            )
        }
    }
}

private const val DEFAULT_STARTUP_FONT_SIZE = 14
private val DEFAULT_SPLASH_WIDTH = 880.dp
private val DEFAULT_SPLASH_HEIGHT = 600.dp
private val DEFAULT_MAIN_WINDOW_WIDTH = 1280.dp
private val DEFAULT_MAIN_WINDOW_HEIGHT = 820.dp
private const val STARTUP_WINDOW_TITLE = ProjectMetadata.DISPLAY_NAME
