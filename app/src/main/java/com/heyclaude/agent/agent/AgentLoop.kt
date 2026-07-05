package com.heyclaude.agent.agent

import android.os.SystemClock
import android.util.Log
import com.heyclaude.agent.accessibility.ClaudeAgentAccessibilityService
import com.heyclaude.agent.accessibility.ScreenSnapshot
import com.heyclaude.agent.apps.AppInventory
import com.heyclaude.agent.apps.OpenAppResult
import com.heyclaude.agent.claude.ClaudeAgentClient
import com.heyclaude.agent.claude.ClaudeApiException
import com.heyclaude.agent.claude.ClaudeToolCall
import com.heyclaude.agent.overlay.OverlayState
import com.heyclaude.agent.settings.AgentSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.coroutines.coroutineContext

/** Runs the bounded perceive → decide → act loop until done, cancelled, or capped. */
class AgentLoop(
    private val client: ClaudeAgentClient,
    private val appInventory: AppInventory,
    private val settings: AgentSettings,
    private val apiKey: String,
    private val onState: (OverlayState) -> Unit
) {
    private val apps by lazy { appInventory.launchableApps() }
    private var lastNodes: List<com.heyclaude.agent.accessibility.UiNode> = emptyList()

    suspend fun run(command: String) {
        val service = ClaudeAgentAccessibilityService.current()
        if (service == null) {
            onState(OverlayState.Error("Accessibility service is not connected. Enable it in Settings."))
            return
        }
        if (apiKey.isBlank()) {
            onState(OverlayState.Error("No API key set. Add your Anthropic key in Hey Claude settings."))
            return
        }

        val history = mutableListOf<JsonElement>()
        onState(OverlayState.Thinking("Reading the screen…"))
        val firstSnapshot = service.captureScreen()
        lastNodes = firstSnapshot.nodes
        val firstShot = if (settings.useScreenshots) service.takeScreenshotBase64() else null
        history.add(userMessage(firstUserBlocks(command, firstSnapshot, firstShot?.base64Png)))

        val start = SystemClock.elapsedRealtime()

        for (stepIndex in 1..AgentSettings.MAX_STEPS) {
            coroutineContext.ensureActive()
            if (SystemClock.elapsedRealtime() - start > AgentSettings.MAX_DURATION_MS) {
                onState(OverlayState.Done("Stopped: reached the 90-second limit after ${stepIndex - 1} steps."))
                return
            }

            onState(OverlayState.Thinking("Thinking… (step $stepIndex)"))
            val turn = try {
                client.requestTurn(apiKey, settings.model, systemPrompt(), JsonArray(history))
            } catch (e: ClaudeApiException) {
                onState(OverlayState.Error(e.message ?: "Claude API error"))
                return
            }

            onState(OverlayState.Thinking(turn.step.status.ifBlank { "Working…" }))
            Log.i(TAG, "step $stepIndex: ${turn.step.status} | ${turn.step.toolCall}")
            history.add(assistantMessage(turn.assistantContent))

            val call = turn.step.toolCall
            if (call is ClaudeToolCall.Done) {
                onState(OverlayState.Done(call.summary.ifBlank { turn.step.status }))
                return
            }

            coroutineContext.ensureActive()
            onState(OverlayState.Acting(actionText(call)))
            val result = execute(service, call)

            delay(SETTLE_MS)
            coroutineContext.ensureActive()

            val snapshot = service.captureScreen()
            lastNodes = snapshot.nodes
            val shot = if (settings.useScreenshots) service.takeScreenshotBase64() else null
            history.add(userMessage(toolResultBlocks(turn.toolUseId, result, snapshot, shot?.base64Png)))
        }

        onState(OverlayState.Done("Stopped: reached the ${AgentSettings.MAX_STEPS}-step limit."))
    }

    private suspend fun execute(service: ClaudeAgentAccessibilityService, call: ClaudeToolCall): String =
        when (call) {
            is ClaudeToolCall.TapId -> {
                val node = lastNodes.firstOrNull { it.id == call.id }
                if (node == null) "No element with id ${call.id} on screen. Re-read the SCREEN list."
                else if (service.actions.tap(node.centerX, node.centerY))
                    "Tapped ${node.text ?: node.contentDescription ?: node.className} (id ${call.id})."
                else "Tap on id ${call.id} failed."
            }
            is ClaudeToolCall.Tap ->
                if (service.actions.tap(call.x, call.y)) "Tapped (${call.x}, ${call.y})."
                else "Tap at (${call.x}, ${call.y}) failed."
            is ClaudeToolCall.TypeText ->
                if (service.actions.typeText(call.text)) "Typed the text."
                else "Typing failed — no focused text field. Tap a field first."
            is ClaudeToolCall.Swipe ->
                if (service.actions.swipe(call.x1, call.y1, call.x2, call.y2)) "Swiped."
                else "Swipe failed."
            is ClaudeToolCall.OpenApp -> when (val r = appInventory.openApp(call.packageName)) {
                is OpenAppResult.Opened -> "Opened ${call.packageName}."
                is OpenAppResult.AppNotFound ->
                    "No installed app with package '${r.query}'. Pick one from the app list."
            }
            ClaudeToolCall.PressEnter ->
                if (service.actions.pressEnter()) "Submitted (pressed Enter)."
                else "Couldn't submit — no focused text field. Tap the field first."
            ClaudeToolCall.GoBack -> if (service.actions.goBack()) "Pressed Back." else "Back failed."
            ClaudeToolCall.GoHome -> if (service.actions.goHome()) "Went home." else "Home failed."
            is ClaudeToolCall.Done -> "Done."
        }

    private fun actionText(call: ClaudeToolCall): String = when (call) {
        is ClaudeToolCall.TapId -> {
            val node = lastNodes.firstOrNull { it.id == call.id }
            "Tapping ${node?.text ?: node?.contentDescription ?: "id ${call.id}"}"
        }
        is ClaudeToolCall.Tap -> "Tapping (${call.x}, ${call.y})"
        is ClaudeToolCall.TypeText -> "Typing: \"${call.text.take(40)}\""
        is ClaudeToolCall.Swipe -> "Swiping"
        is ClaudeToolCall.OpenApp -> "Opening ${appLabel(call.packageName)}"
        ClaudeToolCall.PressEnter -> "Submitting"
        ClaudeToolCall.GoBack -> "Going back"
        ClaudeToolCall.GoHome -> "Going home"
        is ClaudeToolCall.Done -> "Finishing up"
    }

    private fun appLabel(pkg: String): String =
        apps.firstOrNull { it.packageName == pkg }?.label ?: pkg

    private fun systemPrompt(): String = """
        You are Hey Claude, an on-device Android agent. You control the phone to complete the user's
        spoken command by reading the screen and issuing exactly one tool call per turn.

        Each turn you receive: the current screen as a compact JSON list of nodes (with pixel bounds
        [left,top,right,bottom]) and, when available, a screenshot of the same screen. The screen's
        pixel dimensions (width x height) are stated in each SCREEN message; all coordinates you emit
        must be in that original pixel space. To tap an element, tap the CENTER of its bounds.

        Rules:
        - To TAP something, ALWAYS prefer tap_id with the "id" from the SCREEN list — it hits the exact
          element. Only use raw tap(x,y) for something visible in the screenshot but missing from the
          SCREEN list. Never guess coordinates when the element is in the list.
        - Use open_app (with an exact package_name from the app list) to launch apps. Do not tap around
          the home screen looking for icons. The app is already open if it's the CURRENT FOREGROUND APP.
        - To enter text: tap the field, then type_text, then press_enter to SUBMIT (search/go). Typing
          alone never submits — you must press_enter (or tap a visible Go/Search button).
        - The SCREEN list already excludes the Hey Claude overlay, so never try to tap or dismiss it.
        - CRITICAL — do not repeat a failed action. If the screen after your action looks the same as
          before (e.g. your typed text did not appear, or the field is still empty), the action did NOT
          work: try a DIFFERENT target coordinate (use the screenshot + node bounds), or a different
          approach. Never repeat the identical tap/type more than once.
        - Keep the "status" field short and user-facing (e.g. "Opening Chrome", "Searching the web").
        - Call done as soon as the task is complete OR if you are blocked or stuck repeating yourself.
        - Prefer the accessibility node list for exact targets; use the screenshot for layout/context.
        Be efficient: you have at most ${AgentSettings.MAX_STEPS} steps.
    """.trimIndent()

    private fun firstUserBlocks(command: String, snapshot: ScreenSnapshot, imageB64: String?): JsonArray {
        val appList = apps.take(MAX_APPS).joinToString("\n") { "${it.label} => ${it.packageName}" }
        val running = runCatching { appInventory.recentApps(System.currentTimeMillis()) }.getOrDefault(emptyList())
        val header = buildString {
            append("USER COMMAND: ").append(command).append("\n\n")
            append("INSTALLED APPS (label => package):\n").append(appList).append("\n\n")
            if (running.isNotEmpty()) {
                append("RECENTLY RUNNING APPS (most recent first):\n")
                append(running.joinToString("\n") { "${it.label} => ${it.packageName}" })
                append("\n\n")
            }
            append(screenText(snapshot))
        }
        return contentBlocks(header, imageB64)
    }

    private fun toolResultBlocks(
        toolUseId: String,
        result: String,
        snapshot: ScreenSnapshot,
        imageB64: String?
    ): JsonArray {
        val inner = contentBlocks("ACTION RESULT: $result\n\n${screenText(snapshot)}", imageB64)
        return buildJsonArray {
            add(buildJsonObject {
                put("type", "tool_result")
                put("tool_use_id", toolUseId)
                put("content", inner)
            })
        }
    }

    private fun screenText(snapshot: ScreenSnapshot): String {
        val app = snapshot.foregroundApp ?: "unknown"
        return "CURRENT FOREGROUND APP: $app\nSCREEN (${snapshot.width} x ${snapshot.height} px):\n${snapshot.screenJson}"
    }

    private fun contentBlocks(text: String, imageB64: String?): JsonArray = buildJsonArray {
        add(buildJsonObject { put("type", "text"); put("text", text) })
        if (imageB64 != null) {
            add(buildJsonObject {
                put("type", "image")
                putJsonObject("source") {
                    put("type", "base64")
                    put("media_type", "image/png")
                    put("data", imageB64)
                }
            })
        }
    }

    private fun userMessage(content: JsonArray): JsonElement = buildJsonObject {
        put("role", "user")
        put("content", content)
    }

    private fun assistantMessage(content: JsonArray): JsonElement = buildJsonObject {
        put("role", "assistant")
        put("content", content)
    }

    companion object {
        private const val TAG = "HeyClaudeAgent"
        private const val SETTLE_MS = 750L
        private const val MAX_APPS = 60
    }
}
