# IBM Bob Usage in Hey Claude

## Overview

IBM Bob was used as a **development copilot** while building Hey Claude, an Android accessibility agent. It helped accelerate unfamiliar Kotlin and Android work, reason through implementation choices, diagnose build and dependency issues, plan safer agent behavior, iterate on testing, and document the project.

IBM Bob is **not** the runtime reasoning model in Hey Claude. At runtime, the app sends requests to Anthropic Claude using the user's own API key (BYOK). The developer reviewed, adapted, and tested the development guidance and code suggestions before incorporating them into the project.

## How IBM Bob Supported Development

### 1. Kotlin and Android learning

Kotlin and native Android development were new territory for this project. IBM Bob helped explain Kotlin idioms, coroutines, Android component lifecycles, permissions, and service behavior in the context of the code being built. This shortened the feedback loop between learning a concept and applying it to a working implementation.

### 2. Gradle and dependency debugging

Early builds failed because of dependency-version conflicts and package configuration problems. IBM Bob was used to interpret build errors, compare compatible dependency combinations, and suggest focused Gradle and Android configuration changes. Each proposed change was validated through a fresh build rather than accepted blindly.

### 3. Architecture planning

IBM Bob helped reason about the separation of responsibilities across the app's core components:

- an Android `AccessibilityService` for observing and acting on visible user-interface elements;
- a foreground service for the persistent, user-visible background experience; and
- on-device wake-word detection using `sherpa-onnx` keyword spotting.

This planning kept speech activation, agent reasoning, and device interaction distinct enough to debug and evolve independently.

### 4. Action model and device interaction

IBM Bob assisted with analysis of the action schema used to translate a model response into a controlled Android action. The implemented action surface includes:

- taps resolved by accessibility node ID when available;
- pixel-coordinate taps when a reliable node target is unavailable;
- text entry;
- swipe gestures;
- app launching; and
- Enter, Back, and Home actions.

The agent executes **one action per turn**, then observes the updated interface before deciding on the next action. IBM Bob helped evaluate this observe-act loop and its failure cases, including stale UI state and imprecise targeting.

### 5. Safety and bounded execution

Unbounded retries could consume API credits and leave the agent stuck on an impossible task. IBM Bob was used to analyze guardrails and failure handling. The implemented controls include:

- a maximum of **15 action steps** per task;
- a maximum runtime of **90 seconds** per task; and
- a persistent overlay **STOP** control that lets the user immediately interrupt execution.

These safeguards make behavior more predictable, cost-aware, and user-controlled.

### 6. BYOK and credential handling

IBM Bob helped review the bring-your-own-key onboarding flow. Users provide their own Anthropic API key, which is stored using encrypted Android storage rather than being hardcoded into the application. This makes the project shareable while keeping runtime credentials under the user's control.

### 7. Testing, iteration, and documentation

IBM Bob supported iterative testing by helping turn observed failures into smaller test cases, suggesting checks after service and action changes, and improving explanations of technical decisions. It was also used to organize project documentation, including the distinction between development assistance and runtime AI behavior.

## Runtime Model Disclosure

IBM Bob's role was limited to the **development workflow** described above. It does not receive the user's live commands and does not generate the app's runtime actions. Hey Claude's runtime reasoning uses **Anthropic Claude**, authenticated with the user's BYOK credential.

## Human Responsibility

All architecture choices, integrations, safety limits, testing decisions, and final code changes remained the developer's responsibility. AI-generated guidance was treated as a starting point and was reviewed and verified against actual Android behavior.
