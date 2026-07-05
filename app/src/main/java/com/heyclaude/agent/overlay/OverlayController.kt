package com.heyclaude.agent.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import kotlin.math.abs
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A floating, Claude-themed status card drawn with WindowManager. Shows listening/thinking/acting/
 * done/error states, a typed-command fallback, and an always-visible STOP control.
 */
class OverlayController(private val context: Context) {

    var onStop: () -> Unit = {}
    var onCommand: (String) -> Unit = {}
    var onDismiss: () -> Unit = {}
    var onBubbleTap: () -> Unit = {}

    private var bubble: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    private val main = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var root: FrameLayout? = null
    private var cardParams: WindowManager.LayoutParams? = null
    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var inputRow: LinearLayout
    private lateinit var commandInput: EditText
    private lateinit var actionButton: Button

    private var current: OverlayState = OverlayState.Hidden

    private val cream = Color.parseColor("#FAF9F5")
    private val ink = Color.parseColor("#262624")
    private val inkSoft = Color.parseColor("#3D3D3A")
    private val coral = Color.parseColor("#D97757")
    private val muted = Color.parseColor("#6E6E68")

    fun setState(state: OverlayState) = main.post {
        if (state is OverlayState.Hidden) {
            removeView()
            return@post
        }
        ensureView()
        current = state
        render(state)
    }

    fun hide() = main.post { removeView() }

    /**
     * Shows a small always-on floating bubble. Keeping a visible overlay window makes the app count
     * as "visible", which keeps the microphone alive in the background so wake detection works while
     * you're in other apps. Tapping it triggers listening (tap-to-talk).
     */
    fun showBubble() = main.post {
        if (bubble != null) return@post
        val dot = TextView(context).apply {
            text = "✳"
            setTextColor(coral)
            textSize = 22f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(cream)
                setStroke(dp(2), coral)
            }
            val size = dp(48)
            layoutParams = ViewGroup.LayoutParams(size, size)
            elevation = dp(8).toFloat()
        }
        val holder = FrameLayout(context).apply {
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(dot)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = context.resources.displayMetrics.widthPixels - dp(66)
            y = dp(120)
        }
        // Drag to move; tap (no drag) to talk.
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        holder.setOnTouchListener(object : View.OnTouchListener {
            private var downRawX = 0f
            private var downRawY = 0f
            private var startX = 0
            private var startY = 0
            private var moved = false

            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = e.rawX; downRawY = e.rawY
                        startX = params.x; startY = params.y
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = e.rawX - downRawX
                        val dy = e.rawY - downRawY
                        if (abs(dx) > slop || abs(dy) > slop) moved = true
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        runCatching { windowManager.updateViewLayout(holder, params) }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) onBubbleTap()
                        return true
                    }
                }
                return false
            }
        })
        runCatching { windowManager.addView(holder, params) }
        bubble = holder
        bubbleParams = params
    }

    fun hideBubble() = main.post {
        bubble?.let { runCatching { windowManager.removeView(it) } }
        bubble = null
        bubbleParams = null
    }

    private fun render(state: OverlayState) {
        when (state) {
            is OverlayState.Listening -> applyWindowFlags(touchable = true, focusable = true)
            is OverlayState.Thinking, is OverlayState.Acting -> applyWindowFlags(touchable = false, focusable = false)
            else -> applyWindowFlags(touchable = true, focusable = false)
        }
        when (state) {
            OverlayState.Hidden -> return
            is OverlayState.Listening -> {
                titleView.text = "Listening…"
                statusView.text = if (state.partial.isBlank()) {
                    "Speak your command… (or type it below)"
                } else {
                    "🎙 ${state.partial}"
                }
                inputRow.visibility = View.VISIBLE
                actionButton.text = "STOP"
            }
            is OverlayState.Thinking -> {
                titleView.text = "Hey Claude"
                statusView.text = state.status
                inputRow.visibility = View.GONE
                actionButton.text = "STOP"
            }
            is OverlayState.Acting -> {
                titleView.text = "Acting"
                statusView.text = "● ${state.actionText}"
                inputRow.visibility = View.GONE
                actionButton.text = "STOP"
            }
            is OverlayState.Done -> {
                titleView.text = "Done"
                statusView.text = "✓ ${state.summary}"
                inputRow.visibility = View.GONE
                actionButton.text = "Close"
            }
            is OverlayState.Error -> {
                titleView.text = "Problem"
                statusView.text = "⚠ ${state.message}"
                inputRow.visibility = View.GONE
                actionButton.text = "Close"
            }
        }
    }

    private fun ensureView() {
        if (root != null) return
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GradientDrawable().apply {
                setColor(cream)
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), Color.parseColor("#E5E1D6"))
            }
            elevation = dp(10).toFloat()
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val spark = TextView(context).apply {
            text = "✳"
            setTextColor(coral)
            textSize = 20f
            setPadding(0, 0, dp(8), 0)
        }
        titleView = TextView(context).apply {
            text = "Hey Claude"
            setTextColor(ink)
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        actionButton = Button(context).apply {
            text = "STOP"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(coral)
                cornerRadius = dp(18).toFloat()
            }
            setPadding(dp(18), dp(6), dp(18), dp(6))
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { onActionButton() }
        }
        header.addView(spark)
        header.addView(titleView)
        header.addView(actionButton)

        statusView = TextView(context).apply {
            text = ""
            setTextColor(inkSoft)
            textSize = 15f
            setPadding(0, dp(12), 0, 0)
        }

        inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
            visibility = View.GONE
        }
        commandInput = EditText(context).apply {
            hint = "Type a command…"
            setHintTextColor(muted)
            setTextColor(ink)
            textSize = 15f
            setBackgroundColor(Color.parseColor("#F0EEE6"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            imeOptions = EditorInfo.IME_ACTION_SEND
            setSingleLine(true)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnEditorActionListener { _, _, _ -> submitTyped(); true }
        }
        val sendButton = Button(context).apply {
            text = "Send"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(ink)
                cornerRadius = dp(18).toFloat()
            }
            setPadding(dp(16), dp(6), dp(16), dp(6))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.leftMargin = dp(8)
            layoutParams = lp
            setOnClickListener { submitTyped() }
        }
        inputRow.addView(commandInput)
        inputRow.addView(sendButton)

        card.addView(header)
        card.addView(statusView)
        card.addView(inputRow)

        val container = FrameLayout(context).apply {
            setPadding(dp(14), 0, dp(14), 0)
            addView(
                card,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            // Anchor at the bottom so the card doesn't intercept the agent's taps on the app above.
            gravity = Gravity.BOTTOM
            y = dp(24)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        windowManager.addView(container, params)
        root = container
        cardParams = params
    }

    /**
     * Controls how the card window behaves per state:
     *  - focusable ONLY while Listening (so the type box + keyboard work). Otherwise NOT focusable,
     *    so it never becomes the "active window" — critical so the agent's perception reads the
     *    target app via rootInActiveWindow, not our own overlay.
     *  - touchable except while acting, so injected taps pass through to the app underneath.
     */
    private fun applyWindowFlags(touchable: Boolean, focusable: Boolean) {
        val params = cardParams ?: return
        var flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (!focusable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (params.flags == flags) return
        params.flags = flags
        root?.let { runCatching { windowManager.updateViewLayout(it, params) } }
    }

    private fun onActionButton() {
        when (current) {
            is OverlayState.Done, is OverlayState.Error -> onDismiss()
            else -> onStop()
        }
    }

    private fun submitTyped() {
        val text = commandInput.text?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) {
            hideKeyboard()
            commandInput.setText("")
            onCommand(text)
        }
    }

    private fun showKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(commandInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(commandInput.windowToken, 0)
    }

    private fun removeView() {
        root?.let {
            runCatching { windowManager.removeView(it) }
            root = null
        }
        cardParams = null
        current = OverlayState.Hidden
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
