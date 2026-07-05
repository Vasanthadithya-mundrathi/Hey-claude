package com.heyclaude.agent.accessibility

/** A lightweight, serializable snapshot of one on-screen node (decoupled from Android types for testing). */
data class UiNode(
    val id: Int,
    val className: String,
    val text: String?,
    val contentDescription: String?,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val enabled: Boolean
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
}
