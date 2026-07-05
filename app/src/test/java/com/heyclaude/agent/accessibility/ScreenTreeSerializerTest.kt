package com.heyclaude.agent.accessibility

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTreeSerializerTest {

    private fun node(
        id: Int,
        cls: String = "android.widget.Button",
        text: String? = null,
        desc: String? = null,
        clickable: Boolean = false,
        editable: Boolean = false
    ) = UiNode(id, cls, text, desc, 10, 20, 110, 80, clickable, editable, false, true)

    @Test
    fun emptyListReturnsError() {
        val json = ScreenTreeSerializer.toJson(emptyList())
        assertTrue(json.contains("\"error\""))
    }

    @Test
    fun includesTextDescBoundsAndFlags() {
        val json = ScreenTreeSerializer.toJson(listOf(node(0, text = "Search", clickable = true)))
        assertTrue(json.contains("\"cls\":\"Button\""))
        assertTrue(json.contains("\"text\":\"Search\""))
        assertTrue(json.contains("\"bounds\":[10,20,110,80]"))
        assertTrue(json.contains("\"clickable\":true"))
    }

    @Test
    fun truncatesLongText() {
        val long = "x".repeat(400)
        val json = ScreenTreeSerializer.toJson(listOf(node(0, text = long)))
        assertTrue("should truncate", json.contains("…"))
        assertTrue("shorter than original", json.length < long.length + 100)
    }

    @Test
    fun escapesQuotesAndNewlines() {
        val json = ScreenTreeSerializer.toJson(listOf(node(0, text = "a\"b\nc")))
        assertTrue(json.contains("a\\\"b\\nc"))
    }

    @Test
    fun assignsSequentialIds() {
        val json = ScreenTreeSerializer.toJson(listOf(node(0, text = "A"), node(1, text = "B")))
        assertEquals(0, json.indexOf("\"id\":0").let { if (it >= 0) 0 else -1 })
        assertTrue(json.contains("\"id\":0"))
        assertTrue(json.contains("\"id\":1"))
    }
}
