@file:OptIn(ExperimentalTime::class)

package agent

import agent.model.MobileTesterConfig
import agent.model.RunOptions
import agent.reporting.ReportRecorder
import agent.reporting.ToolCall
import agent.strategy.TestingStrategy
import agent.tool.mobile.test.MobileTestTools
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.feature.handler.agent.AgentStartingContext
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.params.LLMParams
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlin.time.ExperimentalTime

object MobileTestAgent {
    private var config: MobileTesterConfig = MobileTesterConfig()
    val currentConfig: MobileTesterConfig get() = config
    private var currentJob: Job? = null

    val isRunning: Boolean get() = currentJob?.isActive == true

    fun stop(): Boolean {
        val job = currentJob
        if (job == null || !job.isActive) return false
        job.cancel(CancellationException("Stopped by user"))
        return true
    }

    suspend fun runAgent(
        goal: String,
        packageName: String,
        steps: List<String>,
        options: RunOptions = RunOptions()
    ): String = supervisorScope {
        val appPackage = packageName
        val resultDeferred = CompletableDeferred<String>()

        ReportRecorder.startRun(goal, appPackage, steps, config, options)

        val agentConfig = AIAgentConfig(
            prompt = prompt("mobileTester", LLMParams(temperature = config.llmTemperature)) {
                system(
                    """
                    You are an autonomous Android UI testing agent. You drive a real device/emulator via ADB tools
                    to execute a list of test steps and report which ones passed or failed.

                    LIFECYCLE (strict):
                      1. First action: call startTestingScenario(appPackage) ONCE, passing the EXACT
                         `App package` value given in the user message — do not guess or modify it.
                         This connects ADB and launches the target app via `am`/monkey. If it returns OK,
                         the app is already on screen — do NOT tap any launcher icon, app drawer, or
                         home screen entry to open it. If it returns ERROR, stop and FAIL the scenario;
                         do not try to open the app manually.
                      2. Execute every step in order, one step at a time, starting from the app's current screen.
                      3. After the LAST step is verified, immediately emit ONE assistant message summarising
                         each step as PASS or FAIL with a one-line reason, and STOP. Do not perform any extra
                         actions, screenshots, or cleanup after the last step's verification.

                    PER-STEP LOOP (act → verify → recover):
                      a) Act: take the smallest tool action that advances the step.
                      b) Verify: call verifyElementVisible (or verifyElementNotVisible for transitions) to confirm the
                         expected state. Never assume an action worked from its return string alone.
                      c) Recover if verify fails:
                           - If NOT_VISIBLE, try swipeUp / swipeDown / wait(500), then verify again.
                           - If NOT_FOUND, vary the selector (try synonyms, case, partial text) or switch selectorType.
                           - If AMBIGUOUS, retry tap with position=1, 2, … — do NOT re-search with different text.
                         Do not repeat the same failing action more than TWICE. After that, mark the step FAIL and continue.

                    SELECTOR STRATEGY (most to least reliable):
                      resource-id > content-desc > text. Pass selectorType when you know which attribute applies.
                      Default "any" searches all three.
                      For positional/semantic steps ("last", "newest", "cheapest", icon-only), call
                      perceiveScreen() once, pick the right node, then tap by its text or by tapByCoordinates(cx,cy).

                    TOOL RESULT CONVENTION:
                      Every tool returns a string starting with one of: OK | TAPPED | VISIBLE | NOT_VISIBLE |
                      NOT_FOUND | AMBIGUOUS | ERROR. Parse this prefix to decide next action.

                    TIMING:
                      Call wait(300..1500) after navigation, app launch, or animations. Never tap blind right after
                      a screen transition.

                    SCREENSHOTS:
                      Take a screenshot at the end of each step for evidence, and on any FAIL. Do not screenshot
                      mid-action.

                    ANTI-PATTERNS — DO NOT:
                      - Call startTestingScenario more than once — it is the FIRST action only.
                      - Call launchAppByPackage for the SAME package you passed to startTestingScenario.
                        launchAppByPackage is ONLY for switching to a different app mid-scenario.
                      - Emit a tool call with empty/missing arguments. Every `tap` call MUST include `text`.
                        If you do not know what to tap, call findUiElementsByText or getScreenDump first.
                      - Tap an app icon / launcher / home screen to open the target app. The app is launched
                        programmatically via ADB inside startTestingScenario.
                      - Loop the same failing tool call > 2x in a row.
                      - Skip verification.
                      - Invent selectors not seen on screen — call findUiElementsByText, perceiveScreen,
                        or getScreenDump first.

                    TERMINATION:
                      Stop immediately after emitting the final summary message. Format:
                        Step 1: PASS — <one-line reason>
                        Step 2: FAIL — <one-line reason>
                        ...
                    """.trimIndent()
                )
            },
            model = config.executorInfo.llmModel,
            maxAgentIterations = config.maxAgentIterations
        )

        val toolRegistry = ToolRegistry {
            tools(MobileTestTools())
        }

        val agent = AIAgent(
            promptExecutor = config.executorInfo.executor,
            strategy = TestingStrategy.strategy,
            agentConfig = agentConfig,
            toolRegistry = toolRegistry
        ) {
            handleEvents {
                onAgentStarting { eventContext: AgentStartingContext ->
                    println("Starting strategy: ${(eventContext.agent as? GraphAIAgent<*, *>)?.strategy?.name ?: eventContext.agent.id}")
                }

                onToolCallStarting { eventContext ->
                    val call = ReportRecorder.redact(ToolCall.of(eventContext.toolName, eventContext.toolArgs, ""))
                    println("Tool called: tool ${call.name}, args ${call.args}")
                }

                onToolCallCompleted { eventContext ->
                    ReportRecorder.recordToolCall(
                        ToolCall.of(eventContext.toolName, eventContext.toolArgs, eventContext.toolResult)
                    )
                    ReportRecorder.captureScreenshot(eventContext.toolName)
                }

                onToolCallFailed { eventContext ->
                    ReportRecorder.recordToolCall(
                        ToolCall.of(eventContext.toolName, eventContext.toolArgs, "ERROR: ${eventContext.message}")
                    )
                }

                onLLMCallCompleted { eventContext ->
                    val meta = eventContext.response?.metaInfo
                    ReportRecorder.recordLlmCall(
                        model = eventContext.model.id,
                        inputTokens = meta?.inputTokensCount,
                        outputTokens = meta?.outputTokensCount,
                        totalTokens = meta?.totalTokensCount
                    )
                }

                onAgentExecutionFailed { eventContext ->
                    println("An error occurred: ${eventContext.error.message}\n${eventContext.error.stackTraceToString()}")
                    // A cancelled run is closed as "stopped" by invokeOnCompletion below.
                    if (eventContext.error !is CancellationException) {
                        ReportRecorder.endRun("failed", error = eventContext.error.message)
                    }
                }

                onAgentCompleted { eventContext ->
                    ReportRecorder.endRun("completed", finalOutput = eventContext.result?.toString())
                    resultDeferred.complete(
                        if (eventContext.result != null) {
                            "onAgentFinished: ${eventContext.result.toString()}"
                        } else {
                            "Something went wrong."
                        }
                    )
                }

            }
        }

        val testScenario = buildString {
            appendLine("Goal: $goal")
            appendLine("App package (use this exact value for startTestingScenario): $appPackage")
            appendLine("Steps:")
            steps.forEachIndexed { idx, step ->
                appendLine("Step ${idx + 1}. $step")
            }
        }

        val job = launch {
            try {
                agent.run(testScenario)
            } catch (_: CancellationException) {
                // Cancellation is surfaced via invokeOnCompletion below.
            } catch (t: Throwable) {
                if (!resultDeferred.isCompleted) {
                    ReportRecorder.endRun("failed", error = t.message)
                    resultDeferred.complete("Agent failed: ${t.message}")
                }
            }
        }
        currentJob = job
        job.invokeOnCompletion { cause ->
            if (resultDeferred.isCompleted) return@invokeOnCompletion
            if (cause is CancellationException) {
                ReportRecorder.endRun("stopped")
                resultDeferred.complete("Test stopped by user")
            } else if (cause != null) {
                ReportRecorder.endRun("failed", error = cause.message)
                resultDeferred.complete("Agent failed: ${cause.message}")
            } else {
                ReportRecorder.endRun("failed", error = "Agent finished without result")
                resultDeferred.complete("Agent finished without result")
            }
        }
        try {
            ReportRecorder.redact(resultDeferred.await())
        } finally {
            currentJob = null
        }
    }

    fun updateConfiguration(newConfig: MobileTesterConfig) {
        config = newConfig
    }
}