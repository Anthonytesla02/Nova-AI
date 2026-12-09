# Nova — Native Android AI Personal Assistant (Phases 1 & 2)

Nova is a native Android application written in **Kotlin** and **Jetpack Compose** using the Android SDK (Min SDK 26 / Target SDK 35).

## Phase 1 Implemented Capabilities
- **Animated 2D Talking-Head Avatar (`NovaAvatarCanvas.kt`)**: Procedural Canvas avatar with randomized natural blinking, eye-gaze drift, breathing aura, and reactive animations for Idle, Listening, Thinking, Speaking, Offline, and Error states.
- **Floating Draggable Overlay (`NovaOverlayService.kt`)**: Foreground `TYPE_APPLICATION_OVERLAY` service showing Nova above other apps with drag, expand-to-chat, minimize, dismiss, recording indicator, and live workflow controls.
- **Groq AI Conversation Engine (`GroqClient.kt`)**: Multi-turn context-aware Groq Chat Completions integration (`openai/gpt-oss-120b` default with automatic model discovery & fallback) with active-screen context injection, structured `<nova_action>` parsing, and encrypted API key storage (`EncryptedSharedPreferences`).
- **Voice Recognition & Speech Synthesis (`NovaSpeechRecognizer.kt`, `NovaTextToSpeech.kt`)**: Tap-to-talk speech-to-text, real offline capability detection, offline Android `TextToSpeech`, and instant speech interruption.
- **Android UI Automation (`NovaAccessibilityService.kt`, `AutomationExecutor.kt`)**: Semantic node inspection and interaction, live step feedback, and confirmation for sensitive actions.
- **Room / SQLite Persistence (`NovaDatabase.kt`)**: Persists conversations, messages, task history, saved skills, and step-by-step execution logs across app restarts.

## Phase 2 Implemented Capabilities
- **Demonstration Mode (`DemonstrationRecorder.kt`)**: Records real user interactions across apps (app identity, accessible view IDs, descriptions/text, coalesced inputs, scrolls, screen states, and parameter candidates) with review & editing before saving.
- **Learning & Workflow Engine (`WorkflowEngine.kt`, `SkillMatcher.kt`, `WorkflowSerializer.kt`, `GroqClient.synthesizeWorkflowFromDemonstration`)**: Converts demonstrations into named reusable workflows, retrieves saved skills via natural language (e.g. `"Nova, run my daily data entry routine"`), handles parameters and conditional steps, retries with safe scroll recovery, supports Pause/Resume/Stop controls, and pauses to request user assistance (`Retry / Skip / Stop`) if a step cannot be completed.
- **Automation Library (`SkillsScreen.kt`)**: Dedicated Skills tab to view, search, create, rename, edit workflows, delete, execute skills, and inspect detailed execution logs.

## Building an Installable APK on Codemagic.io
1. Push this repository to GitHub, GitLab, or Bitbucket.
2. In **Codemagic.io**, add the repository and choose `codemagic.yaml`.
3. Run the **Nova Android Debug APK** (`nova-android-debug`) workflow to run unit tests and produce `app-debug.apk`.
4. (Optional) Add your keystore (`nova_keystore`) in Codemagic Code Signing Identities and run **Nova Android Release APK** (`nova-android-release`).
5. Optionally set a `GROQ_API_KEY` environment variable in Codemagic, or enter your Groq API key (`gsk_...`) inside Nova's **Setup** screen (stored encrypted on-device).
