package com.heyclaude.agent

/** Intent actions/extras used to drive the agent service (also usable from adb for testing). */
object AgentIntents {
    const val ACTION_START = "com.heyclaude.agent.action.START"
    const val ACTION_STOP = "com.heyclaude.agent.action.STOP"
    const val ACTION_WAKE = "com.heyclaude.agent.action.WAKE"
    const val ACTION_RUN_COMMAND = "com.heyclaude.agent.action.RUN_COMMAND"
    const val EXTRA_COMMAND = "command"

    // Debug builds only: set the API key from adb for headless testing.
    const val ACTION_SET_API_KEY = "com.heyclaude.agent.action.SET_API_KEY"
    const val EXTRA_API_KEY = "key"

    // Debug builds only: log detected installed/running apps to logcat.
    const val ACTION_DUMP_APPS = "com.heyclaude.agent.action.DUMP_APPS"
}
