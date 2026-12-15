package com.nova.assistant.domain

enum class SkydiveState {
    INACTIVE,
    WATCHING,
    ACTING,
    GUIDING,
    PAUSED_USER_TAKEOVER,
    AWAITING_SAFETY_APPROVAL,
    ERROR
}

enum class SkydiveSpeedTier(
    val label: String,
    val description: String,
    val minFrameIntervalMs: Long,
    val idleBackoffMaxMs: Long,
    val postActionDelayMs: Long,
    val maxDimensionPx: Int,
    val jpegQuality: Int
) {
    BALANCED(
        label = "Balanced",
        description = "Adaptive ~1 FPS stream with static-screen backoff to save battery and bandwidth.",
        minFrameIntervalMs = 1_000L,
        idleBackoffMaxMs = 2_400L,
        postActionDelayMs = 580L,
        maxDimensionPx = 768,
        jpegQuality = 62
    ),
    TURBO(
        label = "Turbo",
        description = "Fastest screen feedback (~1.6 FPS active) for rapid hands-free Android co-pilot tasks.",
        minFrameIntervalMs = 620L,
        idleBackoffMaxMs = 1_400L,
        postActionDelayMs = 450L,
        maxDimensionPx = 840,
        jpegQuality = 64
    );

    companion object {
        fun fromRaw(raw: String?): SkydiveSpeedTier {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: BALANCED
        }
    }
}

enum class SkydiveAnnotationKind {
    TARGET_RING,
    BOX_HIGHLIGHT,
    ARROW_SWIPE,
    TAP_RIPPLE,
    TEACH_CALLOUT;

    companion object {
        fun fromRaw(raw: String?): SkydiveAnnotationKind {
            val clean = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_') ?: return TARGET_RING
            return when (clean) {
                "RING", "TARGET", "TARGET_RING", "CIRCLE" -> TARGET_RING
                "BOX", "RECT", "BOX_HIGHLIGHT", "HIGHLIGHT" -> BOX_HIGHLIGHT
                "ARROW", "SWIPE", "SCROLL", "ARROW_SWIPE" -> ARROW_SWIPE
                "RIPPLE", "TAP", "TAP_RIPPLE" -> TAP_RIPPLE
                "TEACH", "CALLOUT", "TEACH_CALLOUT", "LABEL" -> TEACH_CALLOUT
                else -> TARGET_RING
            }
        }
    }
}

data class SkydiveAnnotation(
    val id: String,
    val kind: SkydiveAnnotationKind,
    val xNorm: Float,
    val yNorm: Float,
    val widthNorm: Float = 140f,
    val heightNorm: Float = 72f,
    val endXNorm: Float? = null,
    val endYNorm: Float? = null,
    val label: String? = null,
    val accentHex: Long = 0xFF00E5FFL,
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 5_500L
)

enum class SkydiveActionType {
    TAP,
    DOUBLE_TAP,
    LONG_PRESS,
    TYPE_TEXT,
    SCROLL,
    SWIPE,
    OPEN_APP,
    PRESS_BACK,
    PRESS_HOME,
    WAIT;

    companion object {
        fun fromRaw(raw: String?): SkydiveActionType {
            val clean = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_') ?: return WAIT
            return when (clean) {
                "TAP", "CLICK", "PRESS" -> TAP
                "DOUBLE_TAP", "DOUBLETAP", "DOUBLE_CLICK" -> DOUBLE_TAP
                "LONG_PRESS", "LONGPRESS", "HOLD" -> LONG_PRESS
                "TYPE", "TYPE_TEXT", "INPUT", "INPUT_TEXT" -> TYPE_TEXT
                "SCROLL" -> SCROLL
                "SWIPE", "DRAG" -> SWIPE
                "OPEN_APP", "LAUNCH_APP", "APP" -> OPEN_APP
                "BACK", "PRESS_BACK", "GO_BACK" -> PRESS_BACK
                "HOME", "PRESS_HOME", "GO_HOME" -> PRESS_HOME
                else -> WAIT
            }
        }
    }
}

data class SkydiveScreenAction(
    val action: SkydiveActionType,
    val xNorm: Float? = null,
    val yNorm: Float? = null,
    val endXNorm: Float? = null,
    val endYNorm: Float? = null,
    val text: String? = null,
    val appName: String? = null,
    val direction: String? = null,
    val targetText: String? = null,
    val targetViewId: String? = null,
    val caption: String? = null,
    val submit: Boolean = false
)

data class PendingSkydiveApproval(
    val id: String,
    val title: String,
    val reason: String,
    val actionSummary: String,
    val action: SkydiveScreenAction
)

data class SkydiveStatusSnapshot(
    val state: SkydiveState = SkydiveState.INACTIVE,
    val speedTier: SkydiveSpeedTier = SkydiveSpeedTier.BALANCED,
    val caption: String = "",
    val activePackageShort: String? = null,
    val framesSent: Int = 0,
    val framesSkippedDuplicate: Int = 0,
    val isPausedByUser: Boolean = false,
    val annotationsEnabled: Boolean = true
)
