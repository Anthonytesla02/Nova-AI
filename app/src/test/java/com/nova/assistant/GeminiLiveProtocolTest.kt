package com.nova.assistant

import com.nova.assistant.voice.GeminiLiveProtocol
import com.nova.assistant.voice.LiveServerEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiLiveProtocolTest {

    @Test
    fun buildsSetupFrameWithExpectedAudioAndResumptionFields() {
        val frame = GeminiLiveProtocol.buildSetupFrame(
            modelId = "gemini-3.8-live",
            voiceName = "Zephyr",
            systemInstruction = "Be warm and concise.",
            enableDeviceTool = true,
            resumptionHandle = "resume_abc_123"
        )

        assertTrue(frame.contains("\"model\":\"models/gemini-3.8-live\""))
        assertTrue(frame.contains("\"responseModalities\":[\"AUDIO\"]"))
        assertTrue(frame.contains("\"voiceName\":\"Zephyr\""))
        assertTrue(frame.contains("\"inputAudioTranscription\":{}"))
        assertTrue(frame.contains("\"outputAudioTranscription\":{}"))
        assertTrue(frame.contains("\"handle\":\"resume_abc_123\""))
        assertTrue(frame.contains("\"startOfSpeechSensitivity\":\"START_SENSITIVITY_LOW\""))
        assertTrue(frame.contains("\"endOfSpeechSensitivity\":\"END_SENSITIVITY_LOW\""))
        assertTrue(frame.contains("\"silenceDurationMs\":700"))
        assertTrue(frame.contains("\"activityHandling\":\"START_OF_ACTIVITY_INTERRUPTS\""))
        assertTrue(frame.contains("trigger_nova_device_command"))
        assertTrue(frame.contains("inspect_user_screen"))
        assertTrue(frame.contains("check_local_weather"))
        assertTrue(frame.contains("manage_notes_and_tasks"))
    }

    @Test
    fun omitsSystemInstructionAndToolsForDedicatedTranslateModel() {
        val frame = GeminiLiveProtocol.buildSetupFrame(
            modelId = "gemini-4-live-translate",
            voiceName = "Kore",
            systemInstruction = "Should be omitted",
            enableDeviceTool = true
        )

        assertFalse(frame.contains("systemInstruction"))
        assertFalse(frame.contains("trigger_nova_device_command"))
        assertFalse(frame.contains("inspect_user_screen"))
        assertFalse(frame.contains("check_local_weather"))
        assertFalse(frame.contains("manage_notes_and_tasks"))
    }

    @Test
    fun buildsRealtimeVideoFrameWithValidMimeTypeAndData() {
        val videoFrame = GeminiLiveProtocol.buildRealtimeVideoFrame(base64Jpeg = "/9j/4AAQ")
        assertTrue(videoFrame.contains("\"realtimeInput\""))
        assertTrue(videoFrame.contains("\"video\""))
        assertTrue(videoFrame.contains("\"mimeType\":\"image/jpeg\""))
        assertTrue(videoFrame.contains("\"data\":\"/9j/4AAQ\""))
        assertFalse(videoFrame.contains("mediaChunks"))
    }

    @Test
    fun parsesSetupAudioTranscriptsInterruptsResumptionAndToolCalls() {
        assertTrue(
            GeminiLiveProtocol.parseServerMessage("""{"setupComplete":{}}""")
                .any { it is LiveServerEvent.SetupComplete }
        )

        val audioEvents = GeminiLiveProtocol.parseServerMessage(
            """
            {
              "serverContent": {
                "modelTurn": {
                  "parts": [
                    { "inlineData": { "mimeType": "audio/pcm;rate=24000", "data": "AAECAw==" } }
                  ]
                },
                "outputTranscription": { "text": "Hey there!", "finished": false }
              }
            }
            """.trimIndent()
        )
        val audio = audioEvents.filterIsInstance<LiveServerEvent.AudioChunk>().first()
        assertEquals("AAECAw==", audio.pcmBase64)
        val outTr = audioEvents.filterIsInstance<LiveServerEvent.OutputTranscript>().first()
        assertEquals("Hey there!", outTr.text)
        assertFalse(outTr.isFinished)

        val interruptEvents = GeminiLiveProtocol.parseServerMessage(
            """{"serverContent":{"interrupted":true}}"""
        )
        assertTrue(interruptEvents.any { it is LiveServerEvent.Interrupted })

        val resumptionEvents = GeminiLiveProtocol.parseServerMessage(
            """{"sessionResumptionUpdate":{"newHandle":"tok_999","resumable":true}}"""
        )
        val upd = resumptionEvents.filterIsInstance<LiveServerEvent.SessionResumptionUpdate>().first()
        assertEquals("tok_999", upd.handle)
        assertTrue(upd.resumable)

        val toolEvents = GeminiLiveProtocol.parseServerMessage(
            """
            {
              "toolCall": {
                "functionCalls": [
                  { "id": "call-7", "name": "trigger_nova_device_command", "args": { "command": "open my saved skills" } },
                  { "id": "call-8", "name": "inspect_user_screen", "args": { "question": "what am I looking at?" } },
                  { "id": "call-9", "name": "check_local_weather", "args": { "location": "Seattle", "timeframe": "tomorrow" } },
                  { "id": "call-10", "name": "manage_notes_and_tasks", "args": { "action": "GET_TASK", "index": "3" } }
                ]
              }
            }
            """.trimIndent()
        )
        val callReq = toolEvents.filterIsInstance<LiveServerEvent.ToolCallRequest>().first()
        assertEquals("call-7", callReq.calls[0].id)
        assertEquals("open my saved skills", callReq.calls[0].commandArgument)
        assertEquals("call-8", callReq.calls[1].id)
        assertEquals("inspect_user_screen", callReq.calls[1].name)
        assertEquals("what am I looking at?", callReq.calls[1].commandArgument)
        assertEquals("check_local_weather", callReq.calls[2].name)
        assertEquals("Seattle", callReq.calls[2].arguments["location"])
        assertEquals("tomorrow", callReq.calls[2].arguments["timeframe"])
        assertEquals("manage_notes_and_tasks", callReq.calls[3].name)
        assertEquals("GET_TASK", callReq.calls[3].arguments["action"])
        assertEquals("3", callReq.calls[3].arguments["index"])
    }

    @Test
    fun selectsFallbackModelCleanlyWhenDefaultModelUnavailable() {
        assertTrue(GeminiLiveProtocol.shouldRetryWithFallbackModel("Model models/gemini-3.8-live is not found (404)"))
        assertEquals(
            "gemini-4-live",
            GeminiLiveProtocol.pickFallbackLiveModel(
                failedModel = "gemini-3.8-live",
                discoveredLiveModels = emptyList()
            )
        )
        assertNull(
            GeminiLiveProtocol.pickFallbackLiveModel(
                failedModel = "gemini-4-live",
                discoveredLiveModels = listOf("gemini-4-live")
            )
        )
    }

    @Test
    fun defaultsOmittedTranscriptFinishedFlagToFalseAndHonorsExplicitTrue() {
        val partialEvents = GeminiLiveProtocol.parseServerMessage(
            """
            {
              "serverContent": {
                "inputTranscription": { "text": "Hey Nova" },
                "outputTranscription": { "text": "Doing great," }
              }
            }
            """.trimIndent()
        )
        val inPartial = partialEvents.filterIsInstance<LiveServerEvent.InputTranscript>().first()
        val outPartial = partialEvents.filterIsInstance<LiveServerEvent.OutputTranscript>().first()
        assertFalse(inPartial.isFinished)
        assertFalse(outPartial.isFinished)

        val finalEvents = GeminiLiveProtocol.parseServerMessage(
            """
            {
              "serverContent": {
                "inputTranscription": { "text": "open Chrome", "finished": true },
                "outputTranscription": { "text": "Opening Chrome now.", "finished": true }
              }
            }
            """.trimIndent()
        )
        val inFinal = finalEvents.filterIsInstance<LiveServerEvent.InputTranscript>().first()
        val outFinal = finalEvents.filterIsInstance<LiveServerEvent.OutputTranscript>().first()
        assertTrue(inFinal.isFinished)
        assertTrue(outFinal.isFinished)
    }

    @Test
    fun mergesStreamingTranscriptChunksSmoothlyAcrossFormats() {
        var combined = GeminiLiveProtocol.mergeTranscriptChunk("", "Sounds good")
        combined = GeminiLiveProtocol.mergeTranscriptChunk(combined, ", let's")
        combined = GeminiLiveProtocol.mergeTranscriptChunk(combined, "switch to English.")
        assertEquals("Sounds good, let's switch to English.", combined)

        // Leading-space chunk delta formatting
        assertEquals(
            "What's on your mind today?",
            GeminiLiveProtocol.mergeTranscriptChunk("What's on", " your mind today?")
        )

        // Cumulative replacement chunk formatting
        assertEquals(
            "Sounds good, let's switch to English today.",
            GeminiLiveProtocol.mergeTranscriptChunk(
                "Sounds good, let's switch",
                "Sounds good, let's switch to English today."
            )
        )

        // Duplicate trailing fragment suppression
        assertEquals(
            "Hello there",
            GeminiLiveProtocol.mergeTranscriptChunk("Hello there", "there")
        )
    }

    @Test
    fun includesSkydiveToolsOnlyWhenEnabledAndBuildsClientTextSteerFrame() {
        val standardFrame = GeminiLiveProtocol.buildSetupFrame(
            modelId = "gemini-3.8-live",
            voiceName = "Zephyr",
            systemInstruction = "Be helpful.",
            enableDeviceTool = true,
            enableSkydiveTools = false
        )
        assertFalse(standardFrame.contains(GeminiLiveProtocol.TOOL_SKYDIVE_ACT))
        assertFalse(standardFrame.contains(GeminiLiveProtocol.TOOL_SKYDIVE_ANNOTATE))

        val skydiveFrame = GeminiLiveProtocol.buildSetupFrame(
            modelId = "gemini-3.8-live",
            voiceName = "Zephyr",
            systemInstruction = "Skydive co-pilot.",
            enableDeviceTool = true,
            enableSkydiveTools = true
        )
        assertTrue(skydiveFrame.contains(GeminiLiveProtocol.TOOL_SKYDIVE_ACT))
        assertTrue(skydiveFrame.contains(GeminiLiveProtocol.TOOL_SKYDIVE_ANNOTATE))
        assertTrue(skydiveFrame.contains("\"startOfSpeechSensitivity\":\"START_SENSITIVITY_HIGH\""))
        assertTrue(skydiveFrame.contains("\"endOfSpeechSensitivity\":\"END_SENSITIVITY_HIGH\""))
        assertTrue(skydiveFrame.contains("\"prefixPaddingMs\":120"))
        assertTrue(skydiveFrame.contains("\"silenceDurationMs\":380"))

        val steerFrame = GeminiLiveProtocol.buildClientTextTurnFrame("Skip that and open Wi-Fi instead")
        assertTrue(steerFrame.contains("\"clientContent\""))
        assertTrue(steerFrame.contains("\"turnComplete\":true"))
        assertTrue(steerFrame.contains("Skip that and open Wi-Fi instead"))

        val coordToolEvents = GeminiLiveProtocol.parseServerMessage(
            """
            {
              "toolCall": {
                "functionCalls": [
                  { "id": "sky-1", "name": "skydive_act_on_screen", "args": { "action": "TAP", "x": 520, "y": 310, "caption": "Tap Search" } },
                  { "id": "sky-2", "name": "skydive_annotate_screen", "args": { "kind": "TARGET_RING", "x": 840, "y": 120, "label": "Menu" } }
                ]
              }
            }
            """.trimIndent()
        )
        val req = coordToolEvents.filterIsInstance<LiveServerEvent.ToolCallRequest>().first()
        assertEquals("520", req.calls[0].arguments["x"])
        assertEquals("310", req.calls[0].arguments["y"])
        assertEquals("Tap Search", req.calls[0].commandArgument)
        assertEquals("Menu", req.calls[1].commandArgument)

        // Verify new Skydive & Sleep tools and blocking behavior on skydive_act_on_screen
        assertTrue(standardFrame.contains(GeminiLiveProtocol.TOOL_PUT_NOVA_TO_SLEEP))
        assertFalse(standardFrame.contains(GeminiLiveProtocol.TOOL_SKYDIVE_INSPECT))
        assertTrue(skydiveFrame.contains(GeminiLiveProtocol.TOOL_SKYDIVE_INSPECT))
        assertTrue(skydiveFrame.contains(GeminiLiveProtocol.TOOL_PUT_NOVA_TO_SLEEP))
        assertTrue(skydiveFrame.contains("UPDATE_NOTE"))
        assertTrue(skydiveFrame.contains("SCROLL_TO_TEXT"))
        val actDecl = skydiveFrame
            .substringAfter("\"name\":\"${GeminiLiveProtocol.TOOL_SKYDIVE_ACT}\"")
            .substringBefore("\"name\":\"${GeminiLiveProtocol.TOOL_SKYDIVE_ANNOTATE}\"")
        assertFalse(actDecl.contains("NON_BLOCKING"))

        // Verify steps JSON array inside tool call arguments stays intact as valid JSON
        val batchEvents = GeminiLiveProtocol.parseServerMessage(
            """
            {
              "toolCall": {
                "functionCalls": [
                  {
                    "id": "sky-batch-1",
                    "name": "skydive_act_on_screen",
                    "args": {
                      "action": "TAP",
                      "steps": [
                        { "action": "TAP", "elementId": 7 },
                        { "action": "TYPE_TEXT", "text": "Mom is coming back" }
                      ]
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        )
        val batchReq = batchEvents.filterIsInstance<LiveServerEvent.ToolCallRequest>().first()
        val stepsArg = batchReq.calls[0].arguments["steps"].orEmpty()
        assertTrue(stepsArg.startsWith("["))
        assertTrue(stepsArg.contains("Mom is coming back"))
    }
}
