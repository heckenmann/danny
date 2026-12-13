package de.heckenmann.visualagent.protocol

import kotlinx.serialization.Serializable

/** Atomic connector action applied against one observed canvas revision. */
@Serializable
data class CanvasConnectorEdit(
    val action: CanvasConnectorEditAction,
    val revision: Long,
    val documentId: String,
    val connectorId: String? = null,
    val startFigureId: String? = null,
    val endFigureId: String? = null,
    val endpoint: CanvasConnectorEndpoint? = null,
    val targetFigureId: String? = null,
    val start: CanvasPoint? = null,
    val end: CanvasPoint? = null,
    val color: String = "#1f6feb",
    val strokeWidth: Double = 2.0,
    val strokeStyle: String = "solid",
    val bend: CanvasPoint? = null,
)

/** Supported connector lifecycle operations. */
@Serializable
enum class CanvasConnectorEditAction { CREATE, CONNECT, RECONNECT, DETACH }

/** Connector endpoint selected for reconnect or detach operations. */
@Serializable
enum class CanvasConnectorEndpoint { START, END }
