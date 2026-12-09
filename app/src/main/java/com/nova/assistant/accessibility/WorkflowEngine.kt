package com.nova.assistant.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import com.nova.assistant.domain.AutomationActionType
import com.nova.assistant.domain.AutomationStep
import com.nova.assistant.domain.ConditionType
import com.nova.assistant.domain.LiveWorkflowProgress
import com.nova.assistant.domain.ScrollDirection
import com.nova.assistant.domain.StepCondition
import com.nova.assistant.domain.StepExecutionLogEntry
import com.nova.assistant.domain.WorkflowDefinition
import com.nova.assistant.domain.WorkflowExecutionState
import com.nova.assistant.domain.WorkflowSerializer
import com.nova.assistant.domain.WorkflowStep
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AssistanceResolution {
    RETRY_STEP,
    SKIP_STEP,
    STOP_WORKFLOW
}

data class WorkflowRunResult(
    val finalState: WorkflowExecutionState,
    val stepsCompleted: Int,
    val totalSteps: Int,
    val stepLogs: List<StepExecutionLogEntry>,
    val summaryMessage: String
)

class WorkflowEngine(private val context: Context) {

    private val _liveProgress = MutableStateFlow<LiveWorkflowProgress?>(null)
    val liveProgress: StateFlow<LiveWorkflowProgress?> = _liveProgress.asStateFlow()

    @Volatile
    private var pauseRequested = false

    @Volatile
    private var stopRequested = false

    private var pauseSignal: CompletableDeferred<Unit>? = null
    private var assistanceSignal: CompletableDeferred<AssistanceResolution>? = null

    fun pause() {
        pauseRequested = true
        _liveProgress.value = _liveProgress.value?.copy(
            executionState = WorkflowExecutionState.PAUSED
        )
    }

    fun resume() {
        pauseRequested = false
        pauseSignal?.complete(Unit)
        pauseSignal = null
        _liveProgress.value = _liveProgress.value?.copy(
            executionState = WorkflowExecutionState.RUNNING
        )
    }

    fun stop() {
        stopRequested = true
        pauseRequested = false
        pauseSignal?.complete(Unit)
        pauseSignal = null
        assistanceSignal?.complete(AssistanceResolution.STOP_WORKFLOW)
        assistanceSignal = null
        _liveProgress.value = _liveProgress.value?.copy(
            executionState = WorkflowExecutionState.STOPPED
        )
    }

    fun resolveUserAssistance(resolution: AssistanceResolution) {
        assistanceSignal?.complete(resolution)
        assistanceSignal = null
    }

    suspend fun executeWorkflow(
        workflowName: String,
        definition: WorkflowDefinition,
        parameterValues: Map<String, String>,
        onAdaptFailedStep: (suspend (WorkflowStep, String, String?) -> List<AutomationStep>?)? = null,
        onRequestUserAssistance: (
            stepIndex: Int,
            totalSteps: Int,
            reason: String,
            screenSummary: String?
        ) -> Unit
    ): WorkflowRunResult {
        pauseRequested = false
        stopRequested = false
        val steps = definition.steps
        val logs = mutableListOf<StepExecutionLogEntry>()

        if (steps.isEmpty()) {
            _liveProgress.value = null
            return WorkflowRunResult(
                finalState = WorkflowExecutionState.FAILED,
                stepsCompleted = 0,
                totalSteps = 0,
                stepLogs = emptyList(),
                summaryMessage = "Workflow \"$workflowName\" has no steps to run."
            )
        }

        val needsAccessibility = steps.any {
            it.action != AutomationActionType.OPEN_APP && it.action != AutomationActionType.WAIT
        }
        if (needsAccessibility && NovaAccessibilityService.instance == null) {
            _liveProgress.value = null
            return WorkflowRunResult(
                finalState = WorkflowExecutionState.FAILED,
                stepsCompleted = 0,
                totalSteps = steps.size,
                stepLogs = emptyList(),
                summaryMessage = "Nova Accessibility Service is disabled. Enable it in Setup to run \"$workflowName\"."
            )
        }

        var completedCount = 0
        var index = 0

        while (index < steps.size) {
            if (stopRequested) {
                _liveProgress.value = null
                return WorkflowRunResult(
                    finalState = WorkflowExecutionState.STOPPED,
                    stepsCompleted = completedCount,
                    totalSteps = steps.size,
                    stepLogs = logs,
                    summaryMessage = "Stopped \"$workflowName\" at step ${index + 1}/${steps.size}."
                )
            }

            awaitIfPaused()
            if (stopRequested) continue

            val step = steps[index]
            val stepLabel = describeStep(step, parameterValues)
            _liveProgress.value = LiveWorkflowProgress(
                workflowName = workflowName,
                currentStep = index + 1,
                totalSteps = steps.size,
                stepDescription = stepLabel,
                executionState = WorkflowExecutionState.RUNNING
            )

            val stepStart = System.currentTimeMillis()
            val accessibility = NovaAccessibilityService.instance

            // Conditional step evaluation
            if (!evaluateCondition(step.condition, accessibility)) {
                logs += StepExecutionLogEntry(
                    stepIndex = index + 1,
                    actionLabel = stepLabel,
                    status = "SKIPPED",
                    detail = "Condition ${step.condition.type.name} was not met.",
                    durationMs = System.currentTimeMillis() - stepStart
                )
                index++
                continue
            }

            val (succeeded, recoveryUsed, failureDetail) = executeWithRecovery(
                step = step,
                paramValues = parameterValues
            )

            val elapsed = System.currentTimeMillis() - stepStart
            if (succeeded) {
                completedCount++
                logs += StepExecutionLogEntry(
                    stepIndex = index + 1,
                    actionLabel = stepLabel,
                    status = "COMPLETED",
                    recoveryAttempted = recoveryUsed,
                    detail = if (recoveryUsed) "Recovered automatically via scroll/retry." else "Executed cleanly.",
                    durationMs = elapsed
                )
                if (step.delayMs > 0L && index < steps.lastIndex) {
                    delay(step.delayMs.coerceIn(150L, 4500L))
                }
                index++
            } else {
                val screenSnapshot = NovaAccessibilityService.instance?.inspectActiveScreenSummary(maxItems = 20)
                val adaptedOk = if (onAdaptFailedStep != null) {
                    _liveProgress.value = LiveWorkflowProgress(
                        workflowName = workflowName,
                        currentStep = index + 1,
                        totalSteps = steps.size,
                        stepDescription = "Adapting to updated interface: $stepLabel",
                        executionState = WorkflowExecutionState.RUNNING
                    )
                    val replacementSteps = onAdaptFailedStep(step, failureDetail, screenSnapshot)
                    executeAdaptiveReplacement(replacementSteps)
                } else {
                    false
                }

                if (adaptedOk) {
                    completedCount++
                    logs += StepExecutionLogEntry(
                        stepIndex = index + 1,
                        actionLabel = stepLabel,
                        status = "ADAPTED",
                        recoveryAttempted = true,
                        detail = "Adapted to updated app interface automatically.",
                        durationMs = System.currentTimeMillis() - stepStart
                    )
                    if (step.delayMs > 0L && index < steps.lastIndex) {
                        delay(step.delayMs.coerceIn(150L, 4500L))
                    }
                    index++
                    continue
                }

                // Escalate to user assistance cleanly instead of crashing or silently failing
                _liveProgress.value = LiveWorkflowProgress(
                    workflowName = workflowName,
                    currentStep = index + 1,
                    totalSteps = steps.size,
                    stepDescription = "Needs your help: $stepLabel",
                    executionState = WorkflowExecutionState.AWAITING_USER_ASSISTANCE
                )

                val signal = CompletableDeferred<AssistanceResolution>()
                assistanceSignal = signal
                onRequestUserAssistance(index + 1, steps.size, failureDetail, screenSnapshot)

                val resolution = signal.await()
                when (resolution) {
                    AssistanceResolution.RETRY_STEP -> {
                        logs += StepExecutionLogEntry(
                            stepIndex = index + 1,
                            actionLabel = stepLabel,
                            status = "RETRIED_BY_USER",
                            recoveryAttempted = true,
                            detail = "User intervened and requested retry.",
                            durationMs = System.currentTimeMillis() - stepStart
                        )
                        // Re-run same index
                    }
                    AssistanceResolution.SKIP_STEP -> {
                        logs += StepExecutionLogEntry(
                            stepIndex = index + 1,
                            actionLabel = stepLabel,
                            status = "SKIPPED_BY_USER",
                            detail = failureDetail,
                            durationMs = System.currentTimeMillis() - stepStart
                        )
                        index++
                    }
                    AssistanceResolution.STOP_WORKFLOW -> {
                        logs += StepExecutionLogEntry(
                            stepIndex = index + 1,
                            actionLabel = stepLabel,
                            status = "STOPPED",
                            detail = failureDetail,
                            durationMs = System.currentTimeMillis() - stepStart
                        )
                        _liveProgress.value = null
                        return WorkflowRunResult(
                            finalState = WorkflowExecutionState.STOPPED,
                            stepsCompleted = completedCount,
                            totalSteps = steps.size,
                            stepLogs = logs,
                            summaryMessage = "Stopped \"$workflowName\" after step ${index + 1} needed assistance: $failureDetail"
                        )
                    }
                }
            }
        }

        _liveProgress.value = null
        return WorkflowRunResult(
            finalState = WorkflowExecutionState.COMPLETED,
            stepsCompleted = completedCount,
            totalSteps = steps.size,
            stepLogs = logs,
            summaryMessage = "Completed workflow \"$workflowName\" ($completedCount/${steps.size} steps executed)."
        )
    }

    private suspend fun awaitIfPaused() {
        if (!pauseRequested) return
        val deferred = CompletableDeferred<Unit>()
        pauseSignal = deferred
        deferred.await()
    }

    private suspend fun executeAdaptiveReplacement(steps: List<AutomationStep>?): Boolean {
        if (steps.isNullOrEmpty()) return false
        for (adapted in steps) {
            if (stopRequested) return false
            val syntheticStep = WorkflowStep(
                id = "adapted",
                action = adapted.action,
                appName = adapted.appName,
                packageName = adapted.packageName,
                targetText = adapted.targetText,
                targetDescription = adapted.targetDescription,
                targetViewId = adapted.targetViewId,
                inputText = adapted.inputText,
                direction = adapted.direction,
                delayMs = adapted.delayMs
            )
            if (!executeSingleAttempt(syntheticStep, emptyMap())) {
                return false
            }
            if (adapted.delayMs > 0L) {
                delay(adapted.delayMs.coerceIn(150L, 2500L))
            }
        }
        return true
    }

    private suspend fun executeWithRecovery(
        step: WorkflowStep,
        paramValues: Map<String, String>
    ): Triple<Boolean, Boolean, String> {
        val maxAttempts = (step.retryCount + 1).coerceIn(1, 4)
        var recoveryUsed = false

        for (attempt in 0 until maxAttempts) {
            if (stopRequested) return Triple(false, recoveryUsed, "Stopped by user.")

            val ok = executeSingleAttempt(step, paramValues)
            if (ok) return Triple(true, recoveryUsed, "")

            if (attempt < maxAttempts - 1) {
                recoveryUsed = true
                delay(500L)
                // Safe scroll recovery for clickable/input targets that may sit slightly off-screen
                if (step.allowScrollRecovery &&
                    (step.action == AutomationActionType.FIND_AND_CLICK || step.action == AutomationActionType.FIND_AND_INPUT)
                ) {
                    NovaAccessibilityService.instance?.performScroll(ScrollDirection.DOWN)
                    delay(450L)
                }
            }
        }

        val targetHint = step.targetText ?: step.targetDescription ?: step.targetViewId ?: step.appName ?: "UI element"
        return Triple(
            false,
            recoveryUsed,
            "Could not complete ${step.action.name.lowercase().replace('_', ' ')} for \"$targetHint\" on the active screen."
        )
    }

    private suspend fun executeSingleAttempt(
        step: WorkflowStep,
        paramValues: Map<String, String>
    ): Boolean {
        val service = NovaAccessibilityService.instance
        return when (step.action) {
            AutomationActionType.OPEN_APP -> {
                val resolved = InstalledAppsResolver.resolveApp(
                    context = context,
                    appName = step.appName,
                    packageHint = step.packageName
                ) ?: return false
                runCatching {
                    context.startActivity(resolved.launchIntent)
                    true
                }.getOrElse { false }
            }

            AutomationActionType.FIND_AND_CLICK -> {
                service?.findAndClickAdvanced(
                    targetText = step.targetText,
                    targetDescription = step.targetDescription,
                    targetViewId = step.targetViewId,
                    targetClassName = step.targetClassName,
                    boundsHint = step.boundsHint
                ) ?: false
            }

            AutomationActionType.FIND_AND_INPUT -> {
                val resolvedInput = WorkflowSerializer.resolveStepInput(step, paramValues)
                if (resolvedInput.isEmpty()) return false
                service?.findAndInputText(
                    targetText = step.targetText,
                    targetDescription = step.targetDescription,
                    targetViewId = step.targetViewId,
                    inputText = resolvedInput
                ) ?: false
            }

            AutomationActionType.SUBMIT_SEARCH -> service?.submitCurrentInput() ?: false
            AutomationActionType.SCROLL -> service?.performScroll(step.direction ?: ScrollDirection.DOWN) ?: false
            AutomationActionType.SWIPE -> service?.performSwipeGesture(step.direction ?: ScrollDirection.DOWN) ?: false
            AutomationActionType.PRESS_BACK -> service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) ?: false
            AutomationActionType.PRESS_HOME -> service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) ?: false
            AutomationActionType.WAIT -> {
                delay(step.delayMs.coerceIn(200L, 4000L))
                true
            }
            AutomationActionType.READ_SCREEN -> !service?.inspectActiveScreenSummary().isNullOrBlank()
        }
    }

    private fun evaluateCondition(
        condition: StepCondition,
        service: NovaAccessibilityService?
    ): Boolean {
        return when (condition.type) {
            ConditionType.ALWAYS -> true
            ConditionType.IF_ELEMENT_EXISTS -> {
                service?.hasElementMatching(
                    targetText = condition.targetText,
                    targetViewId = condition.targetViewId
                ) ?: false
            }
            ConditionType.IF_ELEMENT_NOT_EXISTS -> {
                !(service?.hasElementMatching(
                    targetText = condition.targetText,
                    targetViewId = condition.targetViewId
                ) ?: false)
            }
            ConditionType.IF_ON_SCREEN_TEXT -> {
                val needle = condition.targetText?.trim().orEmpty()
                if (needle.isEmpty()) true else {
                    service?.inspectActiveScreenSummary(maxItems = 35)
                        ?.contains(needle, ignoreCase = true) == true
                }
            }
            ConditionType.IF_PACKAGE_IS -> {
                val expectedPkg = condition.packageName?.trim().orEmpty()
                if (expectedPkg.isEmpty()) true else {
                    service?.activePackageName()?.equals(expectedPkg, ignoreCase = true) == true
                }
            }
        }
    }

    private fun describeStep(step: WorkflowStep, paramValues: Map<String, String>): String {
        return when (step.action) {
            AutomationActionType.OPEN_APP -> "Open ${step.appName ?: step.packageName ?: "app"}"
            AutomationActionType.FIND_AND_CLICK -> "Tap ${step.targetText ?: step.targetDescription ?: step.targetViewId ?: "button"}"
            AutomationActionType.FIND_AND_INPUT -> {
                val resolved = WorkflowSerializer.resolveStepInput(step, paramValues)
                "Enter \"${resolved.take(28)}\""
            }
            AutomationActionType.SUBMIT_SEARCH -> "Submit input"
            AutomationActionType.SCROLL -> "Scroll ${step.direction?.name?.lowercase() ?: "down"}"
            AutomationActionType.SWIPE -> "Swipe ${step.direction?.name?.lowercase() ?: "down"}"
            AutomationActionType.PRESS_BACK -> "Go back"
            AutomationActionType.PRESS_HOME -> "Go home"
            AutomationActionType.WAIT -> "Wait"
            AutomationActionType.READ_SCREEN -> "Read active screen"
        }
    }
}
