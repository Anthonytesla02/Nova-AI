package com.nova.assistant

import com.nova.assistant.ai.GroqClient
import com.nova.assistant.data.preferences.NovaSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroqModelSelectionTest {

    @Test
    fun migratesLegacyAndDecommissionedDefaultModels() {
        assertEquals(
            NovaSettings.DEFAULT_GROQ_MODEL,
            NovaSettings.normalizeSavedModel("llama-3.3-70b-versatile")
        )
        assertEquals(
            NovaSettings.DEFAULT_GROQ_MODEL,
            NovaSettings.normalizeSavedModel("gemini-2.5-flash")
        )
        assertEquals(
            NovaSettings.DEFAULT_GROQ_MODEL,
            NovaSettings.normalizeSavedModel("   ")
        )
        assertEquals(
            "llama-3.1-8b-instant",
            NovaSettings.normalizeSavedModel("llama-3.1-8b-instant")
        )
    }

    @Test
    fun filtersNonChatModelsAndRanksProductionModels() {
        val rawModels = listOf(
            "whisper-large-v3",
            "playai-tts",
            "meta-llama/llama-guard-4-12b",
            "llama-3.1-8b-instant",
            "openai/gpt-oss-120b",
            "canopylabs/orpheus-v1-english",
            "openai/gpt-oss-20b"
        )

        val ranked = GroqClient.rankChatModels(rawModels)
        assertEquals(
            listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b", "llama-3.1-8b-instant"),
            ranked
        )
    }

    @Test
    fun picksFallbackChatModelExcludingFailedOne() {
        val available = listOf("llama-3.1-8b-instant", "openai/gpt-oss-120b")
        assertEquals(
            "openai/gpt-oss-120b",
            GroqClient.pickFallbackChatModel(available, failedModel = "llama-3.3-70b-versatile")
        )
        assertEquals(
            "llama-3.1-8b-instant",
            GroqClient.pickFallbackChatModel(available, failedModel = "openai/gpt-oss-120b")
        )
        assertNull(
            GroqClient.pickFallbackChatModel(listOf("openai/gpt-oss-120b"), failedModel = "openai/gpt-oss-120b")
        )
    }

    @Test
    fun detectsRetriableModelNotFoundOrDecommissionedErrors() {
        assertTrue(GroqClient.shouldRetryWithFallbackModel(404, null))
        assertTrue(GroqClient.shouldRetryWithFallbackModel(400, "The model has been decommissioned"))
        assertFalse(GroqClient.shouldRetryWithFallbackModel(401, "Invalid API Key"))
        assertFalse(GroqClient.shouldRetryWithFallbackModel(429, "Rate limit exceeded"))
    }
}
