package com.heyclaude.agent.claude

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** One action per model turn. Every tool carries a user-facing [status] shown in the overlay. */
sealed interface ClaudeToolCall {
    data class TapId(val id: Int) : ClaudeToolCall
    data class Tap(val x: Int, val y: Int) : ClaudeToolCall
    data class TypeText(val text: String) : ClaudeToolCall
    data class Swipe(val x1: Int, val y1: Int, val x2: Int, val y2: Int) : ClaudeToolCall
    data class OpenApp(val packageName: String) : ClaudeToolCall
    data object PressEnter : ClaudeToolCall
    data object GoBack : ClaudeToolCall
    data object GoHome : ClaudeToolCall
    data class Done(val summary: String) : ClaudeToolCall
}

data class ClaudeStep(val status: String, val toolCall: ClaudeToolCall)

object ClaudeToolSchema {

    private fun statusProp() = buildJsonObject {
        put("type", "string")
        put("description", "A short, user-facing sentence describing what you are doing this step.")
    }

    private fun intProp(desc: String) = buildJsonObject {
        put("type", "integer")
        put("description", desc)
    }

    private fun stringProp(desc: String) = buildJsonObject {
        put("type", "string")
        put("description", desc)
    }

    private fun tool(name: String, description: String, props: JsonObject, required: List<String>) =
        buildJsonObject {
            put("name", name)
            put("description", description)
            putJsonObject("input_schema") {
                put("type", "object")
                put("properties", props)
                putJsonArray("required") { required.forEach { add(JsonPrimitive(it)) } }
            }
        }

    val tools: JsonArray = buildJsonArray {
        add(tool("tap_id", "PREFERRED way to tap. Taps the exact center of the element with this id from the SCREEN list.",
            buildJsonObject {
                put("status", statusProp()); put("id", intProp("The node id from the SCREEN list"))
            }, listOf("status", "id")))
        add(tool("tap", "Tap raw pixel coordinates (original screen space). Use ONLY for targets not in the SCREEN list.",
            buildJsonObject {
                put("status", statusProp()); put("x", intProp("X pixel")); put("y", intProp("Y pixel"))
            }, listOf("status", "x", "y")))
        add(tool("type_text", "Type text into the currently focused text field. Tap the field first.",
            buildJsonObject {
                put("status", statusProp()); put("text", stringProp("Text to enter"))
            }, listOf("status", "text")))
        add(tool("swipe", "Swipe/scroll from one point to another, in original screen pixels.",
            buildJsonObject {
                put("status", statusProp())
                put("x1", intProp("Start X")); put("y1", intProp("Start Y"))
                put("x2", intProp("End X")); put("y2", intProp("End Y"))
            }, listOf("status", "x1", "y1", "x2", "y2")))
        add(tool("open_app", "Launch an installed app by its exact package name from the app list.",
            buildJsonObject {
                put("status", statusProp()); put("package_name", stringProp("Exact package name"))
            }, listOf("status", "package_name")))
        add(tool("press_enter", "Submit the focused text field (press Enter / Search / Go). Use this after typing a search query or URL.",
            buildJsonObject { put("status", statusProp()) }, listOf("status")))
        add(tool("go_back", "Press the system Back button.",
            buildJsonObject { put("status", statusProp()) }, listOf("status")))
        add(tool("go_home", "Go to the home screen.",
            buildJsonObject { put("status", statusProp()) }, listOf("status")))
        add(tool("done", "The task is finished (or cannot proceed). Report the outcome.",
            buildJsonObject {
                put("status", statusProp()); put("summary", stringProp("What was accomplished"))
            }, listOf("status", "summary")))
    }

    /** Parses a tool_use block into a [ClaudeStep]. Throws on unknown tool / missing fields. */
    fun parse(name: String, input: JsonObject): ClaudeStep {
        val status = input["status"]?.jsonPrimitive?.content ?: ""
        val call: ClaudeToolCall = when (name) {
            "tap_id" -> ClaudeToolCall.TapId(input.getInt("id"))
            "tap" -> ClaudeToolCall.Tap(input.getInt("x"), input.getInt("y"))
            "type_text" -> ClaudeToolCall.TypeText(input.getString("text"))
            "swipe" -> ClaudeToolCall.Swipe(
                input.getInt("x1"), input.getInt("y1"), input.getInt("x2"), input.getInt("y2")
            )
            "open_app" -> ClaudeToolCall.OpenApp(input.getString("package_name"))
            "press_enter" -> ClaudeToolCall.PressEnter
            "go_back" -> ClaudeToolCall.GoBack
            "go_home" -> ClaudeToolCall.GoHome
            "done" -> ClaudeToolCall.Done(input["summary"]?.jsonPrimitive?.content ?: status)
            else -> throw IllegalArgumentException("Unknown tool: $name")
        }
        return ClaudeStep(status, call)
    }

    private fun JsonObject.getInt(key: String): Int =
        this[key]?.jsonPrimitive?.int ?: throw IllegalArgumentException("Missing integer '$key'")

    private fun JsonObject.getString(key: String): String =
        this[key]?.jsonPrimitive?.content ?: throw IllegalArgumentException("Missing string '$key'")
}
