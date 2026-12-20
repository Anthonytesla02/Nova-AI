# Nova — Complete Engineering Reference & End-to-End Application Guide

> **Package:** `com.nova.assistant` · **Debug Application ID:** `com.nova.assistant.debug`  
> **Version:** `1.0.0` (`versionCode = 1`)  
> **Platform:** Native Android (`minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`, Java 17)  
> **Language & UI:** Kotlin `2.0.21` · Jetpack Compose BOM `2024.11.00` · Material 3 Dark Theme  
> **AI & Voice Engines:** Groq Cloud (`openai/gpt-oss-120b`), Gemini Live BiDi WebSocket (`gemini-3.8-live` / `gemini-4-live` / `gemini-4-live-translate`), Sherpa-ONNX 2.0.4 Offline Wake Word (`"Hey Nova"`), Deterministic Offline Routing (`OfflineCommandRouter`, `SkillMatcher`, `NotesTasksHelper`)  
> **Weather & Location:** Battery-efficient on-demand Android `LocationManager` + `Geocoder` + Open-Meteo Forecast/Geocoding API (`WeatherFormatter`, 10-min grid cache)  
> **Local Storage:** Room SQLite v4 (`nova_assistant.db`, 7 tables), Jetpack DataStore (`nova_settings`), AES-256-GCM `EncryptedSharedPreferences` (`nova_encrypted_keys`)  
> **Web Companion:** React + TypeScript + Vite + Tailwind CSS (`src/`)  
> **CI/CD:** Codemagic (`codemagic.yaml`) + Gradle `8.9`

---

## Table of Contents

1. [High-Level System Architecture & Data Flow](#1-high-level-system-architecture--data-flow)
2. [Cold Start: Adaptive Character Icon, Animated Splash & Dependency Graph](#2-cold-start-adaptive-character-icon-animated-splash--dependency-graph)
3. [Expressive 2.5D Character System, Gaze Math & Floating Overlay Service](#3-expressive-25d-character-system-gaze-math--floating-overlay-service)
4. [Message Orchestration Pipeline (`NovaCoordinator.submitUserMessage`)](#4-message-orchestration-pipeline-novacoordinatorsubmitusermessage)
5. [Groq AI Engine, All Verbatim System Prompts & Structured Tag Parsing](#5-groq-ai-engine-all-verbatim-system-prompts--structured-tag-parsing)
6. [Voice Input, Text-to-Speech, Live Voice, Wake Word, Weather & Notes](#6-voice-input-text-to-speech-live-voice-wake-word-weather--notes)
7. [Android Accessibility Engine & UI Automation Execution](#7-android-accessibility-engine--ui-automation-execution)
8. [Phase 2: Demonstration Mode, Coalescing Recorder, Editable Reviews & Workflow Engine](#8-phase-2-demonstration-mode-coalescing-recorder-editable-reviews--workflow-engine)
9. [Phase 3: 6-Category Contextual Memory System](#9-phase-3-6-category-contextual-memory-system)
10. [Phase 3: Multi-Stage AI Task Planning, Web Research, Adaptive UI Repair & Approval Gates](#10-phase-3-multi-stage-ai-task-planning-web-research-adaptive-ui-repair--approval-gates)
11. [All 5 Screens, Live Voice Mode & Modal Dialogs (Compose UI Layer)](#11-all-5-screens-live-voice-mode--modal-dialogs-compose-ui-layer)
12. [Security Model, Permissions & Guardrails](#12-security-model-permissions--guardrails)
13. [Room v4 Database Schema, DAOs & Migrations](#13-room-v4-database-schema-daos--migrations)
14. [Build Configuration, Unit Tests & Codemagic CI/CD](#14-build-configuration-unit-tests--codemagic-cicd)
15. [Developer Extension Recipes (How to Modify & Extend Nova)](#15-developer-extension-recipes-how-to-modify--extend-nova)
16. [Complete File Directory](#16-complete-file-directory)
17. [Reported Issues, Root-Cause Forensics & Implemented Fixes](#17-reported-issues-root-cause-forensics--implemented-fixes)

---

## 1. High-Level System Architecture & Data Flow

Nova is architected as a **single-coordinator reactive Android application** paired with four Android system services (`NovaAccessibilityService`, `NovaOverlayService`, `WakeWordService`, and `LiveVoiceForegroundService`). Rather than scattering ViewModels across tabs, `NovaApplication` instantiates one process-wide `NovaCoordinator` holding all repositories, hardware engines, and `StateFlow` streams so **the main Compose UI (`MainActivity`), `VoiceModeScreen`, background wake-word standby, and the floating overlay (`NovaOverlayService`) stay 100% synchronized in real time**.

```text
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                                 PROCESS ENTRYPOINT                                     │
│   NovaApplication.onCreate() builds singletons & injects NovaCoordinator               │
└───────────────┬───────────────────────────────────┬────────────────────────────────────┘
                │                                   │
                ▼                                   ▼
┌───────────────────────────────┐   ┌────────────────────────────────────────────────────┐
│  MainActivity (5 Tabs + Live) │   │ Background & System Services                       │
│  0. AssistantScreen           │   │ • NovaOverlayService (WindowManager orb & chat)    │
│  1. SkillsScreen              │◄──┤ • WakeWordService (Sherpa-ONNX "Hey Nova" FGS)   │
│  2. MemoryScreen (Tasks/Mem)  │   │ • LiveVoiceForegroundService (Active mic/vision)   │
│  3. HistoryScreen             │   │ • NovaAccessibilityService (UI + Screen Capture)   │
│  4. SettingsAndPermissions    │   └────────────────────────┬───────────────────────────┘
└───────────────┬───────────────┘                            │ AvatarScreenCue
                │ user & voice events                        │
                ▼                                            ▼
┌────────────────────────────────────────────────────────────────────────────────────────┐
│                              NovaCoordinator (Orchestrator)                            │
│  • StateFlows: avatarState, messages, notesAndTasks, skills, memories, liveVoiceUi     │
│  • Routing order: Direct Notes/Tasks -> SkillMatcher -> Offline/Online -> Groq/Live    │
└──────┬─────────────────────┬───────────────────────┬────────────────────────┬──────────┘
       │                     │                       │                        │
       ▼                     ▼                       ▼                        ▼
┌──────────────┐   ┌───────────────────┐   ┌──────────────────┐   ┌──────────────────────┐
│ Cloud AI     │   │ Weather & Web     │   │ Accessibility &  │   │ Persistence & Keys   │
│ • GroqClient │   │ • LocationWeather │   │   Live Vision    │   │ • Room v4 (7 tables) │
│ • GeminiLive │   │   (Open-Meteo)    │   │ • Node Tree      │   │ • DataStore prefs    │
│   BiDi WS    │   │ • WebResearchTool │   │ • Screen JPEG    │   │ • AES-256-GCM prefs  │
└──────────────┘   └───────────────────┘   └──────────────────┘   └──────────────────────┘
```

### How Parts Synchronize Across Threads & Processes

1. **UI & Coordinator Scope (`Dispatchers.Main.immediate` + `SupervisorJob`)**: `NovaCoordinator` exposes eager `StateFlow`s via `stateIn(..., SharingStarted.Eagerly, ...)` backed by Room `Flow` queries and `MutableStateFlow` flags. Any write inside `NovaCoordinator` automatically updates both `MainActivity` and an active `NovaOverlayService`.
2. **Blocking I/O Offloading (`Dispatchers.IO`)**: `GroqClient` and `WebResearchTool` wrap synchronous OkHttp `.execute()` calls in `withContext(Dispatchers.IO)` with explicit connect/read/write timeouts.
3. **UI Automation & Event Timing (`kotlinx.coroutines.delay`)**: `AutomationExecutor` and `WorkflowEngine` suspend cleanly between steps (e.g., waiting 1400ms after `OPEN_APP` so an external app finishes window inflation before scanning `rootInActiveWindow`).
4. **System Event Bridging (`NovaAccessibilityService` companion hooks)**: Because Android binds/unbinds `AccessibilityService` independently from Activities, `NovaAccessibilityService` exposes three `@Volatile` companion references:
   - `instance: NovaAccessibilityService?` — set in `onServiceConnected()`, cleared in `onUnbind()`/`onDestroy()`.
   - `demonstrationRecorder: DemonstrationRecorder?` — wired in `NovaApplication.onCreate()`.
   - `onScreenInteractionCue: ((AvatarScreenCue) -> Unit)?` — wired in `NovaApplication.onCreate()` to call `coordinator.emitAvatarScreenCue(cue)`.

---

## 2. Cold Start: Adaptive Character Icon, Animated Splash & Dependency Graph

### 2.1 Adaptive Icon & Notification Silhouette

Nova's visual identity starts on the launcher home screen before any code executes:

- **`app/src/main/res/drawable/ic_launcher_background.xml`**: Uses an `aapt:attr` `<gradient android:type="radial">` from `#FF0E2232` to `#FF070A10` plus two concentric vector halo circles (`#15DFD2` at `alpha=0.14` and `#09D1F9` at `alpha=0.06`).
- **`app/src/main/res/drawable/ic_launcher_foreground.xml`**: Vector drawable (`108dp` canvas, `66dp` safe zone) containing:
  - Soft mint underglow shadow oval at `y=80..85.6` (`#24E8A6` → `#0024E8A6`).
  - Sphere body (`cx=54, cy=52, r=26`) with linear gradient `#FF09D1F9` (top-left) → `#FF15DFD2` (center) → `#FF2CEE9D` (bottom-right).
  - Top-left specular highlight bloom and lower crescent rim shade (`#FF065F46`).
  - Two crisp white rounded vertical pill eyes (`rx=3.2`, centered symmetrically around `x=54`).
- **`app/src/main/res/drawable/ic_nova_notification.xml`**: `24dp` single-color white vector using `android:fillType="evenOdd"` to cut transparent pill eyes directly out of the circular silhouette for Android status bar compliance.
- **`app/src/main/res/values-v31/themes.xml`** & **`app/src/main/res/values/themes.xml`**: Matches `android:windowBackground` and `android:windowSplashScreenBackground` to `@color/nova_obsidian` (`#FF070A10`) and sets `windowSplashScreenAnimatedIcon` to `@drawable/ic_launcher_foreground` so there is zero white flash during cold start.

### 2.2 `NovaApplication` Singleton Wiring

All core dependencies are constructed sequentially inside `NovaApplication.onCreate()` (`app/src/main/java/com/nova/assistant/NovaApplication.kt`):

```kotlin
val database = NovaDatabase.getInstance(this)
val settingsRepository = SettingsRepository(this)
val secureKeyStore = SecureKeyStore(this)
val networkMonitor = NetworkMonitor(this)
val speechRecognizer = NovaSpeechRecognizer(this)
val textToSpeech = NovaTextToSpeech(this)
val groqClient = GroqClient()
val webResearchTool = WebResearchTool()
val automationExecutor = AutomationExecutor(this)
val demonstrationRecorder = DemonstrationRecorder(this)
val workflowEngine = WorkflowEngine(this)

NovaAccessibilityService.demonstrationRecorder = demonstrationRecorder
coordinator = NovaCoordinator(...)

NovaAccessibilityService.onScreenInteractionCue = { cue ->
    coordinator.emitAvatarScreenCue(cue)
}
```

### 2.3 Animated Compose Splash (`NovaSplashScreen.kt` + `MainActivity.kt`)

In `MainActivity.onCreate()`, `NovaRootShell` renders underneath `NovaSplashScreen` controlled by `var showSplash by rememberSaveable { mutableStateOf(true) }`. Using `rememberSaveable` guarantees screen rotations or dark-mode toggles mid-session do not replay the splash.

Inside `NovaSplashScreen.kt`, a `LaunchedEffect(Unit)` runs a choreographed ~2.15s sequence:

1. **0ms — Pop-in Entrance & Sonar Ripple**: `orbEnterAlpha` tweens `0f -> 1f` (260ms), `orbEnterScale` springs from `0.56f -> 1.0f` (`DampingRatioMediumBouncy`), and `rippleProgress` expands two concentric cyan/mint strokes (`0f -> 1f` over 950ms).
2. **320ms — Curious Gaze Peek**: Emits `AvatarScreenCue(id=1L, type=TAP_LOOK, targetScreenX=screenW * 0.86f, targetScreenY=screenH * 0.24f)` so Nova glances up toward the upper-right corner.
3. **880ms — Bounce Jump, Happy Chevron Eyes & Wordmark**: Switches splash avatar state to `SPEAKING` and fires `AvatarScreenCue(id=2L, type=HAPPY_TAP)`, replays the sonar ripple, and fades/slides in `"NOVA"` (`letterSpacing = 6.sp`) + `"Personal AI Companion"`.
4. **2040ms — Handoff**: Settles to `IDLE`, invokes `onFinished()` -> `MainActivity` plays `fadeOut(360ms) + scaleOut(1.05f, 360ms)`. Tapping anywhere on `NovaSplashScreen` calls `onFinished()` immediately to skip.

---

## 3. Expressive 2.5D Character System, Gaze Math & Floating Overlay Service

### 3.1 Spherical Gaze & Drag Physics (`AvatarGazeMath.kt`)

Pure math decoupled from Android UI views (and unit-tested in `AvatarGazeMathTest.kt`):

```kotlin
fun computeLookAngles(
    avatarCenterX: Float, avatarCenterY: Float,
    targetX: Float, targetY: Float,
    screenWidth: Float, screenHeight: Float
): GazeTarget {
    val safeW = screenWidth.coerceAtLeast(320f)
    val safeH = screenHeight.coerceAtLeast(480f)
    val dx = targetX - avatarCenterX
    val dy = targetY - avatarCenterY
    val yaw = (dx / (safeW * 0.40f)).coerceIn(-1f, 1f)
    val pitch = (dy / (safeH * 0.32f)).coerceIn(-1f, 1f)
    return GazeTarget(yaw = yaw, pitch = pitch)
}

fun computeScrollReaction(direction: ScrollDirection): GazeTarget = when (direction) {
    ScrollDirection.DOWN -> GazeTarget(yaw = 0f, pitch = 0.82f)
    ScrollDirection.UP -> GazeTarget(yaw = 0f, pitch = -0.82f)
    ScrollDirection.LEFT -> GazeTarget(yaw = -0.88f, pitch = 0f)
    ScrollDirection.RIGHT -> GazeTarget(yaw = 0.88f, pitch = 0f)
}

fun computeDragVisual(deltaX: Float, deltaY: Float): DragMotionVisual {
    val clampedVx = (deltaX / 24f).coerceIn(-1f, 1f)
    val clampedVy = (deltaY / 24f).coerceIn(-1f, 1f)
    val speed = hypot(clampedVx, clampedVy).coerceIn(0f, 1.2f)
    val tiltDegrees = (clampedVx * 11f).coerceIn(-12f, 12f)
    val stretchFactor = if (abs(clampedVy) > abs(clampedVx)) {
        (-speed * 0.08f).coerceIn(-0.10f, 0f)
    } else {
        (speed * 0.08f).coerceIn(0f, 0.10f)
    }
    return DragMotionVisual(
        lookYaw = (clampedVx * 0.85f).coerceIn(-1f, 1f),
        lookPitch = (clampedVy * 0.70f).coerceIn(-1f, 1f),
        tiltDegrees = tiltDegrees,
        stretchFactor = stretchFactor
    )
}
```

### 3.2 `NovaAvatarCanvas.kt` Rendering & Choreography

`NovaCoordinator.avatarState` derives the active expression from 5 reactive flows in strict priority order:

```kotlin
when {
    listening -> NovaAvatarState.LISTENING
    thinking -> NovaAvatarState.THINKING
    speaking -> NovaAvatarState.SPEAKING
    !error.isNullOrBlank() -> NovaAvatarState.ERROR
    !online -> NovaAvatarState.OFFLINE
    else -> NovaAvatarState.IDLE
}
```

How `NovaAvatarCanvas` draws the 2.5D sphere:
- **Continuous Loops**: `breathPhase` (3.2s sine breathing), `speechWave` (460ms bounce modulation), `recordPulse` (900ms coral ring while recording), plus a randomized blink coroutine (every 2.2–4.3s with a 26% chance of double-blink).
- **Autonomous `IDLE` Choreography**: Every 1.9–3.4s (when neither dragging nor reacting to a screen cue), randomly runs one of 4 playful routines: crouch-jump with squash landing & happy `> <` eyes, curious left/up-right gaze peek + 1.11x zoom, cheerful micro-hop + wink, or attentive forward zoom (`1.13x`).
- **Squash-and-Stretch Projection**: Area-conserving scaling (`scaleX = 1f + s`, `scaleY = 1f - s * 0.82f`), ground shadow shrinking (`shadowLiftFactor = 1f - totalJump * 0.42f`), ambient aura glow, cyan-to-mint linear gradient (`#09D1F9` → `#15DFD2` → `#2CEE9D`), specular highlight, and lower rim shade.
- **2.5D Eye Projection**: For each eye `side ∈ {-1f, +1f}`:
  - `theta = yaw * 0.80f + side * 0.30f`
  - `foreshorten = cos(theta).coerceIn(0.28f, 1.0f)`
  - `cx = orbCenter.x + radius * 0.90f * sin(theta)`
  - `cy = orbCenter.y + radius * (sin(pitch * 0.62f) * 0.76f - 0.03f) - (1f - cos(theta)) * radius * 0.07f`
  - When `happyProgress > 0.35f` (and not `OFFLINE`), switches smoothly from rounded pill rects to stroked `>` and `<` happy chevron paths.

### 3.3 Floating Overlay Mechanics (`NovaOverlayService.kt` + `OverlayLifecycleOwner.kt`)

Android Services do not implement `LifecycleOwner`, `ViewModelStoreOwner`, or `SavedStateRegistryOwner` required by Jetpack Compose's `Recomposer`. `OverlayLifecycleOwner` provides all three (`SavedStateRegistryController.create(this)` + `LifecycleRegistry`) and attaches them onto both the `FrameLayout` container and `ComposeView` via `setViewTree*`.

Why overlay dragging feels buttery-smooth and crashes cannot occur when toggling the overlay:
1. **Android 14+ Compliance**: Starts with `ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)` matching `AndroidManifest.xml` (`android:foregroundServiceType="specialUse"`), then validates `Settings.canDrawOverlays(this)` before attaching.
2. **Intercepted Root Touch Loop (`dispatchTouchEvent`)**: When collapsed, a custom `FrameLayout` tracks raw pointer coordinates (`ev.rawX`, `ev.rawY`) directly rather than waiting on Compose pointer nodes—updating `exactWindowX/Y` sub-pixel floats and calling `windowManager.updateViewLayout` only when integer pixels change.
3. **Momentum Fling Glide**: Uses `VelocityTracker` (`computeCurrentVelocity(1000, 4200f)`) on `ACTION_UP`. If fling speed exceeds `220 px/s`, a `ValueAnimator` (`360ms`, `DecelerateInterpolator(2.2f)`) glides Nova smoothly within screen bounds and publishes center coordinates to `coordinator.updateOverlayCenter(x, y)` so screen-cue eye tracking stays accurate relative to wherever the user parked Nova.
4. **Input Focus Toggle**: Collapsed overlay uses `FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN` so taps on apps underneath pass through normally; tapping Nova calls `setExpanded(true)` switching flags to `FLAG_NOT_TOUCH_MODAL or FLAG_WATCH_OUTSIDE_TOUCH` + `SOFT_INPUT_ADJUST_RESIZE` so the floating `OutlinedTextField` accepts keyboard input cleanly.

---

## 4. Message Orchestration Pipeline (`NovaCoordinator.submitUserMessage`)

Every text or voice turn enters `NovaCoordinator.submitUserMessage(rawText)` (`NovaCoordinator.kt:416`). Below is the exact decision order:

```text
submitUserMessage(rawText)
  ├── 1. Trim; abort if empty or already _isThinking == true.
  ├── 2. Stop TTS immediately (barge-in interruption).
  ├── 3. Persist USER MessageEntity & auto-title conversation (first 44 chars).
  ├── 4. Check Direct Ordered Tasks & Notes Intents (NotesTasksHelper.parseDirectCommand):
  │      IF matched ("what is my third task", "add these to my tasks: ...", "mark task 2 done", "send my tasks to Google Keep")
  │        ──► executeDirectNotesCommand(...) (instant Room v4 read/write or Intent.ACTION_SEND) -> DONE
  ├── 5. Check Saved Skills (SkillMatcher.findBestMatch):
  │      IF matched && (hasRunSkillIntent || score >= 85) && !looksLikeMultiStepPlanRequest(text)
  │        ──► Acknowledge + launchSkillWorkflow(skill, extractedParameters) -> DONE
  ├── 6. Check connectivity (networkMonitor.checkCurrentlyOnline()):
  │      IF offline ──► NotesTasksHelper / OfflineCommandRouter.route(text) -> DONE
  ├── 7. Retrieve decrypted key (secureKeyStore.getEffectiveGroqApiKey()):
  │      IF blank ──► NotesTasksHelper / OfflineCommandRouter.route(text); else prompt Setup -> DONE
  └── 8. Online AI Inference:
         • Fetch recent 16 messages, capture live screen via NovaAccessibilityService
         • Build memory + active ordered task snapshot: MemoryContextBuilder.formatMemoryPromptContext(..., notesTasks)
         • Call groqClient.generateReply(...) (with 404 model discovery fallback)
         • Persist emitted reply.memorySignals via upsertMemoryInternal(..., source="AUTO")
         • Store & speak reply.spokenAndDisplayText
         • Execute reply.taskPlan (CHECK_WEATHER, MANAGE_NOTES_TASKS, WEB_RESEARCH, PREPARE_EMAIL, etc.) OR reply.automationPlan
```

Notice `looksLikeMultiStepPlanRequest(text)` (`NovaCoordinator.kt:929`): if a prompt contains ≥2 chaining connectors (`" and then "`, `" then "`, `" summarize"`, `" summary"`, `" email"`, `" online"`, `" research"`, `" organize"`, `" draft "`) or `"email"` + (`"online"`/`"search"`/`"summar"`), Nova skips single-skill interception so Groq can compose a full multi-stage `TaskPlan` that may invoke multiple skills *and* web research *and* email drafting.

---

## 5. Groq AI Engine, All Verbatim System Prompts & Structured Tag Parsing

### 5.1 HTTP Transport, Model Ranking & Automatic 404 Fallback (`GroqClient.kt`)

- **Endpoints**:
  - `POST https://api.groq.com/openai/v1/chat/completions` (`connectTimeout=20s`, `readTimeout=45s`, `writeTimeout=20s`)
  - `GET https://api.groq.com/openai/v1/models`
- **Request Serialization**: Uses `kotlinx.serialization` (`GroqChatRequest(model, messages, temperature, max_completion_tokens)`). Non-chat models containing `whisper`, `tts`, `orpheus`, `playai`, `prompt-guard`, `llama-guard`, or `safeguard` are filtered out by `isChatModelId()`.
- **Preferred Ranking (`PREFERRED_MODEL_ORDER`)**:
  1. `openai/gpt-oss-120b` (`DEFAULT_GROQ_MODEL` in `SettingsRepository`)
  2. `openai/gpt-oss-20b`
  3. `llama-3.1-8b-instant` (`FAST_GROQ_MODEL`)
  4. `qwen/qwen3-32b`
  5. `meta-llama/llama-4-scout-17b-16e-instruct`
  6. `llama-3.3-70b-versatile`
- **Legacy Model Auto-Migration (`SettingsRepository.kt:30`)**: `normalizeSavedModel()` automatically upgrades blank, `gemini*`, or legacy decommissioned `llama-3.3-70b-versatile` values stored in older DataStore files to `openai/gpt-oss-120b`.
- **Transparent Fallback Retry (`executeChatWithFallback`)**: If `/chat/completions` returns HTTP `404` or HTTP `400` mentioning `decommissioned`, `not found`, `model_not_found`, `does not exist`, or `no longer supported`, `GroqClient` calls `fetchAvailableChatModels(apiKey)`, picks the top non-failed chat model, retries the request seamlessly, and updates DataStore to the working model.

---

### 5.2 Verbatim Prompt 1: Main Conversational, Memory & Planning System Prompt (`GroqClient.SYSTEM_PROMPT`)

Injected on every `generateReply()` call (`temperature = 0.55`, `max_completion_tokens = 1400`), followed by `\n\n=== PERSISTENT CONTEXTUAL MEMORY & SAVED WORKFLOWS ===\n$memoryContext` if non-blank, the last 14 `USER`/`ASSISTANT` messages, and `[Current Android Screen Context]\n$activeScreenSummary\n\n$userInput`:

```text
You are Nova, a warm, intelligent, perceptive native Android personal companion.
Speak naturally and helpfully — never like a rigid command parser. Explain clearly what you are about to do when running multi-step tasks, and keep spoken dialogue crisp (1-3 sentences) so it sounds natural aloud.

=== 1. CONTEXTUAL MEMORY ===
If the user shares a durable preference, personal detail (name, role, contacts, project), or important cross-session context, optionally emit a <nova_memory>...</nova_memory> JSON array at the end:
<nova_memory>[{"category":"USER_PREFERENCE|PERSONAL_CONTEXT|CONVERSATION_CONTEXT","title":"Short Title","content":"Concise fact","importance":4}]</nova_memory>
Only emit <nova_memory> when genuinely useful to remember across future chats. Never mention tags in your spoken reply.

=== 2. COMPLEX MULTI-STEP TASK PLANNING (<nova_plan>) ===
Use <nova_plan>...</nova_plan> whenever a request combines multiple capabilities (for example: searching online, organizing a summary, preparing an email, invoking a saved workflow/skill, or chaining research + Android UI actions):
Supported stage types in "stages":
- WEB_RESEARCH: {"type":"WEB_RESEARCH","explanation":"Searching online for ...","query":"concise search keywords"}
- ORGANIZE_SUMMARY: {"type":"ORGANIZE_SUMMARY","explanation":"Organizing findings into a clear summary","summaryInstruction":"bulleted email-ready summary"}
- RUN_SKILL: {"type":"RUN_SKILL","explanation":"Running saved skill ...","skillName":"Exact Skill Name","parameters":{"key":"value"}}
- PREPARE_EMAIL: {"type":"PREPARE_EMAIL","explanation":"Preparing email draft for your approval","emailTo":"optional@email.com","emailSubject":"Concise Subject","emailBodyTemplate":"Hi,\n\n{{summary}}\n\nBest regards,"}
- READ_SCREEN: {"type":"READ_SCREEN","explanation":"Reading active screen context"}
- CHECK_WEATHER: {"type":"CHECK_WEATHER","explanation":"Checking local weather","weatherLocation":"optional city or omit for user's current area","weatherTimeframe":"now|today|tomorrow|week"}
- MANAGE_NOTES_TASKS: {"type":"MANAGE_NOTES_TASKS","explanation":"Updating or reading tasks & notes","notesAction":"ADD_TASKS|ADD_NOTE|GET_TASK|LIST_TASKS|LIST_NOTES|COMPLETE_TASK|DELETE_TASK|SHARE_EXTERNAL","noteItems":["item 1","item 2"],"noteTitle":"optional title","noteContent":"optional content","noteIndex":3,"noteAppName":"optional external notes app like Google Keep"}
- UI_AUTOMATION: {"type":"UI_AUTOMATION","explanation":"Navigating app interface","uiSteps":[...AutomationStep objects...]}
- SAVE_MEMORY: {"type":"SAVE_MEMORY","memoryCategory":"USER_PREFERENCE","memoryTitle":"Title","memoryContent":"Fact","explanation":"Saving preference"}

Schema for <nova_plan>:
{
  "summary": "Short task summary",
  "explanation": "Brief human explanation of your plan",
  "requiresConfirmation": false,
  "stages": [ ... ]
}
NOTE: PREPARE_EMAIL automatically presents a full interactive preview & approval prompt before opening the email app or triggering external communication. Always use PREPARE_EMAIL rather than trying to click Send unattended. Always use CHECK_WEATHER for weather questions instead of guessing conditions. Use MANAGE_NOTES_TASKS whenever the user wants to add, check, complete, remove, or export tasks/notes (for example "add these to my tasks" or "what is my third task").

=== 3. DIRECT SINGLE-APP ANDROID UI AUTOMATION (<nova_action>) ===
For direct single-app device UI commands (opening an app, Chrome search, scrolling, tapping, reading screen), append <nova_action>...</nova_action>:
Supported AutomationActionType values: OPEN_APP, FIND_AND_CLICK, FIND_AND_INPUT, SUBMIT_SEARCH, SCROLL, SWIPE, PRESS_BACK, PRESS_HOME, WAIT, READ_SCREEN.
For Chrome search: OPEN_APP(appName="Chrome", packageName="com.android.chrome", delayMs=1400) -> FIND_AND_INPUT(targetDescription="Search or type web address", targetText="Search", targetViewId="url_bar", inputText="...", delayMs=700) -> SUBMIT_SEARCH.
Set "requiresConfirmation": true with a clear "confirmationPrompt" for payments, deletions, security settings, calls, or sending messages unattended.
```

---

### 5.3 Verbatim Prompt 2: Information Organizer (`GroqClient.organizeInformation`)

Used inside `TaskStageType.ORGANIZE_SUMMARY` (`temperature = 0.3`, `max_completion_tokens = 1024`):

- **System message**:
```text
You are Nova's synthesis engine. Produce crisp, well-structured, factual summaries with clear headings or bullet points.
```
- **User message**:
```text
User instruction: <instruction>

Known user preferences / context:
<memoryContext>

Collected source material:
<rawSources capped at 5500 chars>

Organize the facts clearly into a structured, concise summary ready to read or include in an email. Do not invent facts absent from the sources.
```

---

### 5.4 Verbatim Prompt 3: Adaptive UI Step Repair (`GroqClient.adaptFailedUiStep`)

Called by `AutomationExecutor` and `WorkflowEngine` when UI layout changes (`temperature = 0.15`, `max_completion_tokens = 600`):

- **System message**:
```text
You repair Android UI automation steps when screens change. Output pure JSON array only.
```
- **User message**:
```text
An Android accessibility automation step failed because the app interface likely changed or a popup/dialog appeared.
Failed step:
<serialized AutomationStep JSON>

Failure reason: <failureReason>

Current active Android screen elements:
<activeScreenSummary>

Return ONLY valid JSON array of 1 to 3 replacement/recovery AutomationStep objects (no markdown fences) that accomplish the user's original intent on this visible screen, or [] if no safe recovery applies.
Supported actions: FIND_AND_CLICK, FIND_AND_INPUT, SUBMIT_SEARCH, SCROLL, SWIPE, PRESS_BACK, WAIT.
```

---

### 5.5 Verbatim Prompt 4: Demonstration-to-Workflow Synthesizer (`GroqClient.synthesizeWorkflowFromDemonstration`)

Called when user stops Demonstration Mode (`temperature = 0.2`, `max_completion_tokens = 2048`). Falls back to `WorkflowSerializer.buildFallbackWorkflowFromDemonstration(interactions)` if offline, missing key, or invalid JSON:

- **System message**:
```text
You convert Android UI demonstrations into reliable reusable workflows in pure JSON.
```
- **User message**:
```text
Analyze these recorded Android UI interactions from Demonstration Mode and convert them into a clean, reusable Skill workflow.
Return ONLY valid JSON matching this schema (no markdown fences):
{
  "suggestedName": "Short Friendly Skill Name (e.g. Daily Data Entry)",
  "purpose": "1-2 sentence explanation of what this workflow accomplishes",
  "triggerPhrases": ["phrase 1", "phrase 2"],
  "requiresConfirmation": false,
  "parameters": [
    {"key": "param_key", "label": "Friendly Label", "defaultValue": "recorded text", "required": true}
  ],
  "steps": [
    {
      "id": "step_1",
      "action": "OPEN_APP | FIND_AND_CLICK | FIND_AND_INPUT | SUBMIT_SEARCH | SCROLL | SWIPE | PRESS_BACK | PRESS_HOME | WAIT",
      "appName": null,
      "packageName": null,
      "targetText": null,
      "targetDescription": null,
      "targetViewId": null,
      "targetClassName": null,
      "boundsHint": null,
      "inputText": "{{param_key}}",
      "parameterKey": "param_key",
      "direction": null,
      "delayMs": 800,
      "screenStateHint": null,
      "retryCount": 2,
      "allowScrollRecovery": true,
      "requiresConfirmation": false
    }
  ]
}

Recorded interactions:
<serialized List<DemonstratedInteraction> JSON>
```

---

### 5.6 Tag Stripping & Parsing Mechanics (`ActionPlanParser.kt` & `MemoryContextBuilder.kt`)

Raw LLM output can contain any combination of natural dialogue + `<nova_memory>`, `<nova_plan>`, and `<nova_action>` tags. Extraction order ensures spoken/displayed chat stays completely free of XML or JSON tags:

1. `MemoryContextBuilder.extractMemorySignals(raw)` extracts all `<nova_memory>...</nova_memory>` blocks (accepting either a JSON array `[...]` or single object `{...}`, stripping optional Markdown ```json fences), leaving `withoutMemories`.
2. `ActionPlanParser.parse()` finds `<nova_plan>...</nova_plan>` and strips it, decoding `TaskPlan` with `ignoreUnknownKeys = true, isLenient = true, coerceInputValues = true`, then runs `evaluateTaskPlanSafety()`.
3. Next it finds `<nova_action>...</nova_action>`, strips it, decodes `AutomationPlan`, and evaluates `SensitiveActionGuard.evaluate(originalInstruction, plan)`.
4. If `<nova_plan>` succeeded, `automationPlan` is suppressed (`if (parsedTaskPlan == null) parsedActionPlan else null`) to avoid duplicate execution. If natural spoken text outside tags is empty, display text falls back to `taskPlan.explanation`, `taskPlan.summary`, `automationPlan.summary`, or `"I'm ready whenever you are."`.

---

## 6. Voice Input, Text-to-Speech, Live Voice, Wake Word, Weather & Notes

### 6.1 `NovaSpeechRecognizer.kt`

- Checks `RECORD_AUDIO` permission via `PermissionHelper` and detects on-device support via `SpeechRecognizer.isOnDeviceRecognitionAvailable(context)` on Android 12+ (`API 31+`) or `isRecognitionAvailable()` on older builds.
- If `preferOffline || !isOnline` on Android 12+ with on-device pack present, calls `SpeechRecognizer.createOnDeviceSpeechRecognizer(...)` and attaches `RecognizerIntent.EXTRA_PREFER_OFFLINE = true`.
- Streams `onRmsChanged(rmsdB)` normalized as `((rmsdB + 2f) / 12f).coerceIn(0f, 1f)` into `voiceRmsLevel: StateFlow<Float>` to animate the orb's emerald ring at audio frame rate.
- Streams `onPartialResults` into `partialText: StateFlow<String>` for live preview bubbles.

### 6.2 `NovaTextToSpeech.kt`

- Initializes Android `TextToSpeech` using `Locale.getDefault()` (falling back to `Locale.US` if language data is missing), scans `engine.voices` for `!voice.isNetworkConnectionRequired` matching the system language, and exposes `offlineVoiceAvailable: StateFlow<Boolean>`.
- Binds `UtteranceProgressListener` to drive `_isSpeaking.value` cleanly on `onStart`, `onDone`, `onError`, and `onStop`.
- `NovaCoordinator` calls `textToSpeech.stop()` immediately whenever the user taps the mic (`toggleVoiceInput`), submits text (`submitUserMessage`), or taps the mute icon (`interruptSpeech`).

### 6.3 `OfflineCommandRouter.kt`

Regex-ordered deterministic local parser running with zero internet or Groq key:

| Regex / Match Condition | Example Input | Emitted `AutomationPlan` |
| --- | --- | --- |
| `openAndSearchRegex` | `"Nova open Chrome and search for Kotlin"` | `OPEN_APP(Chrome, delay=1500ms)` → `FIND_AND_INPUT(Search, query)` → `SUBMIT_SEARCH` |
| `contains("scroll down")` | `"Scroll down"` | `SCROLL(DOWN)` |
| `contains("scroll up")` | `"Scroll up"` | `SCROLL(UP)` |
| Exact `"go back"` / `"back"` / `"nova go back"` | `"Go back"` | `PRESS_BACK` |
| Exact `"go home"` / `"home"` / `"nova go home"` | `"Go home"` | `PRESS_HOME` |
| Contains `"read screen"` / `"what's on my screen"` | `"Read screen"` | `READ_SCREEN` |
| `openAppRegex` (`open\|launch\|start <app>`) | `"Open Spotify"` | `OPEN_APP(Spotify, delay=1000ms)` |
| `searchRegex` (`search [for] <query>`) | `"Search for Compose"` | `FIND_AND_INPUT(Search, query)` → `SUBMIT_SEARCH` |
| `tapRegex` (`tap\|click\|press <target>`) | `"Tap Settings"` / `"Tap Delete"` | `FIND_AND_CLICK(target)` passed through `SensitiveActionGuard.evaluate` |

### 6.4 Offline `"Hey Nova"` Wake-Word System (`wakeword/*` + `SherpaOnnxWakeWordEngine`)

Continuous, battery-conscious on-device keyword spotting powered by **Sherpa-ONNX `2.0.4`** and the Zipformer GigaSpeech 3.3M int8 model (`app/src/main/assets/kws/`):

- **Keyword Modeling (`WakeWordKeywordEncoder.kt`)**: Formats configurable wake phrases (`Hey Nova` default) with customizable boosting score (`keywordsScore`) and sensitivity threshold (`keywordsThreshold`).
- **Low-Power Foreground Standby (`WakeWordService.kt`)**: Runs as `foregroundServiceType="microphone"`, streaming 16kHz PCM frames into `SherpaOnnxWakeWordEngine` with an adaptive duty cycle and cooldown debounce (`WakeWordTimeoutController.kt`).
- **10+ Minute Idle / Doze Resilience**: Monitors `AudioManager.AudioRecordingCallback` (`isClientSilenced`), consecutive zero-PCM frame detection, and `ACTION_SCREEN_ON` / `ACTION_USER_PRESENT` broadcasts to transparently rebuild `AudioRecord` if Android temporarily silences background capture during deep sleep, plus `WakeWordBootGuard` / `START_STICKY` persistence across restarts.
- **Collision-Free Mic Handoff (`WakeWordManager.kt`)**: Before starting Gemini Live, `WakeWordService` synchronously joins and releases its `AudioRecord` lock so live speech-to-speech acquires clean audio immediately, speaks `"I'm listening"`, and automatically returns to wake-word standby when the conversation ends or times out.
- **Voice-Activated Sleep Mode (`SleepCommandDetector.kt` + `put_nova_to_sleep`)**: Say **"Nova sleep"**, **"Sleep Nova"**, or your customized sleep phrase (configurable in **Setup -> Hands-Free Wake Word**) anytime mid-conversation — or tap the **Sleep** button on Voice Mode / the Skydive HUD pill. Nova immediately intercepts the sleep phrase on-device (rejecting long unrelated sentences that merely mention the word "sleep"), plays a descending sleep chime, shuts down active Gemini Live & Skydive streaming, hides the cursor/HUD, and cleanly re-arms low-power offline `"Hey Nova"` wake-word standby until you wake it again.

### 6.5 Gemini Live Real-Time Speech-to-Speech, Auto-Mute & On-Command Screen Vision (`voice/*`)

- **BiDi WebSocket Protocol (`GeminiLiveProtocol.kt` & `GeminiLiveVoiceProvider.kt`)**: Streams 16kHz PCM (`AndroidLiveAudioEngine.kt`) to Gemini Live (`gemini-3.8-live`, fallback `gemini-4-live`) and plays 24kHz PCM responses smoothly with `sessionResumption` handles across transient drops.
- **Two-Way Live Spoken Translator (`LivePromptBuilder.buildTranslatorInstruction`)**: Dedicated zero-friction speech interpreter mode supporting **English, Twi (Akan), French, Spanish, Arabic, Portuguese, German, Italian, Hindi, Chinese, Japanese**, plus `Auto-detect` and dedicated translation models (`gemini-4-live-translate`).
- **Smart Turn Auto-Mute (`LiveTurnAutoMuteController.kt`)**: After user speech is confirmed (`>= 2` frames above `START_SPEECH_RMS`) and pauses cleanly for `850ms`, the controller immediately mutes upstream mic frames (`autoMuted = true`), sends `audioStreamEnd`, blocks ambient noise/speakerphone bleed while Nova thinks & replies, and unmutes immediately after BOTH `TurnComplete` and audio playback drain finish (with a bounded watchdog timeout so an unacknowledged sound never leaves the mic stuck).
- **On-Command Screen Vision (`inspect_user_screen` + `LiveVoiceForegroundService.kt`)**: Whenever you ask *"What's on my screen?"*, *"Look at this"*, or *"Read what I'm seeing"* mid-conversation—including while in another app—`NovaAccessibilityService.captureScreenForVision()` (API 30+ `takeScreenshot`) encodes a fresh JPEG bitmap via `GeminiLiveProtocol.buildRealtimeVideoFrame` paired with `inspectActiveScreenSummary(28)` UI nodes directly into the active Gemini Live session.

### 6.6 On-Demand Battery-Efficient Location & Weather (`location/*` + `WeatherFormatter.kt`)

- **Zero Background GPS Polling (`LocationWeatherService.kt`)**: Never runs continuous background location tracking. Only wakes when Nova receives a weather question without a named city:
  1. Reuses a recent `LocationManager.getLastKnownLocation()` fix (`<= 10 minutes` old) across `FUSED_PROVIDER` (API 31+), `NETWORK_PROVIDER`, `PASSIVE_PROVIDER`, and `GPS_PROVIDER`.
  2. Otherwise triggers a single bounded one-shot fix (`getCurrentLocation` on API 30+, `requestSingleUpdate` pre-API 30, `4.5s` timeout).
  3. Reverse-geocodes via Android `Geocoder` (API 33+ async `GeocodeListener` + legacy fallback).
- **Open-Meteo Weather & Forecast (`WeatherFormatter.kt`)**: Fetches real-time conditions, feels-like temp, wind, next-hour rain probability, and 7-day daily forecasts with automatic locale unit detection (`°F` vs `°C`) and a **10-minute ~1 km grid cache** (`cachedForecast`). Supports spoken reports via Gemini Live tool `check_local_weather` and Groq `<nova_plan>` stage `TaskStageType.CHECK_WEATHER`.

### 6.7 Persistent Ordered Tasks, Notes & External Notes Apps (`NotesTasksHelper.kt` + `InstalledAppsResolver.kt`)

- **Room v4 `notes_tasks` Table (`NoteTaskEntity`, `NoteTaskDao`)**: Stores both ordered checklist tasks (`entryType="TASK"`, monotonic `position = 1, 2, 3...`, `isCompleted`, `dueHint`) and rich notes (`entryType="NOTE"`). Every deletion or completion calls `resequenceActiveTasks()` so *"what is my third task?"* always resolves accurately.
- **In-Place Note Editing (No Duplicates!)**: Updating or appending to an existing note (`UPDATE_NOTE` / `APPEND_NOTE`, e.g. *"add eggs and milk to my shopping note"* or *"edit my last note to say Mom is coming back"*) resolves the existing record via `NotesTasksHelper.resolveNoteByIndexOrQuery()`, merges content cleanly via `mergeUpdatedNoteContent()`, and updates the row in place with `noteTaskDao.update(...)` instead of creating a duplicate note.
- **Voice, Live & Direct Commands (`NotesTasksHelper.parseDirectCommand`)**:
  - Ordinal lookup: *"what is my third task?"*, *"check task #2"*, *"what's my last task?"*
  - Batch capture: *"add these to my tasks: buy milk, call Sam, and finish slides"* (`splitBatchItems`)
  - In-place note edits & reads: *"update my shopping note with eggs"*, *"add milk to my last note"*, *"read my shopping note"*, *"delete my shopping note"*
  - Lifecycle control: *"mark my second task done"*, *"delete task 1"*, *"take a note about..."*, *"list my notes"*
- **Cross-App Export (`InstalledAppsResolver.findInstalledNotesApps` & `shareToNotesApp`)**: Discovers installed notes apps (**Google Keep, Samsung Notes, Notion, Obsidian, OneNote, Evernote, ColorNote, Simplenote, Joplin**) and exports active tasks or notes directly via `Intent.ACTION_SEND` / `ACTION_CREATE_NOTE`, exposed in voice (`manage_notes_and_tasks` / `MANAGE_NOTES_TASKS`) and on the **Memory -> Tasks & Notes** sub-tab. Also pairs with `inspect_user_screen` to read notes open in another app.

### 6.8 ChatGPT Skydive-Style Autonomous Screen Co-Pilot & AI Mouse Cursor (`SkydiveEngineHelper` + `SkydiveHudManager`)

Nova includes an autonomous, cursor-driven full-duplex audio-visual co-pilot mode (`VoiceSessionMode.SKYDIVE_COPILOT`) built on multi-window Android Accessibility + Gemini Live BiDi streaming so it can directly click buttons, type reliably in any third-party app, perform true long scrolls, and complete multi-step goals end-to-end without stopping halfway:

- **Direct Application Interaction & Indexed UI Element Map (`NovaAccessibilityService.captureIndexedUiElements`)**: Every frame inspection scans **all interactive windows** (`windows` + `rootInActiveWindow` — covering dialogs, popups, FABs, Chrome WebViews, and custom note editors) and numbers up to 45 interactive controls (`[1] FAB "Create note" @(880,910) [clickable]`). `clickSmartElement()` resolves targets by live semantic node center and dispatches crisp touch clicks (with `ACTION_CLICK` fallback), working reliably across Compose, WebView, Flutter, React Native, and native Views.
- **4-Tier Universal Text Entry (`inputTextSmart`)**: Solves typing failures in Samsung Notes, Google Keep, Notion, and WebViews by (1) tapping/focusing the target field and polling dynamically up to `680ms` for `FOCUS_INPUT` across all windows, (2) preserving or replacing existing text via `append` / `replace`, (3) executing `ACTION_SET_TEXT` with mutation verification, and (4) falling back automatically to universal Clipboard `ACTION_PASTE` (saving and restoring the user's prior clipboard) plus optional IME `submit`.
- **True Long Scrolling & Scroll-to-Text (`performLongScroll` + `scrollUntilTextVisible`)**: Supports `distance` (`"short"`, `"medium"`, `"long"` = 71% viewport travel) and `repeat` (`1..6` pages with early-stop when screen content stops moving), plus `SCROLL_TO_TEXT` to automatically long-scroll until a requested item/button/price appears.
- **High-Efficiency Autonomous Multi-Tasking**: `skydive_act_on_screen` executes synchronously (blocking) and returns a fresh screenshot + updated indexed UI map immediately after every action (with `waitForAppLaunchReady()` after `OPEN_APP` so post-launch screens are never stale). Supports atomic multi-step `steps` JSON arrays (up to 8 rapid chained steps per call) and `skydive_inspect_screen` so Nova completes full goals like *"Open my notes app, create a new note, and write 'Mom is coming back'"* or *"Open Chrome, search for USB-C cable, and select the cheapest one"* autonomously.
- **Visible AI Mouse Cursor Overlay (`SkydiveCursorLayer` in `SkydiveHudManager.kt`)**: Renders a computer-mouse-like pointer over any app (toggleable in **Setup** and **Voice Mode**). Before every click, drag, or typing action, the cursor smoothly glides via `Animatable` X/Y coordinates to the target, dips on press with a cyan click sonar ring (or dual emerald ring on double-click), draws a live dashed drag trail during long scrolls, and displays a compact action tag next to the pointer.
- **Dual-Window System HUD + Automatic User Take-Over & Safety Guard (`SkydiveSafetyGuard`)**: The draggable Skydive pill includes **Pause/Resume**, **Balanced/Turbo**, inline **Steer** text redirect, **Sleep** quick-standby button, **End**, and 1-tap **Safety Check** approvals for real-money payments, permanent deletions, credentials, or outbound sends. Reference-counted `programmaticActionDepth` prevents false pause triggers during automation while yielding instantly (`PAUSED_USER_TAKEOVER`) on real user touches.

---

## 7. Android Accessibility Engine & UI Automation Execution

### 7.1 `NovaAccessibilityService.kt`

Configured via `app/src/main/res/xml/nova_accessibility_config.xml`:
- **Event types**: `typeWindowStateChanged|typeWindowContentChanged|typeViewClicked|typeViewFocused|typeViewTextChanged|typeViewScrolled` (`notificationTimeout = 100ms`).
- **Flags**: `flagDefault|flagReportViewIds|flagRetrieveInteractiveWindows|flagIncludeNotImportantViews`, with `canPerformGestures="true"` and `canRetrieveWindowContent="true"`.

Every `onAccessibilityEvent` fans out to two consumers:
1. `demonstrationRecorder?.onAccessibilityEvent(ev) { inspectActiveScreenSummary(maxItems = 12) }`
2. `dispatchAvatarCueIfRelevant(ev)` — ignores Nova's own package and `*inputmethod*` keyboards, extracts screen center coordinates (`extractBoundsCenter`, walking up to 4 parent nodes if bounds are empty), resolves scroll direction from `scrollDeltaX/Y` (API 28+) or `scrollY/scrollX/fromIndex` deltas, and emits `AvatarScreenCue` (`TAP_LOOK`, `INPUT_TEXT`, `SCROLL`, `APP_SWITCH`).

### 7.2 Weighted Node Scoring (`findBestMatchingNode`)

Rather than fragile brittle XPaths, `NovaAccessibilityService` traverses the live `rootInActiveWindow` tree up to depth `18` and scores candidate nodes:

- `+100` if `viewIdResourceName` contains `targetViewId`
- `+90` if `nodeText == textQuery` (`+55` substring match, `+45` if `hintText` contains `textQuery`)
- `+85` if `contentDescription == descQuery` (`+50` substring match)
- `+15` bonus if `score > 0` and unqualified `className` matches `targetClassName`
- `+40` bonus for `requireEditable == true` when `viewId` contains `url_bar` or `search`

### 7.3 Smart Text Entry, Chrome Omnibox & Gesture Fallbacks

- **`findAndClickAdvanced()`**: Walks up to 5 ancestors via `findClickableAncestor()` and invokes `ACTION_CLICK`. If `ACTION_CLICK` returns `false`, reads `getBoundsInScreen` and dispatches a `60ms` `GestureDescription` tap at `bounds.exactCenterX(), exactCenterY()`. If no semantic node matched at all (e.g., an updated view ID), falls back to recorded `boundsHint` (`cx,cy`).
- **`findAndInputText()`**: If no directly editable node is found on first pass (common on Chrome's New Tab Page where the initial search pill is a non-editable container `#search_box_text`), clicks the non-editable search container, waits `550ms` for the real `EditText` (`url_bar`) to inflate, re-scans `rootInActiveWindow`, focuses, clicks, and sets text via `ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE`.
- **`submitCurrentInput()`**: Tries API 30+ `AccessibilityAction.ACTION_IME_ENTER`, then scans non-editable buttons matching `Search`, `Go`, `Submit`, `Send`, `Done`, and finally falls back to clicking Chrome autocomplete item `#line_1`.

### 7.4 Package Resolution (`InstalledAppsResolver.kt`)

Resolves friendly app names (case-insensitive) in 3 tiers:
1. Explicit `packageHint` via `PackageManager.getLaunchIntentForPackage()`.
2. Built-in alias table `knownPackages` covering 17 common system/consumer apps (`chrome`, `google chrome`, `browser`, `youtube`, `settings`, `gmail`, `maps`, `camera`, `calculator`, `clock`, `calendar`, `play store`, `messages`, `phone`, `contacts`, `files`).
3. Full launcher query (`Intent(ACTION_MAIN).addCategory(CATEGORY_LAUNCHER)`) checking exact label match first, then substring match. Adds `Intent.FLAG_ACTIVITY_NEW_TASK` to every returned launch `Intent`.

---

## 8. Phase 2: Demonstration Mode, Coalescing Recorder, Editable Reviews & Workflow Engine

### 8.1 Event Capture & Noise Filtering (`DemonstrationRecorder.kt`)

State machine: `IDLE` → `RECORDING` ↔ `PAUSED` → `REVIEWING` → `IDLE`.

While `RECORDING`, `DemonstrationRecorder` filters out Nova's own package, `com.android.systemui`, and keyboards (`inputmethod`, Gboard, Samsung Honeyboard, SwiftKey), then captures:
- **App Switches (`TYPE_WINDOW_STATE_CHANGED`)**: Only records when package changes AND `isLaunchableApp(pkg)` is true, preventing transient bottom-sheets or internal overlays from polluting the step list.
- **Clicks (`TYPE_VIEW_CLICKED`)**: Deduplicates identical `CLICK|pkg|viewId|text|desc` fingerprints within `450ms` and **skips clicks on `isEditable == true` fields** so tapping a search bar before typing doesn't create a redundant click step before `FIND_AND_INPUT`.
- **Typing Keystroke Coalescing (`TYPE_VIEW_TEXT_CHANGED`)**: Instead of recording 8 separate steps for typing `"WhatsApp"`, if the previous step is `FIND_AND_INPUT` in the same `packageName` and `viewId` within `4000ms`, it overwrites `last.inputValue = typed` in place. Automatically sets `isParameterCandidate = true` and derives snake_case `suggestedParamKey` from view ID/hint/description.
- **Scrolling (`TYPE_VIEW_SCROLLED`)**: Debounces continuous scroll events in the same package & direction within `1400ms`.

### 8.2 Editable Review & Inline Step Editor (`SkillsScreen.kt` + `WorkflowStepEditorDialog.kt`)

When stopping Demonstration Mode (`stopDemonstrationAndAnalyze()`), Nova transitions cleanly:
1. If stopped from the floating overlay (`NovaOverlayService`), calls `onOpenFullApp()`, and `MainActivity`'s `LaunchedEffect(demoState)` automatically switches `selectedTab = 1` (**Skills**) when `demoState == REVIEWING`.
2. Runs `groqClient.synthesizeWorkflowFromDemonstration(...)` (with spinner banner) and populates `coordinator.synthesizedDraft`.
3. `DemonstrationReviewDialog` opens with full editing controls (no longer read-only):
   - Edit **Skill Name**, **Purpose**, **Comma-separated Voice Triggers**, and **Ask confirmation before running** switch.
   - Manage **Workflow Parameters** (`WorkflowParameterEditorModal` — key, prompt label, default value, required flag).
   - For every captured/synthesized step via `EditableWorkflowStepRow` + `WorkflowStepEditorModal`:
     - **Move Up / Move Down** reorder buttons.
     - **Add New Manual Step** button.
     - **Edit Step** modal (`action`, `appName`, `packageName`, `targetText`, `targetDescription`, `targetViewId`, `inputText`, `parameterKey`, `direction`, `conditionType` + condition target/package, `delayMs`, `allowScrollRecovery`, `requiresConfirmation`).
     - **Delete Step** button.

### 8.3 Fuzzy Skill Matching (`SkillMatcher.kt`)

Scored matching lets users invoke saved workflows naturally with inline arguments:
- Exact normalized query == skill name: `+120`
- Skill name contained in query: `+95`
- Exact trigger phrase contained: `+85` (or `+20 * overlap` for ≥2 shared non-stop-word tokens)
- Skill name token ratio: `+0..70`
- Description token overlap: `+0..24` (`>= 45` threshold required to match)
- **Inline Parameter Extraction (`extractInlineParameters`)**: Matches `<key|label> (=|:|is|as) <value>` OR single-parameter convenience suffix `with <value>` / `for <value>` (e.g., `"Run my Open WhatsApp Quickly skill with Telegram"` → `{paramKey: "Telegram"}`).

### 8.4 Pause/Resume/Stop, Conditional Execution & Assistance Escalation (`WorkflowEngine.kt`)

`WorkflowEngine` executes steps in a coroutine `while (index < steps.size)` loop supporting:
1. **Live Pause/Resume/Stop**: Uses `@Volatile pauseRequested`/`stopRequested` and `CompletableDeferred<Unit>` (`awaitIfPaused()`), updating `liveProgress: StateFlow<LiveWorkflowProgress?>` rendered by `LiveWorkflowControlBar` inside both `SkillsScreen` and `NovaOverlayService`.
2. **Conditional Branching (`evaluateCondition`)**: Supports `ALWAYS`, `IF_ELEMENT_EXISTS`, `IF_ELEMENT_NOT_EXISTS`, `IF_ON_SCREEN_TEXT`, and `IF_PACKAGE_IS`. Unmet steps log status `"SKIPPED"` without failing the workflow.
3. **3-Tier Recovery on Step Failure**:
   - **Tier 1 (Local Scroll & Retry)**: Up to `retryCount + 1` (max 4) attempts; if `allowScrollRecovery == true` on click/input steps, waits `500ms`, scrolls `DOWN`, waits `450ms`, and retries.
   - **Tier 2 (AI Interface Adaptation)**: Snapshots visible screen via `inspectActiveScreenSummary(20)`, calls `onAdaptFailedStep` → `GroqClient.adaptFailedUiStep`, and executes returned 1–3 replacement steps, logging status `"ADAPTED"`.
   - **Tier 3 (Human-in-the-Loop Escalation)**: Suspends cleanly on `assistanceSignal = CompletableDeferred<AssistanceResolution>()` while presenting `UserAssistanceDialog` (with live screen summary preview) letting the user navigate manually and choose **Retry**, **Skip**, or **Stop**.
4. **Post-Run Persistence**: Records `SkillEntity.runCount++` & status, writes detailed `StepExecutionLogEntry` JSON to `skill_execution_logs`, updates `FREQUENT_APP` counts, and records completed workflows into `PREVIOUS_TASK` memory.

---

## 9. Phase 3: 6-Category Contextual Memory System

### 9.1 Memory Data Model (`MemoryCategory` & `MemoryEntity`)

Table `contextual_memories` (indexed on `category` and `updatedAt`) partitions persistent knowledge into 6 explicit layers:

| Enum Key (`MemoryCategory`) | UI Label | Source / Trigger Mechanism |
| --- | --- | --- |
| `USER_PREFERENCE` | Preferences | Auto-captured via `<nova_memory>` tags from Groq + manual create/edit in `MemoryScreen` |
| `PERSONAL_CONTEXT` | Personal | Personal facts, contacts, emails, active projects (`<nova_memory>` or manual) |
| `FREQUENT_APP` | Frequent Apps | Auto-incremented (`usageCount++`) in `NovaCoordinator.recordFrequentAppUsage()` on every `OPEN_APP` step & email draft launch |
| `PREVIOUS_TASK` | Past Tasks | Auto-recorded by `recordPreviousTaskMemory()` after completed single-app plans, skills, multi-stage plans, and email approvals |
| `SAVED_WORKFLOW` | Workflows | Auto-synced via `syncWorkflowMemory()` whenever a skill is created or edited in `SkillsScreen` |
| `CONVERSATION_CONTEXT` | Conversations | Cross-thread topics saved via `<nova_memory>` or `TaskStageType.SAVE_MEMORY` |

Upserts use case-insensitive matching on `(category, LOWER(title))` (`MemoryDao.findByCategoryAndTitle`): updating an existing title preserves the highest `importance` (`1..5`), increments `usageCount`, and refreshes `updatedAt`.

### 9.2 Prompt Snapshot Builder (`MemoryContextBuilder.formatMemoryPromptContext`)

On every online turn (and `ORGANIZE_SUMMARY` stage), `MemoryContextBuilder` selects up to `maxPerCategory = 5` entries per category sorted by `importance DESC, updatedAt DESC`:
- Enriches `SAVED_WORKFLOW` automatically from `SkillEntity` rows (including `[params: key1, key2]`) even before duplicate memory rows exist.
- Falls back to the last 3 `COMPLETED` `TaskHistoryEntity` records if `PREVIOUS_TASK` has no explicit memory entries yet.
- Outputs concise headered sections `[User Preferences]`, `[Personal Context]`, etc., so Groq has full personal & capability awareness with minimal token overhead.

---

## 10. Phase 3: Multi-Stage AI Task Planning, Web Research, Adaptive UI Repair & Approval Gates

### 10.1 Reference End-to-End Walkthrough

Prompt: *"Nova, find the information I need online, organize it into a summary and prepare an email containing the results."*

```text
User Prompt
  │
  ▼
GroqClient.generateReply() emits <nova_plan>:
  Stage 1: WEB_RESEARCH     ──► WebResearchTool.searchOnline(query)
  │                             writes contextVars["research_findings"] & ["last_result"]
  ▼
  Stage 2: ORGANIZE_SUMMARY ──► GroqClient.organizeInformation(rawSources + memoryContext)
  │                             writes contextVars["summary"] & ["research_summary"]
  │                             inserts formatted summary bubble in chat
  ▼
  Stage 3: PREPARE_EMAIL    ──► resolves "{{summary}}" inside emailBodyTemplate & subject
                                pauses task at PENDING_CONFIRMATION
                                sets _pendingExternalAction -> ExternalActionApprovalDialog
                                │
                                └──► User edits To/Subject/Body & clicks "Open Email Draft"
                                       │
                                       ▼
                                     Intent.ACTION_SENDTO ("mailto:...?subject=...&body=...")
                                     (or Intent.ACTION_SEND chooser fallback)
                                     logs FREQUENT_APP("Email") + PREVIOUS_TASK + COMPLETED
```

### 10.2 All 9 `TaskStageType` Handlers (`NovaCoordinator.runTaskPlanStages`)

1. `WEB_RESEARCH`: Resolves `{{var}}` templates in `stage.query`, calls `webResearchTool.searchOnline(query)`, fails cleanly if 0 readable snippets return, saves numbered snippets to `contextVars["research_findings"]` & `["last_result"]`, and posts a system progress note.
2. `ORGANIZE_SUMMARY`: Concatenates distinct non-blank `research_findings`, `screen_text`, and `last_result`, calls `groqClient.organizeInformation()` (with `memoryContext`), saves result into `contextVars["summary"]`, `["research_summary"]`, and `["last_result"]`, and emits an `ASSISTANT` chat message containing the organized summary.
3. `READ_SCREEN`: Calls `NovaAccessibilityService.instance?.inspectActiveScreenSummary(24)` and stores it in `contextVars["screen_text"]` & `["last_result"]`.
4. `CHECK_WEATHER`: Calls `checkWeatherForConversation(stage.weatherLocation, stage.weatherTimeframe)` backed by `LocationWeatherService`, saves the spoken forecast into `contextVars["weather"]` & `["last_result"]`, and emits an `ASSISTANT` message (speaking it aloud).
5. `MANAGE_NOTES_TASKS`: Routes `ADD_TASKS`, `ADD_NOTE`, `GET_TASK`, `LIST_TASKS`, `LIST_NOTES`, `COMPLETE_TASK`, `DELETE_TASK`, and `SHARE_EXTERNAL` against `NoteTaskDao` and `InstalledAppsResolver.shareToNotesApp()`, saving the outcome to `contextVars["notes_result"]` & `["last_result"]`.
6. `RUN_SKILL`: Fuzzy-matches `stage.skillName` via `SkillMatcher`, merges skill `defaultValue`s with `{{var}}`-resolved `stage.parameters`, and runs `workflowEngine.executeWorkflow(...)`.
7. `UI_AUTOMATION`: Resolves `{{var}}` inside `step.inputText`, tracks `FREQUENT_APP` telemetry, and invokes `automationExecutor.executePlan(...)` (with scroll + AI adaptive recovery).
8. `SAVE_MEMORY`: Persists a structured `MemorySignal` resolved from `contextVars["summary"]` or explicit `stage.memoryContent`.
9. `PREPARE_EMAIL`: Resolves `emailSubject` and `emailBodyTemplate` (automatically appending `{{summary}}` if template omitted the placeholder), transitions task status to `PENDING_CONFIRMATION`, sets `_pendingExternalAction`, speaks notification aloud, and waits for explicit UI approval (`approveAndLaunchEmailDraft()` vs `cancelExternalAction()`).

### 10.3 `WebResearchTool.kt` 3-Source Cascade

Runs sequentially on `Dispatchers.IO` and deduplicates up to 6 `WebFinding(title, snippet, url)` records:
1. **DuckDuckGo Instant Answer API**: `https://api.duckduckgo.com/?q=...&format=json&no_html=1&skip_disambig=1` (`AbstractText`, `Answer`, and top 4 `RelatedTopics`).
2. **Wikipedia OpenSearch + REST v1 Summary**: Queries `en.wikipedia.org/w/api.php?action=opensearch&limit=3`, then fetches `/api/rest_v1/page/summary/<slug>` extracts (up to 650 chars each).
3. **DuckDuckGo HTML Lite Fallback**: If `findings.size < 4`, fetches `https://html.duckduckgo.com/html/?q=...` and extracts `result__a` + `result__snippet` blocks with `extractDuckDuckGoHtmlResults()` + `stripHtmlTags()`.

---

## 11. All 5 Screens, Live Voice Mode & Modal Dialogs (Compose UI Layer)

| Tab / View | Composable / File | Primary StateFlow Subscriptions & Interactions |
| --- | --- | --- |
| `0` (**Nova**) | `AssistantScreen.kt` | Header orb (tap -> `HAPPY_TAP` bounce), Online/Offline badge, Interrupt TTS, **1-tap Skydive Screen Co-Pilot launch button (`Bolt`)**, Launch/Stop Overlay toggle, New Conversation, Live Voice & Translator launch buttons, progress bars (`executionProgress`, `liveWorkflowProgress`, `DemonstrationRecordingBar`), Confirmation card, Message feed (`LazyColumn`), Quick Chips, Voice Mic + Text Composer. |
| `1` (**Skills**) | `SkillsScreen.kt` + `WorkflowStepEditorDialog.kt` | Sub-tabs (`Skills` / `Execution Logs`). Demonstration Mode launcher, search bar, Skill Cards (Run, Edit, Rename, Delete), expandable `DemonstrationReviewDialog` (with editable fields, parameter list, step add/edit/reorder/delete), `SkillEditDialog`, `SkillRenameDialog`, and per-step log timeline. |
| `2` (**Memory**) | `MemoryScreen.kt` | Two sub-tabs: **(a) Tasks & Notes** — ordered numbered checklist (`#1, #2, #3...`) with completion checkboxes, batch task creation dialog, note cards, `Clear Done`, and **Send to Notes App** launcher (Google Keep, Samsung Notes, Notion, Obsidian, etc.); **(b) Contextual Memory** — 6 `MemoryCategory` filter strip, full-text search, **Clear Category**, importance/usage badges, and Add/Edit Modal (`1..5`). |
| `3` (**History**) | `HistoryScreen.kt` | Sub-tabs: **Conversations** (switch active thread, start new, cascade delete) & **Task Log** (status color badges `COMPLETED`/`FAILED`/`PENDING_CONFIRMATION`/`RUNNING`/`CANCELLED`, step progress, original prompt, feedback, Clear Task Log). |
| `4` (**Setup**) | `SettingsAndPermissionsScreen.kt` + `WakeWordSettingsSection.kt` | Guided Permission Cards (Microphone, Floating Overlay + Switch, Accessibility UI & Screen Vision, Notifications, **Location Access (Local Weather)**); `"Hey Nova"` Wake-Word card; Groq Key + **Fetch Models** + `openai/gpt-oss-120b`; Gemini Live API Key/Model + **Auto-Mute** switch + **Skydive Speed Tier (Balanced/Turbo)** & **Visual Annotations** toggles + Voice/Translator defaults. |
| **Live Overlay** | `VoiceModeScreen.kt` + `SkydiveHudManager.kt` | Full-screen 3-mode sheet (**Companion \| Skydive \| Translate**) showing live `NovaAvatarCanvas`, mic waveform, turn auto-mute badge, **Watch Over Apps** launcher, mid-task **Steer** bar, speed tier & HUD toggles, inline **Safety Check** card, and floating draggable Skydive HUD pill + system-wide Compose annotation canvas over third-party apps. |

**Global Overlays Hosted at Root in `MainActivity.kt`**:
- `SkillParametersDialog` (`pendingSkillParams`)
- `SkillConfirmationDialog` (`pendingSkillConfirmation`)
- `ExternalActionApprovalDialog` (`pendingExternalAction` — editable To, Subject, Body)
- `UserAssistanceDialog` (`userAssistancePrompt` — Retry, Skip, Stop with active screen preview)

---

## 12. Security Model, Permissions & Guardrails

### 12.1 AES-256-GCM Secret Storage & Key Resolution (`SecureKeyStore.kt`)

```kotlin
val masterKey = MasterKey.Builder(context.applicationContext)
    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
    .build()
EncryptedSharedPreferences.create(
    context.applicationContext,
    "nova_encrypted_keys",
    masterKey,
    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
)
```

Key lookup priority (`getEffectiveGroqApiKey()`):
1. User-supplied encrypted key saved from the **Setup** tab (`nova_encrypted_keys`).
2. CI-injected compile-time constant `BuildConfig.GROQ_API_KEY` (only populated if `GROQ_API_KEY` env var is present during Gradle build). Zero secrets exist in git.

### 12.2 `SensitiveActionGuard` Keyword Safeguards (`ActionPlanParser.kt`)

Scans `instruction + plan.summary + step.targetText + step.targetDescription + step.inputText` for 26 high-risk substrings (`pay`, `payment`, `purchase`, `buy`, `checkout`, `transfer`, `send money`, `wire`, `bank`, `delete`, `erase`, `remove`, `uninstall`, `factory reset`, `reset device`, `format`, `send message`, `send email`, `send sms`, `post publicly`, `publish`, `password`, `pin code`, `biometric`, `security settings`, `call `, `dial `). Even if an LLM forgets `"requiresConfirmation": true`, local code upgrades the plan to require explicit user confirmation.

### 12.3 Android Manifest Permissions (`AndroidManifest.xml`)

- `INTERNET` & `ACCESS_NETWORK_STATE` — Groq inference, Gemini Live BiDi WebSocket, Open-Meteo weather/geocoding, `WebResearchTool`, and real-time `NetworkCallback` state.
- `RECORD_AUDIO` — Runtime microphone input for STT, Sherpa-ONNX `"Hey Nova"` wake word, and Gemini Live voice chat.
- `ACCESS_COARSE_LOCATION` & `ACCESS_FINE_LOCATION` — Runtime opt-in on-demand location lookup (`LocationWeatherService`) for local weather & forecast queries without background tracking.
- `SYSTEM_ALERT_WINDOW` — Special app access (`ACTION_MANAGE_OVERLAY_PERMISSION`) for the floating bubble.
- `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` (`NovaOverlayService`) & `FOREGROUND_SERVICE_MICROPHONE` (`WakeWordService`, `LiveVoiceForegroundService`) — Android 14/15+ foreground service compliance.
- `POST_NOTIFICATIONS` & `WAKE_LOCK` — Runtime notification permission (`API 33+`) and bounded wake lock for standby reliability.
- `BIND_ACCESSIBILITY_SERVICE` — Opt-in Accessibility toggle for UI automation and on-command screen vision (`takeScreenshot`).
- `<queries>` declarations for `ACTION_MAIN`/`CATEGORY_LAUNCHER`, `android.speech.RecognitionService`, `android.intent.action.TTS_SERVICE`, `Intent.ACTION_SEND` (`text/plain`), and `android.intent.action.CREATE_NOTE` (required on Android 11+ to discover external notes apps and speech engines).

---

## 13. Room v4 Database Schema, DAOs & Migrations

Database name: `nova_assistant.db` (`NovaDatabase.kt`, `exportSchema = true`, schemas written to `app/schemas/`).

### Schema DDL Summary

```sql
-- v1 Core Tables
CREATE TABLE conversations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL);
CREATE TABLE messages (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    conversationId INTEGER NOT NULL,
    role TEXT NOT NULL,               -- USER | ASSISTANT | SYSTEM
    content TEXT NOT NULL,
    isOfflineResponse INTEGER NOT NULL,
    actionSummary TEXT,
    timestamp INTEGER NOT NULL,
    FOREIGN KEY(conversationId) REFERENCES conversations(id) ON DELETE CASCADE
);
CREATE TABLE task_history (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    instruction TEXT NOT NULL,
    planSummary TEXT NOT NULL,
    status TEXT NOT NULL,             -- PENDING_CONFIRMATION | RUNNING | COMPLETED | FAILED | CANCELLED
    stepsExecuted INTEGER NOT NULL,
    totalSteps INTEGER NOT NULL,
    feedbackMessage TEXT NOT NULL,
    createdAt INTEGER NOT NULL
);

-- v2 Skills & Logs (MIGRATION_1_2)
CREATE TABLE skills (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    name TEXT NOT NULL,
    description TEXT NOT NULL,
    workflowJson TEXT NOT NULL,       -- Kotlinx-serialized WorkflowDefinition
    triggerPhrasesCsv TEXT NOT NULL,
    isFromDemonstration INTEGER NOT NULL DEFAULT 0,
    runCount INTEGER NOT NULL DEFAULT 0,
    lastRunStatus TEXT,
    lastRunAt INTEGER,
    createdAt INTEGER NOT NULL,
    updatedAt INTEGER NOT NULL
);
CREATE TABLE skill_execution_logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    skillId INTEGER NOT NULL,
    skillName TEXT NOT NULL,
    status TEXT NOT NULL,
    stepsCompleted INTEGER NOT NULL,
    totalSteps INTEGER NOT NULL,
    parametersUsedJson TEXT NOT NULL,
    stepLogsJson TEXT NOT NULL,       -- List<StepExecutionLogEntry>
    summaryMessage TEXT NOT NULL,
    startedAt INTEGER NOT NULL,
    finishedAt INTEGER NOT NULL,
    FOREIGN KEY(skillId) REFERENCES skills(id) ON DELETE CASCADE
);

-- v3 Persistent Contextual Memory (MIGRATION_2_3)
CREATE TABLE contextual_memories (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    category TEXT NOT NULL,           -- MemoryCategory.name
    title TEXT NOT NULL,
    content TEXT NOT NULL,
    source TEXT NOT NULL DEFAULT 'USER',
    importance INTEGER NOT NULL DEFAULT 3,
    usageCount INTEGER NOT NULL DEFAULT 1,
    createdAt INTEGER NOT NULL,
    updatedAt INTEGER NOT NULL
);

-- v4 Ordered Tasks & Notes (MIGRATION_3_4)
CREATE TABLE notes_tasks (
    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
    entryType TEXT NOT NULL DEFAULT 'TASK', -- TASK | NOTE
    title TEXT NOT NULL,
    content TEXT NOT NULL DEFAULT '',
    category TEXT NOT NULL DEFAULT 'General',
    position INTEGER NOT NULL DEFAULT 1,
    isCompleted INTEGER NOT NULL DEFAULT 0,
    dueHint TEXT,
    createdAt INTEGER NOT NULL,
    updatedAt INTEGER NOT NULL,
    completedAt INTEGER
);
```

---

## 14. Build Configuration, Unit Tests & Codemagic CI/CD

### 14.1 Gradle Toolchain (`app/build.gradle.kts` + `gradle/libs.versions.toml`)

- **Plugins**: AGP `8.7.2`, Kotlin `2.0.21`, Kotlin Compose Plugin, Kotlin Serialization `1.7.3`, KSP `2.0.21-1.0.27`.
- **Libraries**: Sherpa-ONNX `2.0.4` (`app/libs/sherpa-onnx-2.0.4.aar` + GigaSpeech 3.3M KWS assets verified by SHA-256), Room `2.6.1`, DataStore `1.1.1`, Security Crypto (`androidx.security:security-crypto`), OkHttp `4.12.0`, Compose BOM `2024.11.00`, Material Icons Extended.
- **CI Env Injection**: Reads `System.getenv("GROQ_API_KEY")`, strips quotes/whitespace, escapes quotes/backslashes, and generates `BuildConfig.GROQ_API_KEY`.

### 14.2 Unit Test Suites (`app/src/test/java/com/nova/assistant/` & `src/data/`)

| Suite | Tested Logic |
| --- | --- |
| `ActionPlanParserTest.kt` | Extracts `<nova_action>`/`<nova_plan>` cleanly, strips fences, applies `SensitiveActionGuard`. |
| `AvatarGazeMathTest.kt` | Verifies 2.5D spherical yaw/pitch clamping, scroll direction mapping, and drag velocity kinematics. |
| `GeminiLiveProtocolTest.kt` | Validates BiDi setup frames (including `inspect_user_screen`, `check_local_weather`, `manage_notes_and_tasks`), translate-model gating, video JPEG frames, and streaming transcript merging. |
| `GroqModelSelectionTest.kt` | Verifies filtering non-chat models (`whisper`, `tts`, `guard`), ranking, and 404/decommissioned retry predicates. |
| `LivePromptBuilderTest.kt` | Validates conversational prompt rules, all live tools, Two-Way Translator Twi/French/English instructions, heuristic language detection, and RMS math. |
| `LiveTurnAutoMuteControllerTest.kt` | Verifies pause-after-speech auto-mute, bleed threshold gating, `TurnComplete` + playback drain unmute order, and watchdog safety unlock. |
| `OfflineCommandRouterTest.kt` | Tests regex routes (`open & search`, `scroll`, `back`, `home`, `read screen`, sensitive `tap`). |
| `Phase3IntelligenceAndMemoryTest.kt` | Validates `<nova_plan>` parsing, `<nova_memory>` extraction, 6-category normalization, prompt snapshot generation, and HTML stripping. |
| `SkillMatcherAndWorkflowTest.kt` | Tests fuzzy skill scoring, `with`/`for`/`key=value` inline parameter extraction, and demonstration fallback synthesis. |
| `SkydiveSystemTest.kt` | Tests `0..1000` coordinate projection, indexed UI element map formatting, `steps` multi-step batch parsing, long-scroll strokes, `SCROLL_TO_TEXT`, `SleepCommandDetector`, `SkydiveFrameStreamPolicy`, and `SkydiveSafetyGuard`. |
| `WakeWordSystemTest.kt` | Tests Sherpa-ONNX keyword encoding, RMS silence detection, cooldown debouncing, and timeout standby transitions. |
| `WeatherAndNotesTest.kt` | Tests Open-Meteo geocoding/forecast JSON parsing (`°C` & `°F`), ordinal task resolution (`"third"`/`"last"`/`#3`), batch splitting, and in-place note updates/appends/reads/deletions. |
| `src/data/novaContent.test.ts` | Validates interactive web landing page data, email alert validation, 6 memory schemas, and guide builder (`npx --yes tsx --test src/data/novaContent.test.ts`). |

### 14.3 Codemagic Pipelines (`codemagic.yaml`)

- **`nova-android-debug`** (`mac_mini_m2`, Java 17, optional env group `nova_secrets`):
  1. Writes `sdk.dir=$ANDROID_SDK_ROOT` into `local.properties`.
  2. Downloads/bootstraps Gradle `8.9` wrapper if `gradle-wrapper.jar` is absent.
  3. Runs `./gradlew testDebugUnitTest --no-daemon`.
  4. Builds `./gradlew assembleDebug --no-daemon` and publishes `app/build/outputs/apk/debug/*.apk`.
- **`nova-android-release`**: Signed with `nova_keystore`, R8 minified + resource shrunk (`isMinifyEnabled = true`, `isShrinkResources = true`), outputs release APK + ProGuard `mapping.txt`.

---

## 15. Developer Extension Recipes (How to Modify & Extend Nova)

### How to Add a New UI Automation Action (`AutomationActionType`)
1. Add the enum constant to `AutomationActionType` in `domain/NovaModels.kt`.
2. Implement the accessibility behavior method in `accessibility/NovaAccessibilityService.kt`.
3. Wire it in BOTH `AutomationExecutor.executeSingleStep()` + `describeStep()` AND `WorkflowEngine.executeSingleAttempt()` + `describeStep()`.
4. Add its name to `GroqClient.SYSTEM_PROMPT` (`Supported AutomationActionType values`) and `adaptFailedUiStep()` prompt; `WorkflowStepEditorModal` picks it up automatically via `AutomationActionType.entries`.
5. Add unit test coverage in `OfflineCommandRouterTest.kt` or `ActionPlanParserTest.kt`.

### How to Add a New Multi-Stage Plan Step (`TaskStageType`)
1. Add the enum constant and any optional fields on `TaskStage` in `domain/TaskPlanModels.kt`.
2. Document the stage JSON example inside `GroqClient.SYSTEM_PROMPT` under `=== 2. COMPLEX MULTI-STEP TASK PLANNING (<nova_plan>) ===`.
3. Add a `when (stage.type)` branch inside `NovaCoordinator.runTaskPlanStages()`, reading from and writing back to `contextVars`.
4. If external/irreversible side effects occur, emit `_pendingExternalAction` or require `requiresConfirmation = true` instead of executing silently.
5. Add a parsing & safety assertion in `Phase3IntelligenceAndMemoryTest.kt`.

### How to Add a New Memory Category (`MemoryCategory`)
1. Add the entry (with `displayName`, `shortLabel`, `description`) in `domain/MemoryModels.kt` and update `fromRaw()` alias mapping if needed.
2. Insert it into `orderedCategories` inside `MemoryContextBuilder.formatMemoryPromptContext()`.
3. Update `GroqClient.SYSTEM_PROMPT` `<nova_memory>` category list if Groq should auto-emit signals into it. (`MemoryScreen.kt` renders all categories dynamically from `MemoryCategory.entries`).

### How to Update the Room Database Schema
1. Add/modify `@Entity` classes in `data/local/NovaEntities.kt` and DAO queries in `NovaDaos.kt`.
2. Increment `version` in `@Database(..., version = X)` inside `NovaDatabase.kt`.
3. Implement `val MIGRATION_3_4 = object : Migration(3, 4) { ... }` executing exact SQLite DDL (`CREATE TABLE` / `ALTER TABLE` / `CREATE INDEX`) and register it in `.addMigrations(...)`.

### How to Customize Character Expressions or Overlay Behavior
1. Edit projection formulas in `domain/AvatarGazeMath.kt` and add matching unit tests in `AvatarGazeMathTest.kt`.
2. Customize gradients, eyes, or idle routines in `ui/components/NovaAvatarCanvas.kt` and splash sequence timings in `ui/components/NovaSplashScreen.kt`.
3. Tune collapsed overlay size (`width = 92.dp, height = 104.dp`), drag velocity fling threshold (`220f`), or expanded panel width (`326.dp`) in `overlay/NovaOverlayService.kt`.

---

## 16. Complete File Directory

- **Application & Orchestration (`com.nova.assistant`)**: `NovaApplication.kt`, `MainActivity.kt`, `NovaCoordinator.kt`
- **AI & Web Research (`com.nova.assistant.ai`)**: `GroqClient.kt`, `WebResearchTool.kt`
- **Accessibility, Apps & Automation (`com.nova.assistant.accessibility`)**: `NovaAccessibilityService.kt`, `DemonstrationRecorder.kt`, `WorkflowEngine.kt`, `AutomationExecutor.kt`, `InstalledAppsResolver.kt`
- **Pure Domain Logic & Models (`com.nova.assistant.domain`)**: `NovaModels.kt`, `WorkflowModels.kt`, `WorkflowSerializer.kt`, `TaskPlanModels.kt`, `MemoryModels.kt`, `MemoryContextBuilder.kt`, `ActionPlanParser.kt`, `SkillMatcher.kt`, `OfflineCommandRouter.kt`, `AvatarGazeMath.kt`, `VoiceModeModels.kt`, `LivePromptBuilder.kt`, `WeatherFormatter.kt`, `NotesTasksHelper.kt`, `SkydiveModels.kt`, `SkydiveEngineHelper.kt`, `SleepCommandDetector.kt`
- **Database, Security & Preferences (`com.nova.assistant.data.*`)**: `local/NovaDatabase.kt`, `local/NovaEntities.kt`, `local/NovaDaos.kt`, `preferences/SecureKeyStore.kt`, `preferences/SettingsRepository.kt`
- **Location & Weather (`com.nova.assistant.location`)**: `LocationWeatherService.kt`
- **Floating & Skydive Overlays (`com.nova.assistant.overlay`, `skydive`)**: `NovaOverlayService.kt`, `OverlayLifecycleOwner.kt`, `SkydiveHudManager.kt`
- **Voice, Live Speech & Auto-Mute (`com.nova.assistant.voice`, `util`)**: `NovaSpeechRecognizer.kt`, `NovaTextToSpeech.kt`, `AndroidLiveAudioEngine.kt`, `GeminiLiveProtocol.kt`, `GeminiLiveVoiceProvider.kt`, `LiveTurnAutoMuteController.kt`, `LiveVoiceForegroundService.kt`, `NetworkMonitor.kt`, `PermissionHelper.kt`
- **Offline Wake Word (`com.nova.assistant.wakeword`)**: `WakeWordModels.kt`, `WakeWordEngine.kt`, `SherpaOnnxWakeWordEngine.kt`, `WakeWordKeywordEncoder.kt`, `WakeWordAudioProcessor.kt`, `WakeWordTimeoutController.kt`, `WakeWordNotificationManager.kt`, `WakeWordService.kt`, `WakeWordManager.kt`, `WakeWordBootGuard.kt`
- **Jetpack Compose UI (`com.nova.assistant.ui.*`)**: `theme/Theme.kt`, `components/NovaSplashScreen.kt`, `components/NovaAvatarCanvas.kt`, `components/WorkflowDialogs.kt`, `components/WorkflowStepEditorDialog.kt`, `screens/AssistantScreen.kt`, `screens/SkillsScreen.kt`, `screens/MemoryScreen.kt`, `screens/HistoryScreen.kt`, `screens/SettingsAndPermissionsScreen.kt`, `screens/VoiceModeScreen.kt`, `screens/WakeWordSettingsSection.kt`
- **Android Manifest & Resources (`app/src/main/res`)**: `AndroidManifest.xml`, `drawable/ic_launcher_background.xml`, `drawable/ic_launcher_foreground.xml`, `drawable/ic_nova_notification.xml`, `mipmap-anydpi-v26/ic_launcher*.xml`, `values/themes.xml`, `values-v31/themes.xml`, `values/colors.xml`, `values/strings.xml`, `xml/nova_accessibility_config.xml`
- **Unit Tests (`app/src/test/java/com/nova/assistant`)**: `ActionPlanParserTest.kt`, `AvatarGazeMathTest.kt`, `GeminiLiveProtocolTest.kt`, `GroqModelSelectionTest.kt`, `LivePromptBuilderTest.kt`, `LiveTurnAutoMuteControllerTest.kt`, `OfflineCommandRouterTest.kt`, `Phase3IntelligenceAndMemoryTest.kt`, `SkillMatcherAndWorkflowTest.kt`, `SkydiveSystemTest.kt`, `WakeWordSystemTest.kt`, `WeatherAndNotesTest.kt`
- **Build & CI**: `build.gradle.kts`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `codemagic.yaml`
- **Web Companion & Interactive Showcase (`src/`)**: `App.tsx`, `data/novaContent.ts`, `data/novaContent.test.ts`, `components/NovaCharacterInteractive.tsx`, `components/PipelinePlayground.tsx`, `components/ArchitectureAndGuide.tsx`, `assets/images/nova_device_showcase_1796829169702.jpg`, `assets/images/nova_neural_architecture_1796829167923.jpg`

---

## 17. Reported Issues, Root-Cause Forensics & Implemented Fixes

This engineering ledger tracks every critical runtime, UI automation, background voice, and wake-word issue reported during real-device testing (including screen recordings on Android 14/15 & HiOS/XOS devices) together with the verified root causes and exact architectural fixes implemented.

### 17.1 Fatal Process Crash the Instant Nova Leaves Its App or Opens Another App (Skydive HUD Crash)

- **Reported Symptom:** Inside Nova's Voice/Skydive screen, Nova talks and responds normally, and can launch a third-party app (e.g., WhatsApp, ColorNote, Chrome) on command. However, the exact instant the other app opens (or the user leaves Nova for Android Accessibility Settings), the entire Nova app crashes in the background, Android's top-right green microphone indicator vanishes, the floating Skydive HUD and AI mouse cursor never appear, and after two rapid crashes Android stops restarting `"Hey Nova"` wake-word standby until Nova is opened manually.
- **Root Cause:**
  1. **Missing `ViewTreeLifecycleOwner` on Root `WindowManager` Container (`SkydiveHudManager.kt`):** Both `attachAnnotationWindow()` and `attachControlPillWindow()` wrapped `ComposeView` inside a root `FrameLayout` (`container`) and only called `setViewTreeLifecycleOwner`, `setViewTreeViewModelStoreOwner`, and `setViewTreeSavedStateRegistryOwner` on the child `ComposeView`—never on `container`. While `WindowManager.addView(container, params)` returned synchronously without error, Jetpack Compose's `WindowRecomposer` resolves `ViewTreeLifecycleOwner` from the direct root child of `ViewRootImpl` (`container`) on the next Choreographer traversal frame (`~16ms` later), throwing an uncaught main-thread `IllegalStateException: ViewTreeLifecycleOwner not found from android.widget.FrameLayout` outside `runCatching` and killing the entire `com.nova.assistant` Linux process (taking down `MainActivity`, `LiveVoiceForegroundService`, `WakeWordService`, and `NovaAccessibilityService` simultaneously).
  2. **Frame-0 `isAttached` Tear-Down Race (`SkydiveHudManager.kt`):** Checking `annotationView?.isAttachedToWindow == true` before frame-0 traversal completed caused back-to-back calls (`OPEN_APP` -> `onHostAppBackgrounded()`) to immediately tear down and re-add the overlay windows mid-attach.
  3. **Premature `GLOBAL_ACTION_HOME` When Already in a Third-Party App (`NovaCoordinator.kt`):** `launchSkydiveOverOtherApps(minimizeNovaUi = true)` unconditionally fired `AccessibilityService.GLOBAL_ACTION_HOME` even when the user was already inside ColorNote/WhatsApp, throwing them back to the Home screen right before Crash #2.
- **Implemented Fixes:**
  - Set `setViewTreeLifecycleOwner(owner)`, `setViewTreeViewModelStoreOwner(owner)`, `setViewTreeSavedStateRegistryOwner(owner)`, and `Color.TRANSPARENT` on **both** the root `FrameLayout` (`container`) and child `ComposeView`, paired with `ViewCompositionStrategy.DisposeOnDetachedFromWindow`, `ContextThemeWrapper(rawContext, R.style.Theme_NovaAssistant)`, and automatic `TYPE_ACCESSIBILITY_OVERLAY` → `TYPE_APPLICATION_OVERLAY` fallback.
  - Replaced frame-0 `isAttachedToWindow` gating with an explicit `hudAdded` state flag so concurrent `showHudIfPermitted()` calls are idempotent and never tear down freshly added windows.
  - Guarded `GLOBAL_ACTION_HOME` in `launchSkydiveOverOtherApps()` with `isHostAppInForeground` so switching into Skydive while inside another app never minimizes that app.
  - Wired `NovaAccessibilityService.onServiceConnectedCallback` so enabling Accessibility immediately refreshes `PermissionSnapshot`, monitoring hooks, and Skydive HUD attachment without restarting Nova.

### 17.2 Background Microphone Cutoff on App Switch & Mode Transitions (`LiveVoiceForegroundService` & `AndroidLiveAudioEngine`)

- **Reported Symptom:** Switching from Translate into Skydive or opening a third-party app caused Android 14/15 to cut microphone access immediately (`LiveVoiceForegroundService.isRunning()` reported `false` and `onHostAppBackgrounded()` auto-paused the live voice session), or brief audio-focus interruptions from other apps silenced the mic permanently.
- **Root Cause:**
  1. Stopping `LiveVoiceForegroundService` during Translate mode cleared `runningFlag`, and re-entering Skydive did not re-promote `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MICROPHONE)` in both `onCreate()` and `onStartCommand()` before `AudioRecord` opened.
  2. `AndroidLiveAudioEngine` treated `AUDIOFOCUS_LOSS_TRANSIENT` like a session pause and lacked `AudioRecordingCallback` / zero-frame self-healing recovery when Android temporarily silenced the mic across app switches.
  3. `LiveVoiceForegroundService` returned `START_STICKY`, which could leave a zombie notification without an active WebSocket after an OS kill.
- **Implemented Fixes:**
  - Rebuilt `LiveVoiceForegroundService` to promote `FOREGROUND_SERVICE_TYPE_MICROPHONE` in both `onCreate()` and `onStartCommand(ACTION_START_OR_UPDATE)`, hold `PARTIAL_WAKE_LOCK` (`Nova:LiveVoiceActive`), expose `startAndAwaitReady(...)` so `AudioRecord` opens only **after** FGS promotion succeeds, and exit cleanly (`START_NOT_STICKY`) on null-intent restarts while `WakeWordService` handles persistent standby.
  - Updated `NovaCoordinator.onHostAppBackgrounded()` and `executeVoiceRoutedCommand()` so Skydive and Companion app-launch commands always promote `LiveVoiceForegroundService` beforehand and never auto-pause on app switch.
  - Hardened `AndroidLiveAudioEngine` to pause outbound mic frames transiently on `AUDIOFOCUS_LOSS_TRANSIENT` (auto-resuming and reopening `AudioRecord` on `AUDIOFOCUS_GAIN`), monitor `AudioManager.AudioRecordingCallback` (`isClientSilenced`), detect sustained zero-frame stalls (`>= 40` frames), and self-heal `AudioRecord` by alternating `VOICE_COMMUNICATION` / `MIC` up to 4 retries.

### 17.3 "Hey Nova" Wake-Word Failing After Long Sleep & Asking "Which App Are You Using?"

- **Reported Symptom:** After Nova slept for extended periods (Doze/overnight), saying `"Hey Nova"` failed to wake it; users had to manually open Nova and tap Voice Mode. Additionally, waking `"Hey Nova"` while already inside another app (e.g., ColorNote) opened Companion mode without screen context, prompting Nova to ask *"Could you let me know which app you're using?"*.
- **Root Cause:**
  1. `WakeWordService` called `WakeWordBootGuard.markAttemptStarted()` on background retry attempts, causing 2 OS Doze kills to trip `WakeWordBootRecoveryPolicy` and permanently flip `wakeWordEnabled = false`.
  2. During deep Doze, Android's audio HAL could hang `AudioRecord.read()` or emit 1-LSB digital silence (`<= 0.00005f`) without throwing an error; there was no heartbeat watchdog, no `ACTION_DEVICE_IDLE_MODE_CHANGED` receiver, and no `VOICE_RECOGNITION` ↔ `MIC` fallback.
  3. Missing pre-roll buffering clipped the quiet `"Hey"` onset after hours of gated silence, and `performWakeToLiveHandoff()` lacked a temporary wake lock and stale OkHttp socket eviction (`connectionPool.evictAll()`).
  4. `enterVoiceSleepMode()` stopped `LiveVoiceForegroundService` before starting `WakeWordService`, risking `ForegroundServiceStartNotAllowedException` on Android 14/15 when sleeping from the background.
  5. `startLiveSessionFromWakeWord()` always started `VoiceSessionMode.COMPANION` even when woken inside a third-party app with Accessibility enabled.
- **Implemented Fixes:**
  - Scoped `WakeWordBootGuard` strictly around native Sherpa-ONNX initialization (`engine.initialize()`) and cleared it immediately on success so background OS kills never disable wake-word standby.
  - Added a 15-second heartbeat watchdog (`> 12s` hung-read detection + 140-frame near-zero digital silence detection), `ACTION_DEVICE_IDLE_MODE_CHANGED` + screen-on/unlock recovery receiver, `VOICE_RECOGNITION` ↔ `MIC` source alternation, and a zero-allocation 300ms (`3`-frame) pre-roll ring buffer (`WakeWordAudioProcessor`, unit-tested in `WakeWordSystemTest`).
  - Added a 16-second `Nova:WakeHandoff` `PARTIAL_WAKE_LOCK`, 14-second Doze radio wake connect window, `httpClient.connectionPool.evictAll()` on fresh Live sessions, and `WakeWordService.prepareStandbyPaused()` before stopping `LiveVoiceForegroundService` during Sleep Mode handoff.
  - Updated `startLiveSessionFromWakeWord()` to wake directly into `VoiceSessionMode.SKYDIVE_COPILOT` (with live screen vision + HUD + AI cursor) whenever `"Hey Nova"` is triggered inside an external app with Accessibility enabled, and strengthened Companion's `LivePromptBuilder` rules to inspect the screen automatically instead of asking which app is open.
  - Added `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, live `PermissionSnapshot.batteryOptimizationIgnored` tracking, and a 1-tap **Allow Unrestricted** button in **Setup → Hands-Free Wake Word** for Android 14+, HiOS/XOS, and MagicOS devices.

### 17.4 Third-Party App Direct Interaction, Multi-Step Execution, AI Cursor & In-Place Note Updates

- **Reported Symptom:** Earlier Skydive builds could open apps on command but struggled to click buttons, type into third-party note editors, execute long scrolls, or chain multi-step tasks autonomously (e.g., opening a notes app, tapping `+`, and typing `"Mom is coming back"` without user prompts), and editing an existing note inside Nova created a duplicate note instead of updating it in place.
- **Root Cause:** Pure screenshot coordinate guesses drifted on dynamic layouts, `ACTION_SET_TEXT` failed silently on custom WebView/rich-text note editors without focus/clipboard paste fallback, scrolling used single short strokes, and `manage_notes_and_tasks` lacked dedicated in-place `UPDATE_NOTE` / `APPEND_NOTE` actions.
- **Implemented Fixes:**
  - Built indexed live UI element mapping (`captureIndexedUiElements` / `[id] Role "label" @(x,y)`) paired with multi-strategy `clickSmartElement()`, `inputTextSmart()` (with focus + `ACTION_SET_TEXT` + clipboard `ACTION_PASTE` + replace/append fallbacks), `performLongScroll()`, `scrollUntilTextVisible()`, and `steps` JSON multi-step batching.
  - Added a fluid desktop-style AI mouse cursor (`SkydiveCursorLayer` with click/double-click/long-press sonar rings, drag trail, and typing badge) inside `SkydiveHudManager`.
  - Added `UPDATE_NOTE`, `APPEND_NOTE`, `GET_NOTE`, and `DELETE_NOTE` to `NotesTasksHelper`, `GeminiLiveProtocol`, and `NovaCoordinator` (unit-tested in `WeatherAndNotesTest`) so existing notes update cleanly in place.

### 17.5 CI Unit Test & Kotlin Compilation Fixes

- **Reported Build Failures & Fixes:**
  - `WeatherAndNotesTest`: Fixed Open-Meteo JSON test assertion formatting mismatch.
  - `GeminiLiveProtocolTest`: Aligned Skydive tool declaration assertions with `skydive_inspect_screen` / `skydive_act_on_screen` / `skydive_annotate_screen` and client text steer frames.
  - `NovaCoordinator.kt` / `SkydiveHudManager.kt` Kotlin 2.0.21 compile fixes: Aligned `SkydiveCursorState` constructor parameter names (`label`, `actionToken`), made `inspectSkydiveScreenForTool(reason: String?)` nullable, hoisted `dp.toPx()` out of `DrawTransform` scope, and avoided smart-cast on delegated properties.
  - `WakeWordSystemTest`: Updated the 300ms pre-roll ring buffer test to open the acoustic energy gate via `shouldProcessFrame()` before asserting chronological flush, and made `setSelfPlaybackActive(true)` immediately clear any buffered pre-roll frames.

### 17.6 Pinpoint Click Accuracy, Real-Screen Coordinate Parity, Ultra-Fast Reaction Speed & Overnight Wake-Word Keepalive

- **Reported Symptom:** Nova frequently clicked neighboring/wrong rows or icons before finally hitting the requested item (e.g., tapping several wrong spots before opening a chat named `"NADUTEY"`), glitched or paused mid-task during multi-step runs, felt noticeably slow when thinking/tapping/scrolling, and could still be hard to wake with `"Hey Nova"` after several hours of deep sleep.
- **Root Cause:**
  1. **Display-Metrics Vertical Y-Offset (`NovaAccessibilityService.kt` & `SkydiveHudManager.kt`):** `resources.displayMetrics.heightPixels` excludes system status bar, display cutout, and navigation bar heights, whereas `AccessibilityNodeInfo.getBoundsInScreen()`, `takeScreenshot()`, and `dispatchGesture()` use **real physical screen pixels**. This shifted normalized Y coordinates vertically by up to 60–150px on phones with cutouts or 3-button nav bars, hitting neighboring rows above/below the target.
  2. **Loose Substring Node Matching & Blind Stale Fallback (`NovaAccessibilityService.kt`):** `findBestMatchingNode()` skipped `isVisibleToUser` filtering, allowed giant wrappers or message previews containing a query to compete with exact titles, stopped on the first window returning *any* match, used a 45-element index cap that dropped lower chat rows, and fell back blindly to stale cached coordinates when an explicit `targetText` failed to match live.
  3. **Duplicate Tree Walks, Artificial Pre-Click Delays & Conservative VAD (`NovaCoordinator.kt`, `SkydiveModels.kt`, `GeminiLiveProtocol.kt`):** Every tap traversed the entire accessibility tree twice (`resolveTargetNorm` + `clickSmartElement`), slept `200ms` *before* clicking, waited `240–280ms` between batch steps + `340–460ms` post-action settle, and used `silenceDurationMs = 700ms` / `START_SENSITIVITY_LOW` VAD in Skydive mode.
  4. **Overnight OEM Process Kills & Slow Recovery (`WakeWordService.kt`, `WakeWordModels.kt`, `AndroidManifest.xml`):** Aggressive OEM battery managers killed `WakeWordService` during hours of sleep with no `RECEIVE_BOOT_COMPLETED` / periodic `AlarmManager` self-healing ping, `scheduleRecovery` backed off up to `30s`, flat-silence detection waited `14s` (+ `25s` cooldown), and `BALANCED.minRmsGate = 0.0035f` filtered out softer first attempts.
- **Implemented Fixes:**
  - **Real Physical Screen Metrics Everywhere:** Added `getRealScreenSize()` (`WindowManager.currentWindowMetrics.bounds` on API 30+, `defaultDisplay.getRealMetrics()` on API 26–29) across `NovaAccessibilityService.kt` and `SkydiveHudManager.kt`, plus `LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES` on the full-screen overlay so screen capture, UI map, cursor tip, and touch taps align 1:1.
  - **High-Precision `SkydiveNodeMatcher` (`domain/SkydiveNodeMatcher.kt`, unit-tested in `SkydiveSystemTest`):** Scores **exact match > prefix > whole-word > length-weighted substring**, strictly filters invisible/oversized containers, compares candidates across **all** interactive windows (breaking ties by smallest bounding box), guards `findClickableAncestor` with `isSafeClickableContainer()`, validates cached `elementId` labels via `labelsCompatible()`, raises UI map capacity (`45 -> 72`), and refuses to blindly tap stale coordinates when an explicit `targetText` is not visibly present.
  - **Anti-Glitch & Mid-Task Speed Boost:** Switched `TAP` to single-pass `clickSmartElement(..., onTargetResolved = ...)`, suppressed trailing post-action `TYPE_VIEW_SCROLLED` animations from triggering false `Manual scroll detected` pauses, shortened tap stroke (`60ms -> 38ms`), trimmed cursor/batch/poll latencies (`animateCursorTo`: `200ms -> 28ms Turbo / 60ms Balanced`; `betweenDelay`: `100–125ms`; `waitForAppLaunchReady` poll: `60ms`), tightened `SkydiveSpeedTier` (`BALANCED`: `800ms / 260ms`, `TURBO`: `450ms / 140ms`), tuned Skydive-only Gemini Live VAD (`START_SENSITIVITY_HIGH`, `END_SENSITIVITY_HIGH`, `prefixPaddingMs = 120`, `silenceDurationMs = 380` — unit-tested in `GeminiLiveProtocolTest`), and upgraded `LivePromptBuilder` to prefer exact-row match, app Search, or `SCROLL_TO_TEXT` instead of guessing nearby rows.
  - **Overnight Wake-Word Self-Healing (`WakeWordKeepaliveReceiver.kt`):** Added `RECEIVE_BOOT_COMPLETED`, `android:stopWithTask="false"` on `WakeWordService`, and a Doze-safe 15-minute `AlarmManager.setAndAllowWhileIdle` health check while `wakeWordEnabled == true` (canceled immediately on explicit stop). Capped recovery backoff at `8s` (`0.9s -> 2s -> 4s -> 8s`), tightened flat-silence refresh (`9s` / `12s` cooldown) and watchdog (`10s`), trimmed handoff settle (`85ms -> 45ms`), and tuned `minRmsGate` (`BALANCED: 0.0022f`, `HIGH: 0.0013f`) without changing keyword threshold assertions.
