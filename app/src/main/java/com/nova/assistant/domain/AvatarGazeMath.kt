package com.nova.assistant.domain

import kotlin.math.abs

data class GazeTarget(
    val yaw: Float,
    val pitch: Float
)

data class DragMotionVisual(
    val lookYaw: Float,
    val lookPitch: Float,
    val tiltDegrees: Float,
    val stretchFactor: Float
)

object AvatarGazeMath {

    /**
     * Computes normalized spherical turn angles (yaw, pitch in -1f..1f) from the avatar's
     * current screen position toward a target tap/focus coordinate on screen.
     */
    fun computeLookAngles(
        avatarCenterX: Float,
        avatarCenterY: Float,
        targetX: Float,
        targetY: Float,
        screenWidth: Float,
        screenHeight: Float
    ): GazeTarget {
        val safeW = screenWidth.coerceAtLeast(320f)
        val safeH = screenHeight.coerceAtLeast(480f)
        val dx = targetX - avatarCenterX
        val dy = targetY - avatarCenterY

        // Reach full head turn across ~40% of screen width and ~32% of screen height
        val yaw = (dx / (safeW * 0.40f)).coerceIn(-1f, 1f)
        val pitch = (dy / (safeH * 0.32f)).coerceIn(-1f, 1f)
        return GazeTarget(yaw = yaw, pitch = pitch)
    }

    /**
     * Maps scroll direction to a clear eye-turn & body-nod bias.
     */
    fun computeScrollReaction(direction: ScrollDirection): GazeTarget {
        return when (direction) {
            ScrollDirection.DOWN -> GazeTarget(yaw = 0f, pitch = 0.82f)
            ScrollDirection.UP -> GazeTarget(yaw = 0f, pitch = -0.82f)
            ScrollDirection.LEFT -> GazeTarget(yaw = -0.88f, pitch = 0f)
            ScrollDirection.RIGHT -> GazeTarget(yaw = 0.88f, pitch = 0f)
        }
    }

    /**
     * Converts overlay drag velocity (pixels/frame delta or scaled px/s) into tactile
     * lean, gaze lead, and gentle squash-stretch while dragging.
     */
    fun computeDragVisual(deltaX: Float, deltaY: Float): DragMotionVisual {
        val clampedVx = (deltaX / 24f).coerceIn(-1f, 1f)
        val clampedVy = (deltaY / 24f).coerceIn(-1f, 1f)
        val speed = kotlin.math.hypot(clampedVx, clampedVy).coerceIn(0f, 1.2f)
        val tiltDegrees = (clampedVx * 11f).coerceIn(-12f, 12f)
        val stretchFactor = if (abs(clampedVy) > abs(clampedVx)) {
            (-speed * 0.08f).coerceIn(-0.10f, 0f)
        } else {
            (speed * 0.08f).coerceIn(0f, 0.10f)
        }
        return DragMotionVisual(
            lookYaw = (clampedVx * 0.85f).coerceIn(-1f, 1f),
            lookPitch = (clampedVy * 0.70f).coerceIn(-1f, 1f),
            tiltDegrees = tiltDegrees,
            stretchFactor = stretchFactor
        )
    }
}
