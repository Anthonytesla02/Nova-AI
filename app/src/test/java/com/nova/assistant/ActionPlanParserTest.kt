package com.nova.assistant

import com.nova.assistant.domain.ActionPlanParser
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.AutomationPlan
import com.nova.assistant.domain.AutomationStep
import com.nova.assistant.domain.SensitiveActionGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionPlanParserTest {

    @Test
    fun parsesConversationalReplyWithoutActionBlock() {
        val raw = "Good afternoon! How can I help you today?"
        val parsed = ActionPlanParser.parse(raw)

        assertEquals(raw, parsed.spokenAndDisplayText)
        assertNull(parsed.automationPlan)
    }

    @Test
    fun parsesChromeSearchActionPlanAndStripsTagFromDisplayText() {
        val raw = """
            Opening Chrome to search for the latest Android updates.
            <nova_action>
            {
              "summary": "Open Chrome and search for latest Android updates",
              "requiresConfirmation": false,
              "steps": [
                {
                  "action": "OPEN_APP",
                  "appName": "Chrome",
                  "packageName": "com.android.chrome"
                },
                {
                  "action": "FIND_AND_INPUT",
                  "targetViewId": "url_bar",
                  "inputText": "latest Android updates"
                },
                {
                  "action": "SUBMIT_SEARCH"
                }
              ]
            }
            </nova_action>
        """.trimIndent()

        val parsed = ActionPlanParser.parse(raw, "open Chrome and search for latest Android updates")

        assertEquals("Opening Chrome to search for the latest Android updates.", parsed.spokenAndDisplayText)
        assertNotNull(parsed.automationPlan)
        assertEquals(3, parsed.automationPlan!!.steps.size)
        assertEquals(AutomationActionType.OPEN_APP, parsed.automationPlan!!.steps[0].action)
        assertEquals("latest Android updates", parsed.automationPlan!!.steps[1].inputText)
        assertFalse(parsed.automationPlan!!.requiresConfirmation)
    }

    @Test
    fun sensitiveActionGuardFlagsDestructiveOrMessagingActions() {
        val plan = AutomationPlan(
            summary = "Delete account backup",
            requiresConfirmation = false,
            steps = listOf(
                AutomationStep(
                    action = AutomationActionType.FIND_AND_CLICK,
                    targetText = "Delete"
                )
            )
        )

        val (requiresConfirm, reason) = SensitiveActionGuard.evaluate("delete my backup", plan)
        assertTrue(requiresConfirm)
        assertNotNull(reason)
    }
}
