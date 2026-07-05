package com.heyclaude.agent.overlay

sealed interface OverlayState {
    data object Hidden : OverlayState
    data class Listening(val partial: String = "") : OverlayState
    data class Thinking(val status: String) : OverlayState
    data class Acting(val actionText: String) : OverlayState
    data class Done(val summary: String) : OverlayState
    data class Error(val message: String) : OverlayState
}
