package com.nova.assistant

import com.nova.assistant.domain.FrameStreamDecision
import com.nova.assistant.domain.SkydiveActionType
import com.nova.assistant.domain.SkydiveAnnotationKind
import com.nova.assistant.domain.SkydiveEngineHelper
import com.nova.assistant.domain.SkydiveFrameStreamPolicy
import com.nova.assistant.domain.SkydiveSafetyGuard
import com.nova.assistant.domain.SkydiveScreenAction
import com.nova.assistant.domain.SkydiveSpeedTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveSystemTest {

    @Test
    fun projectsNormalizedCoordinatesIntoSafeScreenPixels() {
        val (centerX, centerY) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = 500f,
            yNorm = 500f,
            screenWidthPx = 1080,
            screenHeightPx = 2400
        )
        assertEquals(540f, centerX, 0.1f)
        assertEquals(1200f, centerY, 0.1f)

        val (minX, minY) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = -40f,
            yNorm = 0f,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            edgePaddingPx = 8f
        )
        assertEquals(8f, minX, 0.1f)
        assertEquals(8f, minY, 0.1f)

        val (maxX, maxY) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = 1200f,
            yNorm = 1000f,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            edgePaddingPx = 8f
        )
        assertEquals(1072f, maxX, 0.1f)
        assertEquals(2392f, maxY, 0.1f)
    }

    @Test
    fun parsesSkydiveActionAndAnnotationToolArguments() {
        val action = SkydiveEngineHelper.parseSkydiveActionArgs(
            mapOf(
                "action" to "TYPE_TEXT",
                "x" to "420",
                "y" to "180",
                "text" to "Kotlin 2.1 release notes",
                "submit" to "true",
                "caption" to "Searching Kotlin release notes"
            )
        )
        assertEquals(SkydiveActionType.TYPE_TEXT, action.action)
        assertEquals(420f, action.xNorm!!, 0.01f)
        assertEquals(180f, action.yNorm!!, 0.01f)
        assertEquals("Kotlin 2.1 release notes", action.text)
        assertTrue(action.submit)
        assertEquals("Searching Kotlin release notes", action.caption)

        val ring = SkydiveEngineHelper.parseSkydiveAnnotationArgs(
            mapOf(
                "kind" to "TARGET_RING",
                "x" to "860",
                "y" to "92",
                "label" to "Tap Settings gear",
                "color" to "emerald"
            ),
            nowMs = 10_000L
        )
        assertNotNull(ring)
        assertEquals(SkydiveAnnotationKind.TARGET_RING, ring!!.kind)
        assertEquals(860f, ring.xNorm, 0.01f)
        assertEquals(92f, ring.yNorm, 0.01f)
        assertEquals("Tap Settings gear", ring.label)
        assertEquals(0xFF00E676L, ring.accentHex)

        val arrow = SkydiveEngineHelper.parseSkydiveAnnotationArgs(
            mapOf(
                "kind" to "ARROW_SWIPE",
                "x" to "500",
                "y" to "780",
                "endX" to "500",
                "endY" to "260"
            ),
            nowMs = 12_000L
        )
        assertNotNull(arrow)
        assertEquals(SkydiveAnnotationKind.ARROW_SWIPE, arrow!!.kind)
        assertEquals(500f, arrow.endXNorm!!, 0.01f)
        assertEquals(260f, arrow.endYNorm!!, 0.01f)

        val cleared = SkydiveEngineHelper.parseSkydiveAnnotationArgs(
            mapOf("kind" to "CLEAR", "x" to "100", "y" to "100")
        )
        assertNull(cleared)
    }

    @Test
    fun throttlesDuplicateFramesWithKeepaliveRateLimitAndImmediateRefresh() {
        val policy = SkydiveFrameStreamPolicy()

        // First frame always sends
        assertEquals(
            FrameStreamDecision.SEND_FRAME,
            policy.evaluateCapturedFrame(frameHash = 111L, nowMs = 1_000L)
        )
        assertEquals(SkydiveSpeedTier.BALANCED.minFrameIntervalMs, policy.computeNextDelayMs(1_050L, SkydiveSpeedTier.BALANCED))
        assertEquals(SkydiveSpeedTier.TURBO.minFrameIntervalMs, policy.computeNextDelayMs(1_050L, SkydiveSpeedTier.TURBO))

        // Static screen skips duplicate until keepalive threshold (6000ms)
        assertEquals(
            FrameStreamDecision.SKIP_DUPLICATE,
            policy.evaluateCapturedFrame(frameHash = 111L, nowMs = 2_000L)
        )
        assertEquals(
            FrameStreamDecision.SKIP_DUPLICATE,
            policy.evaluateCapturedFrame(frameHash = 111L, nowMs = 3_000L)
        )
        assertEquals(
            FrameStreamDecision.SKIP_DUPLICATE,
            policy.evaluateCapturedFrame(frameHash = 111L, nowMs = 4_000L)
        )
        assertTrue(policy.computeNextDelayMs(4_000L, SkydiveSpeedTier.BALANCED) > SkydiveSpeedTier.BALANCED.minFrameIntervalMs)

        // Keepalive triggers resend after 6000ms even if hash matches
        assertEquals(
            FrameStreamDecision.SEND_FRAME,
            policy.evaluateCapturedFrame(frameHash = 111L, nowMs = 7_100L)
        )

        // Immediate post-action refresh forces sending even matching hash quickly
        policy.requestImmediateRefresh(nowMs = 8_000L, tier = SkydiveSpeedTier.TURBO)
        assertEquals(
            FrameStreamDecision.SEND_FRAME,
            policy.evaluateCapturedFrame(frameHash = 111L, nowMs = 8_250L)
        )

        // Android screenshot rate-limit backoff applies cleanly
        policy.onRateLimited(nowMs = 9_000L)
        assertTrue(policy.computeNextDelayMs(nowMs = 9_100L, tier = SkydiveSpeedTier.TURBO) >= 1_200L)
    }

    @Test
    fun gatesSensitiveFinancialDestructiveCredentialAndOutboundActions() {
        val payCheck = SkydiveSafetyGuard.evaluate(
            SkydiveScreenAction(action = SkydiveActionType.TAP, targetText = "Pay now $49.99")
        )
        assertTrue(payCheck.requiresApproval)

        val deleteCheck = SkydiveSafetyGuard.evaluate(
            SkydiveScreenAction(action = SkydiveActionType.TAP, caption = "Tapping Delete Account button")
        )
        assertTrue(deleteCheck.requiresApproval)

        val passwordCheck = SkydiveSafetyGuard.evaluate(
            SkydiveScreenAction(action = SkydiveActionType.TYPE_TEXT, caption = "Entering password", text = "secret")
        )
        assertTrue(passwordCheck.requiresApproval)

        val sendCheck = SkydiveSafetyGuard.evaluate(
            SkydiveScreenAction(action = SkydiveActionType.TAP, targetText = "Send email")
        )
        assertTrue(sendCheck.requiresApproval)

        val safeSearch = SkydiveSafetyGuard.evaluate(
            SkydiveScreenAction(action = SkydiveActionType.TYPE_TEXT, targetText = "Search", text = "weather tomorrow")
        )
        assertFalse(safeSearch.requiresApproval)

        val safeScroll = SkydiveSafetyGuard.evaluate(
            SkydiveScreenAction(action = SkydiveActionType.SCROLL, direction = "DOWN", caption = "Scrolling results")
        )
        assertFalse(safeScroll.requiresApproval)

        val safeScrollToText = SkydiveSafetyGuard.evaluate(
            SkydiveScreenAction(action = SkydiveActionType.SCROLL_TO_TEXT, targetText = "Cheapest item")
        )
        assertFalse(safeScrollToText.requiresApproval)
    }

    @Test
    fun formatsIndexedUiMapAndParsesMultiStepBatchAndLongScrollArgs() {
        val elements = listOf(
            com.nova.assistant.domain.SkydiveUiElement(
                id = 1,
                label = "Create note",
                role = "FAB",
                viewId = "fab_add",
                xNorm = 880f,
                yNorm = 910f,
                isClickable = true
            ),
            com.nova.assistant.domain.SkydiveUiElement(
                id = 2,
                label = "Note content",
                role = "Input",
                viewId = "note_body",
                xNorm = 500f,
                yNorm = 420f,
                isEditable = true,
                isFocused = true
            )
        )
        val uiMap = SkydiveEngineHelper.formatIndexedUiMap("com.samsung.android.app.notes", elements)
        assertTrue(uiMap.contains("com.samsung.android.app.notes"))
        assertTrue(uiMap.contains("[1] FAB \"Create note\" @(880,910) [clickable #fab_add]"))
        assertTrue(uiMap.contains("[2] Input \"Note content\" @(500,420) [editable,focused #note_body]"))

        val longScroll = SkydiveEngineHelper.parseSkydiveActionArgs(
            mapOf(
                "action" to "SCROLL",
                "direction" to "DOWN",
                "distance" to "long",
                "repeat" to "3"
            )
        )
        assertEquals(SkydiveActionType.SCROLL, longScroll.action)
        assertEquals("long", longScroll.distance)
        assertEquals(3, longScroll.repeat)

        val longStroke = SkydiveEngineHelper.computeScrollStrokeNorm(
            com.nova.assistant.domain.ScrollDirection.DOWN,
            "long"
        )
        assertTrue(longStroke[1] - longStroke[3] > 650f)

        val batchArgs = SkydiveEngineHelper.parseSkydiveActionArgs(
            mapOf(
                "action" to "TAP",
                "steps" to """[{"action":"TAP","elementId":1,"targetText":"Create note"},{"action":"TYPE_TEXT","elementId":2,"text":"Mom is coming back","append":true}]"""
            )
        )
        val parsedBatch = SkydiveEngineHelper.parseBatchSteps(batchArgs.stepsJson)
        assertEquals(2, parsedBatch.size)
        assertEquals(SkydiveActionType.TAP, parsedBatch[0].action)
        assertEquals(1, parsedBatch[0].elementId)
        assertEquals(SkydiveActionType.TYPE_TEXT, parsedBatch[1].action)
        assertEquals("Mom is coming back", parsedBatch[1].text)
        assertTrue(parsedBatch[1].append)
    }

    @Test
    fun detectsVoiceSleepPhrasesWithoutFalsePositivesOnLongSentences() {
        assertTrue(com.nova.assistant.domain.SleepCommandDetector.isSleepCommand("Nova sleep"))
        assertTrue(com.nova.assistant.domain.SleepCommandDetector.isSleepCommand("Hey, Sleep Nova!"))
        assertTrue(com.nova.assistant.domain.SleepCommandDetector.isSleepCommand("Go to sleep Nova"))
        assertTrue(com.nova.assistant.domain.SleepCommandDetector.isSleepCommand("Okay Nova, go to sleep now"))
        assertTrue(
            com.nova.assistant.domain.SleepCommandDetector.isSleepCommand(
                "Night night assistant",
                customSleepPhrase = "Night night assistant"
            )
        )

        // Must NOT trigger during ordinary conversations mentioning sleep
        assertFalse(
            com.nova.assistant.domain.SleepCommandDetector.isSleepCommand(
                "I couldn't sleep well last night because of the rain outside"
            )
        )
        assertFalse(
            com.nova.assistant.domain.SleepCommandDetector.isSleepCommand(
                "How many hours of sleep should adults get every night?"
            )
        )
        assertFalse(com.nova.assistant.domain.SleepCommandDetector.isSleepCommand(""))
    }

    @Test
    fun nodeMatcherSelectsExactChatRowOverPreviewNeighborAndGiantWrapper() {
        val candidates = listOf(
            // Giant full-screen RecyclerView/container accidentally referencing query
            com.nova.assistant.domain.UiNodeCandidate(
                text = "NADUTEY",
                leftPx = 0, topPx = 0, rightPx = 1080, bottomPx = 2200,
                isVisible = true, isClickable = false
            ),
            // Invisible stale cached node
            com.nova.assistant.domain.UiNodeCandidate(
                text = "NADUTEY",
                leftPx = 100, topPx = 300, rightPx = 600, bottomPx = 380,
                isVisible = false, isClickable = true
            ),
            // Neighboring chat row preview merely mentioning the name
            com.nova.assistant.domain.UiNodeCandidate(
                text = "Ama: Did you call NADUTEY yesterday about the keys?",
                leftPx = 160, topPx = 700, rightPx = 1000, bottomPx = 780,
                isVisible = true, isClickable = true
            ),
            // True exact target chat row ("NADUTEY")
            com.nova.assistant.domain.UiNodeCandidate(
                text = "NADUTEY",
                leftPx = 180, topPx = 920, rightPx = 620, bottomPx = 990,
                isVisible = true, isClickable = true
            )
        )

        val picked = com.nova.assistant.domain.SkydiveNodeMatcher.pickBestCandidateIndex(
            candidates = candidates,
            targetText = "NADUTEY",
            targetDescription = "NADUTEY",
            targetViewId = null,
            screenWidthPx = 1080,
            screenHeightPx = 2400
        )
        assertEquals(3, picked)

        // Weak/unrelated text returns null (prevents blind mis-click fallback)
        assertNull(
            com.nova.assistant.domain.SkydiveNodeMatcher.pickBestCandidateIndex(
                candidates = candidates,
                targetText = "NonExistentChatXYZ",
                targetDescription = "NonExistentChatXYZ",
                targetViewId = null,
                screenWidthPx = 1080,
                screenHeightPx = 2400
            )
        )

        // Stale cached label protection
        assertTrue(com.nova.assistant.domain.SkydiveNodeMatcher.labelsCompatible("NADUTEY (2)", "nadutey"))
        assertFalse(com.nova.assistant.domain.SkydiveNodeMatcher.labelsCompatible("Ama Mensah", "NADUTEY"))

        // Safe clickable ancestor guard prevents climbing to full-screen lists
        assertTrue(com.nova.assistant.domain.SkydiveNodeMatcher.isSafeClickableContainer(1020, 180, 1080, 2400))
        assertFalse(com.nova.assistant.domain.SkydiveNodeMatcher.isSafeClickableContainer(1080, 1800, 1080, 2400))

        // Speed tiers remain strictly ordered with Turbo faster than Balanced
        assertTrue(SkydiveSpeedTier.TURBO.minFrameIntervalMs < SkydiveSpeedTier.BALANCED.minFrameIntervalMs)
        assertTrue(SkydiveSpeedTier.TURBO.postActionDelayMs < SkydiveSpeedTier.BALANCED.postActionDelayMs)
    }
}
