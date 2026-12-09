package com.nova.assistant

import com.nova.assistant.ai.WebResearchTool
import com.nova.assistant.data.local.MemoryEntity
import com.nova.assistant.data.local.SkillEntity
import com.nova.assistant.data.local.TaskHistoryEntity
import com.nova.assistant.domain.ActionPlanParser
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.MemoryCategory
import com.nova.assistant.domain.MemoryContextBuilder
import com.nova.assistant.domain.TaskExecutionStatus
import com.nova.assistant.domain.TaskStageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase3IntelligenceAndMemoryTest {

    @Test
    fun extractsMemorySignalsAndStripsMemoryTag() {
        val raw = """
            Got it, I'll remember that you prefer concise bulleted summaries.
            <nova_memory>
            [
              {
                "category": "USER_PREFERENCE",
                "title": "Summary style",
                "content": "Concise bulleted summaries",
                "importance": 4
              }
            ]
            </nova_memory>
        """.trimIndent()

        val (clean, signals) = MemoryContextBuilder.extractMemorySignals(raw)
        assertEquals("Got it, I'll remember that you prefer concise bulleted summaries.", clean)
        assertEquals(1, signals.size)
        assertEquals(MemoryCategory.USER_PREFERENCE, MemoryCategory.fromRaw(signals.first().category))
        assertEquals("Summary style", signals.first().title)
    }

    @Test
    fun formatsAllSixMemoryCategoriesIntoPromptContext() {
        val now = 1_700_000_000_000L
        val memories = listOf(
            MemoryEntity(1, MemoryCategory.USER_PREFERENCE.name, "Tone", "Warm and concise", "USER", 4, 2, now, now),
            MemoryEntity(2, MemoryCategory.PERSONAL_CONTEXT.name, "Role", "Product Lead", "USER", 5, 1, now, now),
            MemoryEntity(3, MemoryCategory.FREQUENT_APP.name, "Chrome", "Opened 6 times", "AUTO", 3, 6, now, now),
            MemoryEntity(4, MemoryCategory.CONVERSATION_CONTEXT.name, "Trip", "Planning Tokyo itinerary", "AUTO", 3, 1, now, now)
        )
        val skills = listOf(
            SkillEntity(
                id = 10L,
                name = "Daily Data Entry",
                description = "Enter daily numbers",
                workflowJson = "{}",
                triggerPhrasesCsv = "daily data entry",
                createdAt = now,
                updatedAt = now
            )
        )
        val tasks = listOf(
            TaskHistoryEntity(1, "Open Gmail", "Opened Gmail", TaskExecutionStatus.COMPLETED.name, 1, 1, "Done", now)
        )

        val formatted = MemoryContextBuilder.formatMemoryPromptContext(memories, skills, tasks)
        assertTrue(formatted.contains("[User Preferences]"))
        assertTrue(formatted.contains("[Personal Context]"))
        assertTrue(formatted.contains("[Frequently Used Apps]"))
        assertTrue(formatted.contains("[Conversation Context]"))
        assertTrue(formatted.contains("[Previous Tasks]"))
        assertTrue(formatted.contains("[Saved Workflows]"))
        assertTrue(formatted.contains("Daily Data Entry"))
    }

    @Test
    fun parsesMultiStepResearchSummaryEmailPlanWithMemory() {
        val raw = """
            I'll search online, organize the key points, and prepare an email draft for your approval.
            <nova_plan>
            {
              "summary": "Research Android AI trends and prepare email summary",
              "explanation": "Search online, organize findings, and prepare email",
              "requiresConfirmation": false,
              "stages": [
                {
                  "type": "WEB_RESEARCH",
                  "explanation": "Searching online for Android AI updates",
                  "query": "Android on-device AI updates 2026"
                },
                {
                  "type": "ORGANIZE_SUMMARY",
                  "explanation": "Organizing research into bullet points",
                  "summaryInstruction": "Summarize key highlights in 4 bullets"
                },
                {
                  "type": "PREPARE_EMAIL",
                  "explanation": "Preparing email draft for your review",
                  "emailSubject": "Android AI Highlights",
                  "emailBodyTemplate": "Hi team,\n\n{{summary}}\n\nBest,"
                }
              ]
            }
            </nova_plan>
            <nova_memory>{"category":"CONVERSATION_CONTEXT","title":"AI Research","content":"Tracking Android AI trends","importance":3}</nova_memory>
        """.trimIndent()

        val parsed = ActionPlanParser.parse(
            raw,
            "Nova, find the information I need online, organize it into a summary and prepare an email containing the results."
        )

        assertNull(parsed.automationPlan)
        assertNotNull(parsed.taskPlan)
        val plan = parsed.taskPlan!!
        assertEquals(3, plan.stages.size)
        assertEquals(TaskStageType.WEB_RESEARCH, plan.stages[0].type)
        assertEquals(TaskStageType.ORGANIZE_SUMMARY, plan.stages[1].type)
        assertEquals(TaskStageType.PREPARE_EMAIL, plan.stages[2].type)
        assertFalse(plan.requiresConfirmation)
        assertEquals(1, parsed.memorySignals.size)
        assertEquals("AI Research", parsed.memorySignals.first().title)
    }

    @Test
    fun flagsDestructiveUiStageInsideTaskPlanForConfirmation() {
        val raw = """
            <nova_plan>
            {
              "summary": "Delete temporary folder",
              "requiresConfirmation": false,
              "stages": [
                {
                  "type": "UI_AUTOMATION",
                  "explanation": "Tap Delete inside Files app",
                  "uiSteps": [
                    {
                      "action": "FIND_AND_CLICK",
                      "targetText": "Delete permanently"
                    }
                  ]
                }
              ]
            }
            </nova_plan>
        """.trimIndent()

        val parsed = ActionPlanParser.parse(raw, "delete temporary folder")
        assertNotNull(parsed.taskPlan)
        assertTrue(parsed.taskPlan!!.requiresConfirmation)
        assertEquals(AutomationActionType.FIND_AND_CLICK, parsed.taskPlan!!.stages.first().uiSteps.first().action)
    }

    @Test
    fun extractsCleanDuckDuckGoHtmlSnippets() {
        val sampleHtml = """
            <div class="result">
              <a class="result__a" href="https://kotlinlang.org/docs/whatsnew.html">What&#39;s new in <b>Kotlin</b></a>
              <a class="result__snippet">Kotlin adds &amp; improves smart multiplatform features &nbsp; today.</a>
            </div>
        """.trimIndent()

        val results = WebResearchTool.extractDuckDuckGoHtmlResults(sampleHtml)
        assertEquals(1, results.size)
        assertEquals("What's new in Kotlin", results.first().title)
        assertEquals("Kotlin adds & improves smart multiplatform features today.", results.first().snippet)
        assertEquals("https://kotlinlang.org/docs/whatsnew.html", results.first().url)
    }
}
