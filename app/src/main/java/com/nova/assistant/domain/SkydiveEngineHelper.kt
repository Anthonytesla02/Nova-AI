package com.nova.assistant.domain

import kotlin.math.roundToLong

enum class FrameStreamDecision {
    SEND_FRAME,
    SKIP_DUPLICATE
}

data class SafetyCheckResult(
    val requiresApproval: Boolean,
    val title: String = "",
    val reason: String = ""
)

/**
 * Pure Kotlin helpers for ChatGPT Skydive-style live Android Co-Pilot:
 * - Normalized 0..1000 display coordinate projection
 * - Adaptive live video frame rate throttling & duplicate-frame filtering
 * - Safety checkpoints before high-stakes screen actions
 * - Live tool call argument parsing
 */
object SkydiveEngineHelper {

    const val KEEPALIVE_FRAME_INTERVAL_MS = 6_000L
    const val RATE_LIMIT_BACKOFF_MS = 1_350L

    fun normalizedToPixels(
        xNorm: Float,
        yNorm: Float,
        screenWidthPx: Int,
        screenHeightPx: Int,
        edgePaddingPx: Float = 6f
    ): Pair<Float, Float> {
        val safeW = screenWidthPx.coerceAtLeast(1).toFloat()
        val safeH = screenHeightPx.coerceAtLeast(1).toFloat()
        val maxPadX = (safeW / 4f).coerceAtMost(edgePaddingPx)
        val maxPadY = (safeH / 4f).coerceAtMost(edgePaddingPx)

        val clampedXNorm = xNorm.coerceIn(0f, 1000f)
        val clampedYNorm = yNorm.coerceIn(0f, 1000f)

        val px = ((clampedXNorm / 1000f) * safeW).coerceIn(maxPadX, (safeW - maxPadX).coerceAtLeast(maxPadX))
        val py = ((clampedYNorm / 1000f) * safeH).coerceIn(maxPadY, (safeH - maxPadY).coerceAtLeast(maxPadY))
        return px to py
    }

    fun parseSkydiveActionArgs(args: Map<String, String>): SkydiveScreenAction {
        val action = SkydiveActionType.fromRaw(args["action"])
        return SkydiveScreenAction(
            action = action,
            xNorm = args["x"]?.toFloatOrNull()?.coerceIn(0f, 1000f),
            yNorm = args["y"]?.toFloatOrNull()?.coerceIn(0f, 1000f),
            endXNorm = args["endX"]?.toFloatOrNull()?.coerceIn(0f, 1000f),
            endYNorm = args["endY"]?.toFloatOrNull()?.coerceIn(0f, 1000f),
            text = args["text"]?.takeIf { it.isNotEmpty() },
            appName = args["appName"]?.takeIf { it.isNotBlank() },
            direction = args["direction"]?.takeIf { it.isNotBlank() },
            targetText = args["targetText"]?.takeIf { it.isNotBlank() },
            targetViewId = args["targetViewId"]?.takeIf { it.isNotBlank() },
            caption = args["caption"]?.takeIf { it.isNotBlank() },
            submit = args["submit"]?.equals("true", ignoreCase = true) == true
        )
    }

    fun parseSkydiveAnnotationArgs(
        args: Map<String, String>,
        nowMs: Long = System.currentTimeMillis()
    ): SkydiveAnnotation? {
        val kindRaw = args["kind"] ?: args["type"]
        val clearAll = args["clear"]?.equals("true", ignoreCase = true) == true ||
            kindRaw?.equals("CLEAR", ignoreCase = true) == true
        if (clearAll) return null

        val xNorm = args["x"]?.toFloatOrNull()?.coerceIn(0f, 1000f) ?: return null
        val yNorm = args["y"]?.toFloatOrNull()?.coerceIn(0f, 1000f) ?: return null
        val kind = SkydiveAnnotationKind.fromRaw(kindRaw)
        val durationMs = (args["durationMs"]?.toLongOrNull() ?: when (kind) {
            SkydiveAnnotationKind.TAP_RIPPLE -> 1_600L
            SkydiveAnnotationKind.TEACH_CALLOUT -> 9_000L
            else -> 6_000L
        }).coerceIn(800L, 20_000L)

        val accentHex = when (args["color"]?.trim()?.lowercase()) {
            "emerald", "green" -> 0xFF00E676L
            "amber", "yellow", "gold" -> 0xFFFFB300L
            "coral", "red" -> 0xFFFF5252L
            "indigo", "purple" -> 0xFF7C8CFFL
            else -> 0xFF00E5FFL
        }

        return SkydiveAnnotation(
            id = "ann_${nowMs}_${(xNorm * 10f).roundToLong()}_${(yNorm * 10f).roundToLong()}",
            kind = kind,
            xNorm = xNorm,
            yNorm = yNorm,
            widthNorm = (args["width"]?.toFloatOrNull() ?: 150f).coerceIn(40f, 920f),
            heightNorm = (args["height"]?.toFloatOrNull() ?: 74f).coerceIn(32f, 500f),
            endXNorm = args["endX"]?.toFloatOrNull()?.coerceIn(0f, 1000f),
            endYNorm = args["endY"]?.toFloatOrNull()?.coerceIn(0f, 1000f),
            label = args["label"]?.trim()?.take(80)?.takeIf { it.isNotEmpty() },
            accentHex = accentHex,
            createdAtMs = nowMs,
            expiresAtMs = nowMs + durationMs
        )
    }
}

/**
 * Throttles live screen captures cleanly for Android's takeScreenshot interval limits and
 * eliminates redundant duplicate JPEG frames when the UI is stationary.
 */
class SkydiveFrameStreamPolicy {
    private var lastSentAtMs: Long = 0L
    private var lastFrameHash: Long? = null
    private var consecutiveStaticFrames: Int = 0
    private var rateLimitBackoffUntilMs: Long = 0L
    private var forceNextCaptureUntilMs: Long = 0L

    fun reset() {
        lastSentAtMs = 0L
        lastFrameHash = null
        consecutiveStaticFrames = 0
        rateLimitBackoffUntilMs = 0L
        forceNextCaptureUntilMs = 0L
    }

    fun requestImmediateRefresh(nowMs: Long, tier: SkydiveSpeedTier) {
        consecutiveStaticFrames = 0
        forceNextCaptureUntilMs = nowMs + tier.postActionDelayMs + 800L
    }

    fun onRateLimited(nowMs: Long) {
        rateLimitBackoffUntilMs = maxOf(rateLimitBackoffUntilMs, nowMs + SkydiveEngineHelper.RATE_LIMIT_BACKOFF_MS)
    }

    fun computeNextDelayMs(nowMs: Long, tier: SkydiveSpeedTier): Long {
        if (nowMs < rateLimitBackoffUntilMs) {
            return (rateLimitBackoffUntilMs - nowMs).coerceAtLeast(150L)
        }
        if (nowMs < forceNextCaptureUntilMs) {
            return tier.postActionDelayMs
        }
        if (consecutiveStaticFrames >= 3) {
            val factor = (consecutiveStaticFrames - 2).coerceAtMost(3)
            val backedOff = tier.minFrameIntervalMs + factor * 450L
            return backedOff.coerceAtMost(tier.idleBackoffMaxMs)
        }
        return tier.minFrameIntervalMs
    }

    fun evaluateCapturedFrame(frameHash: Long, nowMs: Long): FrameStreamDecision {
        val forceRefresh = nowMs < forceNextCaptureUntilMs
        val keepaliveDue = (nowMs - lastSentAtMs) >= SkydiveEngineHelper.KEEPALIVE_FRAME_INTERVAL_MS
        val wasSameHash = lastFrameHash == frameHash

        if (!wasSameHash || forceRefresh || keepaliveDue) {
            lastFrameHash = frameHash
            lastSentAtMs = nowMs
            if (wasSameHash && !forceRefresh) {
                consecutiveStaticFrames++
            } else {
                consecutiveStaticFrames = 0
            }
            forceNextCaptureUntilMs = 0L
            return FrameStreamDecision.SEND_FRAME
        }

        consecutiveStaticFrames++
        return FrameStreamDecision.SKIP_DUPLICATE
    }
}

/**
 * Safety guard preventing autonomous Skydive taps/typing on destructive, financial,
 * credential, or outbound commit targets without human approval.
 */
object SkydiveSafetyGuard {

    private val financialKeywords = listOf(
        "pay now", "purchase", "buy now", "place order", "confirm order", "checkout",
        "complete payment", "send money", "transfer", "wire ", "confirm payment", "subscribe now"
    )

    private val destructiveKeywords = listOf(
        "delete account", "delete all", "erase", "factory reset", "uninstall",
        "permanently delete", "format ", "wipe ", "remove permanently"
    )

    private val outboundKeywords = listOf(
        "send email", "send message", "place call", "call ", "post publicly", "publish",
        "submit form", "confirm & send"
    )

    private val credentialKeywords = listOf(
        "password", "passcode", "pin code", "cvv", "card number", "social security", "bank account"
    )

    fun evaluate(action: SkydiveScreenAction): SafetyCheckResult {
        if (action.action in setOf(
                SkydiveActionType.WAIT,
                SkydiveActionType.SCROLL,
                SkydiveActionType.SWIPE,
                SkydiveActionType.PRESS_BACK,
                SkydiveActionType.PRESS_HOME,
                SkydiveActionType.OPEN_APP
            )
        ) {
            return SafetyCheckResult(requiresApproval = false)
        }

        val combined = listOfNotNull(
            action.targetText,
            action.caption,
            action.text
        ).joinToString(" ").lowercase()

        if (combined.isBlank()) {
            return SafetyCheckResult(requiresApproval = false)
        }

        financialKeywords.firstOrNull { combined.contains(it) }?.let { hit ->
            return SafetyCheckResult(
                requiresApproval = true,
                title = "Confirm Payment or Order Action",
                reason = "Nova wants to interact with \"$hit\" (${action.caption ?: action.targetText ?: "on-screen control"}). Approve before continuing?"
            )
        }

        destructiveKeywords.firstOrNull { combined.contains(it) }?.let { hit ->
            return SafetyCheckResult(
                requiresApproval = true,
                title = "Confirm Destructive Action",
                reason = "This action references \"$hit\" (${action.caption ?: action.targetText ?: "target"}). Confirm to run or decline to pause."
            )
        }

        credentialKeywords.firstOrNull { combined.contains(it) }?.let { hit ->
            return SafetyCheckResult(
                requiresApproval = true,
                title = "Confirm Sensitive Field Entry",
                reason = "Nova is about to enter or tap a sensitive field ($hit). Approve to proceed?"
            )
        }

        outboundKeywords.firstOrNull { combined.contains(it) }?.let { hit ->
            return SafetyCheckResult(
                requiresApproval = true,
                title = "Confirm Outbound Action",
                reason = "Nova wants to trigger \"$hit\" (${action.caption ?: action.targetText ?: "control"}). Approve before sending?"
            )
        }

        return SafetyCheckResult(requiresApproval = false)
    }
}
