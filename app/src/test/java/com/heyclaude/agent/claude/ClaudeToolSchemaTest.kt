package com.heyclaude.agent.claude

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeToolSchemaTest {

    @Test
    fun parsesTap() {
        val input = buildJsonObject {
            put("status", "Tapping search")
            put("x", 120)
            put("y", 240)
        }
        val step = ClaudeToolSchema.parse("tap", input)
        assertEquals("Tapping search", step.status)
        assertEquals(ClaudeToolCall.Tap(120, 240), step.toolCall)
    }

    @Test
    fun parsesOpenApp() {
        val input = buildJsonObject {
            put("status", "Opening Chrome")
            put("package_name", "com.android.chrome")
        }
        val step = ClaudeToolSchema.parse("open_app", input)
        assertEquals(ClaudeToolCall.OpenApp("com.android.chrome"), step.toolCall)
    }

    @Test
    fun parsesDoneWithSummary() {
        val input = buildJsonObject {
            put("status", "Finished")
            put("summary", "Weather is 24°C")
        }
        val step = ClaudeToolSchema.parse("done", input)
        assertTrue(step.toolCall is ClaudeToolCall.Done)
        assertEquals("Weather is 24°C", (step.toolCall as ClaudeToolCall.Done).summary)
    }

    @Test
    fun unknownToolThrows() {
        assertThrows(IllegalArgumentException::class.java) {
            ClaudeToolSchema.parse("teleport", buildJsonObject { put("status", "x") })
        }
    }

    @Test
    fun missingRequiredIntThrows() {
        assertThrows(IllegalArgumentException::class.java) {
            ClaudeToolSchema.parse("tap", buildJsonObject { put("status", "x") })
        }
    }

    @Test
    fun toolsSchemaHasAllActions() {
        val json = ClaudeToolSchema.tools.toString()
        listOf("tap", "type_text", "swipe", "open_app", "go_back", "go_home", "done").forEach {
            assertTrue("missing $it", json.contains("\"name\":\"$it\""))
        }
    }
}
