package com.jarvis.assistant.vision

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Draggable floating Jarvis button shown over other apps while Screen Vision is active.
 * Captures ONE frame strictly on user tap (Explain / Translate / Summarise / Ask) and displays
 * the answer inside a sleek overlay card. Never taps or types in other apps, never saves screenshots.
 */
class FloatingJarvisOverlay(
    private val context: Context,
    private val analyzer: ImageVisionAnalyzer,
    private val onCaptureFrame: () -> Bitmap?,
    private val onStopLooking: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var stateJob: kotlinx.coroutines.Job? = null
    private var panelStatusView: TextView? = null

    private var bubbleView: View? = null
    private var panelView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var shown = false

    @SuppressLint("ClickableViewAccessibility")
    fun show() {
        mainHandler.post {
            if (shown) return@post
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
            val size = dp(52)
            val params = WindowManager.LayoutParams(
                size,
                size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = dp(18)
                y = dp(240)
            }

            val badge = TextView(context).apply {
                text = "J"
                setTextColor(Color.BLACK)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Typeface.MONOSPACE
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                    setStroke(dp(1), Color.parseColor("#333333"))
                }
                elevation = dp(6).toFloat()
            }

            var initialX = 0
            var initialY = 0
            var touchX = 0f
            var touchY = 0f
            var moved = false

            badge.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        runCatching { wm.updateViewLayout(badge, params) }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) togglePanel()
                        true
                    }
                    else -> false
                }
            }

            bubbleParams = params
            bubbleView = badge
            runCatching { wm.addView(badge, params) }
            shown = true
            startObservingRuntimeState(badge)
        }
    }

    private fun startObservingRuntimeState(badge: TextView) {
        stateJob?.cancel()
        stateJob = scope.launch {
            com.jarvis.assistant.service.JarvisRuntimeState.state.collect { snap ->
                val ringColor = when (snap.phase) {
                    com.jarvis.assistant.service.AssistantPhase.LISTENING -> Color.parseColor("#38BDF8")
                    com.jarvis.assistant.service.AssistantPhase.EXECUTING,
                    com.jarvis.assistant.service.AssistantPhase.VERIFYING,
                    com.jarvis.assistant.service.AssistantPhase.THINKING -> Color.parseColor("#F59E0B")
                    com.jarvis.assistant.service.AssistantPhase.WAITING_CONFIRM,
                    com.jarvis.assistant.service.AssistantPhase.PAUSED -> Color.parseColor("#A855F7")
                    com.jarvis.assistant.service.AssistantPhase.SPEAKING,
                    com.jarvis.assistant.service.AssistantPhase.DONE -> Color.parseColor("#34D399")
                    com.jarvis.assistant.service.AssistantPhase.ERROR -> Color.parseColor("#F87171")
                    com.jarvis.assistant.service.AssistantPhase.CANCELLED,
                    com.jarvis.assistant.service.AssistantPhase.STANDBY -> Color.parseColor("#333333")
                }
                (badge.background as? GradientDrawable)?.setStroke(dp(2), ringColor)
                panelStatusView?.text = "JARVIS · ${snap.phase.label.uppercase()} · ${snap.statusText}"
            }
        }
    }

    fun hide() {
        stateJob?.cancel()
        stateJob = null
        scope.cancel()
        mainHandler.post {
            hidePanelInternal()
            bubbleView?.let { v -> runCatching { wm.removeView(v) } }
            bubbleView = null
            panelStatusView = null
            shown = false
        }
    }

    private fun togglePanel() {
        if (panelView != null) {
            hidePanelInternal()
        } else {
            showPanel()
        }
    }

    private fun hidePanelInternal() {
        panelStatusView = null
        panelView?.let { v -> runCatching { wm.removeView(v) } }
        panelView = null
    }

    private fun showPanel() {
        val params = WindowManager.LayoutParams(
            (context.resources.displayMetrics.widthPixels * 0.9f).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(Color.parseColor("#F20A0A0A"))
                setStroke(dp(1), Color.parseColor("#333333"))
            }
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val currentSnap = com.jarvis.assistant.service.JarvisRuntimeState.state.value
        val title = TextView(context).apply {
            text = "JARVIS · ${currentSnap.phase.label.uppercase()} · ${currentSnap.statusText}"
            setTextColor(Color.WHITE)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        panelStatusView = title
        val stopBtn = chip("stop looking", highlighted = false) {
            onStopLooking()
        }
        val closeBtn = chip("×", highlighted = false) {
            hidePanelInternal()
        }
        header.addView(title)
        header.addView(stopBtn)
        header.addView(space(6))
        header.addView(closeBtn)
        container.addView(header)

        // Result text area
        val answerText = TextView(context).apply {
            text = "Tap an action below to read this screen (only one frame is sent when you ask)."
            setTextColor(Color.parseColor("#CCCCCC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(10), 0, dp(10))
        }
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, dp(4), 0, dp(8))
            }
            addView(answerText)
        }
        container.addView(scroll)

        fun ask(prompt: String) {
            answerText.text = "Analyzing current screen..."
            val frame = onCaptureFrame()
            if (frame == null) {
                answerText.text = "Couldn't capture the current screen. Make sure Screen Vision is active."
                return
            }
            scope.launch {
                try {
                    val result = analyzer.analyzeBitmap(frame, prompt, isScreenCapture = true)
                    answerText.text = result.answerText
                } finally {
                    frame.recycle()
                }
            }
        }

        // Quick action chips
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }
        actions.addView(chip("Explain", true) { ask("Explain what is on this screen clearly and concisely.") })
        actions.addView(space(6))
        actions.addView(chip("Translate", false) { ask("Translate the text on this screen into simple English/Marathi/Hindi as helpful.") })
        actions.addView(space(6))
        actions.addView(chip("Summarise", false) { ask("Summarise the key points and any text on this screen.") })
        container.addView(actions)

        // Agent takeover controls: Pause / Take Over / Resume / Abort (wired to AgentExecutionBus).
        val agentControls = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
            setPadding(0, dp(8), 0, 0)
        }
        agentControls.addView(chip("Pause", false) {
            com.jarvis.assistant.agent.AgentExecutionBus.requestPause()
            answerText.text = "Task paused. Tap Resume when ready."
        })
        agentControls.addView(space(5))
        agentControls.addView(chip("Take Over", false) {
            com.jarvis.assistant.agent.AgentExecutionBus.requestTakeover()
            answerText.text = "You have control (CAPTCHA/2FA/login). Tap Resume when done."
        })
        agentControls.addView(space(5))
        agentControls.addView(chip("Resume", true) {
            com.jarvis.assistant.agent.AgentExecutionBus.requestResume()
            answerText.text = "Resuming task..."
        })
        agentControls.addView(space(5))
        agentControls.addView(chip("Abort", false) {
            com.jarvis.assistant.agent.AgentExecutionBus.requestAbort()
            answerText.text = "Task aborted."
        })
        container.addView(agentControls)

        // Custom question row
        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val input = EditText(context).apply {
            hint = "Ask about this screen..."
            setHintTextColor(Color.parseColor("#777777"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setSingleLine(true)
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#1A1A1A"))
                setStroke(dp(1), Color.parseColor("#333333"))
            }
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sendBtn = chip("Ask", true) {
            val q = input.text?.toString()?.trim().orEmpty()
            if (q.isNotEmpty()) {
                input.setText("")
                ask(q)
            }
        }
        inputRow.addView(input)
        inputRow.addView(space(8))
        inputRow.addView(sendBtn)
        container.addView(inputRow)

        panelView = container
        runCatching { wm.addView(container, params) }
    }

    private fun chip(label: String, highlighted: Boolean, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            setTextColor(if (highlighted) Color.BLACK else Color.WHITE)
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(if (highlighted) Color.WHITE else Color.parseColor("#1F1F1F"))
                setStroke(dp(1), if (highlighted) Color.WHITE else Color.parseColor("#444444"))
            }
            setOnClickListener { onClick() }
        }

    private fun space(dpWidth: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(dpWidth), 1)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
}
