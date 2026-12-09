package com.nova.assistant.ai

import com.nova.assistant.data.local.MessageEntity
import com.nova.assistant.domain.ActionPlanParser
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
        activeScreenSummary: String?
    ): GroqResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isBlank()) {
            return@withContext GroqResult.Failure(
                userMessage = "No Groq API key is configured yet. Open Setup to add your Groq API key securely.",
                isAuthOrConfigError = true
            )
        }

        val chatMessages = mutableListOf<GroqMessage>()
        chatMessages += GroqMessage(role = "system", content = SYSTEM_PROMPT)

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

        var outcome = executeChatRequest(
            apiKey = cleanKey,
            model = model,
            messages = chatMessages,
            temperature = 0.65,
            maxCompletionTokens = 1024
        )

        // Automatically discover and retry with an active Groq model if the configured model was deprecated or not found
        if (outcome is ChatCallOutcome.HttpError && shouldRetryWithFallbackModel(outcome.code, outcome.apiErr)) {
            val fallbackModel = fetchAvailableChatModels(cleanKey).getOrNull()
                ?.let { available -> pickFallbackChatModel(available, failedModel = model) }
            if (fallbackModel != null) {
                outcome = executeChatRequest(
                    apiKey = cleanKey,
                    model = fallbackModel,
                    messages = chatMessages,
                    temperature = 0.65,
                    maxCompletionTokens = 1024
                )
            }
        }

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

        val messages = listOf(
            GroqMessage(
                role = "system",
                content = "You convert Android UI demonstrations into reliable reusable workflows in pure JSON."
            ),
            GroqMessage(role = "user", content = prompt)
        )

        var outcome = executeChatRequest(
            apiKey = cleanKey,
            model = model,
            messages = messages,
            temperature = 0.2,
            maxCompletionTokens = 2048
        )

        if (outcome is ChatCallOutcome.HttpError && shouldRetryWithFallbackModel(outcome.code, outcome.apiErr)) {
            val altModel = fetchAvailableChatModels(cleanKey).getOrNull()
                ?.let { available -> pickFallbackChatModel(available, failedModel = model) }
            if (altModel != null) {
                outcome = executeChatRequest(
                    apiKey = cleanKey,
                    model = altModel,
                    messages = messages,
                    temperature = 0.2,
                    maxCompletionTokens = 2048
                )
            }
        }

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
            You are Nova, a warm, intelligent, concise native Android personal assistant.
            Speak naturally and helpfully — never like a robotic command parser. Keep spoken answers crisp (1-3 sentences unless detail is requested) so they sound great aloud.

            When the user asks you to perform a concrete device or app UI action on their Android phone (such as opening an app, searching inside an app, tapping a button, scrolling, swiping, typing text, going back/home, or reading the screen), reply naturally AND append an exact <nova_action>...</nova_action> JSON block at the very end of your response.

            Supported AutomationActionType values:
            - OPEN_APP (fields: appName, packageName optional, delayMs default 1200)
            - FIND_AND_CLICK (fields: targetText, targetDescription, targetViewId optional)
            - FIND_AND_INPUT (fields: targetText, targetDescription, targetViewId optional, inputText)
            - SUBMIT_SEARCH (no required fields)
            - SCROLL (field: direction = UP | DOWN | LEFT | RIGHT)
            - SWIPE (field: direction = UP | DOWN | LEFT | RIGHT)
            - PRESS_BACK
            - PRESS_HOME
            - WAIT (field: delayMs)
            - READ_SCREEN

            Rules for <nova_action>:
            1. Only emit <nova_action> when the user clearly wants you to act on the Android UI. For normal questions/chat, omit <nova_action>.
            2. Prefer semantic targetText / targetDescription / targetViewId instead of coordinates.
            3. For Chrome search requests (e.g., "open Chrome and search for X"), emit:
               OPEN_APP(appName="Chrome", packageName="com.android.chrome", delayMs=1400) ->
               FIND_AND_INPUT(targetDescription="Search or type web address", targetText="Search", targetViewId="url_bar", inputText="X", delayMs=700) ->
               SUBMIT_SEARCH
            4. Set "requiresConfirmation": true and provide a clear "confirmationPrompt" for any sensitive action (sending messages/emails, payments, purchases, deleting items, changing security settings, placing calls).

            JSON schema inside <nova_action>:
            {
              "summary": "Short description of the task",
              "requiresConfirmation": false,
              "confirmationPrompt": null,
              "steps": [
                {
                  "action": "OPEN_APP",
                  "appName": "Chrome",
                  "packageName": "com.android.chrome",
                  "targetText": null,
                  "targetDescription": null,
                  "targetViewId": null,
                  "inputText": null,
                  "direction": null,
                  "delayMs": 1400
                }
              ]
            }
        """.trimIndent()
    }
}
