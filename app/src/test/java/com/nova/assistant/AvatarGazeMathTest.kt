package com.nova.assistant

import com.nova.assistant.domain.AvatarGazeMath
import com.nova.assistant.domain.ScrollDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AvatarGazeMathTest {

    @Test
    fun bottomLeftOrbTurnsToLookAtUpperRightTap() {
        val gaze = AvatarGazeMath.computeLookAngles(
            avatarCenterX = 140f,
            avatarCenterY = 2000f,
            targetX = 960f,
            targetY = 260f,
            screenWidth = 1080f,
            screenHeight = 2400f
        )

        assertTrue("Expected rightward yaw, got ${gaze.yaw}", gaze.yaw > 0.9f)
        assertTrue("Expected upward pitch, got ${gaze.pitch}", gaze.pitch < -0.9f)
    }

    @Test
    fun topRightOrbTurnsToLookAtBottomLeftTap() {
        val gaze = AvatarGazeMath.computeLookAngles(
            avatarCenterX = 940f,
            avatarCenterY = 240f,
            targetX = 120f,
            targetY = 2100f,
            screenWidth = 1080f,
            screenHeight = 2400f
        )

        assertTrue("Expected leftward yaw, got ${gaze.yaw}", gaze.yaw < -0.9f)
        assertTrue("Expected downward pitch, got ${gaze.pitch}", gaze.pitch > 0.9f)
    }

    @Test
    fun tapAtAvatarCenterStaysCentered() {
        val gaze = AvatarGazeMath.computeLookAngles(
            avatarCenterX = 540f,
            avatarCenterY = 1200f,
            targetX = 540f,
            targetY = 1200f,
            screenWidth = 1080f,
            screenHeight = 2400f
        )

        assertEquals(0f, gaze.yaw, 0.001f)
        assertEquals(0f, gaze.pitch, 0.001f)
    }

    @Test
    fun scrollDirectionsMapToExpectedGazeBiases() {
        val down = AvatarGazeMath.computeScrollReaction(ScrollDirection.DOWN)
        val up = AvatarGazeMath.computeScrollReaction(ScrollDirection.UP)
        val left = AvatarGazeMath.computeScrollReaction(ScrollDirection.LEFT)
        val right = AvatarGazeMath.computeScrollReaction(ScrollDirection.RIGHT)

        assertTrue(down.pitch > 0.7f)
        assertTrue(up.pitch < -0.7f)
        assertTrue(left.yaw < -0.7f)
        assertTrue(right.yaw > 0.7f)
    }

    @Test
    fun dragVisualClampsTiltAndLeadsGazeInDragDirection() {
        val dragRightUp = AvatarGazeMath.computeDragVisual(deltaX = 48f, deltaY = -36f)
        assertTrue(dragRightUp.lookYaw > 0.7f)
        assertTrue(dragRightUp.lookPitch < -0.5f)
        assertTrue(dragRightUp.tiltDegrees in 0f..12f)
    }
}
