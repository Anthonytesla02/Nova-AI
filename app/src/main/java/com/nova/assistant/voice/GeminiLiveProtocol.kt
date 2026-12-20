package com.nova.assistant.voice

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

data class LiveToolCall(
    val id: String,
    val name: String,
    val commandArgument: String,
    val arguments: Map<String, String> = emptyMap()
)

sealed class LiveServerEvent {
    data object SetupComplete : LiveServerEvent()
    data class AudioChunk(val pcmBase64: String, val mimeType: String?) : LiveServerEvent()
    data class InputTranscript(val text: String, val languageCode: String?, val isFinished: Boolean) : LiveServerEvent()
    data class OutputTranscript(val text: String, val isFinished: Boolean) : LiveServerEvent()
    data object TurnComplete : LiveServerEvent()
    data object Interrupted : LiveServerEvent()
    data class ToolCallRequest(val calls: List<LiveToolCall>) : LiveServerEvent()
    data class SessionResumptionUpdate(val handle: String, val resumable: Boolean) : LiveServerEvent()
    data class GoAway(val timeLeft: String?) : LiveServerEvent()
    data class ServerError(val message: String) : LiveServerEvent()
    data object Ignored : LiveServerEvent()
}

object GeminiLiveProtocol {

    const val INPUT_SAMPLE_RATE = 16_000
    const val OUTPUT_SAMPLE_RATE = 24_000
    const val DEFAULT_LIVE_MODEL = "gemini-3.8-live"
    const val FALLBACK_LIVE_MODEL = "gemini-4-live"
    const val DEDICATED_TRANSLATE_MODEL = "gemini-4-live-translate"
    const val TOOL_DEVICE_COMMAND = "trigger_nova_device_command"
    const val TOOL_INSPECT_USER_SCREEN = "inspect_user_screen"
    const val TOOL_CHECK_WEATHER = "check_local_weather"
    const val TOOL_MANAGE_NOTES_TASKS = "manage_notes_and_tasks"
    const val TOOL_SKYDIVE_ACT = "skydive_act_on_screen"
    const val TOOL_SKYDIVE_INSPECT = "skydive_inspect_screen"
    const val TOOL_SKYDIVE_ANNOTATE = "skydive_annotate_screen"
    const val TOOL_PUT_NOVA_TO_SLEEP = "put_nova_to_sleep"

    const val STANDARD_WS_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
    const val CONSTRAINED_WS_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContentConstrained"
    const val MODELS_REST_URL =
        "https://generativelanguage.googleapis.com/v1beta/models"

    private val parserJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun normalizeModelId(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return DEFAULT_LIVE_MODEL
        return if (clean.startsWith("models/")) clean.removePrefix("models/") else clean
    }

    fun shouldRetryWithFallbackModel(errorReason: String?): Boolean {
        val lower = errorReason?.lowercase().orEmpty()
        return lower.contains("not found") ||
            lower.contains("not supported for bidigeneratecontent") ||
            lower.contains("unsupported model") ||
            lower.contains("invalid model") ||
            lower.contains("model") && lower.contains("404") ||
            lower.contains("1008")
    }

    fun pickFallbackLiveModel(
        failedModel: String,
        discoveredLiveModels: List<String> = emptyList()
    ): String? {
        val cleanFailed = normalizeModelId(failedModel)
        val candidates = if (discoveredLiveModels.isNotEmpty()) {
            discoveredLiveModels.map { normalizeModelId(it) }
        } else {
            listOf(FALLBACK_LIVE_MODEL, DEFAULT_LIVE_MODEL)
        }
        return candidates
            .distinct()
            .firstOrNull { !it.equals(cleanFailed, ignoreCase = true) }
    }

    fun buildDirectWebSocketUrl(apiKey: String): String {
        return "$STANDARD_WS_URL?key=${apiKey.trim()}"
    }

    fun buildConstrainedWebSocketUrl(ephemeralToken: String): String {
        return "$CONSTRAINED_WS_URL?access_token=${ephemeralToken.trim()}"
    }

    fun buildSetupFrame(
        modelId: String,
        voiceName: String,
        systemInstruction: String,
        enableDeviceTool: Boolean,
        resumptionHandle: String? = null,
        enableSkydiveTools: Boolean = false
    ): String {
        val cleanModel = normalizeModelId(modelId)
        val isDedicatedTranslateModel = cleanModel.contains("translate", ignoreCase = true)

        val root = buildJsonObject {
            putJsonObject("setup") {
                put("model", "models/$cleanModel")
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") {
                        add(JsonPrimitive("AUDIO"))
                    }
                    putJsonObject("speechConfig") {
                        putJsonObject("voiceConfig") {
                            putJsonObject("prebuiltVoiceConfig") {
                                put("voiceName", voiceName.ifBlank { "Zephyr" })
                            }
                        }
                    }
                }
                if (systemInstruction.isNotBlank() && !isDedicatedTranslateModel) {
                    putJsonObject("systemInstruction") {
                        putJsonArray("parts") {
                            add(buildJsonObject { put("text", systemInstruction) })
                        }
                    }
                }
                putJsonObject("inputAudioTranscription") {}
                putJsonObject("outputAudioTranscription") {}
                putJsonObject("sessionResumption") {
                    if (!resumptionHandle.isNullOrBlank()) {
                        put("handle", resumptionHandle)
                    }
                }
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("disabled", false)
                        if (enableSkydiveTools) {
                            put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                            put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                            put("prefixPaddingMs", 120)
                            put("silenceDurationMs", 380)
                        } else {
                            put("startOfSpeechSensitivity", "START_SENSITIVITY_LOW")
                            put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW")
                            put("prefixPaddingMs", 200)
                            put("silenceDurationMs", 700)
                        }
                    }
                    put("activityHandling", "START_OF_ACTIVITY_INTERRUPTS")
                }

                if (enableDeviceTool && !isDedicatedTranslateModel) {
                    putJsonArray("tools") {
                        add(buildJsonObject {
                            putJsonArray("functionDeclarations") {
                                add(buildJsonObject {
                                    put("name", "trigger_nova_device_command")
                                    put(
                                        "description",
                                        "Routes a user request to Nova's Android device controller (e.g., opening an app, opening saved skills, scrolling, navigating back/home, or running a saved workflow) subject to Android permissions and confirmation prompts."
                                    )
                                    put("behavior", "NON_BLOCKING")
                                    putJsonObject("parameters") {
                                        put("type", "OBJECT")
                                        putJsonObject("properties") {
                                            putJsonObject("command") {
                                                put("type", "STRING")
                                                put("description", "Clear natural-language Android command or skill request from the user.")
                                            }
                                        }
                                        putJsonArray("required") {
                                            add(JsonPrimitive("command"))
                                        }
                                    }
                                })
                                add(buildJsonObject {
                                    put("name", TOOL_INSPECT_USER_SCREEN)
                                    put(
                                        "description",
                                        "Captures the user's active Android screen visually and inspects on-screen controls on demand so Nova can see photos, apps, articles, errors, or UI and answer questions about what is currently displayed."
                                    )
                                    put("behavior", "NON_BLOCKING")
                                    putJsonObject("parameters") {
                                        put("type", "OBJECT")
                                        putJsonObject("properties") {
                                            putJsonObject("question") {
                                                put("type", "STRING")
                                                put("description", "What the user is asking about or wants checked on their screen.")
                                            }
                                        }
                                    }
                                })
                                add(buildJsonObject {
                                    put("name", TOOL_CHECK_WEATHER)
                                    put(
                                        "description",
                                        "Checks real-time current weather and upcoming forecast for the user's device location or a requested city using battery-efficient on-demand location."
                                    )
                                    put("behavior", "NON_BLOCKING")
                                    putJsonObject("parameters") {
                                        put("type", "OBJECT")
                                        putJsonObject("properties") {
                                            putJsonObject("location") {
                                                put("type", "STRING")
                                                put("description", "Optional city/area name. Leave empty for the user's current device location.")
                                            }
                                            putJsonObject("timeframe") {
                                                put("type", "STRING")
                                                put("description", "Requested window: now, today, tonight, tomorrow, or week.")
                                            }
                                        }
                                    }
                                })
                                add(buildJsonObject {
                                    put("name", TOOL_MANAGE_NOTES_TASKS)
                                    put(
                                        "description",
                                        "Creates, updates in-place, appends to, reads, queries by position number or title, completes, deletes, or exports tasks and notes in Nova's persistent database or an external notes app. Always use UPDATE_NOTE or APPEND_NOTE to edit an existing note instead of creating a duplicate."
                                    )
                                    put("behavior", "NON_BLOCKING")
                                    putJsonObject("parameters") {
                                        put("type", "OBJECT")
                                        putJsonObject("properties") {
                                            putJsonObject("action") {
                                                put("type", "STRING")
                                                put("description", "One of: ADD_TASKS, ADD_NOTE, UPDATE_NOTE, APPEND_NOTE, GET_NOTE, DELETE_NOTE, GET_TASK, LIST_TASKS, LIST_NOTES, COMPLETE_TASK, DELETE_TASK, SHARE_EXTERNAL")
                                            }
                                            putJsonObject("items") {
                                                put("type", "STRING")
                                                put("description", "Comma or newline separated items for ADD_TASKS.")
                                            }
                                            putJsonObject("title") {
                                                put("type", "STRING")
                                                put("description", "Existing note title/query (for UPDATE_NOTE/APPEND_NOTE/GET_NOTE/DELETE_NOTE), new note title, or target task text.")
                                            }
                                            putJsonObject("newTitle") {
                                                put("type", "STRING")
                                                put("description", "Optional replacement title when renaming a note in UPDATE_NOTE.")
                                            }
                                            putJsonObject("content") {
                                                put("type", "STRING")
                                                put("description", "Note body text for ADD_NOTE, UPDATE_NOTE, or text to append for APPEND_NOTE.")
                                            }
                                            putJsonObject("append") {
                                                put("type", "BOOLEAN")
                                                put("description", "If true during UPDATE_NOTE, appends content onto the existing note instead of replacing it.")
                                            }
                                            putJsonObject("index") {
                                                put("type", "STRING")
                                                put("description", "1-based task or note number (e.g. '3' for third task, '1' for newest note, or '-1' for last/latest).")
                                            }
                                            putJsonObject("appName") {
                                                put("type", "STRING")
                                                put("description", "Optional external notes app name such as Google Keep, Samsung Notes, Notion, or Obsidian.")
                                            }
                                        }
                                        putJsonArray("required") {
                                            add(JsonPrimitive("action"))
                                        }
                                    }
                                })
                                add(buildJsonObject {
                                    put("name", TOOL_PUT_NOVA_TO_SLEEP)
                                    put(
                                        "description",
                                        "Immediately puts Nova into low-power Sleep Mode, stopping active listening and screen streaming until the user speaks the wake word again (e.g. when user says 'Nova sleep', 'Sleep Nova', or 'Go to sleep')."
                                    )
                                    putJsonObject("parameters") {
                                        put("type", "OBJECT")
                                        putJsonObject("properties") {
                                            putJsonObject("reason") {
                                                put("type", "STRING")
                                                put("description", "Brief reason, e.g. 'User said Nova sleep'.")
                                            }
                                        }
                                    }
                                })
                                if (enableSkydiveTools) {
                                    add(buildJsonObject {
                                        put("name", TOOL_SKYDIVE_INSPECT)
                                        put(
                                            "description",
                                            "Captures a fresh screenshot AND a complete indexed interactive UI element map ([id] Role \"label\" @(x,y)) of all visible buttons, FABs, inputs, and prices on the current Android screen. Call this whenever you need exact element IDs before clicking or typing."
                                        )
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("reason") {
                                                    put("type", "STRING")
                                                    put("description", "Optional brief note of what you are looking for on screen.")
                                                }
                                            }
                                        }
                                    })
                                    add(buildJsonObject {
                                        put("name", TOOL_SKYDIVE_ACT)
                                        put(
                                            "description",
                                            "Moves Nova's visible AI mouse cursor and executes a direct UI interaction (or a fast sequential batch via `steps`) on ANY Android app, then waits for the UI to settle and returns a fresh screenshot + updated indexed UI element map so you can immediately continue the next step of a multi-step goal."
                                        )
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("action") {
                                                    put("type", "STRING")
                                                    put("description", "One of: TAP, DOUBLE_TAP, LONG_PRESS, TYPE_TEXT, SCROLL, SCROLL_TO_TEXT, SWIPE, OPEN_APP, PRESS_BACK, PRESS_HOME, WAIT")
                                                }
                                                putJsonObject("elementId") {
                                                    put("type", "NUMBER")
                                                    put("description", "Preferred: 1-based [id] from the latest indexed interactive UI element map for pinpoint direct clicking or typing.")
                                                }
                                                putJsonObject("x") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized horizontal position 0..1000 (left=0, right=1000). Used if elementId is omitted.")
                                                }
                                                putJsonObject("y") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized vertical position 0..1000 (top=0, bottom=1000). Used if elementId is omitted.")
                                                }
                                                putJsonObject("endX") {
                                                    put("type", "NUMBER")
                                                    put("description", "Swipe end X coordinate 0..1000.")
                                                }
                                                putJsonObject("endY") {
                                                    put("type", "NUMBER")
                                                    put("description", "Swipe end Y coordinate 0..1000.")
                                                }
                                                putJsonObject("text") {
                                                    put("type", "STRING")
                                                    put("description", "Text to type for TYPE_TEXT.")
                                                }
                                                putJsonObject("submit") {
                                                    put("type", "BOOLEAN")
                                                    put("description", "Whether to press Search/Enter after TYPE_TEXT.")
                                                }
                                                putJsonObject("append") {
                                                    put("type", "BOOLEAN")
                                                    put("description", "For TYPE_TEXT: true to append onto existing text in a note/editor instead of replacing it.")
                                                }
                                                putJsonObject("replace") {
                                                    put("type", "BOOLEAN")
                                                    put("description", "For TYPE_TEXT: true to select-all and replace existing text.")
                                                }
                                                putJsonObject("direction") {
                                                    put("type", "STRING")
                                                    put("description", "UP, DOWN, LEFT, or RIGHT for SCROLL or SCROLL_TO_TEXT.")
                                                }
                                                putJsonObject("distance") {
                                                    put("type", "STRING")
                                                    put("description", "Scroll stroke length: short, medium, long, or page (use 'long' or 'page' for big scrolls).")
                                                }
                                                putJsonObject("repeat") {
                                                    put("type", "NUMBER")
                                                    put("description", "Number of scroll strokes (1 to 6) for long scrolling, or max scrolls for SCROLL_TO_TEXT.")
                                                }
                                                putJsonObject("appName") {
                                                    put("type", "STRING")
                                                    put("description", "App name for OPEN_APP (e.g., 'Chrome', 'Samsung Notes', 'Keep Notes', 'Settings').")
                                                }
                                                putJsonObject("targetText") {
                                                    put("type", "STRING")
                                                    put("description", "Visible button/icon label or target text to find & click/type, or text to search for in SCROLL_TO_TEXT.")
                                                }
                                                putJsonObject("targetViewId") {
                                                    put("type", "STRING")
                                                    put("description", "Optional Android viewId resource suffix from the UI map (e.g., 'fab', 'url_bar').")
                                                }
                                                putJsonObject("steps") {
                                                    put("type", "STRING")
                                                    put("description", "Optional JSON array string of up to 8 sequential actions to run rapidly in one burst when targets are already known, e.g. [{\"action\":\"TAP\",\"elementId\":5},{\"action\":\"TYPE_TEXT\",\"text\":\"Mom is coming back\"}].")
                                                }
                                                putJsonObject("caption") {
                                                    put("type", "STRING")
                                                    put("description", "Short 3-6 word description shown on the Skydive HUD & cursor badge.")
                                                }
                                            }
                                            putJsonArray("required") {
                                                add(JsonPrimitive("action"))
                                            }
                                        }
                                    })
                                    add(buildJsonObject {
                                        put("name", TOOL_SKYDIVE_ANNOTATE)
                                        put(
                                            "description",
                                            "Draws an on-screen visual target ring, highlight box, directional arrow, or teaching callout on top of any Android app to guide the user visually."
                                        )
                                        put("behavior", "NON_BLOCKING")
                                        putJsonObject("parameters") {
                                            put("type", "OBJECT")
                                            putJsonObject("properties") {
                                                putJsonObject("kind") {
                                                    put("type", "STRING")
                                                    put("description", "One of: TARGET_RING, BOX_HIGHLIGHT, ARROW_SWIPE, TAP_RIPPLE, TEACH_CALLOUT, CLEAR")
                                                }
                                                putJsonObject("x") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized X coordinate 0..1000.")
                                                }
                                                putJsonObject("y") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized Y coordinate 0..1000.")
                                                }
                                                putJsonObject("width") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized box width 40..920 for BOX_HIGHLIGHT.")
                                                }
                                                putJsonObject("height") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized box height 32..500 for BOX_HIGHLIGHT.")
                                                }
                                                putJsonObject("endX") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized arrow end X 0..1000 for ARROW_SWIPE.")
                                                }
                                                putJsonObject("endY") {
                                                    put("type", "NUMBER")
                                                    put("description", "Normalized arrow end Y 0..1000 for ARROW_SWIPE.")
                                                }
                                                putJsonObject("label") {
                                                    put("type", "STRING")
                                                    put("description", "Short on-screen callout text to display next to the highlight.")
                                                }
                                                putJsonObject("color") {
                                                    put("type", "STRING")
                                                    put("description", "Optional color accent: cyan, emerald, amber, coral, or indigo.")
                                                }
                                            }
                                            putJsonArray("required") {
                                                add(JsonPrimitive("kind"))
                                            }
                                        }
                                    })
                                }
                            }
                        })
                    }
                }
            }
        }
        return root.toString()
    }

    fun buildRealtimeAudioFrame(base64Pcm16k: String): String {
        return buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonObject("audio") {
                    put("mimeType", "audio/pcm;rate=$INPUT_SAMPLE_RATE")
                    put("data", base64Pcm16k)
                }
            }
        }.toString()
    }

    fun buildRealtimeVideoFrame(base64Jpeg: String, mimeType: String = "image/jpeg"): String {
        return buildJsonObject {
            putJsonObject("realtimeInput") {
                putJsonObject("video") {
                    put("mimeType", mimeType)
                    put("data", base64Jpeg)
                }
            }
        }.toString()
    }

    fun buildAudioStreamEndFrame(): String {
        return buildJsonObject {
            putJsonObject("realtimeInput") {
                put("audioStreamEnd", true)
            }
        }.toString()
    }

    fun buildClientTextTurnFrame(text: String): String {
        return buildJsonObject {
            putJsonObject("clientContent") {
                putJsonArray("turns") {
                    add(buildJsonObject {
                        put("role", "user")
                        putJsonArray("parts") {
                            add(buildJsonObject {
                                put("text", text)
                            })
                        }
                    })
                }
                put("turnComplete", true)
            }
        }.toString()
    }

    fun buildToolResponseFrame(callId: String, name: String, resultMessage: String): String {
        return buildJsonObject {
            putJsonObject("toolResponse") {
                putJsonArray("functionResponses") {
                    add(buildJsonObject {
                        put("id", callId)
                        put("name", name)
                        putJsonObject("response") {
                            put("result", resultMessage)
                        }
                    })
                }
            }
        }.toString()
    }

    fun parseServerMessage(rawJson: String): List<LiveServerEvent> {
        val obj = runCatching {
            parserJson.parseToJsonElement(rawJson).jsonObject
        }.getOrNull() ?: return emptyList()

        val events = mutableListOf<LiveServerEvent>()

        obj["error"]?.let { errEl ->
            val errObj = runCatching { errEl.jsonObject }.getOrNull()
            val msg = errObj?.get("message")?.jsonPrimitive?.contentOrNull
                ?: errEl.toString()
            events += LiveServerEvent.ServerError(msg)
            return events
        }

        if (obj.containsKey("setupComplete")) {
            events += LiveServerEvent.SetupComplete
        }

        obj["sessionResumptionUpdate"]?.let { resEl ->
            val resObj = runCatching { resEl.jsonObject }.getOrNull()
            val handle = resObj?.get("newHandle")?.jsonPrimitive?.contentOrNull
            val resumable = resObj?.get("resumable")?.jsonPrimitive?.booleanOrNull ?: true
            if (!handle.isNullOrBlank()) {
                events += LiveServerEvent.SessionResumptionUpdate(handle, resumable)
            }
        }

        obj["goAway"]?.let { goEl ->
            val timeLeft = runCatching {
                goEl.jsonObject["timeLeft"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            events += LiveServerEvent.GoAway(timeLeft)
        }

        obj["toolCall"]?.let { tcEl ->
            val calls = runCatching { tcEl.jsonObject["functionCalls"]?.jsonArray }.getOrNull()
            if (calls != null && calls.isNotEmpty()) {
                val mapped = calls.mapNotNull { callEl ->
                    val callObj = runCatching { callEl.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val id = callObj["id"]?.jsonPrimitive?.contentOrNull ?: ""
                    val name = callObj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val argsObj = runCatching { callObj["args"]?.jsonObject }.getOrNull()
                    val argMap = buildMap<String, String> {
                        argsObj?.forEach { (k, v) ->
                            val asText = when (v) {
                                is JsonPrimitive -> v.contentOrNull.orEmpty()
                                is JsonArray -> if (k == "steps" || v.any { it is JsonObject }) {
                                    v.toString()
                                } else {
                                    v.mapNotNull { el ->
                                        runCatching { el.jsonPrimitive.contentOrNull }.getOrNull()
                                    }.joinToString(", ")
                                }
                                else -> v.toString()
                            }
                            if (asText.isNotEmpty()) {
                                put(k, asText)
                            }
                        }
                    }
                    val cmd = argMap["command"]
                        ?: argMap["question"]
                        ?: argMap["caption"]
                        ?: argMap["label"]
                        ?: argMap["action"]
                        ?: argMap["location"]
                        ?: ""
                    LiveToolCall(id = id, name = name, commandArgument = cmd, arguments = argMap)
                }
                if (mapped.isNotEmpty()) {
                    events += LiveServerEvent.ToolCallRequest(mapped)
                }
            }
        }

        obj["serverContent"]?.let { scEl ->
            val sc = runCatching { scEl.jsonObject }.getOrNull() ?: return@let

            if (sc["interrupted"]?.jsonPrimitive?.booleanOrNull == true) {
                events += LiveServerEvent.Interrupted
            }

            sc["inputTranscription"]?.let { inTrEl ->
                val inObj = runCatching { inTrEl.jsonObject }.getOrNull()
                val text = inObj?.get("text")?.jsonPrimitive?.contentOrNull
                val lang = inObj?.get("languageCode")?.jsonPrimitive?.contentOrNull
                val finished = inObj?.get("finished")?.jsonPrimitive?.booleanOrNull ?: false
                if (!text.isNullOrBlank()) {
                    events += LiveServerEvent.InputTranscript(text = text, languageCode = lang, isFinished = finished)
                }
            }

            sc["outputTranscription"]?.let { outTrEl ->
                val outObj = runCatching { outTrEl.jsonObject }.getOrNull()
                val text = outObj?.get("text")?.jsonPrimitive?.contentOrNull
                val finished = outObj?.get("finished")?.jsonPrimitive?.booleanOrNull ?: false
                if (!text.isNullOrBlank()) {
                    events += LiveServerEvent.OutputTranscript(text = text, isFinished = finished)
                }
            }

            val parts = runCatching { sc["modelTurn"]?.jsonObject?.get("parts")?.jsonArray }.getOrNull()
            parts?.forEach { partEl ->
                val partObj = runCatching { partEl.jsonObject }.getOrNull() ?: return@forEach
                val inlineObj = runCatching { partObj["inlineData"]?.jsonObject }.getOrNull()
                if (inlineObj != null) {
                    val mime = inlineObj["mimeType"]?.jsonPrimitive?.contentOrNull
                    val data = inlineObj["data"]?.jsonPrimitive?.contentOrNull
                    if (!data.isNullOrBlank()) {
                        events += LiveServerEvent.AudioChunk(pcmBase64 = data, mimeType = mime)
                    }
                }
            }

            if (sc["turnComplete"]?.jsonPrimitive?.booleanOrNull == true) {
                events += LiveServerEvent.TurnComplete
            }
        }

        if (events.isEmpty()) {
            events += LiveServerEvent.Ignored
        }
        return events
    }

    fun rankDiscoveredLiveModels(modelsResponseJson: String): List<String> {
        val root = runCatching { parserJson.parseToJsonElement(modelsResponseJson).jsonObject }.getOrNull()
            ?: return emptyList()
        val arr: JsonArray = root["models"]?.let { runCatching { it.jsonArray }.getOrNull() } ?: return emptyList()

        val supported = arr.mapNotNull { item ->
            val obj: JsonObject = runCatching { item.jsonObject }.getOrNull() ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/") ?: return@mapNotNull null
            val methods = runCatching {
                obj["supportedGenerationMethods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            }.getOrDefault(emptyList())
            val supportsBidi = methods.any { it.contains("bidi", ignoreCase = true) } ||
                name.contains("live", ignoreCase = true) ||
                name.contains("native-audio", ignoreCase = true)
            if (supportsBidi && !name.contains("translate", ignoreCase = true)) name else null
        }

        val priority = listOf(FALLBACK_LIVE_MODEL, DEFAULT_LIVE_MODEL)
        return supported.sortedBy { id ->
            val pIdx = priority.indexOfFirst { it.equals(id, ignoreCase = true) }
            if (pIdx >= 0) pIdx else 100
        }
    }

    fun mergeTranscriptChunk(existing: String, incomingRaw: String): String {
        val prev = existing.trim()
        val incTrim = incomingRaw.trim()
        if (prev.isEmpty()) return incTrim
        if (incTrim.isEmpty()) return prev

        if (incTrim.startsWith(prev, ignoreCase = true)) {
            return incTrim
        }
        if (prev.endsWith(incTrim, ignoreCase = true)) {
            return prev
        }

        val hasLeadingSpace = incomingRaw.first().isWhitespace()
        val startsWithJoinPunctuation = incTrim.first() in setOf('.', ',', '!', '?', ':', ';', '\'', '’', ')', '-')
        val endsWithOpenChar = prev.last() in setOf('-', '\'', '’', '(')
        return when {
            hasLeadingSpace -> "$prev$incomingRaw".trim()
            startsWithJoinPunctuation || endsWithOpenChar -> "$prev$incTrim"
            else -> "$prev $incTrim"
        }
    }
}
