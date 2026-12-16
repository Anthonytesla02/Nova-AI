export type AvatarMood =
  | 'IDLE'
  | 'LISTENING'
  | 'THINKING'
  | 'SPEAKING'
  | 'RECORDING'
  | 'OFFLINE';

export interface PlaygroundStage {
  id: string;
  stageType: string;
  title: string;
  explanation: string;
  artifactLabel: string;
  artifactValue: string;
  avatarMood: AvatarMood;
  requiresApproval?: boolean;
}

export interface PlaygroundScenario {
  id: string;
  label: string;
  prompt: string;
  modeLabel: string;
  memoryReads: string[];
  stages: PlaygroundStage[];
  approvalPreview?: {
    recipient: string;
    subject: string;
    body: string;
  };
}

export interface MemoryLayerInfo {
  id: string;
  enumKey: string;
  title: string;
  shortLabel: string;
  origin: string;
  description: string;
  sampleEntries: Array<{
    title: string;
    detail: string;
    importance: number;
    usageCount: number;
  }>;
}

export interface GuideChapter {
  number: string;
  id: string;
  title: string;
  subtitle: string;
  modules: string[];
  summary: string;
  howItWorks: string;
  highlights: string[];
  promptSpec?: {
    title: string;
    prompt: string;
  };
  codeSnippet: {
    filename: string;
    language: string;
    code: string;
  };
}

export const AVATAR_MOOD_META: Record<
  AvatarMood,
  { label: string; caption: string; badgeText: string }
> = {
  IDLE: {
    label: 'Idle',
    caption:
      'Ambient breathing, randomized double blinks, playful jumps, and cursor-following 2.5D gaze projection.',
    badgeText: 'Autonomous personality loop active',
  },
  LISTENING: {
    label: 'Listening',
    caption:
      'Attentive dilated eyes and live voice-reactive mint perimeter ring scaled directly to microphone amplitude.',
    badgeText: 'Streaming speech amplitude',
  },
  THINKING: {
    label: 'Thinking',
    caption:
      'Upward pitch tilt with alternating left-right glance while Groq structures multi-stage plans and context.',
    badgeText: 'Synthesizing task plan',
  },
  SPEAKING: {
    label: 'Speaking',
    caption:
      'Harmonic cadence bounce with occasional > < happy chevrons synced to Android Text-to-Speech output.',
    badgeText: 'Voice response active',
  },
  RECORDING: {
    label: 'Demo Capture',
    caption:
      'Tracks screen taps, scroll directions, and app switches in real time while recording Demonstration Mode workflows.',
    badgeText: 'Observing UI demonstration',
  },
  OFFLINE: {
    label: 'Offline',
    caption:
      'Calm low-power slate palette with local deterministic routing for opening apps, scrolling, and reading screens.',
    badgeText: 'On-device local router ready',
  },
};

export const PLAYGROUND_SCENARIOS: PlaygroundScenario[] = [
  {
    id: 'research-email',
    label: 'Research & Draft Email',
    prompt:
      'Nova, find the latest solid-state EV battery breakthroughs online, organize them into a summary, and prepare an email with the results.',
    modeLabel: 'Multi-Stage TaskPlan · Groq + WebResearchTool',
    memoryReads: ['User Preferences: Concise bulleted executive briefs', 'Frequent Apps: Email'],
    stages: [
      {
        id: 'st-1',
        stageType: 'WEB_RESEARCH',
        title: 'Multi-Source Web Research',
        explanation:
          'Queries DuckDuckGo Instant Answer, Wikipedia REST summaries, and HTML snippet fallback to gather verified sources.',
        artifactLabel: 'contextVars["research_findings"]',
        artifactValue:
          '6 ranked web snippets collected on silicon-anode & solid-electrolyte energy density milestones.',
        avatarMood: 'THINKING',
      },
      {
        id: 'st-2',
        stageType: 'ORGANIZE_SUMMARY',
        title: 'Structured Knowledge Synthesis',
        explanation:
          'GroqClient.organizeInformation condenses raw snippets using saved formatting preferences without hallucinating outside facts.',
        artifactLabel: 'contextVars["summary"]',
        artifactValue:
          '• 450 Wh/kg pilot cells entering validation\n• Sulfide electrolyte fast-charge under 12 min\n• Key manufacturing bottlenecks',
        avatarMood: 'SPEAKING',
      },
      {
        id: 'st-3',
        stageType: 'SAVE_MEMORY',
        title: 'Contextual Memory Update',
        explanation:
          'Stores task summary under PREVIOUS_TASK and updates conversation context in Room DB v3.',
        artifactLabel: 'contextual_memories',
        artifactValue: 'Saved topic memory + incremented research task history.',
        avatarMood: 'IDLE',
      },
      {
        id: 'st-4',
        stageType: 'PREPARE_EMAIL',
        title: 'Human-in-the-Loop Approval Gate',
        explanation:
          'Halts before launching any external messaging intent and opens ExternalActionApprovalDialog for editable review.',
        artifactLabel: 'PendingExternalAction',
        artifactValue: 'Draft ready for explicit user approval before opening email composer.',
        avatarMood: 'LISTENING',
        requiresApproval: true,
      },
    ],
    approvalPreview: {
      recipient: 'wayomary60@gmail.com',
      subject: 'Summary: Solid-State EV Battery Breakthroughs',
      body: 'Here is the organized briefing gathered from verified sources:\n\n1. Energy Density: Pilot sulfide-electrolyte cells reached 450 Wh/kg in 2026 validation runs.\n2. Charge Speed: 10% to 80% achieved in under 12 minutes at ambient thermal control.\n3. Supply Chain: Dry-electrode coating reduced stack cost barriers by ~18%.',
    },
  },
  {
    id: 'demo-skill',
    label: 'Teach by Demonstration',
    prompt:
      'Record me opening Honor Search, typing "WhatsApp", and tapping launch — then convert it into an editable parameterized skill.',
    modeLabel: 'DemonstrationRecorder · WorkflowStepEditor',
    memoryReads: ['Saved Workflows: 4 learned automations', 'Frequent Apps: Honor Search'],
    stages: [
      {
        id: 'dm-1',
        stageType: 'OBSERVE_EVENTS',
        title: 'Accessibility Stream Capture',
        explanation:
          'DemonstrationRecorder logs OPEN_APP, coalesces typed keystrokes into FIND_AND_INPUT, and updates Nova gaze coordinates.',
        artifactLabel: 'Captured Sequence',
        artifactValue:
          '1. OPEN_APP (Honor Search) -> 2. FIND_AND_INPUT (#et_search_input = "WhatsApp") -> 3. FIND_AND_CLICK',
        avatarMood: 'RECORDING',
      },
      {
        id: 'dm-2',
        stageType: 'AI_SYNTHESIS',
        title: 'Parameterized Workflow Synthesis',
        explanation:
          'Converts hardcoded input text into reusable {{app_query}} parameters and trigger phrases.',
        artifactLabel: 'WorkflowDefinition JSON',
        artifactValue:
          'Name: Quick App Launcher · Params: {{app_query}} · Editable Steps: 3',
        avatarMood: 'THINKING',
      },
      {
        id: 'dm-3',
        stageType: 'EDIT_REVIEW',
        title: 'Editable Step-by-Step Review',
        explanation:
          'User edits skill name, purpose, parameter toggles, step order, and delay curves inside WorkflowStepEditorDialog before saving.',
        artifactLabel: 'skills table (Room v3)',
        artifactValue: 'Saved with full step editing & inline conditional guards enabled.',
        avatarMood: 'SPEAKING',
      },
    ],
  },
  {
    id: 'adaptive-offline',
    label: 'Offline & Adaptive UI',
    prompt:
      'Open Chrome and search for Kotlin Multiplatform — adapt automatically if the search bar shifts.',
    modeLabel: 'OfflineCommandRouter · Adaptive Recovery',
    memoryReads: ['Frequent Apps: Chrome', 'Personal Context: Kotlin developer'],
    stages: [
      {
        id: 'oa-1',
        stageType: 'LOCAL_ROUTE',
        title: 'Zero-Latency Local Routing',
        explanation:
          'OfflineCommandRouter matches open-and-search intent locally without requiring cloud network connectivity.',
        artifactLabel: 'AutomationPlan',
        artifactValue: 'OPEN_APP(Chrome) -> FIND_AND_INPUT(Search) -> SUBMIT_SEARCH',
        avatarMood: 'OFFLINE',
      },
      {
        id: 'oa-2',
        stageType: 'SCROLL_RECOVERY',
        title: 'Adaptive UI Tree Recovery',
        explanation:
          'If target view is missing after an app update, AutomationExecutor captures active accessibility nodes and requests recovery steps.',
        artifactLabel: 'GroqClient.adaptFailedUiStep',
        artifactValue: 'Matched updated omnibox ID (#url_bar) cleanly without aborting task.',
        avatarMood: 'THINKING',
      },
      {
        id: 'oa-3',
        stageType: 'TASK_LOG',
        title: 'Audited Completion',
        explanation:
          'Updates TaskHistoryEntity status to COMPLETED and increments Chrome usage count in Contextual Memory.',
        artifactLabel: 'task_history',
        artifactValue: '3/3 steps executed cleanly with 1 automatic adaptation.',
        avatarMood: 'SPEAKING',
      },
    ],
  },
  {
    id: 'weather-tasks-vision',
    label: 'Weather & Ordered Tasks',
    prompt:
      'What is the weather in my area today, and what is my third task? Also add "buy coffee" to my tasks.',
    modeLabel: 'Gemini Live / TaskPlan · LocationWeatherService + NotesTasksHelper',
    memoryReads: ['Active Task #1–#3 (Room v4)', 'Location Permission: Granted'],
    stages: [
      {
        id: 'wt-1',
        stageType: 'CHECK_WEATHER',
        title: 'On-Demand Battery-Safe Weather',
        explanation:
          'LocationWeatherService reuses a recent <=10 min fix or requests a single 4.5s fix (zero GPS polling) and queries Open-Meteo with a 10-min 1 km cache.',
        artifactLabel: 'contextVars["weather"]',
        artifactValue:
          'In your area, it is 27°C and partly cloudy with a high of 30°C and low of 23°C.',
        avatarMood: 'THINKING',
      },
      {
        id: 'wt-2',
        stageType: 'MANAGE_NOTES_TASKS',
        title: 'Ordered Task Lookup & Batch Add',
        explanation:
          'NotesTasksHelper resolves ordinal index #3 from active monotonically numbered tasks in notes_tasks (Room v4) and appends "buy coffee" as #4.',
        artifactLabel: 'notes_tasks (Room v4)',
        artifactValue:
          'Task #3 is "Review slides (Today 5pm)". Added #4: "buy coffee".',
        avatarMood: 'SPEAKING',
      },
      {
        id: 'wt-3',
        stageType: 'SHARE_EXTERNAL',
        title: 'Optional Notes App Sync',
        explanation:
          'Supports instant export to Google Keep, Samsung Notes, Notion, Obsidian, or OneNote via Android ACTION_SEND / CREATE_NOTE intents.',
        artifactLabel: 'InstalledAppsResolver',
        artifactValue: 'Ready to export ordered checklist to user’s chosen notes app.',
        avatarMood: 'IDLE',
      },
    ],
  },
  {
    id: 'skydive-copilot',
    label: 'Skydive Cursor Co-Pilot',
    prompt:
      'Open my notes app, create a new note, and write "Mom is coming back" — then go to sleep when I say "Nova sleep".',
    modeLabel: 'VoiceSessionMode.SKYDIVE_COPILOT · Autonomous Cursor + Multi-Window UI Map',
    memoryReads: ['Skydive AI Mouse Cursor: ON', 'Voice Sleep Phrase: "Nova sleep"'],
    stages: [
      {
        id: 'sk-1',
        stageType: 'INDEXED_UI_MAP',
        title: 'Multi-Window Launch & Indexed Controls',
        explanation:
          'OPEN_APP waits dynamically via waitForAppLaunchReady() and scans all interactive windows to index controls ([1] FAB "Create note" @(880,910)).',
        artifactLabel: 'SkydiveEngineHelper.formatIndexedUiMap',
        artifactValue: '[14] FAB "Create note" @(880,910) [clickable] · Fresh screenshot attached.',
        avatarMood: 'LISTENING',
      },
      {
        id: 'sk-2',
        stageType: 'CURSOR_MULTI_STEP',
        title: 'AI Mouse Cursor Click + 4-Tier Typing',
        explanation:
          'SkydiveCursorLayer glides the visible pointer to the "+" FAB, clicks with a sonar ring, and enters "Mom is coming back" via inputTextSmart() with Clipboard paste fallback.',
        artifactLabel: 'SkydiveHudManager + inputTextSmart',
        artifactValue: 'Clicked [14] "Create note" -> Typed "Mom is coming back" autonomously.',
        avatarMood: 'SPEAKING',
      },
      {
        id: 'sk-3',
        stageType: 'VOICE_SLEEP_MODE',
        title: 'Long-Scroll Ready & Voice Sleep Standby',
        explanation:
          'Supports multi-page long scrolls (SCROLL_TO_TEXT) and exits cleanly into offline "Hey Nova" wake-word standby the instant you say "Nova sleep".',
        artifactLabel: 'SleepCommandDetector + WakeWordManager',
        artifactValue: 'Voice Sleep triggered -> Offline "Hey Nova" standby armed.',
        avatarMood: 'IDLE',
      },
    ],
  },
];

export const MEMORY_LAYERS: MemoryLayerInfo[] = [
  {
    id: 'pref',
    enumKey: 'USER_PREFERENCE',
    title: 'User Preferences',
    shortLabel: 'Preferences',
    origin: 'Auto-learned + Editable',
    description:
      'Stores communication style, response length preferences, TTS cadence habits, and default summary formats across sessions.',
    sampleEntries: [
      {
        title: 'Executive Bullet Summaries',
        detail: 'Prefers concise 3-bullet takeaways with action items separated clearly.',
        importance: 5,
        usageCount: 14,
      },
      {
        title: 'Calm Voice Cadence',
        detail: 'Default speech rate 1.05x with auto-interrupt when microphone activates.',
        importance: 4,
        usageCount: 9,
      },
    ],
  },
  {
    id: 'personal',
    enumKey: 'PERSONAL_CONTEXT',
    title: 'Personal Context',
    shortLabel: 'Personal',
    origin: 'User curated + Signal capture',
    description:
      'Retains active projects, role context, key contacts, and scheduling preferences so Nova never starts cold.',
    sampleEntries: [
      {
        title: 'Active Android Companion Project',
        detail: 'Building Nova Kotlin assistant APK pipelines with Codemagic.io.',
        importance: 5,
        usageCount: 19,
      },
      {
        title: 'Primary Research Email',
        detail: 'Pre-fill summary drafts toward wayomary60@gmail.com unless specified otherwise.',
        importance: 4,
        usageCount: 7,
      },
    ],
  },
  {
    id: 'apps',
    enumKey: 'FREQUENT_APP',
    title: 'Frequently Used Apps',
    shortLabel: 'Frequent Apps',
    origin: 'Automatic telemetry',
    description:
      'Tracks every app Nova opens or automates along with package identifiers for reliable disambiguation.',
    sampleEntries: [
      {
        title: 'Chrome Browser',
        detail: 'Opened or automated 22 time(s) (com.android.chrome).',
        importance: 4,
        usageCount: 22,
      },
      {
        title: 'WhatsApp',
        detail: 'Opened or automated 11 time(s) via saved launch skill.',
        importance: 4,
        usageCount: 11,
      },
    ],
  },
  {
    id: 'tasks',
    enumKey: 'PREVIOUS_TASK',
    title: 'Previous Tasks',
    shortLabel: 'Past Tasks',
    origin: 'Post-execution log',
    description:
      'Records completed automations, multi-stage web research outcomes, and approved drafts for follow-up continuity.',
    sampleEntries: [
      {
        title: 'EV Solid-State Research Brief',
        detail: 'Collected 6 sources, synthesized summary, and opened verified mail draft.',
        importance: 4,
        usageCount: 3,
      },
      {
        title: 'Honor Search Fast Launcher',
        detail: 'Executed 4-step workflow cleanly in 2.4s.',
        importance: 3,
        usageCount: 6,
      },
    ],
  },
  {
    id: 'workflows',
    enumKey: 'SAVED_WORKFLOW',
    title: 'Saved Workflows',
    shortLabel: 'Workflows',
    origin: 'Synced from Skills DB',
    description:
      'Exposes user-taught Demonstration Mode skills to Groq reasoning so complex requests can chain existing skills automatically.',
    sampleEntries: [
      {
        title: 'Open WhatsApp Quickly',
        detail: 'Parameterized Honor Search lookup accepting custom app names.',
        importance: 5,
        usageCount: 8,
      },
      {
        title: 'Morning Briefing Reader',
        detail: 'Launches news app, scrolls top headlines, and captures screen summary.',
        importance: 4,
        usageCount: 5,
      },
    ],
  },
  {
    id: 'conv',
    enumKey: 'CONVERSATION_CONTEXT',
    title: 'Conversation Context',
    shortLabel: 'Conversations',
    origin: 'Cross-thread signals',
    description:
      'Preserves ongoing topics and unresolved threads across new conversations without dragging full raw chat transcripts.',
    sampleEntries: [
      {
        title: 'Animated Splash & Character Polish',
        detail: 'Consistent cyan-to-mint 2.5D orb aesthetic across launcher icon, splash, and overlay.',
        importance: 5,
        usageCount: 12,
      },
    ],
  },
];

export const VERBATIM_PROMPTS = {
  mainSystemPrompt: `You are Nova, a warm, intelligent, perceptive native Android personal companion.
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
- PREPARE_EMAIL: {"type":"PREPARE_EMAIL","explanation":"Preparing email draft for your approval","emailTo":"optional@email.com","emailSubject":"Concise Subject","emailBodyTemplate":"Hi,\\n\\n{{summary}}\\n\\nBest regards,"}
- READ_SCREEN: {"type":"READ_SCREEN","explanation":"Reading active screen context"}
- CHECK_WEATHER: {"type":"CHECK_WEATHER","explanation":"Checking local weather","weatherLocation":"optional city or omit for user's current area","weatherTimeframe":"now|today|tomorrow|week"}
- MANAGE_NOTES_TASKS: {"type":"MANAGE_NOTES_TASKS","explanation":"Updating or reading tasks & notes","notesAction":"ADD_TASKS|ADD_NOTE|UPDATE_NOTE|APPEND_NOTE|GET_NOTE|DELETE_NOTE|GET_TASK|LIST_TASKS|LIST_NOTES|COMPLETE_TASK|DELETE_TASK|SHARE_EXTERNAL","noteItems":["item 1","item 2"],"noteTitle":"optional title","noteContent":"optional content","noteIndex":3,"noteAppName":"optional external notes app like Google Keep"} (Use UPDATE_NOTE or APPEND_NOTE to edit an existing note in place without creating duplicates.)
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
Set "requiresConfirmation": true with a clear "confirmationPrompt" for payments, deletions, security settings, calls, or sending messages unattended.`,
  organizeSummaryPrompt: `System: You are Nova's synthesis engine. Produce crisp, well-structured, factual summaries with clear headings or bullet points.
User: User instruction: <instruction>
Known user preferences / context: <memoryContext>
Collected source material: <rawSources capped at 5500 chars>
Organize the facts clearly into a structured, concise summary ready to read or include in an email. Do not invent facts absent from the sources.`,
  adaptUiStepPrompt: `System: You repair Android UI automation steps when screens change. Output pure JSON array only.
User: An Android accessibility automation step failed because the app interface likely changed or a popup/dialog appeared.
Failed step: <serialized AutomationStep JSON>
Failure reason: <failureReason>
Current active Android screen elements: <activeScreenSummary>
Return ONLY valid JSON array of 1 to 3 replacement/recovery AutomationStep objects (no markdown fences) that accomplish the user's original intent on this visible screen, or [] if no safe recovery applies.
Supported actions: FIND_AND_CLICK, FIND_AND_INPUT, SUBMIT_SEARCH, SCROLL, SWIPE, PRESS_BACK, WAIT.`,
  demoSynthesisPrompt: `System: You convert Android UI demonstrations into reliable reusable workflows in pure JSON.
User: Analyze these recorded Android UI interactions from Demonstration Mode and convert them into a clean, reusable Skill workflow matching:
{ suggestedName, purpose, triggerPhrases, requiresConfirmation, parameters: [{key, label, defaultValue, required}], steps: [WorkflowStep] }`,
};

export const APP_CHAPTERS: GuideChapter[] = [
  {
    number: '01',
    id: 'launch-splash',
    title: 'Cold Launch, Character Icon & Animated Splash',
    subtitle: 'First impression & singleton dependency graph',
    modules: [
      'ic_launcher_foreground.xml',
      'values-v31/themes.xml',
      'NovaSplashScreen.kt',
      'NovaApplication.kt',
    ],
    summary:
      'On Android launch, Nova displays the custom glowing cyan-to-mint adaptive orb icon on pure obsidian (#070A10), initializes Room v3, EncryptedSharedPreferences, Speech I/O, and GroqClient in NovaApplication, and plays a 2.15s animated Compose splash choreography.',
    howItWorks:
      'NovaApplication.onCreate() wires singletons into one process-wide NovaCoordinator and attaches Accessibility callbacks (demonstrationRecorder & onScreenInteractionCue). MainActivity renders NovaSplashScreen over NovaRootShell guarded by rememberSaveable { mutableStateOf(true) }, playing elastic entrance + sonar rings -> upper-right gaze cue -> HAPPY_TAP chevron jump -> fadeOut + scaleOut handoff.',
    highlights: [
      'Seamless Android 12+ dark windowSplashScreenBackground (#FF070A10) matching MainActivity',
      'Adaptive 108dp icon foreground centered strictly inside the 66dp safe zone',
      'Tap-anywhere splash skip and rotation-safe rememberSaveable state guard',
    ],
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/NovaApplication.kt',
      language: 'kotlin',
      code: `val database = NovaDatabase.getInstance(this)
val secureKeyStore = SecureKeyStore(this)
val groqClient = GroqClient()
val webResearchTool = WebResearchTool()
val demonstrationRecorder = DemonstrationRecorder(this)
val workflowEngine = WorkflowEngine(this)

NovaAccessibilityService.demonstrationRecorder = demonstrationRecorder
coordinator = NovaCoordinator(
    context = this, database = database, settingsRepository = settingsRepository,
    secureKeyStore = secureKeyStore, networkMonitor = networkMonitor,
    speechRecognizer = speechRecognizer, textToSpeech = textToSpeech,
    groqClient = groqClient, webResearchTool = webResearchTool,
    automationExecutor = automationExecutor,
    demonstrationRecorder = demonstrationRecorder, workflowEngine = workflowEngine
)
NovaAccessibilityService.onScreenInteractionCue = { cue ->
    coordinator.emitAvatarScreenCue(cue)
}`,
    },
  },
  {
    number: '02',
    id: 'overlay-character',
    title: '2.5D Gaze Character & Smooth Floating Overlay',
    subtitle: 'Spherical trigonometry, squash-stretch physics & WindowManager fling',
    modules: [
      'NovaAvatarCanvas.kt',
      'AvatarGazeMath.kt',
      'NovaOverlayService.kt',
      'OverlayLifecycleOwner.kt',
    ],
    summary:
      'Nova lives outside its own activity as an Android 14-compliant specialUse foreground overlay service. Moving or interacting anywhere on screen drives smooth spherical eye projection, squash-and-stretch physics, and momentum-based WindowManager dragging.',
    howItWorks:
      'OverlayLifecycleOwner provides LifecycleOwner, ViewModelStoreOwner, and SavedStateRegistryOwner so Compose runs directly inside a system WindowManager FrameLayout. When collapsed (FLAG_NOT_FOCUSABLE), FrameLayout intercepts raw touches via VelocityTracker and ValueAnimator (DecelerateInterpolator 2.2f); tapping switches flags to FLAG_NOT_TOUCH_MODAL + SOFT_INPUT_ADJUST_RESIZE to reveal the 326dp chat card.',
    highlights: [
      'Six combined reactive states: LISTENING > THINKING > SPEAKING > ERROR > OFFLINE > IDLE',
      'Spherical eye projection converts screen (dx, dy) into normalized yaw/pitch & > < happy chevrons',
      'Sub-pixel WindowManager tracking publishes center coordinates so gaze follows real taps',
    ],
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/domain/AvatarGazeMath.kt',
      language: 'kotlin',
      code: `fun computeLookAngles(
    avatarCenterX: Float, avatarCenterY: Float,
    targetX: Float, targetY: Float,
    screenWidth: Float, screenHeight: Float
): GazeTarget {
    val safeW = screenWidth.coerceAtLeast(320f)
    val safeH = screenHeight.coerceAtLeast(480f)
    val yaw = ((targetX - avatarCenterX) / (safeW * 0.40f)).coerceIn(-1f, 1f)
    val pitch = ((targetY - avatarCenterY) / (safeH * 0.32f)).coerceIn(-1f, 1f)
    return GazeTarget(yaw = yaw, pitch = pitch)
}`,
    },
  },
  {
    number: '03',
    id: 'voice-offline',
    title: 'Groq Prompts, Voice I/O & Offline Command Router',
    subtitle: 'Model auto-discovery, 404 retry fallback & regex routing',
    modules: [
      'GroqClient.kt',
      'OfflineCommandRouter.kt',
      'NovaSpeechRecognizer.kt',
      'NovaTextToSpeech.kt',
    ],
    summary:
      'Online prompts stream screen context and 6-layer memory to Groq with automatic model discovery and 404 fallback; offline or keyless turns route locally through deterministic regex patterns while SensitiveActionGuard gates risky taps.',
    howItWorks:
      'NovaCoordinator checks Saved Skills -> Connectivity -> Encrypted Groq Key -> GroqClient.generateReply(). If Groq returns HTTP 404 or "model_not_found", executeChatWithFallback() fetches /openai/v1/models, ranks non-whisper/guard chat models, retries with the top candidate, and persists it in DataStore. Tapping mic interrupts TTS immediately.',
    highlights: [
      'Preferred ranking: openai/gpt-oss-120b -> openai/gpt-oss-20b -> llama-3.1-8b-instant',
      'Extracts <nova_memory>, <nova_plan>, and <nova_action> tags while keeping speech clean',
      'Zero-network OfflineCommandRouter handles open app, search, scroll, back, home, read screen, tap',
    ],
    promptSpec: {
      title: 'GroqClient.SYSTEM_PROMPT (Online Inference)',
      prompt: VERBATIM_PROMPTS.mainSystemPrompt,
    },
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/ai/GroqClient.kt',
      language: 'kotlin',
      code: `if (outcome is ChatCallOutcome.HttpError && shouldRetryWithFallbackModel(outcome.code, outcome.apiErr)) {
    val altModel = fetchAvailableChatModels(apiKey).getOrNull()
        ?.let { available -> pickFallbackChatModel(available, failedModel = model) }
    if (altModel != null) {
        outcome = executeChatRequest(
            apiKey = apiKey, model = altModel, messages = messages,
            temperature = temperature, maxCompletionTokens = maxCompletionTokens
        )
    }
}`,
    },
  },
  {
    number: '04',
    id: 'demo-skills',
    title: 'Demonstration Mode, Step Editor & Workflow Engine',
    subtitle: 'Coalesced recording, AI synthesis, conditions & Pause/Resume/Stop',
    modules: [
      'DemonstrationRecorder.kt',
      'SkillsScreen.kt',
      'WorkflowStepEditorDialog.kt',
      'WorkflowEngine.kt',
    ],
    summary:
      'Demonstration Mode observes AccessibilityEvents across external apps, coalesces consecutive typing into parameterized FIND_AND_INPUT steps, synthesizes a reusable workflow, and opens a fully editable step-by-step review dialog.',
    howItWorks:
      'DemonstrationRecorder ignores Nova/SystemUI/keyboards, skips redundant EditText clicks before typing, and coalesces keystrokes in the same field within 4000ms. WorkflowEngine executes steps with CompletableDeferred pause/assistance gates, ConditionType guards (IF_ELEMENT_EXISTS, IF_PACKAGE_IS, etc.), scroll recovery, and AI repair.',
    highlights: [
      'Inline WorkflowStepEditorModal edits action, IDs, {{param}} keys, conditions, and delays',
      'Fuzzy SkillMatcher supports "Run Skill with <value>" inline parameter extraction',
      'UserAssistanceDialog suspends execution safely letting users Retry, Skip, or Stop live',
    ],
    promptSpec: {
      title: 'GroqClient.synthesizeWorkflowFromDemonstration Prompt',
      prompt: VERBATIM_PROMPTS.demoSynthesisPrompt,
    },
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/accessibility/DemonstrationRecorder.kt',
      language: 'kotlin',
      code: `// Coalesce consecutive keystrokes inside the same input field
if (last != null &&
    last.action == AutomationActionType.FIND_AND_INPUT &&
    last.packageName == pkg &&
    last.viewId == viewId &&
    now - last.timestamp < 4000L
) {
    currentList[currentList.lastIndex] = last.copy(timestamp = now, inputValue = typed)
    _capturedSteps.value = currentList
    return
}`,
    },
  },
  {
    number: '05',
    id: 'memory-planning',
    title: 'Contextual Memory, Multi-Stage Task Planning & Safety Gate',
    subtitle: '7-stage TaskPlan pipeline, WebResearchTool & AI screen adaptation',
    modules: [
      'MemoryContextBuilder.kt',
      'MemoryScreen.kt',
      'WebResearchTool.kt',
      'NovaCoordinator.kt',
    ],
    summary:
      'Complex prompts decompose into 7 chained stages passing {{summary}} and {{research_findings}} through contextVars—backed by 6-category Room memory, 3-source WebResearchTool, adaptive UI repair, and Human-in-the-Loop email approval.',
    howItWorks:
      'MemoryContextBuilder selects top entries by importance & recency across USER_PREFERENCE, PERSONAL_CONTEXT, FREQUENT_APP, PREVIOUS_TASK, SAVED_WORKFLOW, and CONVERSATION_CONTEXT. During runTaskPlanStages(), PREPARE_EMAIL halts task state at PENDING_CONFIRMATION and opens ExternalActionApprovalDialog before launching Intent.ACTION_SENDTO.',
    highlights: [
      'WebResearchTool cascades DuckDuckGo Instant JSON -> Wikipedia REST -> DDG HTML snippets',
      'GroqClient.adaptFailedUiStep repairs broken selectors when third-party UI layouts shift',
      'SensitiveActionGuard + ExternalActionApprovalDialog prevent unattended external sends or payments',
    ],
    promptSpec: {
      title: 'GroqClient.adaptFailedUiStep Recovery Prompt',
      prompt: VERBATIM_PROMPTS.adaptUiStepPrompt,
    },
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/NovaCoordinator.kt',
      language: 'kotlin',
      code: `TaskStageType.PREPARE_EMAIL -> {
    val subject = resolvePlanTemplate(stage.emailSubject ?: "Summary: \${plan.summary}", contextVars)
    val rawBody = resolvePlanTemplate(stage.emailBodyTemplate ?: contextVars["summary"].orEmpty(), contextVars)
    taskHistoryDao.updateTaskStatus(taskId, TaskExecutionStatus.PENDING_CONFIRMATION.name, completed,
        "Prepared email draft \\"$subject\\" — waiting for user approval.")
    _pendingExternalAction.value = PendingExternalAction(
        taskId = taskId, title = "Approve Prepared Email",
        recipient = stage.emailTo.orEmpty(), subject = subject, body = rawBody,
        reason = "Review or edit before Nova opens your email app."
    )
    return // Halts until user taps Open Email Draft or Cancel
}`,
    },
  },
  {
    number: '06',
    id: 'security-ci',
    title: 'Security Model, Room v4 DDL, Unit Tests & Codemagic CI/CD',
    subtitle: 'AES-256-GCM storage, SQLite schema, 12 JVM suites & APK workflows',
    modules: [
      'SecureKeyStore.kt',
      'NovaDatabase.kt',
      'codemagic.yaml',
      'app/build.gradle.kts',
    ],
    summary:
      'User API keys are encrypted on device with AES-256-GCM and optional CI BuildConfig injection. Seven Room SQLite tables persist state across explicit MIGRATION_1_2, MIGRATION_2_3, and MIGRATION_3_4 upgrades, verified by 12 JVM unit test suites in Codemagic.',
    howItWorks:
      'SecureKeyStore prioritizes user-encrypted SharedPreferences keys over BuildConfig injection. codemagic.yaml bootstraps Gradle 8.9 wrapper if missing, verifies Sherpa-ONNX 2.0.4 AAR & KWS assets via SHA-256, runs testDebugUnitTest, and builds debug/minified release APKs.',
    highlights: [
      'MasterKey AES256_GCM + PrefKeyEncryptionScheme AES256_SIV protects stored keys at rest',
      'Explicit migrations (MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4) preserve Room v4 tables & indexes',
      'Reproducible mac_mini_m2 Codemagic workflows for debug APK & R8-shrunk release APK',
    ],
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/data/preferences/SecureKeyStore.kt',
      language: 'kotlin',
      code: `val masterKey = MasterKey.Builder(context.applicationContext)
    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
EncryptedSharedPreferences.create(
    context.applicationContext, "nova_encrypted_keys", masterKey,
    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
)`,
    },
  },
  {
    number: '07',
    id: 'wakeword-live-vision',
    title: 'Offline "Hey Nova" Wake Word, Voice Sleep Mode, Auto-Mute & Screen Vision',
    subtitle: 'Sherpa-ONNX 2.0.4 standby, "Nova sleep" deactivation, turn auto-mute & on-command screen eyes',
    modules: [
      'WakeWordService.kt',
      'SleepCommandDetector.kt',
      'GeminiLiveVoiceProvider.kt',
      'LiveTurnAutoMuteController.kt',
      'LiveVoiceForegroundService.kt',
    ],
    summary:
      'Hands-free offline "Hey Nova" wake-word detection launches Gemini Live & Two-Way Translator, while saying "Nova sleep" or "Sleep Nova" immediately halts active listening and returns cleanly to low-power offline standby.',
    howItWorks:
      'WakeWordService runs continuous 16kHz PCM spotting via Sherpa-ONNX (Zipformer GigaSpeech 3.3M int8) with Doze recovery and collision-free mic handoff. Mid-conversation, SleepCommandDetector intercepts "Nova sleep" / "Sleep Nova" on-device (ignoring unrelated sentences mentioning sleep) and calls WakeWordManager.enterVoiceSleepMode() to stop cloud streaming, hide the HUD/cursor, and re-arm offline wake-word standby.',
    highlights: [
      '100% offline "Hey Nova" wake-word spotting paired with instant "Nova sleep" voice standby',
      'Two-Way Live Spoken Translator supporting English, Twi (Akan), French, Spanish & 7 more languages',
      'Turn-based Auto-Mute blocks background noise while Nova replies and unmutes immediately after',
      'On-command Screen Vision (inspect_user_screen) works seamlessly even while using other apps',
    ],
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/domain/SleepCommandDetector.kt',
      language: 'kotlin',
      code: `fun isSleepCommand(transcript: String, customSleepPhrase: String? = null): Boolean {
    val normalized = normalize(transcript)
    if (normalized.isEmpty() || normalized.split(' ').size > 8) return false
    return normalized in builtInSleepPhrases || normalized.contains("nova sleep") || normalized.contains("sleep nova")
}`,
    },
  },
  {
    number: '08',
    id: 'weather-notes-tasks',
    title: 'On-Demand Location Weather, In-Place Notes Editing & Ordered Tasks',
    subtitle: 'Battery-safe LocationManager + Open-Meteo forecasts, Room v4 in-place note updates & Keep/Notes export',
    modules: [
      'LocationWeatherService.kt',
      'WeatherFormatter.kt',
      'NotesTasksHelper.kt',
      'InstalledAppsResolver.kt',
      'MemoryScreen.kt',
    ],
    summary:
      'Checks current and upcoming weather using zero-polling one-shot location fixes, edits existing notes in place without duplicating them, and tracks numbered tasks across Room v4 and external notes apps.',
    howItWorks:
      'LocationWeatherService reuses recent <=10 min fixes before requesting a bounded 4.5s one-shot fix with a 10-min 1 km Open-Meteo cache. NotesTasksHelper supports ordinal tasks (#1, #2, #3...) plus UPDATE_NOTE/APPEND_NOTE in-place editing (resolving notes by title or index and calling noteTaskDao.update instead of inserting duplicates).',
    highlights: [
      'Battery-conscious weather lookups via on-demand LocationManager + Geocoder + Open-Meteo',
      'In-place UPDATE_NOTE and APPEND_NOTE modify existing Nova notes cleanly without duplicates',
      'Supports voice & chat queries by ordinal ("third task", "last task", "#3") & batch additions',
    ],
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/domain/NotesTasksHelper.kt',
      language: 'kotlin',
      code: `fun mergeUpdatedNoteContent(existingContent: String, incomingText: String, append: Boolean): String {
    val cleanIncoming = incomingText.trim()
    if (!append) return cleanIncoming
    val existing = existingContent.trim()
    return if (existing.isEmpty()) cleanIncoming else "$existing\\n$cleanIncoming"
}`,
    },
  },
  {
    number: '09',
    id: 'skydive-screen-copilot',
    title: 'Autonomous Skydive Screen Co-Pilot & Visible AI Mouse Cursor',
    subtitle: 'Direct multi-window clicking, 4-tier universal typing, long scrolling, batch chaining & mouse cursor overlay',
    modules: [
      'SkydiveModels.kt',
      'SkydiveEngineHelper.kt',
      'SkydiveHudManager.kt',
      'NovaAccessibilityService.kt',
      'GeminiLiveVoiceProvider.kt',
    ],
    summary:
      'Glides a live computer-mouse AI cursor across any third-party Android app to click indexed buttons, type reliably in notes/WebViews, perform true multi-page long scrolls, and chain complex tasks autonomously from start to finish.',
    howItWorks:
      'NovaAccessibilityService scans all interactive windows to build an indexed UI element map ([id] Role "label" @(x,y)). Synchronous skydive_act_on_screen executes single or batched steps (up to 8) while SkydiveCursorLayer animates the cursor arrow, click ripples, and drag trails. Universal inputTextSmart() handles dynamic focus polling + Clipboard ACTION_PASTE fallback so typing works in Samsung Notes, Keep, Notion, and Chrome.',
    highlights: [
      'Visible AI Mouse Cursor glides to targets, clicks with sonar ripples, and draws long-scroll drag trails',
      'Autonomous Observe -> Act -> Verify -> Continue loop completes multi-step goals without stopping halfway',
      '4-tier inputTextSmart typing + multi-page performLongScroll & SCROLL_TO_TEXT across third-party apps',
    ],
    codeSnippet: {
      filename: 'app/src/main/java/com/nova/assistant/domain/SkydiveEngineHelper.kt',
      language: 'kotlin',
      code: `fun computeScrollStrokeNorm(direction: ScrollDirection, distance: String?): List<Float> =
    when (direction) {
        ScrollDirection.DOWN -> if (distance == "long") listOf(500f, 845f, 500f, 135f) else listOf(500f, 760f, 500f, 220f)
        ScrollDirection.UP -> if (distance == "long") listOf(500f, 155f, 500f, 865f) else listOf(500f, 240f, 500f, 780f)
        else -> listOf(820f, 500f, 180f, 500f)
    }`,
    },
  },
];

export function validateEarlyAccessEmail(raw: string): { valid: boolean; message: string } {
  const trimmed = raw.trim();
  if (!trimmed) {
    return { valid: false, message: 'Enter an email address to receive release build alerts.' };
  }
  const emailPattern = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
  if (!emailPattern.test(trimmed)) {
    return { valid: false, message: 'Please enter a valid email address (e.g. name@domain.com).' };
  }
  return { valid: true, message: 'Build release notifications configured for ' + trimmed };
}

export function buildFullGuideMarkdown(): string {
  const chapterText = APP_CHAPTERS.map((ch) => {
    const promptSection = ch.promptSpec
      ? `\n\n### ${ch.promptSpec.title}\n\`\`\`text\n${ch.promptSpec.prompt}\n\`\`\``
      : '';
    return `## ${ch.number}. ${ch.title}
_${ch.subtitle}_

### Overview
${ch.summary}

### How It Works Internally
${ch.howItWorks}

### Key Highlights
${ch.highlights.map((h) => `- ${h}`).join('\n')}

### Implementation Snippet (\`${ch.codeSnippet.filename}\`)
\`\`\`${ch.codeSnippet.language}
${ch.codeSnippet.code}
\`\`\`${promptSection}

**Modules:** ${ch.modules.join(', ')}`;
  }).join('\n\n---\n\n');

  const memoryText = MEMORY_LAYERS.map(
    (m) => `- **${m.title} (\`${m.enumKey}\`, Origin: ${m.origin})**: ${m.description}`
  ).join('\n');

  return `# Nova — Complete Engineering Reference & End-to-End Application Guide

Package: \`com.nova.assistant\` · Kotlin 2.0.21 + Jetpack Compose · Groq + Gemini Live + Sherpa-ONNX · Room DB v4 · Codemagic CI/CD

---

## High-Level Data Flow
\`\`\`text
MainActivity (5 Tabs + VoiceModeScreen) / NovaOverlayService / SkydiveHudManager / WakeWordService
   └──► NovaCoordinator (Single Source of Truth StateFlows)
          ├── SkydiveEngineHelper & SkydiveHudManager (Adaptive Screen Stream + HUD Overlays + Safety Guard)
          ├── NotesTasksHelper & InstalledAppsResolver (Ordered Tasks, Notes & Keep/Notes Export)
          ├── LocationWeatherService & WeatherFormatter (One-Shot Location + Open-Meteo Cache)
          ├── GeminiLiveVoiceProvider & LiveTurnAutoMuteController (Live Audio + Screen Vision)
          ├── SkillMatcher & OfflineCommandRouter (Zero-Network Routing + SensitiveActionGuard)
          ├── GroqClient & WebResearchTool (/models + 404 Auto-Fallback + DDG/Wikipedia)
          └── NovaAccessibilityService (Continuous Screen Capture + 0..1000 Gestures + DemoRecorder)
\`\`\`

---

${chapterText}

---

## All Verbatim Groq Prompts Used in Nova

### 1. Organize Information Stage Prompt (\`GroqClient.organizeInformation\`)
\`\`\`text
${VERBATIM_PROMPTS.organizeSummaryPrompt}
\`\`\`

### 2. Adaptive UI Step Repair Prompt (\`GroqClient.adaptFailedUiStep\`)
\`\`\`text
${VERBATIM_PROMPTS.adaptUiStepPrompt}
\`\`\`

---

## Persistent 6-Category Contextual Memory Schema (\`contextual_memories\`)

${memoryText}

---

## Room DB v4 Schema & Migrations (\`NovaDatabase.kt\`)

- **\`conversations\`** (\`id\`, \`title\`, \`createdAt\`, \`updatedAt\`)
- **\`messages\`** (\`id\`, \`conversationId\` FK CASCADE, \`role\`, \`content\`, \`isOfflineResponse\`, \`actionSummary\`, \`timestamp\`)
- **\`task_history\`** (\`id\`, \`instruction\`, \`planSummary\`, \`status\`, \`stepsExecuted\`, \`totalSteps\`, \`feedbackMessage\`, \`createdAt\`)
- **\`skills\`** [MIGRATION_1_2] (\`id\`, \`name\`, \`description\`, \`workflowJson\`, \`triggerPhrasesCsv\`, \`isFromDemonstration\`, \`runCount\`, \`lastRunStatus\`, \`lastRunAt\`, \`createdAt\`, \`updatedAt\`)
- **\`skill_execution_logs\`** [MIGRATION_1_2] (\`id\`, \`skillId\` FK CASCADE, \`skillName\`, \`status\`, \`stepsCompleted\`, \`totalSteps\`, \`parametersUsedJson\`, \`stepLogsJson\`, \`summaryMessage\`, \`startedAt\`, \`finishedAt\`)
- **\`contextual_memories\`** [MIGRATION_2_3] (\`id\`, \`category\`, \`title\`, \`content\`, \`source\`, \`importance\`, \`usageCount\`, \`createdAt\`, \`updatedAt\`)
- **\`notes_tasks\`** [MIGRATION_3_4] (\`id\`, \`entryType\`, \`title\`, \`content\`, \`category\`, \`position\`, \`isCompleted\`, \`dueHint\`, \`createdAt\`, \`updatedAt\`, \`completedAt\`)

---

## Developer Extension Checklist

1. **Add New Automation Action**: Update \`AutomationActionType\` in \`NovaModels.kt\` -> add execution in \`NovaAccessibilityService\`, \`AutomationExecutor\`, and \`WorkflowEngine\` -> expose in \`GroqClient.SYSTEM_PROMPT\`.
2. **Add New Plan Stage**: Update \`TaskStageType\` & \`TaskStage\` in \`TaskPlanModels.kt\` -> implement \`when (stage.type)\` in \`NovaCoordinator.runTaskPlanStages()\` -> document schema in \`GroqClient.SYSTEM_PROMPT\`.
3. **Build APK on Codemagic.io**: Connect repository with \`codemagic.yaml\`, optionally add \`GROQ_API_KEY\` under variable group \`nova_secrets\`, and run workflow \`nova-android-debug\` (\`./gradlew testDebugUnitTest assembleDebug --no-daemon\`).
`;
}
