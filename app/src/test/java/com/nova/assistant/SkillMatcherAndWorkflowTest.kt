package com.nova.assistant

import com.nova.assistant.data.local.SkillEntity
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.ConditionType
import com.nova.assistant.domain.DemonstratedInteraction
import com.nova.assistant.domain.SkillMatcher
import com.nova.assistant.domain.StepCondition
import com.nova.assistant.domain.StepExecutionLogEntry
import com.nova.assistant.domain.WorkflowDefinition
import com.nova.assistant.domain.WorkflowParameter
import com.nova.assistant.domain.WorkflowSerializer
import com.nova.assistant.domain.WorkflowStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillMatcherAndWorkflowTest {

    @Test
    fun matchesDailyDataEntrySkillFromNaturalLanguage() {
        val def = WorkflowDefinition(
            purpose = "Open Sheets and enter daily report row",
            triggerPhrases = listOf("daily data entry", "log daily entry"),
            parameters = listOf(
                WorkflowParameter(key = "entry_note", label = "Entry Note", defaultValue = "Done")
            ),
            steps = listOf(
                WorkflowStep(
                    id = "1",
                    action = AutomationActionType.OPEN_APP,
                    appName = "Sheets"
                ),
                WorkflowStep(
                    id = "2",
                    action = AutomationActionType.FIND_AND_INPUT,
                    targetViewId = "cell_input",
                    inputText = "{{entry_note}}",
                    parameterKey = "entry_note"
                )
            )
        )

        val skill = SkillEntity(
            id = 7L,
            name = "Daily Data Entry",
            description = def.purpose,
            workflowJson = WorkflowSerializer.encodeDefinition(def),
            triggerPhrasesCsv = "daily data entry, log daily entry",
            createdAt = 1L,
            updatedAt = 1L
        )

        val match = SkillMatcher.findBestMatch(
            "Nova, run my daily data entry routine.",
            listOf(skill)
        )

        assertNotNull(match)
        assertEquals(7L, match!!.skill.id)
        assertTrue(SkillMatcher.hasRunSkillIntent("Nova, run my daily data entry routine."))
    }

    @Test
    fun extractsInlineParameterAndSubstitutesTemplate() {
        val params = listOf(
            WorkflowParameter(key = "query", label = "Search Query", defaultValue = "Android")
        )
        val extracted = SkillMatcher.extractInlineParameters(
            "Nova run my search skill with query = Kotlin 2.0",
            params
        )
        assertEquals("Kotlin 2.0", extracted["query"])

        val step = WorkflowStep(
            id = "s1",
            action = AutomationActionType.FIND_AND_INPUT,
            inputText = "{{query}}",
            parameterKey = "query",
            condition = StepCondition(type = ConditionType.ALWAYS)
        )
        assertEquals("Kotlin 2.0", WorkflowSerializer.resolveStepInput(step, extracted))
    }

    @Test
    fun buildsReusableWorkflowFromDemonstratedInteractions() {
        val interactions = listOf(
            DemonstratedInteraction(
                id = "d1",
                timestamp = 100L,
                action = AutomationActionType.OPEN_APP,
                packageName = "com.android.chrome",
                appName = "Chrome"
            ),
            DemonstratedInteraction(
                id = "d2",
                timestamp = 200L,
                action = AutomationActionType.FIND_AND_INPUT,
                packageName = "com.android.chrome",
                appName = "Chrome",
                viewId = "url_bar",
                elementDescription = "Search or type web address",
                inputValue = "Android 15",
                isParameterCandidate = true,
                suggestedParamKey = "url_bar"
            )
        )

        val (suggestedName, def) = WorkflowSerializer.buildFallbackWorkflowFromDemonstration(interactions)
        assertEquals("Chrome Workflow", suggestedName)
        assertEquals(2, def.steps.size)
        assertEquals(1, def.parameters.size)
        assertEquals("url_bar", def.parameters.first().key)
        assertEquals("{{url_bar}}", def.steps[1].inputText)
    }

    @Test
    fun roundTripsStepExecutionLogsJson() {
        val logs = listOf(
            StepExecutionLogEntry(
                stepIndex = 1,
                actionLabel = "Open Chrome",
                status = "COMPLETED",
                recoveryAttempted = false,
                detail = "Executed cleanly.",
                durationMs = 420L
            )
        )
        val decoded = WorkflowSerializer.decodeStepLogs(WorkflowSerializer.encodeStepLogs(logs))
        assertEquals(logs, decoded)
    }
}
