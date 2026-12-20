package com.nova.assistant.domain

import kotlin.math.roundToInt

/**
 * Pure Kotlin representation of a candidate accessibility node's metadata and real-screen bounds,
 * decoupled from Android framework classes so target scoring and mis-click prevention are
 * strictly unit-testable on the JVM.
 */
data class UiNodeCandidate(
    val text: String = "",
    val contentDescription: String = "",
    val hintText: String = "",
    val viewId: String = "",
    val className: String = "",
    val leftPx: Int = 0,
    val topPx: Int = 0,
    val rightPx: Int = 0,
    val bottomPx: Int = 0,
    val isVisible: Boolean = true,
    val isEditable: Boolean = false,
    val isClickable: Boolean = false,
    val isFocused: Boolean = false,
    val windowPriority: Int = 0
) {
    val widthPx: Int get() = (rightPx - leftPx).coerceAtLeast(0)
    val heightPx: Int get() = (bottomPx - topPx).coerceAtLeast(0)
    val areaPx: Long get() = widthPx.toLong() * heightPx.toLong()
}

/**
 * High-precision target matching helpers designed to eliminate mis-clicks on dense lists
 * (such as messaging apps, app drawers, and shopping grids) where loose substring matching
 * or oversized container bounds previously caused Nova to tap neighboring items.
 */
object SkydiveNodeMatcher {

    /**
     * Minimum score required to trust a semantic match for an explicit query.
     * Prevents weak accidental hits (e.g. a single common word inside a huge paragraph)
     * from stealing focus away from the actual target.
     */
    const val MIN_TRUSTED_SCORE = 65

    /**
     * Scores a candidate node against the requested target attributes.
     * Higher scores are strictly better. Returns 0 when the node does not match.
     *
     * Priority hierarchy:
     * 1. Exact resource viewId match / suffix match
     * 2. Exact normalized text or contentDescription match (e.g. "nadutey" == "nadutey")
     * 3. Exact label prefix or whole-word match (e.g. "nadutey online" / "nadutey (2)")
     * 4. Substring match penalized by how much extra unrelated text surrounds the query
     * 5. Bonus for visibility, compactness (smaller leaf/row over full-screen wrapper), and
     *    active/focused window priority.
     */
    fun scoreCandidate(
        candidate: UiNodeCandidate,
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        targetClassName: String? = null,
        requireEditable: Boolean = false,
        screenWidthPx: Int = 1080,
        screenHeightPx: Int = 2400
    ): Int {
        if (!candidate.isVisible) return 0
        if (requireEditable && !candidate.isEditable) return 0
        if (candidate.widthPx < 4 || candidate.heightPx < 4) return 0

        val safeW = screenWidthPx.coerceAtLeast(1).toFloat()
        val safeH = screenHeightPx.coerceAtLeast(1).toFloat()
        val widthRatio = candidate.widthPx / safeW
        val heightRatio = candidate.heightPx / safeH

        // Reject giant near-full-screen layout wrappers unless explicitly targeting an editable editor
        if (!candidate.isEditable && !requireEditable && widthRatio > 0.96f && heightRatio > 0.65f) {
            return 0
        }

        val viewIdQuery = normalizeForMatch(targetViewId)
        val textQuery = normalizeForMatch(targetText)
        val descQuery = normalizeForMatch(targetDescription)
        val classQuery = targetClassName?.trim()?.lowercase().orEmpty()

        val nodeId = candidate.viewId.substringAfterLast('/').trim().lowercase()
        val fullNodeId = candidate.viewId.trim().lowercase()
        val nodeText = normalizeForMatch(candidate.text)
        val nodeDesc = normalizeForMatch(candidate.contentDescription)
        val nodeHint = normalizeForMatch(candidate.hintText)
        val nodeClass = candidate.className.substringAfterLast('.').lowercase()

        var score = 0

        if (viewIdQuery.isNotEmpty()) {
            when {
                nodeId == viewIdQuery || fullNodeId == viewIdQuery -> score += 180
                nodeId.contains(viewIdQuery) || fullNodeId.contains(viewIdQuery) -> score += 110
            }
        }

        if (textQuery.isNotEmpty()) {
            score += scoreTextField(nodeText, textQuery, exactWeight = 160, prefixWeight = 118, wordWeight = 105, containsWeight = 70)
            val hintScore = scoreTextField(nodeHint, textQuery, exactWeight = 90, prefixWeight = 72, wordWeight = 62, containsWeight = 42)
            if (hintScore > 0 && score < hintScore) {
                score = hintScore
            }
        }

        if (descQuery.isNotEmpty()) {
            val descScore = scoreTextField(nodeDesc, descQuery, exactWeight = 148, prefixWeight = 108, wordWeight = 96, containsWeight = 62)
            if (descScore > 0) {
                // Combine modest confirmation bonus when both text and contentDescription match
                score = if (score > 0 && textQuery == descQuery) {
                    maxOf(score, descScore) + 12
                } else {
                    maxOf(score, descScore)
                }
            }
        }

        if (classQuery.isNotEmpty() && score > 0 && nodeClass == classQuery) {
            score += 18
        }

        val hasAnyQuery = viewIdQuery.isNotEmpty() || textQuery.isNotEmpty() || descQuery.isNotEmpty()
        if (!hasAnyQuery) {
            if (!requireEditable) return 0
            score += 20
            if (candidate.isFocused) score += 25
            if (nodeId.contains("url_bar") || nodeId.contains("search")) score += 40
            return score
        }

        if (score <= 0) return 0

        // Prefer compact controls/rows over large multi-row containers when text matches are tied
        val areaRatio = (candidate.areaPx.toFloat() / (safeW * safeH)).coerceIn(0f, 1f)
        val compactnessBonus = ((1f - areaRatio) * 18f).roundToInt()
        score += compactnessBonus

        // Slight penalty for tall containers (> 28% screen height) that likely wrap multiple items
        if (!candidate.isEditable && heightRatio > 0.28f) {
            score -= ((heightRatio - 0.28f) * 65f).roundToInt()
        }

        if (candidate.isClickable) score += 8
        if (candidate.isFocused && candidate.isEditable) score += 12
        score += candidate.windowPriority.coerceIn(0, 10)

        return score.coerceAtLeast(0)
    }

    /**
     * Picks the single highest-scoring candidate index, breaking ties in favor of the
     * smallest bounding box area (exact item leaf/row rather than a surrounding container).
     */
    fun pickBestCandidateIndex(
        candidates: List<UiNodeCandidate>,
        targetText: String?,
        targetDescription: String?,
        targetViewId: String?,
        targetClassName: String? = null,
        requireEditable: Boolean = false,
        screenWidthPx: Int = 1080,
        screenHeightPx: Int = 2400,
        minScore: Int = if (requireEditable) 1 else MIN_TRUSTED_SCORE
    ): Int? {
        var bestIdx: Int? = null
        var bestScore = -1
        var bestArea = Long.MAX_VALUE

        for (i in candidates.indices) {
            val c = candidates[i]
            val s = scoreCandidate(
                candidate = c,
                targetText = targetText,
                targetDescription = targetDescription,
                targetViewId = targetViewId,
                targetClassName = targetClassName,
                requireEditable = requireEditable,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx
            )
            if (s < minScore) continue
            if (s > bestScore || (s == bestScore && c.areaPx < bestArea)) {
                bestScore = s
                bestArea = c.areaPx
                bestIdx = i
            }
        }
        return bestIdx
    }

    /**
     * Verifies whether a cached indexed UI element's label is still semantically consistent
     * with an explicit `targetText`. Prevents blindly tapping stale coordinates from a
     * previous screen frame if the list scrolled or switched apps.
     */
    fun labelsCompatible(cachedLabel: String?, targetText: String?): Boolean {
        val target = normalizeForMatch(targetText)
        if (target.isEmpty()) return true
        val cached = normalizeForMatch(cachedLabel)
        if (cached.isEmpty()) return false
        return cached == target || cached.contains(target) || target.contains(cached)
    }

    /**
     * Guards `findClickableAncestor` so it never climbs up to a full-screen list or root layout.
     */
    fun isSafeClickableContainer(
        widthPx: Int,
        heightPx: Int,
        screenWidthPx: Int,
        screenHeightPx: Int
    ): Boolean {
        if (widthPx <= 0 || heightPx <= 0) return false
        val safeW = screenWidthPx.coerceAtLeast(1).toFloat()
        val safeH = screenHeightPx.coerceAtLeast(1).toFloat()
        return (heightPx / safeH) <= 0.45f && !((widthPx / safeW) > 0.98f && (heightPx / safeH) > 0.35f)
    }

    fun normalizeForMatch(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim()
            .lowercase()
            .replace(Regex("\\s+"), " ")
    }

    private fun scoreTextField(
        fieldNorm: String,
        queryNorm: String,
        exactWeight: Int,
        prefixWeight: Int,
        wordWeight: Int,
        containsWeight: Int
    ): Int {
        if (fieldNorm.isEmpty() || queryNorm.isEmpty()) return 0
        if (fieldNorm == queryNorm) return exactWeight
        // Exact match ignoring trailing punctuation/badges (e.g. "nadutey," or "nadutey.")
        val strippedField = fieldNorm.trimEnd('.', ',', ':', ';', '!', '?')
        if (strippedField == queryNorm) return exactWeight - 2

        // Check length ratio so a huge message preview containing the query doesn't outscore the real title
        val ratio = (queryNorm.length.toFloat() / fieldNorm.length.toFloat()).coerceIn(0f, 1f)
        if (fieldNorm.startsWith(queryNorm)) {
            val nextBoundary = fieldNorm.length == queryNorm.length ||
                !fieldNorm[queryNorm.length].isLetterOrDigit()
            return if (nextBoundary) {
                (prefixWeight + (ratio * 24f).roundToInt())
            } else {
                (prefixWeight - 18 + (ratio * 18f).roundToInt())
            }
        }

        if (containsWholeWord(fieldNorm, queryNorm)) {
            return (wordWeight + (ratio * 20f).roundToInt())
        }

        if (fieldNorm.contains(queryNorm)) {
            return (containsWeight - ((1f - ratio) * 28f).roundToInt()).coerceAtLeast(25)
        }
        return 0
    }

    private fun containsWholeWord(haystack: String, needle: String): Boolean {
        var fromIdx = 0
        while (true) {
            val idx = haystack.indexOf(needle, startIndex = fromIdx)
            if (idx < 0) return false
            val beforeOk = idx == 0 || !haystack[idx - 1].isLetterOrDigit()
            val afterPos = idx + needle.length
            val afterOk = afterPos >= haystack.length || !haystack[afterPos].isLetterOrDigit()
            if (beforeOk && afterOk) return true
            fromIdx = idx + 1
        }
    }
}
