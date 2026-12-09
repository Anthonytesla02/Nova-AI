package com.nova.assistant.accessibility

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.DemonstratedInteraction
import com.nova.assistant.domain.DemonstrationRecordingState
import com.nova.assistant.domain.ScrollDirection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class DemonstrationRecorder(private val context: Context) {

    private val _recordingState = MutableStateFlow(DemonstrationRecordingState.IDLE)
    val recordingState: StateFlow<DemonstrationRecordingState> = _recordingState.asStateFlow()

    private val _capturedSteps = MutableStateFlow<List<DemonstratedInteraction>>(emptyList())
    val capturedSteps: StateFlow<List<DemonstratedInteraction>> = _capturedSteps.asStateFlow()

    private var lastObservedPackage: String? = null
    private var lastEventFingerprint: String = ""
    private var lastEventTimestamp: Long = 0L
    private var lastScrollKey: String = ""
    private var lastScrollFromIndex: Int = -1
    private var lastScrollOffsetY: Int = -1
    private var lastScrollOffsetX: Int = -1

    private val ignoredPackages = setOf(
        context.packageName,
        "com.android.systemui",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.touchtype.swiftkey"
    )

    fun startRecording() {
        _capturedSteps.value = emptyList()
        lastObservedPackage = null
        lastEventFingerprint = ""
        lastEventTimestamp = 0L
        lastScrollKey = ""
        lastScrollFromIndex = -1
        lastScrollOffsetY = -1
        lastScrollOffsetX = -1
        _recordingState.value = DemonstrationRecordingState.RECORDING
    }

    fun pauseRecording() {
        if (_recordingState.value == DemonstrationRecordingState.RECORDING) {
            _recordingState.value = DemonstrationRecordingState.PAUSED
        }
    }

    fun resumeRecording() {
        if (_recordingState.value == DemonstrationRecordingState.PAUSED) {
            _recordingState.value = DemonstrationRecordingState.RECORDING
        }
    }

    fun stopAndReview() {
        if (_recordingState.value == DemonstrationRecordingState.RECORDING ||
            _recordingState.value == DemonstrationRecordingState.PAUSED
        ) {
            _recordingState.value = DemonstrationRecordingState.REVIEWING
        }
    }

    fun cancelRecording() {
        _capturedSteps.value = emptyList()
        _recordingState.value = DemonstrationRecordingState.IDLE
    }

    fun removeCapturedStep(stepId: String) {
        _capturedSteps.value = _capturedSteps.value.filterNot { it.id == stepId }
    }

    fun updateCapturedStep(updated: DemonstratedInteraction) {
        _capturedSteps.value = _capturedSteps.value.map {
            if (it.id == updated.id) updated else it
        }
    }

    fun onAccessibilityEvent(
        event: AccessibilityEvent,
        screenSummaryProvider: () -> String?
    ) {
        if (_recordingState.value != DemonstrationRecordingState.RECORDING) return

        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg in ignoredPackages || pkg.contains("inputmethod")) return

        val now = System.currentTimeMillis()
        val appName = resolveAppLabel(pkg)
        val source = event.source

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (pkg != lastObservedPackage && isLaunchableApp(pkg)) {
                    lastObservedPackage = pkg
                    val step = DemonstratedInteraction(
                        id = UUID.randomUUID().toString(),
                        timestamp = now,
                        action = AutomationActionType.OPEN_APP,
                        packageName = pkg,
                        appName = appName,
                        screenStateSummary = screenSummaryProvider()
                    )
                    appendStep(step)
                }
            }

            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val text = extractNodeText(source, event)
                val desc = source?.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                val viewId = source?.viewIdResourceName?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }
                val className = source?.className?.toString()?.substringAfterLast('.')
                val bounds = extractBounds(source)

                if (text == null && desc == null && viewId == null) return

                val fingerprint = "CLICK|$pkg|$viewId|$text|$desc"
                if (fingerprint == lastEventFingerprint && now - lastEventTimestamp < 450L) return
                lastEventFingerprint = fingerprint
                lastEventTimestamp = now

                // Avoid recording a redundant click immediately on an EditText just before typing
                if (source?.isEditable == true) return

                val step = DemonstratedInteraction(
                    id = UUID.randomUUID().toString(),
                    timestamp = now,
                    action = AutomationActionType.FIND_AND_CLICK,
                    packageName = pkg,
                    appName = appName,
                    viewId = viewId,
                    elementText = text,
                    elementDescription = desc,
                    className = className,
                    boundsHint = bounds,
                    screenStateSummary = screenSummaryProvider()
                )
                appendStep(step)
            }

            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                val typed = event.text?.joinToString("")?.trim().orEmpty()
                if (typed.isEmpty()) return

                val viewId = source?.viewIdResourceName?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }
                val desc = source?.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    source?.hintText?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                val className = source?.className?.toString()?.substringAfterLast('.')
                val bounds = extractBounds(source)

                val currentList = _capturedSteps.value.toMutableList()
                val last = currentList.lastOrNull()

                // Coalesce consecutive keystrokes inside the same input field
                if (last != null &&
                    last.action == AutomationActionType.FIND_AND_INPUT &&
                    last.packageName == pkg &&
                    last.viewId == viewId &&
                    now - last.timestamp < 4000L
                ) {
                    currentList[currentList.lastIndex] = last.copy(
                        timestamp = now,
                        inputValue = typed
                    )
                    _capturedSteps.value = currentList
                    return
                }

                val paramIndex = currentList.count { it.action == AutomationActionType.FIND_AND_INPUT } + 1
                val suggestedKey = buildParamKey(viewId ?: hint ?: desc, paramIndex)

                val step = DemonstratedInteraction(
                    id = UUID.randomUUID().toString(),
                    timestamp = now,
                    action = AutomationActionType.FIND_AND_INPUT,
                    packageName = pkg,
                    appName = appName,
                    viewId = viewId,
                    elementText = hint,
                    elementDescription = desc ?: hint,
                    className = className,
                    boundsHint = bounds,
                    inputValue = typed,
                    screenStateSummary = screenSummaryProvider(),
                    isParameterCandidate = true,
                    suggestedParamKey = suggestedKey
                )
                appendStep(step)
            }

            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val direction = resolveScrollDirection(pkg, event) ?: return
                val currentList = _capturedSteps.value
                val last = currentList.lastOrNull()
                if (last != null &&
                    last.action == AutomationActionType.SCROLL &&
                    last.packageName == pkg &&
                    last.direction == direction &&
                    now - last.timestamp < 1400L
                ) {
                    return
                }

                val step = DemonstratedInteraction(
                    id = UUID.randomUUID().toString(),
                    timestamp = now,
                    action = AutomationActionType.SCROLL,
                    packageName = pkg,
                    appName = appName,
                    direction = direction,
                    screenStateSummary = screenSummaryProvider()
                )
                appendStep(step)
            }
        }
    }

    private fun resolveScrollDirection(pkg: String, event: AccessibilityEvent): ScrollDirection? {
        val deltaX = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaX else 0
        val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) event.scrollDeltaY else 0

        if (kotlin.math.abs(deltaX) > kotlin.math.abs(deltaY) && kotlin.math.abs(deltaX) > 2) {
            return if (deltaX < 0) ScrollDirection.LEFT else ScrollDirection.RIGHT
        }
        if (kotlin.math.abs(deltaY) > 2) {
            return if (deltaY < 0) ScrollDirection.UP else ScrollDirection.DOWN
        }

        val scrollKey = "$pkg|${event.className}"
        val sameSource = scrollKey == lastScrollKey
        val fromIdx = event.fromIndex
        val sy = event.scrollY
        val sx = event.scrollX

        var detected: ScrollDirection? = null
        if (sameSource) {
            when {
                sy >= 0 && lastScrollOffsetY >= 0 && sy != lastScrollOffsetY ->
                    detected = if (sy < lastScrollOffsetY) ScrollDirection.UP else ScrollDirection.DOWN
                sx >= 0 && lastScrollOffsetX >= 0 && sx != lastScrollOffsetX ->
                    detected = if (sx < lastScrollOffsetX) ScrollDirection.LEFT else ScrollDirection.RIGHT
                fromIdx >= 0 && lastScrollFromIndex >= 0 && fromIdx != lastScrollFromIndex ->
                    detected = if (fromIdx < lastScrollFromIndex) ScrollDirection.UP else ScrollDirection.DOWN
            }
        }

        lastScrollKey = scrollKey
        lastScrollFromIndex = fromIdx
        lastScrollOffsetY = sy
        lastScrollOffsetX = sx
        return detected
    }

    private fun appendStep(step: DemonstratedInteraction) {
        _capturedSteps.value = _capturedSteps.value + step
    }

    private fun extractNodeText(source: AccessibilityNodeInfo?, event: AccessibilityEvent): String? {
        val nodeText = source?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        if (nodeText != null) return nodeText
        return event.text?.firstOrNull()?.toString()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun extractBounds(source: AccessibilityNodeInfo?): String? {
        source ?: return null
        val rect = Rect()
        source.getBoundsInScreen(rect)
        return if (rect.isEmpty) null else "${rect.centerX()},${rect.centerY()}"
    }

    private fun resolveAppLabel(packageName: String): String {
        val pm = context.packageManager
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(packageName, 0)
            }
            pm.getApplicationLabel(info).toString()
        }.getOrElse { packageName.substringAfterLast('.') }
    }

    private fun isLaunchableApp(packageName: String): Boolean {
        return context.packageManager.getLaunchIntentForPackage(packageName) != null
    }

    private fun buildParamKey(seed: String?, index: Int): String {
        val clean = seed.orEmpty()
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return if (clean.length in 2..24) clean else "input_$index"
    }
}
