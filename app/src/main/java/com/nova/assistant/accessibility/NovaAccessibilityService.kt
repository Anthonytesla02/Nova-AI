package com.nova.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.nova.assistant.domain.ScrollDirection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

class NovaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        demonstrationRecorder?.onAccessibilityEvent(ev) {
            inspectActiveScreenSummary(maxItems = 12)
        }
    }

    override fun onInterrupt() {
        // No persistent interruption state needed.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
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

    private suspend fun dispatchTapGesture(x: Float, y: Float): Boolean {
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
        @Volatile
        var instance: NovaAccessibilityService? = null

        @Volatile
        var demonstrationRecorder: DemonstrationRecorder? = null
    }
}
