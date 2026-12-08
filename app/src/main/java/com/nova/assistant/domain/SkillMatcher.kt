package com.nova.assistant.domain

import com.nova.assistant.data.local.SkillEntity

data class MatchedSkillResult(
    val skill: SkillEntity,
    val score: Int,
    val extractedParameters: Map<String, String>
)

object SkillMatcher {

    private val stopWords = setOf(
        "nova", "please", "can", "you", "run", "my", "the", "a", "an",
        "execute", "start", "launch", "routine", "workflow", "skill", "task", "do"
    )

    private val runIntentSignals = listOf(
        "run ", "execute ", "start ", "trigger ", "do my ", "perform ",
        "routine", "workflow", "skill"
    )

    fun hasRunSkillIntent(query: String): Boolean {
        val lower = query.trim().lowercase()
        return runIntentSignals.any { lower.contains(it) }
    }

    fun findBestMatch(query: String, skills: List<SkillEntity>): MatchedSkillResult? {
        if (query.isBlank() || skills.isEmpty()) return null
        val normalizedQuery = normalize(query)
        val queryTokens = tokenize(normalizedQuery)

        var best: MatchedSkillResult? = null

        for (skill in skills) {
            var score = 0
            val skillNameNorm = normalize(skill.name)
            val skillTokens = tokenize(skillNameNorm)

            if (normalizedQuery == skillNameNorm) {
                score += 120
            } else if (skillNameNorm.isNotEmpty() && normalizedQuery.contains(skillNameNorm)) {
                score += 95
            }

            // Trigger phrases check
            val triggers = skill.triggerPhrasesCsv
                .split(',')
                .map { normalize(it) }
                .filter { it.isNotEmpty() }

            for (trigger in triggers) {
                if (normalizedQuery.contains(trigger)) {
                    score += 85
                    break
                }
                val triggerTokens = tokenize(trigger)
                val overlap = triggerTokens.intersect(queryTokens).size
                if (triggerTokens.isNotEmpty() && overlap >= 2) {
                    score += overlap * 20
                }
            }

            // Token overlap against skill name + description
            if (skillTokens.isNotEmpty()) {
                val nameOverlap = skillTokens.intersect(queryTokens).size
                val ratio = (nameOverlap.toFloat() / skillTokens.size.toFloat())
                score += (ratio * 70).toInt()
            }

            val descTokens = tokenize(normalize(skill.description))
            val descOverlap = descTokens.intersect(queryTokens).size
            score += (descOverlap * 8).coerceAtMost(24)

            if (score >= 45 && (best == null || score > best.score)) {
                val definition = WorkflowSerializer.decodeDefinition(skill.workflowJson)
                val extracted = extractInlineParameters(query, definition.parameters)
                best = MatchedSkillResult(
                    skill = skill,
                    score = score,
                    extractedParameters = extracted
                )
            }
        }

        return best
    }

    fun extractInlineParameters(
        query: String,
        parameters: List<WorkflowParameter>
    ): Map<String, String> {
        if (parameters.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, String>()

        for (param in parameters) {
            val keyEscaped = Regex.escape(param.key)
            val labelEscaped = Regex.escape(param.label)
            val kvRegex = Regex(
                pattern = "(?:$keyEscaped|$labelEscaped)\\s*(?:=|:|is|as)\\s*(?:\"([^\"]+)\"|(.+?))(?:\\s*,|\\s+and\\b|\\.(?=\\s|$)|$)",
                option = RegexOption.IGNORE_CASE
            )
            kvRegex.find(query)?.let { match ->
                val value = match.groupValues[1].ifEmpty { match.groupValues[2] }.trim()
                if (value.isNotEmpty()) {
                    result[param.key] = value
                }
            }
        }

        // Single-parameter convenience: "... with <value>" or "... for <value>"
        if (parameters.size == 1 && result.isEmpty()) {
            val withForRegex = Regex(
                pattern = "\\b(?:with|for)\\s+\"?([^\"]+)\"?$",
                option = RegexOption.IGNORE_CASE
            )
            withForRegex.find(query.trim())?.let { match ->
                val value = match.groupValues[1].trim()
                if (value.isNotEmpty()) {
                    result[parameters.first().key] = value
                }
            }
        }

        return result
    }

    private fun normalize(input: String): String {
        return input.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun tokenize(normalized: String): Set<String> {
        return normalized.split(' ')
            .filter { it.isNotBlank() && it !in stopWords }
            .toSet()
    }
}
