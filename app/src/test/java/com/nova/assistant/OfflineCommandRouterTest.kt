package com.nova.assistant

import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.OfflineCommandRouter
import com.nova.assistant.domain.ScrollDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineCommandRouterTest {

    @Test
    fun routesOpenChromeAndSearchOffline() {
        val reply = OfflineCommandRouter.route("Nova, open Chrome and search for the latest Android updates")

        assertNotNull(reply)
        val plan = reply!!.automationPlan!!
        assertEquals(3, plan.steps.size)
        assertEquals(AutomationActionType.OPEN_APP, plan.steps[0].action)
        assertEquals("Chrome", plan.steps[0].appName)
        assertEquals(AutomationActionType.FIND_AND_INPUT, plan.steps[1].action)
        assertEquals("the latest Android updates", plan.steps[1].inputText)
        assertEquals(AutomationActionType.SUBMIT_SEARCH, plan.steps[2].action)
    }

    @Test
    fun routesScrollDownCommand() {
        val reply = OfflineCommandRouter.route("scroll down")

        assertNotNull(reply)
        val step = reply!!.automationPlan!!.steps.single()
        assertEquals(AutomationActionType.SCROLL, step.action)
        assertEquals(ScrollDirection.DOWN, step.direction)
    }

    @Test
    fun returnsNullForGeneralConversationalQuestionWhenOffline() {
        val reply = OfflineCommandRouter.route("Why is the sky blue?")
        assertNull(reply)
    }
}
