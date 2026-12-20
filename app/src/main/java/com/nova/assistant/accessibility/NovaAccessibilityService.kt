package com.nova.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.nova.assistant.domain.AvatarCueType
import com.nova.assistant.domain.AvatarScreenCue
import com.nova.assistant.domain.ScrollDirection
import com.nova.assistant.domain.SkydiveEngineHelper
import com.nova.assistant.domain.SkydiveNodeMatcher
import com.nova.assistant.domain.SkydiveUiElement
import com.nova.assistant.domain.UiNodeCandidate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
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
    val indexedElements: List<SkydiveUiElement> = emptyList(),
    val isRateLimited: Boolean = false,
    val screenshotError: String? = null
)

data class SmartActionResult(
    val success: Boolean,
    val resolvedXNorm: Float? = null,
    val resolvedYNorm: Float? = null,
    val detail: String = ""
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
        onServiceConnectedCallback?.invoke()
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
        if (programmaticActionDepth.get() > 0 || now < programmaticActionSuppressUntilMs) return
        if (now - lastTakeoverSignalMs < 900L) return

        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod")) {
            return
        }

        // Ignore trailing RecyclerView / animation scroll callbacks triggered shortly after Nova tapped or navigated
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
            now - lastProgrammaticActionEndMs < 2_200L
        ) {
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

    /**
     * Returns real physical display pixels INCLUDING status bar, punch-hole cutout, and
     * navigation bar so `AccessibilityNodeInfo.getBoundsInScreen`, `takeScreenshot`, and
     * `dispatchGesture` share an exact 1:1 coordinate space with zero vertical Y-offset drift.
     */
    fun getRealScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = runCatching { wm.currentWindowMetrics.bounds }.getOrNull()
                if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                    return bounds.width() to bounds.height()
                }
            } else {
                @Suppress("DEPRECATION")
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                runCatching { wm.defaultDisplay.getRealMetrics(dm) }
                if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                    return dm.widthPixels to dm.heightPixels
                }
            }
        }
        val fallback = resources.displayMetrics
        return fallback.widthPixels.coerceAtLeast(1) to fallback.heightPixels.coerceAtLeast(1)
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

    private fun collectInteractiveRoots(): List<AccessibilityNodeInfo> {
        val roots = mutableListOf<AccessibilityNodeInfo>()
        val seenIds = mutableSetOf<Int>()

        runCatching {
            val allWindows = windows.orEmpty()
                .filter { win ->
                    win.type == AccessibilityWindowInfo.TYPE_APPLICATION ||
                        win.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER
                }
                .sortedByDescending { win ->
                    (if (win.isActive) 100 else 0) + (if (win.isFocused) 50 else 0) + win.layer
                }
            for (win in allWindows) {
                val r = win.root ?: continue
                val pkg = r.packageName?.toString().orEmpty()
                if (pkg == packageName || pkg == "com.android.systemui" || pkg.contains("inputmethod")) continue
                val key = System.identityHashCode(r)
                if (seenIds.add(key)) {
                    roots += r
                }
            }
        }

        rootInActiveWindow?.let { activeRoot ->
            val pkg = activeRoot.packageName?.toString().orEmpty()
            if (pkg != packageName && seenIds.add(System.identityHashCode(activeRoot))) {
                roots.add(0, activeRoot)
            }
        }
        return roots
    }

    fun captureIndexedUiElements(maxElements: Int = 72): List<SkydiveUiElement> {
        val roots = collectInteractiveRoots()
        if (roots.isEmpty()) {
            lastIndexedElements = emptyList()
            return emptyList()
        }

        val (screenW, screenH) = getRealScreenSize()

        val rawCandidates = mutableListOf<SkydiveUiElement>()
        val dedupeKeys = mutableSetOf<String>()
        val rect = Rect()

        for (root in roots) {
            traverseNodes(root, depth = 0, maxDepth = 20) { node ->
                if (rawCandidates.size >= maxElements * 3) return@traverseNodes
                if (!node.isVisibleToUser) return@traverseNodes

                node.getBoundsInScreen(rect)
                if (rect.isEmpty || rect.width() < 8 || rect.height() < 8) return@traverseNodes
                if (rect.right <= 0 || rect.bottom <= 0 || rect.left >= screenW || rect.top >= screenH) {
                    return@traverseNodes
                }

                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    node.hintText?.toString()?.trim().orEmpty()
                } else {
                    ""
                }
                val viewId = node.viewIdResourceName?.substringAfterLast('/')?.trim().orEmpty()
                val classShort = node.className?.toString()?.substringAfterLast('.').orEmpty()

                val isEditable = node.isEditable || classShort.contains("EditText", ignoreCase = true)
                val isClickable = node.isClickable || node.isCheckable
                val isScrollable = node.isScrollable

                var label = when {
                    text.isNotEmpty() && desc.isNotEmpty() && !desc.equals(text, ignoreCase = true) ->
                        "$text ($desc)"
                    text.isNotEmpty() -> text
                    desc.isNotEmpty() -> desc
                    hint.isNotEmpty() -> hint
                    else -> ""
                }

                // For clickable cards/buttons whose text is inside child views (e.g. shopping product cards or "+" FABs)
                if (label.isEmpty() && isClickable) {
                    label = collectDescendantText(node, maxChars = 72)
                }
                if (label.isEmpty() && (isEditable || isClickable)) {
                    label = when {
                        viewId.contains("add", ignoreCase = true) || viewId.contains("fab", ignoreCase = true) || viewId.contains("create", ignoreCase = true) || viewId.contains("new", ignoreCase = true) -> "New / +"
                        viewId.contains("search", ignoreCase = true) || viewId.contains("url", ignoreCase = true) -> "Search / URL"
                        viewId.contains("title", ignoreCase = true) -> "Title field"
                        viewId.contains("note", ignoreCase = true) || viewId.contains("body", ignoreCase = true) || viewId.contains("content", ignoreCase = true) || viewId.contains("editor", ignoreCase = true) -> "Note editor"
                        viewId.isNotEmpty() -> viewId.replace('_', ' ')
                        isEditable -> "(text input)"
                        else -> ""
                    }
                }

                val isMeaningfulText = label.length >= 2 && (
                    label.contains("$") || label.contains("€") || label.contains("£") || label.contains("₦") ||
                        label.contains("GHS", ignoreCase = true) || label.length <= 56
                    )
                val include = isEditable || (isClickable && label.isNotEmpty()) ||
                    (isScrollable && rawCandidates.count { it.isScrollable } < 3) ||
                    (isMeaningfulText && rect.height() < (screenH * 0.45f))

                if (!include) return@traverseNodes

                // Skip huge full-screen layout wrappers unless editable
                if (!isEditable && !isScrollable &&
                    rect.width() > screenW * 0.96f && rect.height() > screenH * 0.72f
                ) {
                    return@traverseNodes
                }

                val (cxNorm, cyNorm) = SkydiveEngineHelper.pixelsToNormalized(
                    px = rect.exactCenterX(),
                    py = rect.exactCenterY(),
                    screenWidthPx = screenW,
                    screenHeightPx = screenH
                )
                val wNorm = ((rect.width().toFloat() / screenW) * 1000f).coerceIn(1f, 1000f)
                val hNorm = ((rect.height().toFloat() / screenH) * 1000f).coerceIn(1f, 1000f)

                val role = when {
                    isEditable -> "Input"
                    viewId.contains("fab", ignoreCase = true) || classShort.contains("FloatingActionButton", ignoreCase = true) -> "FAB"
                    classShort.contains("Button", ignoreCase = true) -> "Button"
                    classShort.contains("Switch", ignoreCase = true) || classShort.contains("CheckBox", ignoreCase = true) -> "Toggle"
                    classShort.contains("Tab", ignoreCase = true) -> "Tab"
                    classShort.contains("Image", ignoreCase = true) && isClickable -> "IconBtn"
                    isScrollable && !isClickable -> "List"
                    isClickable -> "Item"
                    else -> "Text"
                }

                val qx = (cxNorm / 22f).roundToInt()
                val qy = (cyNorm / 22f).roundToInt()
                val key = "$qx|$qy|${label.lowercase().take(28)}|$isEditable|$isClickable"
                if (!dedupeKeys.add(key)) return@traverseNodes

                rawCandidates += SkydiveUiElement(
                    id = 0,
                    label = label.ifEmpty { role }.take(72),
                    role = role,
                    viewId = viewId.takeIf { it.isNotEmpty() },
                    xNorm = cxNorm,
                    yNorm = cyNorm,
                    widthNorm = wNorm,
                    heightNorm = hNorm,
                    isClickable = isClickable,
                    isEditable = isEditable,
                    isScrollable = isScrollable,
                    isFocused = node.isFocused
                )
            }
        }

        // Prioritize interactive & editable controls first, then sort cleanly top-to-bottom, left-to-right
        val prioritized = rawCandidates
            .sortedWith(
                compareByDescending<SkydiveUiElement> { it.isEditable }
                    .thenByDescending { it.isClickable }
                    .thenBy { (it.yNorm / 40f).roundToInt() }
                    .thenBy { it.xNorm }
            )
            .take(maxElements)
            .sortedWith(compareBy<SkydiveUiElement> { (it.yNorm / 35f).roundToInt() }.thenBy { it.xNorm })
            .mapIndexed { idx, el -> el.copy(id = idx + 1) }

        lastIndexedElements = prioritized
        return prioritized
    }

    private fun collectDescendantText(root: AccessibilityNodeInfo, maxChars: Int = 72): String {
        val parts = mutableListOf<String>()
        traverseNodes(root, depth = 0, maxDepth = 4) { child ->
            if (parts.sumOf { it.length } >= maxChars) return@traverseNodes
            val t = child.text?.toString()?.trim().orEmpty()
            val d = child.contentDescription?.toString()?.trim().orEmpty()
            val piece = t.ifEmpty { d }
            if (piece.isNotEmpty() && parts.none { it.equals(piece, ignoreCase = true) }) {
                parts += piece
            }
        }
        return parts.joinToString(" · ").take(maxChars)
    }

    fun inspectActiveScreenSummary(maxItems: Int = 36): String? {
        val elements = captureIndexedUiElements(maxElements = maxItems)
        val pkg = activePackageName()
        if (pkg == null && elements.isEmpty()) return null
        return SkydiveEngineHelper.formatIndexedUiMap(pkg, elements, maxElements = maxItems)
    }

    fun activePackageName(): String? {
        val active = rootInActiveWindow?.packageName?.toString()
        if (!active.isNullOrBlank() && active != packageName && active != "com.android.systemui") {
            return active
        }
        return collectInteractiveRoots().firstOrNull()?.packageName?.toString() ?: active
    }

    fun getLastIndexedElement(elementId: Int): SkydiveUiElement? {
        return lastIndexedElements.firstOrNull { it.id == elementId }
    }

    suspend fun captureSkydiveFrame(
        maxDimensionPx: Int = 768,
        jpegQuality: Int = 62,
        includeSummary: Boolean = false
    ): SkydiveFrameResult {
        val pkg = activePackageName()
        val elements = if (includeSummary) captureIndexedUiElements(maxElements = 68) else emptyList()
        val summary = if (includeSummary) SkydiveEngineHelper.formatIndexedUiMap(pkg, elements, maxElements = 68) else null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return SkydiveFrameResult(
                activePackage = pkg,
                screenSummary = summary,
                indexedElements = elements,
                screenshotError = "Live video stream requires Android 11+."
            )
        }
        val capture = captureScreenshotBytes(maxDimensionPx, jpegQuality)
        if (capture.jpegBytes == null) {
            return SkydiveFrameResult(
                activePackage = pkg,
                screenSummary = summary,
                indexedElements = elements,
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
            screenSummary = summary,
            indexedElements = elements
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
        return performLongScroll(direction = direction, distance = "medium", repeat = 1)
    }

    suspend fun performLongScroll(
        direction: ScrollDirection,
        distance: String? = "medium",
        repeat: Int = 1,
        onStrokeStart: (suspend (sxNorm: Float, syNorm: Float, exNorm: Float, eyNorm: Float) -> Unit)? = null
    ): Boolean {
        val count = repeat.coerceIn(1, 6)
        val stroke = SkydiveEngineHelper.computeScrollStrokeNorm(direction, distance)
        val sx = stroke[0]
        val sy = stroke[1]
        val ex = stroke[2]
        val ey = stroke[3]
        val durationMs = when (distance?.trim()?.lowercase()) {
            "short" -> 220L
            "long", "page", "full" -> 420L
            else -> 310L
        }

        beginProgrammaticAction()
        try {
            var anySuccess = false
            var lastSignature = captureQuickScreenSignature()

            for (idx in 0 until count) {
                onStrokeStart?.invoke(sx, sy, ex, ey)
                val gestureOk = dispatchSwipeNorm(sx, sy, ex, ey, durationMs = durationMs)
                if (gestureOk) anySuccess = true

                // If gesture didn't move a custom scrollable container, try accessibility scroll fallback
                if (!gestureOk) {
                    val scrollable = collectInteractiveRoots().firstNotNullOfOrNull { findFirstScrollableNode(it) }
                    if (scrollable != null) {
                        val action = when (direction) {
                            ScrollDirection.DOWN, ScrollDirection.RIGHT -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                            ScrollDirection.UP, ScrollDirection.LEFT -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        }
                        if (scrollable.performAction(action)) anySuccess = true
                    }
                }

                if (idx < count - 1) {
                    delay(210L)
                    val nextSignature = captureQuickScreenSignature()
                    if (nextSignature.isNotEmpty() && nextSignature == lastSignature) {
                        // Reached the end of the scrollable page; stop early cleanly
                        break
                    }
                    lastSignature = nextSignature
                }
            }
            return anySuccess
        } finally {
            endProgrammaticAction(1_250L)
        }
    }

    suspend fun scrollUntilTextVisible(
        targetText: String,
        direction: ScrollDirection = ScrollDirection.DOWN,
        maxScrolls: Int = 5,
        onStrokeStart: (suspend (sxNorm: Float, syNorm: Float, exNorm: Float, eyNorm: Float) -> Unit)? = null
    ): SkydiveUiElement? {
        val needle = targetText.trim().lowercase()
        if (needle.isEmpty()) return null

        beginProgrammaticAction()
        try {
            val initialMatch = captureIndexedUiElements(maxElements = 72).firstOrNull {
                SkydiveNodeMatcher.labelsCompatible(it.label, needle) &&
                    SkydiveNodeMatcher.normalizeForMatch(it.label).contains(needle)
            }
            if (initialMatch != null) return initialMatch

            var lastSignature = captureQuickScreenSignature()
            repeat(maxScrolls.coerceIn(1, 6)) {
                performLongScroll(
                    direction = direction,
                    distance = "long",
                    repeat = 1,
                    onStrokeStart = onStrokeStart
                )
                delay(180L)
                val match = captureIndexedUiElements(maxElements = 72).firstOrNull {
                    SkydiveNodeMatcher.normalizeForMatch(it.label).contains(needle)
                }
                if (match != null) return match

                val sig = captureQuickScreenSignature()
                if (sig.isNotEmpty() && sig == lastSignature) {
                    return null
                }
                lastSignature = sig
            }
            return null
        } finally {
            endProgrammaticAction(1_600L)
        }
    }

    private fun captureQuickScreenSignature(): String {
        val roots = collectInteractiveRoots()
        if (roots.isEmpty()) return ""
        val sb = StringBuilder()
        var count = 0
        for (root in roots) {
            traverseNodes(root, depth = 0, maxDepth = 12) { node ->
                if (count >= 18) return@traverseNodes
                val t = node.text?.toString()?.trim().orEmpty()
                if (t.isNotEmpty()) {
                    sb.append(t.take(24)).append('|')
                    count++
                }
            }
        }
        return sb.toString()
    }

    suspend fun performSwipeGesture(direction: ScrollDirection): Boolean {
        val stroke = SkydiveEngineHelper.computeScrollStrokeNorm(direction, "medium")
        return dispatchSwipeNorm(stroke[0], stroke[1], stroke[2], stroke[3], durationMs = 260L)
    }

    fun beginProgrammaticAction() {
        programmaticActionDepth.incrementAndGet()
        markProgrammaticActionWindow(2_400L)
    }

    fun endProgrammaticAction(cooldownMs: Long = 1_650L) {
        lastProgrammaticActionEndMs = System.currentTimeMillis()
        val remaining = programmaticActionDepth.decrementAndGet()
        if (remaining < 0) {
            programmaticActionDepth.set(0)
        }
        markProgrammaticActionWindow(cooldownMs)
    }

    fun markProgrammaticActionWindow(durationMs: Long = 1_550L) {
        val until = System.currentTimeMillis() + durationMs.coerceIn(300L, 4_500L)
        if (until > programmaticActionSuppressUntilMs) {
            programmaticActionSuppressUntilMs = until
        }
    }

    suspend fun waitForAppLaunchReady(
        expectedPackage: String?,
        previousPackage: String?,
        timeoutMs: Long = 2_000L
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs.coerceIn(450L, 4_000L)
        while (System.currentTimeMillis() < deadline) {
            val curPkg = activePackageName()
            val switched = when {
                !expectedPackage.isNullOrBlank() && curPkg.equals(expectedPackage, ignoreCase = true) -> true
                !curPkg.isNullOrBlank() && curPkg != previousPackage && curPkg != packageName && !curPkg.contains("launcher", ignoreCase = true) -> true
                else -> false
            }
            if (switched) {
                val elems = captureIndexedUiElements(maxElements = 24)
                if (elems.size >= 2) {
                    delay(110L)
                    return
                }
            }
            delay(60L)
        }
    }

    fun resolveTargetNorm(
        elementId: Int?,
        xNorm: Float?,
        yNorm: Float?,
        targetText: String?,
        targetViewId: String?
    ): Pair<Float, Float>? {
        val indexed = elementId?.let { getLastIndexedElement(it) }
        val explicitText = targetText?.takeIf { it.isNotBlank() }
        val queryText = explicitText ?: indexed?.label
        val queryViewId = targetViewId?.takeIf { it.isNotBlank() } ?: indexed?.viewId
        val (screenW, screenH) = getRealScreenSize()

        if (!queryText.isNullOrBlank() || !queryViewId.isNullOrBlank()) {
            val matchedNode = findBestMatchingNodeAcrossWindows(
                targetText = queryText,
                targetDescription = queryText,
                targetViewId = queryViewId,
                requireEditable = false
            )
            if (matchedNode != null) {
                val rect = Rect()
                matchedNode.getBoundsInScreen(rect)
                if (!rect.isEmpty && rect.width() > 4 && rect.height() > 4) {
                    return SkydiveEngineHelper.pixelsToNormalized(
                        px = rect.exactCenterX(),
                        py = rect.exactCenterY(),
                        screenWidthPx = screenW,
                        screenHeightPx = screenH
                    )
                }
            }
            // If an explicit targetText failed to match live, do NOT return stale coords
            if (explicitText != null) {
                return null
            }
        }

        if (indexed != null && SkydiveNodeMatcher.labelsCompatible(indexed.label, explicitText)) {
            return indexed.xNorm to indexed.yNorm
        }

        if (xNorm != null && yNorm != null) {
            return xNorm to yNorm
        }
        return null
    }

    /**
     * Single-pass high-precision click resolver:
     * 1) Runs `SkydiveNodeMatcher` ONCE across all interactive windows using real display pixels.
     * 2) Fires `onTargetResolved` so the cursor glides smoothly right as the tap executes
     *    (avoiding duplicate accessibility tree traversals and dead pre-click sleep).
     * 3) Refuses to blindly tap stale or unrelated neighbor coordinates when an explicit
     *    `targetText` is not visibly present on the live screen.
     */
    suspend fun clickSmartElement(
        elementId: Int?,
        xNorm: Float?,
        yNorm: Float?,
        targetText: String?,
        targetViewId: String?,
        onTargetResolved: (suspend (Float, Float) -> Unit)? = null
    ): SmartActionResult {
        beginProgrammaticAction()
        try {
            val indexed = elementId?.let { getLastIndexedElement(it) }
            val explicitText = targetText?.takeIf { it.isNotBlank() }
            val explicitViewId = targetViewId?.takeIf { it.isNotBlank() }
            val indexedMatchesExplicit = indexed != null &&
                SkydiveNodeMatcher.labelsCompatible(indexed.label, explicitText)

            val queryText = explicitText ?: indexed?.label
            val queryViewId = explicitViewId ?: if (indexedMatchesExplicit) indexed?.viewId else null
            val (screenW, screenH) = getRealScreenSize()

            // 1. Live exact/scored semantic match across ALL interactive windows
            val matchedNode = if (!queryText.isNullOrBlank() || !queryViewId.isNullOrBlank()) {
                findBestMatchingNodeAcrossWindows(
                    targetText = queryText,
                    targetDescription = queryText,
                    targetViewId = queryViewId,
                    requireEditable = false
                )
            } else {
                null
            }

            if (matchedNode != null) {
                // Keep exact matched node bounds (or compact clickable ancestor if node itself is tiny/non-clickable)
                val rect = Rect()
                matchedNode.getBoundsInScreen(rect)
                val clickTarget = if (matchedNode.isClickable) {
                    matchedNode
                } else {
                    findClickableAncestor(matchedNode) ?: matchedNode
                }
                val clickRect = Rect()
                clickTarget.getBoundsInScreen(clickRect)
                val tapRect = if (!rect.isEmpty && rect.width() >= 20 && rect.height() >= 20) rect else clickRect

                val nodeNorm = if (!tapRect.isEmpty && tapRect.width() > 4 && tapRect.height() > 4) {
                    SkydiveEngineHelper.pixelsToNormalized(
                        tapRect.exactCenterX(),
                        tapRect.exactCenterY(),
                        screenW,
                        screenH
                    )
                } else {
                    null
                }

                if (nodeNorm != null) {
                    onTargetResolved?.invoke(nodeNorm.first, nodeNorm.second)
                    val tapped = dispatchTapNorm(nodeNorm.first, nodeNorm.second)
                    if (tapped) {
                        return SmartActionResult(
                            success = true,
                            resolvedXNorm = nodeNorm.first,
                            resolvedYNorm = nodeNorm.second,
                            detail = "Clicked \"${queryText ?: "element"}\" @(${nodeNorm.first.roundToInt()},${nodeNorm.second.roundToInt()})"
                        )
                    }
                }

                if (clickTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return SmartActionResult(
                        success = true,
                        resolvedXNorm = nodeNorm?.first,
                        resolvedYNorm = nodeNorm?.second,
                        detail = "Clicked \"${queryText ?: "element"}\""
                    )
                }
            }

            // 2. Safety guard against mis-clicking wrong rows: if an explicit targetText was requested
            //    and NOT found live, do NOT blindly click stale coordinates — force an accurate re-scan/scroll!
            if (explicitText != null) {
                return SmartActionResult(
                    success = false,
                    detail = "\"$explicitText\" is not visible on the current screen. Use SCROLL_TO_TEXT or the app's search bar instead of tapping nearby coordinates."
                )
            }

            // 3. No explicit targetText -> allow indexed element or visual (x, y) coordinates directly
            val fallbackX = if (indexedMatchesExplicit || explicitText == null) indexed?.xNorm ?: xNorm else xNorm
            val fallbackY = if (indexedMatchesExplicit || explicitText == null) indexed?.yNorm ?: yNorm else yNorm
            if (fallbackX != null && fallbackY != null) {
                onTargetResolved?.invoke(fallbackX, fallbackY)
                val tapped = dispatchTapNorm(fallbackX, fallbackY)
                return SmartActionResult(
                    success = tapped,
                    resolvedXNorm = fallbackX,
                    resolvedYNorm = fallbackY,
                    detail = "Tapped (${fallbackX.roundToInt()}, ${fallbackY.roundToInt()})"
                )
            }

            return SmartActionResult(success = false, detail = "No matching target found")
        } finally {
            endProgrammaticAction(1_650L)
        }
    }

    suspend fun dispatchTapNorm(xNorm: Float, yNorm: Float): Boolean {
        val (screenW, screenH) = getRealScreenSize()
        val (px, py) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = xNorm,
            yNorm = yNorm,
            screenWidthPx = screenW,
            screenHeightPx = screenH
        )
        markProgrammaticActionWindow(1_600L)
        return dispatchTapGesture(px, py)
    }

    suspend fun dispatchDoubleTapNorm(xNorm: Float, yNorm: Float): Boolean {
        val (screenW, screenH) = getRealScreenSize()
        val (px, py) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = xNorm,
            yNorm = yNorm,
            screenWidthPx = screenW,
            screenHeightPx = screenH
        )
        markProgrammaticActionWindow(1_650L)
        val p1 = Path().apply { moveTo(px, py) }
        val p2 = Path().apply { moveTo(px, py) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0L, 38L))
            .addStroke(GestureDescription.StrokeDescription(p2, 95L, 38L))
            .build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun dispatchLongPressNorm(xNorm: Float, yNorm: Float): Boolean {
        val (screenW, screenH) = getRealScreenSize()
        val (px, py) = SkydiveEngineHelper.normalizedToPixels(
            xNorm = xNorm,
            yNorm = yNorm,
            screenWidthPx = screenW,
            screenHeightPx = screenH
        )
        markProgrammaticActionWindow(1_900L)
        val path = Path().apply { moveTo(px, py) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 580L))
            .build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun dispatchSwipeNorm(
        x1Norm: Float,
        y1Norm: Float,
        x2Norm: Float,
        y2Norm: Float,
        durationMs: Long = 260L
    ): Boolean {
        val (screenW, screenH) = getRealScreenSize()
        val (sx, sy) = SkydiveEngineHelper.normalizedToPixels(
            x1Norm,
            y1Norm,
            screenW,
            screenH
        )
        val (ex, ey) = SkydiveEngineHelper.normalizedToPixels(
            x2Norm,
            y2Norm,
            screenW,
            screenH
        )
        markProgrammaticActionWindow(1_650L)
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(130L, 900L)))
            .build()
        return dispatchGestureAwait(gesture)
    }

    /**
     * 4-tier universal text input engine that works across standard Android EditTexts,
     * Samsung Notes, Google Keep, Notion, Chrome WebViews, and custom rich-text canvases:
     * 1) Focus/tap target field & wait dynamically for FOCUS_INPUT across all active windows
     * 2) Support append vs replace cleanly without clobbering existing note content
     * 3) Perform ACTION_SET_TEXT when supported
     * 4) Universal Clipboard ACTION_PASTE fallback (saving & restoring user's prior clip)
     */
    suspend fun inputTextSmart(
        elementId: Int?,
        xNorm: Float?,
        yNorm: Float?,
        text: String,
        targetText: String?,
        targetViewId: String?,
        submit: Boolean,
        append: Boolean = false,
        replace: Boolean = false
    ): SmartActionResult {
        beginProgrammaticAction()
        try {
            val indexed = elementId?.let { getLastIndexedElement(it) }
            val tapTarget = resolveTargetNorm(
                elementId = elementId,
                xNorm = xNorm,
                yNorm = yNorm,
                targetText = targetText,
                targetViewId = targetViewId
            )

            // 1. Tap/focus the field first if coordinates or target were provided (or if no input is currently focused)
            val alreadyFocused = findFocusedInputAcrossWindows()
            if (tapTarget != null && (alreadyFocused == null || xNorm != null || elementId != null || !targetText.isNullOrBlank())) {
                dispatchTapNorm(tapTarget.first, tapTarget.second)
                // Poll up to 480ms at 50ms cadence for crisp keyboard/editor focus inflation
                val deadline = System.currentTimeMillis() + 480L
                while (System.currentTimeMillis() < deadline) {
                    if (findFocusedInputAcrossWindows() != null) break
                    delay(50L)
                }
            }

            // 2. Locate best input node across ALL active windows
            val targetNode = findFocusedInputAcrossWindows()
                ?: findBestMatchingNodeAcrossWindows(
                    targetText = targetText ?: indexed?.label,
                    targetDescription = targetText ?: indexed?.label,
                    targetViewId = targetViewId ?: indexed?.viewId,
                    requireEditable = true
                )
                ?: findFirstEditableNodeAcrossWindows()
                ?: if (!targetText.isNullOrBlank() || !targetViewId.isNullOrBlank()) {
                    findBestMatchingNodeAcrossWindows(
                        targetText = targetText,
                        targetDescription = targetText,
                        targetViewId = targetViewId,
                        requireEditable = false
                    )
                } else {
                    null
                }

            var typedOk = false
            if (targetNode != null) {
                targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                if (!targetNode.isFocused) {
                    targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    delay(120L)
                }

                val existingText = targetNode.text?.toString().orEmpty()
                val hintText = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    targetNode.hintText?.toString().orEmpty()
                } else {
                    ""
                }
                val isHintDisplayed = existingText.isNotEmpty() && existingText == hintText
                val realExisting = if (isHintDisplayed) "" else existingText

                val finalText = if (append && !replace && realExisting.isNotBlank()) {
                    if (realExisting.endsWith("\n") || realExisting.endsWith(" ")) {
                        "$realExisting$text"
                    } else {
                        "$realExisting\n$text"
                    }
                } else {
                    text
                }

                // Tier 3: Try ACTION_SET_TEXT first for standard EditTexts
                val supportsSetText = targetNode.isEditable ||
                    targetNode.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
                if (supportsSetText) {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
                    }
                    typedOk = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    if (typedOk) {
                        delay(100L)
                        runCatching { targetNode.refresh() }
                        val after = targetNode.text?.toString().orEmpty()
                        // Some rich editors (Samsung Notes / Notion / WebView) return true to SET_TEXT without mutating text!
                        if (after.isEmpty() && finalText.isNotEmpty() && !targetNode.isPassword) {
                            typedOk = false
                        }
                    }
                }

                // Tier 4: Universal Clipboard ACTION_PASTE fallback (handles Samsung Notes, Google Keep, WebViews, Notion)
                if (!typedOk) {
                    typedOk = pasteTextIntoNode(
                        node = targetNode,
                        textToPaste = if (append && !replace && realExisting.isNotBlank()) "\n$text" else text,
                        selectAllFirst = replace && realExisting.isNotEmpty()
                    )
                }
            }

            // Last-resort clipboard paste onto whatever window currently holds input focus
            if (!typedOk) {
                val fallbackFocus = findFocusedInputAcrossWindows() ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (fallbackFocus != null) {
                    typedOk = pasteTextIntoNode(
                        node = fallbackFocus,
                        textToPaste = text,
                        selectAllFirst = replace
                    )
                }
            }

            if (typedOk && submit) {
                delay(200L)
                submitCurrentInput()
            }

            return SmartActionResult(
                success = typedOk,
                resolvedXNorm = tapTarget?.first,
                resolvedYNorm = tapTarget?.second,
                detail = if (typedOk) "Typed \"$text\"" else "Could not find an active text editor for \"$text\""
            )
        } finally {
            endProgrammaticAction(1_350L)
        }
    }

    private suspend fun pasteTextIntoNode(
        node: AccessibilityNodeInfo,
        textToPaste: String,
        selectAllFirst: Boolean
    ): Boolean {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
        var previousClip: ClipData? = null
        val clipPrepared = withContext(Dispatchers.Main.immediate) {
            runCatching {
                previousClip = clipboard.primaryClip
                clipboard.setPrimaryClip(ClipData.newPlainText("nova_input", textToPaste))
                true
            }.getOrDefault(false)
        }
        if (!clipPrepared) return false

        delay(80L)
        if (selectAllFirst) {
            val len = node.text?.length ?: 0
            if (len > 0) {
                val selArgs = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
                delay(60L)
            }
        }

        val pasted = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        delay(220L)

        // Restore previous clipboard politely so we don't overwrite the user's copied text
        previousClip?.let { prev ->
            withContext(Dispatchers.Main.immediate) {
                runCatching { clipboard.setPrimaryClip(prev) }
            }
        }
        return pasted
    }

    suspend fun inputTextAtNorm(
        xNorm: Float?,
        yNorm: Float?,
        text: String,
        targetText: String?,
        targetViewId: String?,
        submit: Boolean
    ): Boolean {
        return inputTextSmart(
            elementId = null,
            xNorm = xNorm,
            yNorm = yNorm,
            text = text,
            targetText = targetText,
            targetViewId = targetViewId,
            submit = submit
        ).success
    }

    private fun findFocusedInputAcrossWindows(): AccessibilityNodeInfo? {
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
            if (focused.isVisibleToUser) return focused
        }
        for (root in collectInteractiveRoots()) {
            root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
                if (focused.isVisibleToUser) return focused
            }
        }
        return null
    }

    private fun findFirstEditableNodeAcrossWindows(): AccessibilityNodeInfo? {
        for (root in collectInteractiveRoots()) {
            findFirstEditableNode(root)?.let { return it }
        }
        return null
    }

    private fun findBestMatchingNodeAcrossWindows(
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        targetClassName: String? = null,
        requireEditable: Boolean
    ): AccessibilityNodeInfo? {
        val (screenW, screenH) = getRealScreenSize()
        val roots = collectInteractiveRoots()
        var bestNode: AccessibilityNodeInfo? = null
        var bestScore = -1
        var bestArea = Long.MAX_VALUE
        val minScore = if (requireEditable) 1 else SkydiveNodeMatcher.MIN_TRUSTED_SCORE

        roots.forEachIndexed { idx, root ->
            val windowPriority = (roots.size - idx).coerceIn(1, 10)
            val result = findBestMatchingNodeScored(
                root = root,
                targetText = targetText,
                targetDescription = targetDescription,
                targetViewId = targetViewId,
                targetClassName = targetClassName,
                requireEditable = requireEditable,
                screenW = screenW,
                screenH = screenH,
                windowPriority = windowPriority,
                minScore = minScore
            ) ?: return@forEachIndexed
            val (score, area, node) = result
            if (score > bestScore || (score == bestScore && area < bestArea)) {
                bestScore = score
                bestArea = area
                bestNode = node
            }
        }
        return bestNode
    }

    private suspend fun dispatchTapGesture(x: Float, y: Float): Boolean {
        markProgrammaticActionWindow(1_600L)
        val path = Path().apply {
            moveTo(x, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 38L))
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
        return withTimeoutOrNull(2200L) { deferred.await() } ?: false
    }

    private fun findBestMatchingNode(
        root: AccessibilityNodeInfo,
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        targetClassName: String? = null,
        requireEditable: Boolean
    ): AccessibilityNodeInfo? {
        val (screenW, screenH) = getRealScreenSize()
        return findBestMatchingNodeScored(
            root = root,
            targetText = targetText,
            targetDescription = targetDescription,
            targetViewId = targetViewId,
            targetClassName = targetClassName,
            requireEditable = requireEditable,
            screenW = screenW,
            screenH = screenH,
            windowPriority = 5,
            minScore = if (requireEditable) 1 else SkydiveNodeMatcher.MIN_TRUSTED_SCORE
        )?.third
    }

    private fun findBestMatchingNodeScored(
        root: AccessibilityNodeInfo,
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        targetClassName: String?,
        requireEditable: Boolean,
        screenW: Int,
        screenH: Int,
        windowPriority: Int,
        minScore: Int
    ): Triple<Int, Long, AccessibilityNodeInfo>? {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        val candidates = mutableListOf<UiNodeCandidate>()
        val rect = Rect()

        traverseNodes(root, depth = 0, maxDepth = 20) { node ->
            if (!node.isVisibleToUser) return@traverseNodes
            if (requireEditable && !node.isEditable) return@traverseNodes
            node.getBoundsInScreen(rect)
            if (rect.isEmpty || rect.width() < 4 || rect.height() < 4) return@traverseNodes
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                node.hintText?.toString().orEmpty()
            } else {
                ""
            }
            nodes += node
            candidates += UiNodeCandidate(
                text = node.text?.toString().orEmpty(),
                contentDescription = node.contentDescription?.toString().orEmpty(),
                hintText = hint,
                viewId = node.viewIdResourceName.orEmpty(),
                className = node.className?.toString().orEmpty(),
                leftPx = rect.left,
                topPx = rect.top,
                rightPx = rect.right,
                bottomPx = rect.bottom,
                isVisible = node.isVisibleToUser,
                isEditable = node.isEditable,
                isClickable = node.isClickable || node.isCheckable,
                isFocused = node.isFocused,
                windowPriority = windowPriority
            )
        }

        val bestIdx = SkydiveNodeMatcher.pickBestCandidateIndex(
            candidates = candidates,
            targetText = targetText,
            targetDescription = targetDescription,
            targetViewId = targetViewId,
            targetClassName = targetClassName,
            requireEditable = requireEditable,
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            minScore = minScore
        ) ?: return null

        val bestCand = candidates[bestIdx]
        val score = SkydiveNodeMatcher.scoreCandidate(
            candidate = bestCand,
            targetText = targetText,
            targetDescription = targetDescription,
            targetViewId = targetViewId,
            targetClassName = targetClassName,
            requireEditable = requireEditable,
            screenWidthPx = screenW,
            screenHeightPx = screenH
        )
        return Triple(score, bestCand.areaPx, nodes[bestIdx])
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
        val (screenW, screenH) = getRealScreenSize()
        val rect = Rect()
        var current: AccessibilityNodeInfo? = node
        repeat(5) {
            val candidate = current ?: return null
            if (candidate.isClickable) {
                candidate.getBoundsInScreen(rect)
                if (SkydiveNodeMatcher.isSafeClickableContainer(rect.width(), rect.height(), screenW, screenH)) {
                    return candidate
                }
                return null
            }
            current = candidate.parent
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
        var onServiceConnectedCallback: (() -> Unit)? = null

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

        @Volatile
        private var lastProgrammaticActionEndMs: Long = 0L

        private val programmaticActionDepth = AtomicInteger(0)

        @Volatile
        private var lastIndexedElements: List<SkydiveUiElement> = emptyList()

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
