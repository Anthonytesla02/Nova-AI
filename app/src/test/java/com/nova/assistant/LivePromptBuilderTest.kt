package com.nova.assistant

import com.nova.assistant.domain.LivePromptBuilder
import com.nova.assistant.domain.SupportedLanguage
import com.nova.assistant.voice.AndroidLiveAudioEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePromptBuilderTest {

    @Test
    fun buildsConversationalCompanionPromptWithMemoryAndToolRules() {
        val prompt = LivePromptBuilder.buildCompanionInstruction(
            preferredLanguage = SupportedLanguage.ENGLISH,
            memorySnapshot = "- Prefers concise spoken briefings"
        )

        assertTrue(prompt.contains("1 to 3 natural spoken sentences"))
        assertTrue(prompt.contains("NEVER read Markdown formatting"))
        assertTrue(prompt.contains("Strict default language:"))
        assertTrue(prompt.contains("trigger_nova_device_command"))
        assertTrue(prompt.contains("inspect_user_screen"))
        assertTrue(prompt.contains("check_local_weather"))
        assertTrue(prompt.contains("manage_notes_and_tasks"))
        assertTrue(prompt.contains("NEVER call `trigger_nova_device_command` for casual topics"))
        assertTrue(prompt.contains("Prefers concise spoken briefings"))
    }

    @Test
    fun buildsTwoWayTranslatorPromptIncludingTwiGuidance() {
        val prompt = LivePromptBuilder.buildTranslatorInstruction(
            myLanguage = SupportedLanguage.ENGLISH,
            otherLanguage = SupportedLanguage.TWI,
            autoDetect = true
        )

        assertTrue(prompt.contains("English (English) <-> Twi (Akan)"))
        assertTrue(prompt.contains("Asante Twi"))
        assertTrue(prompt.contains("Never invent Twi words"))
    }

    @Test
    fun detectsDirectionAcrossFrenchEnglishTwiAndFlagsUnclearSpeech() {
        val frResult = LivePromptBuilder.inferDetectionFromTranscript(
            transcript = "Bonjour, comment allez-vous aujourd'hui ?",
            myLanguage = SupportedLanguage.ENGLISH,
            otherLanguage = SupportedLanguage.FRENCH
        )
        assertFalse(frResult.isUncertain)
        assertEquals("French", frResult.detectedSourceLanguage)
        assertEquals("English", frResult.activeTargetLanguage)

        val twiResult = LivePromptBuilder.inferDetectionFromTranscript(
            transcript = "Medaase, me ho yɛ paa",
            myLanguage = SupportedLanguage.ENGLISH,
            otherLanguage = SupportedLanguage.TWI
        )
        assertFalse(twiResult.isUncertain)
        assertEquals("Twi (Akan)", twiResult.detectedSourceLanguage)
        assertEquals("English", twiResult.activeTargetLanguage)

        val unclearResult = LivePromptBuilder.inferDetectionFromTranscript(
            transcript = "[inaudible]",
            myLanguage = SupportedLanguage.ENGLISH,
            otherLanguage = SupportedLanguage.TWI
        )
        assertTrue(unclearResult.isUncertain)
    }

    @Test
    fun computesNormalizedRmsWithinUnitRange() {
        val silence = ByteArray(160)
        assertEquals(0f, AndroidLiveAudioEngine.computeNormalizedRms(silence), 0.0001f)

        val loud = ByteArray(4) { i ->
            if (i % 2 == 0) 0xFF.toByte() else 0x3F.toByte()
        }
        val rms = AndroidLiveAudioEngine.computeNormalizedRms(loud)
        assertTrue(rms > 0.5f && rms <= 1.0f)
    }

    @Test
    fun buildsSkydiveCopilotInstructionWithCoordinatesToolsAndSafety() {
        val prompt = LivePromptBuilder.buildSkydiveCopilotInstruction(
            preferredLanguage = SupportedLanguage.ENGLISH,
            speedTier = com.nova.assistant.domain.SkydiveSpeedTier.TURBO,
            annotationsEnabled = true,
            memorySnapshot = "- Prefers dark mode"
        )

        assertTrue(prompt.contains("0..1000"))
        assertTrue(prompt.contains("skydive_act_on_screen"))
        assertTrue(prompt.contains("skydive_inspect_screen"))
        assertTrue(prompt.contains("skydive_annotate_screen"))
        assertTrue(prompt.contains("put_nova_to_sleep"))
        assertTrue(prompt.contains("elementId"))
        assertTrue(prompt.contains("SCROLL_TO_TEXT"))
        assertTrue(prompt.contains("UPDATE_NOTE"))
        assertTrue(prompt.contains("Turbo"))
        assertTrue(prompt.contains("Prefers dark mode"))
    }
}
