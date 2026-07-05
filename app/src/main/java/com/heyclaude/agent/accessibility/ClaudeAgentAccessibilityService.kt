package com.heyclaude.agent.accessibility

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Build
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

data class Screenshot(val base64Png: String, val width: Int, val height: Int)

data class ScreenSnapshot(
    val screenJson: String,
    val width: Int,
    val height: Int,
    val foregroundApp: String?,
    val nodes: List<UiNode>
)

/**
 * Reads the current screen (accessibility tree + optional screenshot) and exposes actions.
 * Registers a static instance so the in-process agent loop can reach it.
 */
class ClaudeAgentAccessibilityService : AccessibilityService() {

    lateinit var actions: AccessibilityActionExecutor
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        actions = AccessibilityActionExecutor(this)
        instanceFlow.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* perception is pull-based */ }

    override fun onInterrupt() { /* no-op */ }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instanceFlow.value === this) instanceFlow.value = null
        return super.onUnbind(intent)
    }

    fun screenWidth(): Int = resources.displayMetrics.widthPixels

    fun screenHeight(): Int = resources.displayMetrics.heightPixels

    /** The package name of the app currently in the foreground, if any. */
    fun foregroundPackage(): String? = rootInActiveWindow?.packageName?.toString()

    /** Flattens the active window into a compact JSON description. */
    fun captureScreen(): ScreenSnapshot {
        val root = rootInActiveWindow
        val nodes = mutableListOf<UiNode>()
        if (root != null) collect(root, nodes)
        return ScreenSnapshot(
            screenJson = ScreenTreeSerializer.toJson(nodes),
            width = screenWidth(),
            height = screenHeight(),
            foregroundApp = root?.packageName?.toString(),
            nodes = nodes
        )
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<UiNode>) {
        if (out.size >= MAX_NODES) return
        val bounds = Rect().also { node.getBoundsInScreen(it) }
        val text = node.text?.toString()
        val desc = node.contentDescription?.toString()
        val meaningful = node.isClickable || node.isEditable || node.isScrollable ||
            !text.isNullOrBlank() || !desc.isNullOrBlank()
        if (node.isVisibleToUser && bounds.width() > 0 && bounds.height() > 0 && meaningful) {
            out.add(
                UiNode(
                    id = out.size,
                    className = node.className?.toString() ?: "View",
                    text = text,
                    contentDescription = desc,
                    left = bounds.left, top = bounds.top, right = bounds.right, bottom = bounds.bottom,
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    enabled = node.isEnabled
                )
            )
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collect(child, out)
            if (out.size >= MAX_NODES) return
        }
    }

    /** Captures a downscaled PNG screenshot for vision. Reports original screen dimensions. */
    suspend fun takeScreenshotBase64(maxDim: Int = 1024): Screenshot? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val raw = try {
            captureRawBitmap()
        } catch (t: Throwable) {
            // Vision is best-effort: never let a screenshot failure kill the agent loop.
            android.util.Log.w("ClaudeAgentA11y", "Screenshot unavailable: ${t.message}")
            null
        } ?: return null
        return try {
            val (w, h) = raw.width to raw.height
            val scale = if (maxOf(w, h) > maxDim) maxDim.toFloat() / maxOf(w, h) else 1f
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(raw, (w * scale).toInt(), (h * scale).toInt(), true)
            } else raw
            val stream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, stream)
            if (scaled !== raw) scaled.recycle()
            Screenshot(Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP), w, h)
        } finally {
            raw.recycle()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureRawBitmap(): Bitmap? =
        suspendCancellableCoroutine { cont ->
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(result: ScreenshotResult) {
                        val buffer: HardwareBuffer = result.hardwareBuffer
                        val bitmap = try {
                            Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        } finally {
                            buffer.close()
                        }
                        if (cont.isActive) cont.resume(bitmap)
                    }

                    override fun onFailure(errorCode: Int) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            )
        }

    companion object {
        private const val MAX_NODES = 120
        private val instanceFlow = MutableStateFlow<ClaudeAgentAccessibilityService?>(null)

        val connected: StateFlow<ClaudeAgentAccessibilityService?> = instanceFlow
        fun current(): ClaudeAgentAccessibilityService? = instanceFlow.value
    }
}
