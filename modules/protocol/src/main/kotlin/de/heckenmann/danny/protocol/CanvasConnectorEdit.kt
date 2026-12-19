/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.protocol

import kotlinx.serialization.Serializable

/** Atomic connector action applied against one observed canvas revision. */
@Serializable
data class CanvasConnectorEdit(
    /** Connector operation that determines which fields the request uses. */
    val action: CanvasConnectorEditAction,
    /** Document revision that the caller observed before making the edit. */
    val revision: Long,
    /** Identifier of the canvas document that owns the connector. */
    val documentId: String,
    /** Existing connector to edit; not needed to create one. */
    val connectorId: String? = null,
    /** Figure to attach to the start when connecting two figures. */
    val startFigureId: String? = null,
    /** Figure to attach to the end when connecting two figures. */
    val endFigureId: String? = null,
    /** End to change when reconnecting or detaching an existing connector. */
    val endpoint: CanvasConnectorEndpoint? = null,
    /** Figure to attach the selected endpoint to when reconnecting. */
    val targetFigureId: String? = null,
    /** Position of the free start endpoint in canvas coordinates. */
    val start: CanvasPoint? = null,
    /** Position of the free end endpoint in canvas coordinates. */
    val end: CanvasPoint? = null,
    /** Color used to draw a new connector. */
    val color: String = "#1f6feb",
    /** Thickness used to draw a new connector. */
    val strokeWidth: Double = 2.0,
    /** Line pattern used to draw a new connector. */
    val strokeStyle: String = "solid",
    /** Optional routing point between the connector endpoints. */
    val bend: CanvasPoint? = null,
)

/** Supported connector lifecycle operations. */
@Serializable
enum class CanvasConnectorEditAction { CREATE, CONNECT, RECONNECT, DETACH }

/** Connector endpoint selected for reconnect or detach operations. */
@Serializable
enum class CanvasConnectorEndpoint { START, END }
