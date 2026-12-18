/*
 * SPDX-FileCopyrightText: 2026 heckenmann
 * SPDX-License-Identifier: MIT
 * Repository: https://github.com/heckenmann/danny
 */

package de.heckenmann.danny.model

import kotlinx.serialization.Serializable

/** Maximum logical nodes accepted in one mind map. */
const val MAX_CANVAS_MIND_MAP_NODES = 500

/** Maximum nesting depth accepted in a mind map. */
const val MAX_CANVAS_MIND_MAP_DEPTH = 32

/** User or model operation applied to the authoritative canvas mind-map document. */
@Serializable
enum class CanvasMindMapAction {
    CREATE,
    ADD_CHILD,
    ADD_SIBLING,
    UPDATE_NODE,
    REMOVE_NODE,
    REPARENT_NODE,
    TOGGLE_COLLAPSED,
    RELAYOUT,
    CLEAR,
}

/** A nested node used only when creating a map in one operation. */
@Serializable
data class CanvasMindMapNodeInput(
    /** Text displayed on the new node. */
    val text: String,
    /** Supplementary notes supplied with the node, empty when omitted. */
    val notes: String = "",
    /** Optional marker shown on the new node. */
    val marker: String? = null,
    /** Optional appearance preset applied to the new node. */
    val style: String? = null,
    /** Nested children in their requested sibling order. */
    val children: List<CanvasMindMapNodeInput> = emptyList(),
)

/** Typed command shared by the desktop UI, model tool, gRPC adapter, and canvas domain. */
@Serializable
data class CanvasMindMapCommand(
    /** Operation that determines which other fields the command uses. */
    val action: CanvasMindMapAction,
    /** Nested root to seed a newly created mind map, if supplied. */
    val root: CanvasMindMapNodeInput? = null,
    /** Stable identifier of the map targeted by this command, when required. */
    val mapId: String? = null,
    /** Stable identifier of the node targeted by the operation, when required. */
    val nodeId: String? = null,
    /** Parent node selected for an operation that places a child. */
    val parentId: String? = null,
    /** Sibling to insert before, or null when no insertion anchor is supplied. */
    val beforeNodeId: String? = null,
    /** Node label supplied by the operation, or null if omitted. */
    val text: String? = null,
    /** Notes payload supplied by the operation, or null if omitted. */
    val notes: String? = null,
    /** Marker payload supplied by the operation, or null if omitted. */
    val marker: String? = null,
    /** Appearance preset supplied by the operation, or null if omitted. */
    val style: String? = null,
    /** Outline styling supplied by the operation, or null if omitted. */
    val outlineStyle: String? = null,
    /** Label styling supplied by the operation, or null if omitted. */
    val labelStyle: String? = null,
    /** Explicit width requested by the operation, if provided. */
    val widthOverride: Double? = null,
    /** Explicit height requested by the operation, if provided. */
    val heightOverride: Double? = null,
)

/** Persisted mind map with stable node identity and explicit parent/order relationships. */
@Serializable
data class CanvasMindMap(
    /** Stable identifier of the mind-map document. */
    val id: String,
    /** Identifier of the node from which the hierarchy starts. */
    val rootNodeId: String,
    /** Persisted nodes carrying the parent and sibling order relationships. */
    val nodes: List<CanvasMindMapNode>,
)

/** Logical mind-map node; explicit drag offsets are applied after deterministic layout. */
@Serializable
data class CanvasMindMapNode(
    /** Stable identifier used by other nodes and edit commands. */
    val id: String,
    /** Visible label drawn in the mind map. */
    val text: String,
    /** Supplementary text kept with the node. */
    val notes: String = "",
    /** Parent node identifier, or null for the root. */
    val parentId: String? = null,
    /** Relative order of this node among its siblings. */
    val order: Int = 0,
    /** Whether descendants are hidden in the rendered map. */
    val collapsed: Boolean = false,
    /** Layout branch assigned to this node. */
    val branch: Int = 0,
    /** Optional marker displayed with the node label. */
    val marker: String? = null,
    /** Optional overall appearance preset. */
    val style: String? = null,
    /** Optional style of the node outline. */
    val outlineStyle: String? = null,
    /** Optional style of the displayed label. */
    val labelStyle: String? = null,
    /** Explicit node width, or null to let layout choose. */
    val widthOverride: Double? = null,
    /** Explicit node height, or null to let layout choose. */
    val heightOverride: Double? = null,
    /** Horizontal drag offset applied to the calculated position. */
    val offsetX: Double = 0.0,
    /** Vertical drag offset applied to the calculated position. */
    val offsetY: Double = 0.0,
)
