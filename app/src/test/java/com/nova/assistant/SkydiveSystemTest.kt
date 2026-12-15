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
    }
}
