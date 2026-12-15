package com.nova.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.nova.assistant.domain.AvatarCueType
import com.nova.assistant.domain.AvatarScreenCue
import com.nova.assistant.domain.ScrollDirection
import com.nova.assistant.domain.SkydiveEngineHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LiveScreenSnapshot(
    val activePackage: String?,
    val screenSummary: String?,
    val visualJpegBase64: String?,
    val screenshotError: String? = null
)

data class SkydiveFrameResult(
    val visualJpegBase64: String? = null,
    val frameHash: Long = 0L,
    val activePackage: String? = null,
    val screenSummary: String? = null,
    val isRateLimited: Boolean = false,
    val screenshotError: String? = null
)

class NovaAccessibilityService : AccessibilityService() {

    private var lastCueScrollKey: String = ""
    private var lastCueScrollFromIdx: Int = -1
    private var lastCueScrollY: Int = -1
    private var lastCueScrollX: Int = -1
    private var lastCueWindowPkg: String = ""
    private var lastScrollOrTextCueMs: Long = 0L
    private var lastTakeoverSignalMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        applyMonitoringConfig()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        if (!demoRecordingActive && !avatarCueMonitoringEnabled && !skydiveHumanTakeoverEnabled) return

        if (demoRecordingActive) {
            demonstrationRecorder?.onAccessibilityEvent(ev) {
                inspectActiveScreenSummary(maxItems = 12)
            }
        }
        if (skydiveHumanTakeoverEnabled) {
            detectHumanTakeoverInteraction(ev)
        }
        if (avatarCueMonitoringEnabled) {
            dispatchAvatarCueIfRelevant(ev)
        }
    }

    fun applyMonitoringConfig() {
        val info = serviceInfo ?: return
        val desiredEvents = if (demoRecordingActive || avatarCueMonitoringEnabled || skydiveHumanTakeoverEnabled) {
            ACTIVE_EVENT_TYPES
        } else {
            0
        }
        if (info.eventTypes != desiredEvents) {
            info.eventTypes = desiredEvents
            runCatching { serviceInfo = info }
        }
    }

    private fun detectHumanTakeoverInteraction(event: AccessibilityEvent) {
        val now = System.currentTimeMillis()
        if (now < programmaticActionSuppressUntilMs) return
        if (now - lastTakeoverSignalMs < 650L) return

        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod")) {
            return
        }

        val reason = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "Manual tap detected"
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> "Manual scroll detected"
            else -> null
        } ?: return

        lastTakeoverSignalMs = now
        onUserPhysicalInteraction?.invoke(reason)
    }

    private fun dispatchAvatarCueIfRelevant(event: AccessibilityEvent) {
        if (!avatarCueMonitoringEnabled) return
        val listener = onScreenInteractionCue ?: return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName || pkg.contains("inputmethod")) return

        val now = System.currentTimeMillis()
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val center = extractBoundsCenter(event.source) ?: return
                listener(
                    AvatarScreenCue(
                        id = System.nanoTime(),
                        type = AvatarCueType.TAP_LOOK,
                        targetScreenX = center.first,
                        targetScreenY = center.second
                    )
                )
            }

            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                val source = event.source
                if (source?.isEditable == true || source?.isClickable == true) {
                    val center = extractBoundsCenter(source) ?: return
                    listener(
                        AvatarScreenCue(
                            id = System.nanoTime(),
                            type = AvatarCueType.TAP_LOOK,
                            targetScreenX = center.first,
                            targetScreenY = center.second
                        )
                    )
                }
            }

            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                if (now - lastScrollOrTextCueMs < CUE_THROTTLE_MS) return
                lastScrollOrTextCueMs = now
                val center = extractBoundsCenter(event.source)
                listener(
                    AvatarScreenCue(
                        id = System.nanoTime(),
                        type = AvatarCueType.INPUT_TEXT,
                        targetScreenX = center?.first,
                        targetScreenY = center?.second
                    )
                )
            }

            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (now - lastScrollOrTextCueMs < CUE_THROTTLE_MS) return
                val direction = resolveCueScrollDirection(pkg, event) ?: return
                lastScrollOrTextCueMs = now
                val center = extractBoundsCenter(event.source)
                listener(
                    AvatarScreenCue(
                        id = System.nanoTime(),
                        type = AvatarCueType.SCROLL,
                        targetScreenX = center?.first,
                        targetScreenY = center?.second,
                        direction = direction
                    )
                )
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (pkg != lastCueWindowPkg && pkg != "com.android.systemui") {
                    lastCueWindowPkg = pkg
                    listener(
                        AvatarScreenCue(
                            id = System.nanoTime(),
                            type = AvatarCueType.APP_SWITCH
                        )
                    )
                }
            }
        }
    }

    private fun extractBoundsCenter(source: AccessibilityNodeInfo?): Pair<Float, Float>? {
        var current = source
        val rect = Rect()
        repeat(4) {
            if (current == null) return null
            current!!.getBoundsInScreen(rect)
            if (!rect.isEmpty && rect.width() > 0 && rect.height() > 0) {
                return rect.exactCenterX() to rect.exactCenterY()
            }
            current = current!!.parent
        }
        return null
    }

    private fun resolveCueScrollDirection(pkg: String, event: AccessibilityEvent): ScrollDirection? {
        val deltaX = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaX else 0
        val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaY else 0

        if (abs(deltaX) > abs(deltaY) && abs(deltaX) > 2) {
            return if (deltaX < 0) ScrollDirection.LEFT else ScrollDirection.RIGHT
        }
        if (abs(deltaY) > 2) {
            return if (deltaY < 0) ScrollDirection.UP else ScrollDirection.DOWN
        }

        val key = "$pkg|${event.className}"
        val sameSource = key == lastCueScrollKey
        val fromIdx = event.fromIndex
        val sy = event.scrollY
        val sx = event.scrollX

        var resolved: ScrollDirection? = null
        if (sameSource) {
            when {
                sy >= 0 && lastCueScrollY >= 0 && sy != lastCueScrollY ->
                    resolved = if (sy < lastCueScrollY) ScrollDirection.UP else ScrollDirection.DOWN
                sx >= 0 && lastCueScrollX >= 0 && sx != lastCueScrollX ->
                    resolved = if (sx < lastCueScrollX) ScrollDirection.LEFT else ScrollDirection.RIGHT
                fromIdx >= 0 && lastCueScrollFromIdx >= 0 && fromIdx != lastCueScrollFromIdx ->
                    resolved = if (fromIdx < lastCueScrollFromIdx) ScrollDirection.UP else ScrollDirection.DOWN
            }
        }

        lastCueScrollKey = key
        lastCueScrollFromIdx = fromIdx
        lastCueScrollY = sy
        lastCueScrollX = sx
        return resolved
    }

    override fun onInterrupt() {
        // No persistent interruption state needed.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        onServiceDisconnectedCallback?.invoke()
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        onServiceDisconnectedCallback?.invoke()
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun inspectActiveScreenSummary(maxItems: Int = 28): String? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val items = mutableListOf<String>()

        traverseNodes(root, depth = 0, maxDepth = 16) { node ->
            if (items.size >= maxItems) return@traverseNodes
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
            val label = text.ifEmpty { desc }

            val interesting = node.isEditable || node.isClickable || node.isScrollable || label.isNotEmpty()
            if (interesting && (label.isNotEmpty() || node.isEditable)) {
                val flags = buildList {
                    if (node.isEditable) add("editable")
                    if (node.isClickable) add("clickable")
                    if (node.isScrollable) add("scrollable")
                }.joinToString(",")
                val idSuffix = if (viewId.isNotEmpty()) " #$viewId" else ""
                val textShown = label.take(60).ifEmpty { "(input field)" }
                items += "- [$flags$idSuffix] \"$textShown\""
            }
        }

        return buildString {
            append("Active package: ${pkg.ifEmpty { "unknown" }}")
            if (items.isNotEmpty()) {
                append("\nVisible interactive elements:\n")
                append(items.joinToString("\n"))
            }
        }
    }

    fun activePackageName(): String? {
        return rootInActiveWindow?.packageName?.toString()
    }

    suspend fun captureSkydiveFrame(
        maxDimensionPx: Int = 768,
        jpegQuality: Int = 62,
        includeSummary: Boolean = false
    ): SkydiveFrameResult {
        val pkg = activePackageName()
        val summary = if (includeSummary) inspectActiveScreenSummary(maxItems = 24) else null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return SkydiveFrameResult(
                activePackage = pkg,
                screenSummary = summary,
                screenshotError = "Live video stream requires Android 11+."
            )
        }
        val capture = captureScreenshotBytes(maxDimensionPx, jpegQuality)
        if (capture.jpegBytes == null) {
            return SkydiveFrameResult(
                activePackage = pkg,
                screenSummary = summary,
                isRateLimited = capture.errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT,
                screenshotError = capture.errorMessage
            )
        }
        val hash = computeCrc32Hash(capture.jpegBytes)
        val b64 = Base64.encodeToString(capture.jpegBytes, Base64.NO_WRAP)
        return SkydiveFrameResult(
            visualJpegBase64 = b64,
            frameHash = hash,
            activePackage = pkg,
            screenSummary = summary
        )
    }

    suspend fun captureScreenForVision(
        maxDimensionPx: Int = 960,
        jpegQuality: Int = 74
    ): LiveScreenSnapshot {
        val pkg = activePackageName()
        val summary = inspectActiveScreenSummary(maxItems = 26)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return LiveScreenSnapshot(
                activePackage = pkg,
                screenSummary = summary,
                visualJpegBase64 = null,
                screenshotError = "Visual screenshot requires Android 11+ (using UI text summary)."
            )
        }
        val capture = captureScreenshotBytes(maxDimensionPx, jpegQuality)
        val b64 = capture.jpegBytes?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
        return LiveScreenSnapshot(
            activePackage = pkg,
            screenSummary = summary,
            visualJpegBase64 = b64,
            screenshotError = capture.errorMessage
        )
    }

    private data class ScreenshotByteOutcome(
        val jpegBytes: ByteArray? = null,
        val errorCode: Int? = null,
        val errorMessage: String? = null
    )

    private fun computeCrc32Hash(bytes: ByteArray): Long {
        val crc = CRC32()
        crc.update(bytes)
        return crc.value xor (bytes.size.toLong() shl 32)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureScreenshotBytes(
        maxDimensionPx: Int,
        jpegQuality: Int
    ): ScreenshotByteOutcome {
        val deferred = CompletableDeferred<Triple<Bitmap?, Int?, String?>>()
        val executor = ContextCompat.getMainExecutor(this)
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                executor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        var hwBitmap: Bitmap? = null
                        var softBitmap: Bitmap? = null
                        try {
                            hwBitmap = Bitmap.wrapHardwareBuffer(
                                screenshot.hardwareBuffer,
                                screenshot.colorSpace
                            )
                            softBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                            if (softBitmap == null) {
                                deferred.complete(Triple(null, null, "Could not decode screen bitmap."))
                            } else {
                                deferred.complete(Triple(softBitmap, null, null))
                            }
                        } catch (t: Throwable) {
                            softBitmap?.recycle()
                            deferred.complete(Triple(null, null, t.localizedMessage ?: "Screen capture error."))
                        } finally {
                            hwBitmap?.recycle()
                            runCatching { screenshot.hardwareBuffer.close() }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        val reason = when (errorCode) {
                            ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT ->
                                "Screen capture rate-limited; try again in a second."
                            ERROR_TAKE_SCREENSHOT_SECURE_WINDOW ->
                                "This app prevents screenshots due to a protected/secure screen."
                            else -> "Screenshot unavailable (error $errorCode)."
                        }
                        deferred.complete(Triple(null, errorCode, reason))
                    }
                }
            )
        }.onFailure { err ->
            deferred.complete(Triple(null, null, err.localizedMessage ?: "Could not request screenshot."))
        }

        val (rawBitmap, errCode, failureReason) = withTimeoutOrNull(3_500L) { deferred.await() }
            ?: Triple(null, null, "Screen capture timed out.")
        if (rawBitmap == null) {
            return ScreenshotByteOutcome(errorCode = errCode, errorMessage = failureReason)
        }

        return withContext(Dispatchers.Default) {
            var scaledBitmap: Bitmap? = null
            try {
                val maxEdge = max(rawBitmap.width, rawBitmap.height).coerceAtLeast(1)
                val scale = min(1f, maxDimensionPx.toFloat() / maxEdge.toFloat())
                val targetBitmap = if (scale < 0.99f) {
                    val targetW = (rawBitmap.width * scale).roundToInt().coerceAtLeast(1)
                    val targetH = (rawBitmap.height * scale).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(rawBitmap, targetW, targetH, true).also {
                        scaledBitmap = it
                    }
                } else {
                    rawBitmap
                }
                val stream = ByteArrayOutputStream(48 * 1024)
                val compressed = targetBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(45, 92), stream)
                if (!compressed) {
                    return@withContext ScreenshotByteOutcome(errorMessage = "Failed to encode screen image.")
                }
                ScreenshotByteOutcome(jpegBytes = stream.toByteArray())
            } catch (t: Throwable) {
                ScreenshotByteOutcome(errorMessage = t.localizedMessage ?: "Failed to encode screen image.")
            } finally {
                if (scaledBitmap != null && scaledBitmap !== rawBitmap) {
                    runCatching { scaledBitmap?.recycle() }
                }
                runCatching { rawBitmap.recycle() }
            }
        }
    }

    fun hasElementMatching(targetText: String?, targetViewId: String?): Boolean {
        val root = rootInActiveWindow ?: return false
        return findBestMatchingNode(
            root = root,
            targetText = targetText,
            targetDescription = targetText,
            targetViewId = targetViewId,
            requireEditable = false
        ) != null
    }

    suspend fun findAndClick(
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?
    ): Boolean = findAndClickAdvanced(
        targetText = targetText,
        targetDescription = targetDescription,
        targetViewId = targetViewId,
        targetClassName = null,
        boundsHint = null
    )

    suspend fun findAndClickAdvanced(
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        targetClassName: String?,
        boundsHint: String?
    ): Boolean {
        val root = rootInActiveWindow ?: return false
        val matched = findBestMatchingNode(
            root = root,
            targetText = targetText,
            targetDescription = targetDescription,
            targetViewId = targetViewId,
            targetClassName = targetClassName,
            requireEditable = false
        )

        if (matched != null) {
            val clickableTarget = findClickableAncestor(matched) ?: matched
            if (clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            val bounds = Rect()
            clickableTarget.getBoundsInScreen(bounds)
            if (!bounds.isEmpty) {
                return dispatchTapGesture(bounds.exactCenterX(), bounds.exactCenterY())
            }
        }

        // Dynamic fallback using recorded bounds hint only when semantic attributes shifted
        if (!boundsHint.isNullOrBlank()) {
            val parts = boundsHint.split(',')
            val cx = parts.getOrNull(0)?.trim()?.toFloatOrNull()
            val cy = parts.getOrNull(1)?.trim()?.toFloatOrNull()
            if (cx != null && cy != null) {
                return dispatchTapGesture(cx, cy)
            }
        }

        return false
    }

    suspend fun findAndInputText(
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        inputText: String
    ): Boolean {
        val root = rootInActiveWindow ?: return false

        var editableNode = findBestMatchingNode(
            root = root,
            targetText = targetText,
            targetDescription = targetDescription,
            targetViewId = targetViewId,
            requireEditable = true
        )

        // Many apps (like Chrome's New Tab Page) display a non-editable search bar button first
        // that reveals the real EditText (e.g. url_bar) only after being tapped.
        if (editableNode == null) {
            val searchContainer = findBestMatchingNode(
                root = root,
                targetText = targetText ?: "Search",
                targetDescription = targetDescription ?: "Search",
                targetViewId = targetViewId ?: "search_box_text",
                requireEditable = false
            )
            if (searchContainer != null) {
                val clickable = findClickableAncestor(searchContainer) ?: searchContainer
                clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                kotlinx.coroutines.delay(550L)
                val updatedRoot = rootInActiveWindow
                if (updatedRoot != null) {
                    editableNode = findBestMatchingNode(
                        root = updatedRoot,
                        targetText = targetText,
                        targetDescription = targetDescription,
                        targetViewId = targetViewId,
                        requireEditable = true
                    ) ?: findFirstEditableNode(updatedRoot)
                }
            }
        }

        if (editableNode == null) {
            editableNode = findFirstEditableNode(root)
        }

        val target = editableNode ?: return false
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, inputText)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    suspend fun submitCurrentInput(): Boolean {
        val root = rootInActiveWindow ?: return false
        val focusedInput = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditableNode(root)

        if (focusedInput != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val performed = focusedInput.performAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
            )
            if (performed) return true
        }

        // Fallback: look for an explicit Search / Go / Submit button or first autocomplete item
        val submitCandidates = listOf("Search", "Go", "Submit", "Send", "Done")
        for (candidate in submitCandidates) {
            val node = findBestMatchingNode(
                root = root,
                targetText = candidate,
                targetDescription = candidate,
                targetViewId = null,
                requireEditable = false
            )
            if (node != null && !node.isEditable) {
                val clickable = findClickableAncestor(node) ?: node
                if (clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
        }

        // Chrome autocomplete suggestion fallback (line_1 / omnibox suggestion)
        val omniboxSuggestion = findBestMatchingNode(
            root = root,
            targetText = null,
            targetDescription = null,
            targetViewId = "line_1",
            requireEditable = false
        )
        if (omniboxSuggestion != null) {
            val clickable = findClickableAncestor(omniboxSuggestion) ?: omniboxSuggestion
            if (clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
        }

        return false
    }

    suspend fun performScroll(direction: ScrollDirection): Boolean {
        val root = rootInActiveWindow ?: return false
        val scrollable = findFirstScrollableNode(root)
        if (scrollable != null) {
            val action = when (direction) {
                ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            if (scrollable.performAction(action)) return true
        }
        return performSwipeGesture(direction)
    }

    suspend fun performSwipeGesture(direction: ScrollDirection): Boolean {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()

        val (startX, startY, endX, endY) = when (direction) {
            ScrollDirection.DOWN -> listOf(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f)
            ScrollDirection.UP -> listOf(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.72f)
            ScrollDirection.LEFT -> listOf(w * 0.80f, h * 0.5f, w * 0.20f, h * 0.5f)
            ScrollDirection.RIGHT -> listOf(w * 0.20f, h * 0.5f, w * 0.80f, h * 0.5f)
        }

        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 320L))
            .build()

        return dispatchGestureAwait(gesture)
    }

    fun markProgrammaticActionWindow(durationMs: Long = 950L) {
        programmaticActionSuppressUntilMs = System.currentTimeMillis() + durationMs.coerceIn(250L, 2_500L)
    }

    suspend fun dispatchTapNorm(xNorm: Float, yNorm: Float): Boolean {
        val metrics = resources.displayMetrics
        val (px, py) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = xNorm,
            yNorm = yNorm,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels
        )
        markProgrammaticActionWindow()
        return dispatchTapGesture(px, py)
    }

    suspend fun dispatchDoubleTapNorm(xNorm: Float, yNorm: Float): Boolean {
        val metrics = resources.displayMetrics
        val (px, py) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = xNorm,
            yNorm = yNorm,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels
        )
        markProgrammaticActionWindow()
        val p1 = Path().apply { moveTo(px, py) }
        val p2 = Path().apply { moveTo(px, py) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0L, 50L))
            .addStroke(GestureDescription.StrokeDescription(p2, 130L, 50L))
            .build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun dispatchLongPressNorm(xNorm: Float, yNorm: Float): Boolean {
        val metrics = resources.displayMetrics
        val (px, py) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = xNorm,
            yNorm = yNorm,
            screenWidthPx = metrics.widthPixels,
            screenHeightPx = metrics.heightPixels
        )
        markProgrammaticActionWindow(1_250L)
        val path = Path().apply { moveTo(px, py) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 650L))
            .build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun dispatchSwipeNorm(
        x1Norm: Float,
        y1Norm: Float,
        x2Norm: Float,
        y2Norm: Float,
        durationMs: Long = 320L
    ): Boolean {
        val metrics = resources.displayMetrics
        val (sx, sy) = SkydiveEngineHelper.normalizedToPixels(
            x1Norm,
            y1Norm,
            metrics.widthPixels,
            metrics.heightPixels
        )
        val (ex, ey) = SkydiveEngineHelper.normalizedToPixels(
            x2Norm,
            y2Norm,
            metrics.widthPixels,
            metrics.heightPixels
        )
        markProgrammaticActionWindow()
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(150L, 900L)))
            .build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun inputTextAtNorm(
        xNorm: Float?,
        yNorm: Float?,
        text: String,
        targetText: String?,
        targetViewId: String?,
        submit: Boolean
    ): Boolean {
        markProgrammaticActionWindow(1_400L)
        if (xNorm != null && yNorm != null) {
            dispatchTapNorm(xNorm, yNorm)
            delay(300L)
        }

        val root = rootInActiveWindow
        val focusedEditable = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
        val targetNode = focusedEditable ?: if (root != null) {
            findBestMatchingNode(
                root = root,
                targetText = targetText,
                targetDescription = targetText,
                targetViewId = targetViewId,
                requireEditable = true
            ) ?: findFirstEditableNode(root)
        } else {
            null
        }

        val typedOk = if (targetNode != null) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } else {
            findAndInputText(
                targetText = targetText,
                targetDescription = targetText,
                targetViewId = targetViewId,
                inputText = text
            )
        }

        if (typedOk && submit) {
            delay(200L)
            submitCurrentInput()
        }
        return typedOk
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float): Boolean {
        markProgrammaticActionWindow()
        val path = Path().apply {
            moveTo(x, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    deferred.complete(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    deferred.complete(false)
                }
            },
            null
        )
        if (!dispatched) return false
        return withTimeoutOrNull(2500L) { deferred.await() } ?: false
    }

    private fun findBestMatchingNode(
        root: AccessibilityNodeInfo,
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        targetClassName: String? = null,
        requireEditable: Boolean
    ): AccessibilityNodeInfo? {
        val candidates = mutableListOf<Pair<Int, AccessibilityNodeInfo>>()
        val viewIdQuery = targetViewId?.trim()?.lowercase().orEmpty()
        val textQuery = targetText?.trim()?.lowercase().orEmpty()
        val descQuery = targetDescription?.trim()?.lowercase().orEmpty()
        val classQuery = targetClassName?.trim()?.lowercase().orEmpty()

        traverseNodes(root, depth = 0, maxDepth = 18) { node ->
            if (requireEditable && !node.isEditable) return@traverseNodes

            val nodeId = node.viewIdResourceName?.lowercase().orEmpty()
            val nodeText = node.text?.toString()?.trim()?.lowercase().orEmpty()
            val nodeDesc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val nodeClass = node.className?.toString()?.substringAfterLast('.')?.lowercase().orEmpty()
            val nodeHint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString()?.trim()?.lowercase().orEmpty()
            } else {
                ""
            }

            var score = 0
            if (viewIdQuery.isNotEmpty() && nodeId.contains(viewIdQuery)) score += 100
            if (textQuery.isNotEmpty()) {
                if (nodeText == textQuery) score += 90
                else if (nodeText.contains(textQuery)) score += 55
                else if (nodeHint.contains(textQuery)) score += 45
            }
            if (descQuery.isNotEmpty()) {
                if (nodeDesc == descQuery) score += 85
                else if (nodeDesc.contains(descQuery)) score += 50
            }
            if (score > 0 && classQuery.isNotEmpty() && nodeClass == classQuery) {
                score += 15
            }
            if (requireEditable && (viewIdQuery.isEmpty() && textQuery.isEmpty() && descQuery.isEmpty())) {
                score += 10
            }
            if (requireEditable && (nodeId.contains("url_bar") || nodeId.contains("search"))) {
                score += 40
            }

            if (score > 0) {
                candidates += score to node
            }
        }

        return candidates.maxByOrNull { it.first }?.second
    }

    private fun findFirstEditableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        traverseNodes(root, depth = 0, maxDepth = 18) { node ->
            if (found == null && node.isEditable && node.isVisibleToUser) {
                found = node
            }
        }
        return found
    }

    private fun findFirstScrollableNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        traverseNodes(root, depth = 0, maxDepth = 16) { node ->
            if (found == null && node.isScrollable && node.isVisibleToUser) {
                found = node
            }
        }
        return found
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(5) {
            if (current == null) return null
            if (current!!.isClickable) return current
            current = current!!.parent
        }
        return null
    }

    private fun traverseNodes(
        node: AccessibilityNodeInfo?,
        depth: Int,
        maxDepth: Int,
        visitor: (AccessibilityNodeInfo) -> Unit
    ) {
        if (node == null || depth > maxDepth) return
        visitor(node)
        val count = node.childCount
        for (i in 0 until count) {
            traverseNodes(node.getChild(i), depth + 1, maxDepth, visitor)
        }
    }

    companion object {
        private const val CUE_THROTTLE_MS = 320L
        private const val ACTIVE_EVENT_TYPES =
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_FOCUSED or
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or
                AccessibilityEvent.TYPE_VIEW_SCROLLED

        @Volatile
        var instance: NovaAccessibilityService? = null

        @Volatile
        var demonstrationRecorder: DemonstrationRecorder? = null

        @Volatile
        var onScreenInteractionCue: ((AvatarScreenCue) -> Unit)? = null

        @Volatile
        var onUserPhysicalInteraction: ((String) -> Unit)? = null

        @Volatile
        var onServiceDisconnectedCallback: (() -> Unit)? = null

        @Volatile
        private var demoRecordingActive: Boolean = false

        @Volatile
        private var avatarCueMonitoringEnabled: Boolean = false

        @Volatile
        private var skydiveHumanTakeoverEnabled: Boolean = false

        @Volatile
        private var programmaticActionSuppressUntilMs: Long = 0L

        fun updateMonitoringState(
            demoRecording: Boolean,
            avatarCuesEnabled: Boolean,
            skydiveTakeoverEnabled: Boolean = skydiveHumanTakeoverEnabled
        ) {
            demoRecordingActive = demoRecording
            avatarCueMonitoringEnabled = avatarCuesEnabled
            skydiveHumanTakeoverEnabled = skydiveTakeoverEnabled
            instance?.applyMonitoringConfig()
        }
    }
}
