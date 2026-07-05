package com.heyclaude.agent.accessibility

/** Turns a flat list of [UiNode]s into compact JSON for the model. Pure and unit-testable. */
object ScreenTreeSerializer {

    private const val MAX_TEXT = 120

    fun toJson(nodes: List<UiNode>): String {
        if (nodes.isEmpty()) return """{"error":"empty screen — no readable nodes"}"""
        val sb = StringBuilder()
        sb.append("[")
        nodes.forEachIndexed { index, node ->
            if (index > 0) sb.append(",")
            sb.append("{")
            sb.append("\"id\":").append(node.id)
            sb.append(",\"cls\":\"").append(shortClass(node.className)).append("\"")
            node.text?.takeIf { it.isNotBlank() }?.let {
                sb.append(",\"text\":\"").append(escape(truncate(it))).append("\"")
            }
            node.contentDescription?.takeIf { it.isNotBlank() }?.let {
                sb.append(",\"desc\":\"").append(escape(truncate(it))).append("\"")
            }
            sb.append(",\"bounds\":[")
                .append(node.left).append(",").append(node.top).append(",")
                .append(node.right).append(",").append(node.bottom).append("]")
            if (node.clickable) sb.append(",\"clickable\":true")
            if (node.editable) sb.append(",\"editable\":true")
            if (node.scrollable) sb.append(",\"scrollable\":true")
            if (!node.enabled) sb.append(",\"enabled\":false")
            sb.append("}")
        }
        sb.append("]")
        return sb.toString()
    }

    private fun shortClass(cls: String): String = cls.substringAfterLast('.')

    private fun truncate(value: String): String =
        if (value.length <= MAX_TEXT) value else value.take(MAX_TEXT) + "…"

    private fun escape(value: String): String = buildString {
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append(' ') else append(c)
            }
        }
    }
}
