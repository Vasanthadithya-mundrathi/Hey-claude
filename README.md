# Hey Claude

Hey Claude is a prototype Android mobile agent that listens for "Hey Claude", captures a spoken or typed command, reads the current phone screen, and uses Claude through a bounded loop-based agent to operate other apps with visible, interruptible actions.

[Watch the demo video](media/demo-hey-claude.mp4)

## Project Description

Hey Claude solves a practical mobile automation problem: phones have powerful apps, but users still need to manually jump between screens, identify controls, type text, and recover from mistakes. This project turns an Android device into a voice-driven assistant that can perceive the current screen, reason about the next step, execute a single safe action, observe the result, and repeat until the task is complete. The approach is unique because it builds a userspace mobile agent without OS-level privileges: it combines wake-word detection, a foreground service, a floating overlay, Android AccessibilityService screen reading, optional screenshots, installed-app inventory, and Anthropic Claude tool calls into a transparent loop where every action is shown before it happens and can be stopped instantly.

For judges: the innovation is the loop-based mobile agent design, not a one-shot chatbot. The technical complexity comes from coordinating Android background execution rules, microphone capture, overlay windows, accessibility trees, screenshots, app launching, encrypted secret storage, and structured AI tool use inside a responsive service. The real-world impact is hands-free assistance for everyday phone workflows such as opening apps, searching, taking notes, navigating settings, or helping users who benefit from reduced touch interaction. The AI implementation quality is centered on constrained tools, compact screen context, one action per turn, explicit status messages, and hard safety caps of 15 steps or 90 seconds.

## How It Works

Hey Claude uses a perceive -> decide -> act -> observe loop:

1. A foreground service keeps the wake listener active and shows a persistent notification.
2. The offline keyword spotter detects "Hey Claude" or the user triggers the agent manually.
3. A floating overlay appears with listening, thinking, acting, done, error, and STOP states.
4. SpeechRecognizer captures the command, with a typed-command fallback for emulator testing.
5. AccessibilityService captures a compact JSON screen tree and optional screenshot.
6. AppInventory lists launchable and recently-used apps for Claude.
7. Claude receives the user command, app list, screen tree, optional image, and prior action results.
8. Claude returns exactly one tool call with a short user-facing status.
9. The overlay displays the action, AccessibilityService executes it, and the loop observes the next screen.
10. The loop ends when Claude calls `done`, the user presses STOP, an error occurs, or the step/time cap is reached.

## Implemented Features

- Claude-themed Android setup screen built with Jetpack Compose.
- Permission checklist for microphone, notifications, overlay, accessibility, and optional usage access.
- Encrypted Anthropic API key storage with AndroidX Security Crypto.
- Foreground microphone service with persistent "Hey Claude is active" notification.
- Offline wake phrase detection using sherpa-onnx keyword spotting.
- Floating WindowManager overlay with visible status, typed-command fallback, and always-visible STOP.
- Accessibility screen perception through a compact node serializer.
- Optional Android API 30+ screenshot capture for vision context, without MediaProjection.
- Accessibility-driven actions: tap by node id, tap coordinates, type text, swipe, press enter, back, and home.
- Installed app inventory and direct app launching by package name.
- Claude Messages API client with structured tool definitions.
- Loop-based `AgentLoop` with one tool call per turn, action result feedback, 15-step cap, and 90-second cap.
- ADB/debug triggers for emulator demos where microphone or speech services are unreliable.

## AI Implementation

The AI layer is implemented with Anthropic Claude through the Messages API. Hey Claude does not ask the model to produce free-form automation scripts. Instead, it supplies a strict tool schema and forces one action per turn:

- `tap_id(id)` for the preferred exact accessibility-node tap.
- `tap(x, y)` for raw screen-coordinate taps only when necessary.
- `type_text(text)` for focused text fields.
- `swipe(x1, y1, x2, y2)` for scroll and gesture movement.
- `open_app(package_name)` for direct app launch from the app inventory.
- `press_enter()` for search/go/submit after typing.
- `go_back()` and `go_home()` for system navigation.
- `done(summary)` when the task is complete or blocked.

Each tool requires a short `status` string that is shown in the overlay. The model is instructed to prefer accessibility node ids over guessed coordinates, avoid repeating failed actions, use direct app launching instead of hunting on the home screen, and stop when blocked. This makes the agent inspectable and safer than an invisible automation loop.

## Technologies, Frameworks, And Libraries

- Kotlin
- Android SDK, min SDK 29
- Jetpack Compose
- Material 3
- AndroidX Core KTX
- AndroidX Lifecycle Service and Runtime KTX
- AndroidX Activity Compose
- AndroidX Security Crypto
- Kotlin Coroutines
- Kotlinx Serialization JSON
- OkHttp
- Anthropic Claude Messages API
- Android AccessibilityService
- Android WindowManager overlays
- Android SpeechRecognizer
- Android AudioRecord
- Android UsageStatsManager
- Android foreground services and notification channels
- sherpa-onnx keyword spotting through `com.bihe0832.android:lib-sherpa-onnx`
- Gradle Kotlin DSL
- JUnit dependency for unit tests

## Architecture

```text
Wake word / manual trigger
        |
        v
HeyClaudeService foreground service
        |
        +--> OverlayController
        +--> SpeechCommandRecognizer
        +--> SherpaWakeWordEngine
        |
        v
AgentLoop
        |
        +--> ClaudeAgentAccessibilityService captures screen tree and screenshot
        +--> AppInventory lists and launches apps
        +--> ClaudeAgentClient sends tool-constrained turn to Claude
        +--> AccessibilityActionExecutor performs one Android action
        |
        v
Observe next screen and repeat until done, stopped, failed, timed out, or capped
```

## Repository Structure

```text
app/src/main/java/com/heyclaude/agent/
  MainActivity.kt                         Compose setup screen
  wake/HeyClaudeService.kt                Foreground service and orchestration
  wake/SherpaWakeWordEngine.kt            Offline wake phrase listener
  overlay/OverlayController.kt            Floating overlay UI
  speech/SpeechCommandRecognizer.kt       Spoken command capture
  accessibility/                          Screen capture and actions
  apps/AppInventory.kt                    Installed/recent app context
  claude/ClaudeAgentClient.kt             Anthropic API wrapper
  claude/ClaudeToolSchema.kt              Tool-call schema and parser
  agent/AgentLoop.kt                      Bounded loop-based mobile agent
  security/ApiKeyStore.kt                 Encrypted API key storage
  settings/AgentSettings.kt               Model and vision settings

app/src/main/assets/kws/                  Offline keyword spotting assets
media/demo-hey-claude.mp4                 Demo video
```

## Build

From the repository root, use Java 17 and the Android SDK:

```zsh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew :app:assembleDebug
```

Install on a connected Android device:

```zsh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## First Run

1. Open Hey Claude.
2. Grant microphone, notifications, display-over-apps, and accessibility permissions.
3. Optionally grant usage access so the agent can include recently-used apps.
4. Paste an Anthropic API key and save it. The key is stored locally with encrypted preferences.
5. Press Start listening.
6. Say "Hey Claude" or use the notification/manual trigger.

## Emulator And Demo Commands

Speech recognition and microphone input can be unreliable on emulators. The app includes debug-friendly ADB paths:

```zsh
adb shell am broadcast -n com.heyclaude.agent/.wake.WakeTriggerReceiver \
  -a com.heyclaude.agent.action.WAKE
```

Run a command directly:

```zsh
adb shell am broadcast -n com.heyclaude.agent/.wake.WakeTriggerReceiver \
  -a com.heyclaude.agent.action.RUN_COMMAND \
  --es command "open the settings app"
```

## Safety And Limits

- Every model action is shown in the overlay before execution.
- STOP cancels the current run immediately.
- The loop is capped at 15 steps and 90 seconds.
- Screen content is not persisted to disk.
- The Anthropic API key is not hardcoded and should never be committed.
- Banking, payments, and hardened apps are intentionally out of scope because they may block accessibility-driven automation.
- This is a sideloaded prototype, not a Play Store production app.

## Judging Criteria Summary

**Innovation:** A loop-based Android agent that uses regular userspace APIs instead of privileged OS integration, while remaining visible and interruptible.

**Technical complexity:** The project coordinates audio wake detection, foreground services, overlay windows, accessibility perception, screenshots, speech recognition, app inventory, structured AI tools, encrypted storage, and Android permission flows.

**Real-world impact:** It demonstrates a path toward hands-free mobile assistance for repetitive phone tasks, accessibility support, and faster cross-app workflows on everyday Android devices.

**AI quality:** Claude receives grounded screen context and a constrained tool schema, takes one action at a time, receives action-result feedback, and is limited by clear stop conditions and safety rules.
