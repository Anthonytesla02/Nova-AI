package com.nova.assistant.ai

import com.nova.assistant.data.local.MessageEntity
import com.nova.assistant.domain.ActionPlanParser
import com.nova.assistant.domain.AutomationStep
import com.nova.assistant.domain.DemonstratedInteraction
import com.nova.assistant.domain.MessageRole
import com.nova.assistant.domain.ParsedAssistantReply
import com.nova.assistant.domain.WorkflowDefinition
import com.nova.assistant.domain.WorkflowParameter
import com.nova.assistant.domain.WorkflowSerializer
import com.nova.assistant.domain.WorkflowStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

sealed class GroqResult {
    data class Success(
        val reply: ParsedAssistantReply,
        val resolvedModel: String
    ) : GroqResult()

    data class Failure(
        val userMessage: String,
        val isAuthOrConfigError: Boolean = false
    ) : GroqResult()
}

class GroqClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    suspend fun fetchAvailableChatModels(apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("No Groq API key configured."))
        }

        val request = Request.Builder()
            .url(GROQ_MODELS_URL)
            .addHeader("Authorization", "Bearer $cleanKey")
            .get()
            .build()

        return@withContext runCatching {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiErr = runCatching {
                        json.decodeFromString<GroqErrorEnvelope>(rawBody).error?.message
                    }.getOrNull()
                    val msg = when (response.code) {
                        401, 403 -> "Your Groq API key was rejected (${response.code}). Verify it in Setup."
                        else -> apiErr ?: "Could not fetch Groq models (HTTP ${response.code})."
                    }
                    throw IllegalStateException(msg)
                }

                val parsed = json.decodeFromString<GroqModelsResponse>(rawBody)
                val ranked = rankChatModels(parsed.data.map { it.id })
                if (ranked.isEmpty()) {
                    throw IllegalStateException("No compatible chat models returned by Groq.")
                }
                ranked
            }
        }
    }

    suspend fun generateReply(
        apiKey: String,
        model: String,
        history: List<MessageEntity>,
        userInput: String,
        activeScreenSummary: String?,
        memoryContext: String = ""
    ): GroqResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext GroqResult.Failure(
                userMessage = "No Groq API key is configured yet. Open Setup to add your Groq API key securely.",
                isAuthOrConfigError = true
            )
        }

        val chatMessages = mutableListOf<GroqMessage>()
        val fullSystemPrompt = buildString {
            append(SYSTEM_PROMPT)
            if (memoryContext.isNotBlank()) {
                append("\n\n=== PERSISTENT CONTEXTUAL MEMORY & SAVED WORKFLOWS ===\n")
                append(memoryContext)
            }
        }
        chatMessages += GroqMessage(role = "system", content = fullSystemPrompt)

        history
            .filter { it.role == MessageRole.USER.name || it.role == MessageRole.ASSISTANT.name }
            .takeLast(14)
            .forEach { msg ->
                val role = if (msg.role == MessageRole.USER.name) "user" else "assistant"
                chatMessages += GroqMessage(role = role, content = msg.content)
            }

        val currentPrompt = buildString {
            if (!activeScreenSummary.isNullOrBlank()) {
                append("[Current Android Screen Context]\n")
                append(activeScreenSummary)
                append("\n\n")
            }
            append(userInput)
        }
        chatMessages += GroqMessage(role = "user", content = currentPrompt)

        val outcome = executeChatWithFallback(
            apiKey = cleanKey,
            model = model,
            messages = chatMessages,
            temperature = 0.55,
            maxCompletionTokens = 1400
        )

        return@withContext when (outcome) {
            is ChatCallOutcome.Success -> {
                if (outcome.text.isBlank()) {
                    GroqResult.Failure(
                        userMessage = "Nova received an empty response from Groq. Please rephrase and try again."
                    )
                } else {
                    GroqResult.Success(
                        reply = ActionPlanParser.parse(rawModelOutput = outcome.text, originalInstruction = userInput),
                        resolvedModel = outcome.modelUsed
                    )
                }
            }
            is ChatCallOutcome.HttpError -> {
                val message = when (outcome.code) {
                    400 -> "Groq rejected the request${outcome.apiErr?.let { ": $it" } ?: "."}"
                    401, 403 -> "Your Groq API key appears invalid or lacks permission. Please verify it in Setup."
                    404 -> "Selected Groq model (${outcome.modelAttempted}) was not found${outcome.apiErr?.let { ": $it" } ?: "."} Tap Fetch Models in Setup."
                    429 -> "Groq rate limit reached. Please wait a moment and try again."
                    in 500..599 -> "Groq service is temporarily unavailable (${outcome.code}). Please try again shortly."
                    else -> outcome.apiErr ?: "Groq request failed with HTTP ${outcome.code}."
                }
                GroqResult.Failure(
                    userMessage = message,
                    isAuthOrConfigError = outcome.code == 401 || outcome.code == 403
                )
            }
            is ChatCallOutcome.NetworkError -> GroqResult.Failure(userMessage = outcome.userMessage)
        }
    }

    suspend fun organizeInformation(
        apiKey: String,
        model: String,
        instruction: String,
        rawSources: String,
        memoryContext: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Missing Groq API key"))
        }

        val prompt = buildString {
            append("User instruction: ").append(instruction).append("\n\n")
            if (memoryContext.isNotBlank()) {
                append("Known user preferences / context:\n").append(memoryContext).append("\n\n")
            }
            append("Collected source material:\n").append(rawSources.take(5500)).append("\n\n")
            append("Organize the facts clearly into a structured, concise summary ready to read or include in an email. Do not invent facts absent from the sources.")
        }

        val outcome = executeChatWithFallback(
            apiKey = cleanKey,
            model = model,
            messages = listOf(
                GroqMessage(
                    role = "system",
                    content = "You are Nova's synthesis engine. Produce crisp, well-structured, factual summaries with clear headings or bullet points."
                ),
                GroqMessage(role = "user", content = prompt)
            ),
            temperature = 0.3,
            maxCompletionTokens = 1024
        )

        return@withContext when (outcome) {
            is ChatCallOutcome.Success -> {
                val cleaned = outcome.text.trim()
                if (cleaned.isEmpty()) Result.failure(IllegalStateException("Empty summary response"))
                else Result.success(cleaned)
            }
            is ChatCallOutcome.HttpError -> Result.failure(IllegalStateException(outcome.apiErr ?: "HTTP ${outcome.code}"))
            is ChatCallOutcome.NetworkError -> Result.failure(IllegalStateException(outcome.userMessage))
        }
    }

    suspend fun adaptFailedUiStep(
        apiKey: String,
        model: String,
        failedStep: AutomationStep,
        failureReason: String,
        activeScreenSummary: String
    ): List<AutomationStep>? = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank() || activeScreenSummary.isBlank()) return@withContext null

        val serializedStep = json.encodeToString(failedStep)
        val prompt = """
            An Android accessibility automation step failed because the app interface likely changed or a popup/dialog appeared.
            Failed step:
            $serializedStep

            Failure reason: $failureReason

            Current active Android screen elements:
            $activeScreenSummary

            Return ONLY valid JSON array of 1 to 3 replacement/recovery AutomationStep objects (no markdown fences) that accomplish the user's original intent on this visible screen, or [] if no safe recovery applies.
            Supported actions: FIND_AND_CLICK, FIND_AND_INPUT, SUBMIT_SEARCH, SCROLL, SWIPE, PRESS_BACK, WAIT.
        """.trimIndent()

        val outcome = executeChatWithFallback(
            apiKey = cleanKey,
            model = model,
            messages = listOf(
                GroqMessage(role = "system", content = "You repair Android UI automation steps when screens change. Output pure JSON array only."),
                GroqMessage(role = "user", content = prompt)
            ),
            temperature = 0.15,
            maxCompletionTokens = 600
        )

        if (outcome !is ChatCallOutcome.Success) return@withContext null

        val cleaned = outcome.text
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return@withContext runCatching {
            json.decodeFromString<List<AutomationStep>>(cleaned).takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    suspend fun synthesizeWorkflowFromDemonstration(
        apiKey: String,
        model: String,
        interactions: List<DemonstratedInteraction>
    ): Pair<String, WorkflowDefinition> = withContext(Dispatchers.IO) {
        val fallback = WorkflowSerializer.buildFallbackWorkflowFromDemonstration(interactions)
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank() || interactions.isEmpty()) return@withContext fallback

        val serializedSteps = json.encodeToString(interactions)
        val prompt = """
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
            $serializedSteps
        """.trimIndent()

        val outcome = executeChatWithFallback(
            apiKey = cleanKey,
            model = model,
            messages = listOf(
                GroqMessage(
                    role = "system",
                    content = "You convert Android UI demonstrations into reliable reusable workflows in pure JSON."
                ),
                GroqMessage(role = "user", content = prompt)
            ),
            temperature = 0.2,
            maxCompletionTokens = 2048
        )

        if (outcome !is ChatCallOutcome.Success) return@withContext fallback

        return@withContext runCatching {
            val text = outcome.text
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            if (text.isBlank()) return@runCatching fallback

            val synthesized = json.decodeFromString<SynthesizedWorkflowEnvelope>(text)
            if (synthesized.steps.isEmpty()) return@runCatching fallback

            val name = synthesized.suggestedName.trim().ifEmpty { fallback.first }
            val definition = WorkflowDefinition(
                purpose = synthesized.purpose.ifBlank { fallback.second.purpose },
                triggerPhrases = synthesized.triggerPhrases.ifEmpty { fallback.second.triggerPhrases },
                parameters = synthesized.parameters,
                steps = synthesized.steps,
                requiresConfirmation = synthesized.requiresConfirmation
            )
            name to definition
        }.getOrDefault(fallback)
    }

    private suspend fun executeChatWithFallback(
        apiKey: String,
        model: String,
        messages: List<GroqMessage>,
        temperature: Double,
        maxCompletionTokens: Int
    ): ChatCallOutcome {
        var outcome = executeChatRequest(
            apiKey = apiKey,
            model = model,
            messages = messages,
            temperature = temperature,
            maxCompletionTokens = maxCompletionTokens
        )
        if (outcome is ChatCallOutcome.HttpError && shouldRetryWithFallbackModel(outcome.code, outcome.apiErr)) {
            val altModel = fetchAvailableChatModels(apiKey).getOrNull()
                ?.let { available -> pickFallbackChatModel(available, failedModel = model) }
            if (altModel != null) {
                outcome = executeChatRequest(
                    apiKey = apiKey,
                    model = altModel,
                    messages = messages,
                    temperature = temperature,
                    maxCompletionTokens = maxCompletionTokens
                )
            }
        }
        return outcome
    }

    private fun executeChatRequest(
        apiKey: String,
        model: String,
        messages: List<GroqMessage>,
        temperature: Double,
        maxCompletionTokens: Int
    ): ChatCallOutcome {
        val requestPayload = GroqChatRequest(
            model = model,
            messages = messages,
            temperature = temperature,
            maxCompletionTokens = maxCompletionTokens
        )

        val request = Request.Builder()
            .url(GROQ_CHAT_COMPLETIONS_URL)
            .addHeader("Content-Type", "application/json")
            .addHeader("Authorization", "Bearer $apiKey")
            .post(json.encodeToString(requestPayload).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val apiErr = runCatching {
                        json.decodeFromString<GroqErrorEnvelope>(rawBody).error?.message
                    }.getOrNull()
                    return ChatCallOutcome.HttpError(
                        code = response.code,
                        apiErr = apiErr,
                        modelAttempted = model
                    )
                }

                val parsedResponse = runCatching {
                    json.decodeFromString<GroqChatResponse>(rawBody)
                }.getOrNull()

                val text = parsedResponse
                    ?.choices
                    ?.firstOrNull()
                    ?.message
                    ?.content
                    ?.trim()
                    .orEmpty()

                ChatCallOutcome.Success(text = text, modelUsed = model)
            }
        } catch (_: UnknownHostException) {
            ChatCallOutcome.NetworkError(
                "No internet connection detected. Switch to basic offline commands or reconnect to chat with Groq AI."
            )
        } catch (_: SocketTimeoutException) {
            ChatCallOutcome.NetworkError("The request to Groq timed out. Please try again.")
        } catch (e: IOException) {
            ChatCallOutcome.NetworkError(
                "Network error while contacting Groq: ${e.localizedMessage ?: "connection failed"}."
            )
        } catch (e: Exception) {
            ChatCallOutcome.NetworkError(
                "Unexpected error while processing response: ${e.localizedMessage ?: "unknown error"}."
            )
        }
    }

    private sealed class ChatCallOutcome {
        data class Success(val text: String, val modelUsed: String) : ChatCallOutcome()
        data class HttpError(val code: Int, val apiErr: String?, val modelAttempted: String) : ChatCallOutcome()
        data class NetworkError(val userMessage: String) : ChatCallOutcome()
    }

    @Serializable
    private data class SynthesizedWorkflowEnvelope(
        val suggestedName: String = "",
        val purpose: String = "",
        val triggerPhrases: List<String> = emptyList(),
        val requiresConfirmation: Boolean = false,
        val parameters: List<WorkflowParameter> = emptyList(),
        val steps: List<WorkflowStep> = emptyList()
    )

    @Serializable
    private data class GroqChatRequest(
        val model: String,
        val messages: List<GroqMessage>,
        val temperature: Double,
        @SerialName("max_completion_tokens")
        val maxCompletionTokens: Int
    )

    @Serializable
    private data class GroqMessage(
        val role: String,
        val content: String
    )

    @Serializable
    private data class GroqChatResponse(
        val choices: List<GroqChoice> = emptyList()
    )

    @Serializable
    private data class GroqChoice(
        val message: GroqMessage? = null
    )

    @Serializable
    private data class GroqModelsResponse(
        val data: List<GroqModelItem> = emptyList()
    )

    @Serializable
    private data class GroqModelItem(
        val id: String = ""
    )

    @Serializable
    private data class GroqErrorEnvelope(
        val error: GroqErrorDetail? = null
    )

    @Serializable
    private data class GroqErrorDetail(
        val message: String? = null
    )

    companion object {
        private const val GROQ_CHAT_COMPLETIONS_URL = "https://api.groq.com/openai/v1/chat/completions"
        private const val GROQ_MODELS_URL = "https://api.groq.com/openai/v1/models"

        private val PREFERRED_MODEL_ORDER = listOf(
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b",
            "llama-3.1-8b-instant",
            "qwen/qwen3-32b",
            "meta-llama/llama-4-scout-17b-16e-instruct",
            "llama-3.3-70b-versatile"
        )

        private val NON_CHAT_MODEL_MARKERS = listOf(
            "whisper",
            "tts",
            "orpheus",
            "playai",
            "prompt-guard",
            "llama-guard",
            "safeguard"
        )

        fun isChatModelId(modelId: String): Boolean {
            val lower = modelId.trim().lowercase()
            if (lower.isEmpty()) return false
            return NON_CHAT_MODEL_MARKERS.none { marker -> lower.contains(marker) }
        }

        fun rankChatModels(modelIds: List<String>): List<String> {
            return modelIds
                .map { it.trim() }
                .filter { isChatModelId(it) }
                .distinct()
                .sortedWith(
                    compareBy<String>(
                        { id ->
                            val idx = PREFERRED_MODEL_ORDER.indexOfFirst { it.equals(id, ignoreCase = true) }
                            if (idx >= 0) idx else Int.MAX_VALUE
                        },
                        { it.lowercase() }
                    )
                )
        }

        fun pickFallbackChatModel(availableIds: List<String>, failedModel: String): String? {
            return rankChatModels(availableIds)
                .firstOrNull { !it.equals(failedModel.trim(), ignoreCase = true) }
        }

        fun shouldRetryWithFallbackModel(httpCode: Int, apiErrorMessage: String?): Boolean {
            if (httpCode == 404) return true
            if (httpCode == 400 && !apiErrorMessage.isNullOrBlank()) {
                val lower = apiErrorMessage.lowercase()
                return lower.contains("decommissioned") ||
                    lower.contains("not found") ||
                    lower.contains("model_not_found") ||
                    lower.contains("does not exist") ||
                    lower.contains("no longer supported")
            }
            return false
        }

        private val SYSTEM_PROMPT = """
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
            Set "requiresConfirmation": true with a clear "confirmationPrompt" for payments, deletions, security settings, calls, or sending messages unattended.
        """.trimIndent()
    }
}
