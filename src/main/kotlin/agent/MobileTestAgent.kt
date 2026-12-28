@file:OptIn(ExperimentalTime::class)

package agent

import agent.exploration.ExplorationTools
import agent.model.MobileTesterConfig
import agent.model.RunOptions
import agent.persona.DeviceSetup
import agent.persona.Persona
import agent.persona.PersonaDevice
import agent.prompt.EXPLORATION_PROMPT
import agent.prompt.SCENARIO_PROMPT
import agent.reporting.ReportRecorder
import agent.reporting.ToolCall
import agent.strategy.TestingStrategy
import agent.tool.mobile.health.AppHealthTools
import agent.tool.mobile.health.CrashMonitor
import agent.tool.mobile.health.LoopGuard
import agent.tool.mobile.test.DeviceSettings
import agent.tool.mobile.test.DeviceTools
import agent.tool.mobile.test.DialogTools
import agent.tool.mobile.test.GestureTools
import agent.tool.mobile.test.MobileTestTools
import agent.tool.mobile.test.StateTools
import agent.tool.mobile.test.WaitTools
import agent.tool.mobile.test.utils.AdbUtils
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime

class AgentBusyException : IllegalStateException("A test is already running")

object MobileTestAgent {
    private val runLock = Mutex()
    private val personaDevice = PersonaDevice()

    init {
        Runtime.getRuntime().addShutdownHook(Thread(::restoreDevice))
    }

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

    private fun restoreDevice() {
        DeviceSettings.restore()
        personaDevice.restore()
    }

    /** Runs the given steps, and reports each one as passed or failed. */
    suspend fun runAgent(
        goal: String,
        packageName: String,
        steps: List<String>,
        persona: Persona? = null,
        options: RunOptions = RunOptions()
    ): String = exclusive { run(goal, packageName, steps, persona, options, maxActions = null) }

    /** Looks for problems on the way to [goal], with no steps. The findings are in the report. */
    suspend fun explore(goal: String, packageName: String, persona: Persona?, maxActions: Int, options: RunOptions): String =
        exclusive { run(goal, packageName, steps = emptyList(), persona, options, maxActions) }

    /** One run at a time: they share the device, the report folder and the persona's settings. */
    private suspend fun exclusive(block: suspend () -> String): String {
        if (!runLock.tryLock()) throw AgentBusyException()
        try {
            return block()
        } finally {
            restoreDevice()
            runLock.unlock()
        }
    }

    private suspend fun run(
        goal: String,
        packageName: String,
        steps: List<String>,
        persona: Persona?,
        options: RunOptions,
        maxActions: Int?
    ): String = supervisorScope {
        val exploring = maxActions != null
        val appPackage = packageName
        val config = config
        val model = config.model
        val executor = model.createExecutor(config.llmMaxAttempts)
        val resultDeferred = CompletableDeferred<String>()

        val mode = if (exploring) "explore" else "scenario"
        // Before the report starts, because the recording needs to know its device.
        val noDevice = AdbUtils.connect(options.deviceSerial)
        ReportRecorder.startRun(goal, appPackage, steps, config, persona?.id, options, mode)
        if (noDevice != null) {
            ReportRecorder.endRun("failed", error = noDevice)
            executor.close()
            return@supervisorScope "Agent failed: $noDevice"
        }
        CrashMonitor.start(appPackage)
        LoopGuard.start()
        options.setup.apply(appPackage)?.let { problem ->
            LoopGuard.finish()
            ReportRecorder.endRun("failed", error = "Setup: $problem")
            executor.close()
            return@supervisorScope ReportRecorder.redact("Agent failed: $problem")
        }
        val deviceSetup = persona?.let { personaDevice.apply(it, appPackage) }

        val llmParams = LLMParams(
            temperature = config.llmTemperature.takeIf { model.supportsTemperature },
            maxTokens = config.maxOutputTokens ?: model.defaultMaxOutputTokens
        )
        val agentConfig = AIAgentConfig(
            prompt = prompt("mobileTester", llmParams) {
                system(if (exploring) EXPLORATION_PROMPT else SCENARIO_PROMPT)
            },
            model = model.llm,
            // Looking, acting and checking each cost a request and a tool call, plus room for the findings.
            maxAgentIterations = maxOf(config.maxAgentIterations, (maxActions ?: 0) * 8)
        )

        val toolRegistry = ToolRegistry {
            tools(MobileTestTools())
            tools(WaitTools())
            tools(GestureTools())
            tools(DialogTools())
            tools(StateTools())
            tools(DeviceTools())
            tools(AppHealthTools())
            if (exploring) tools(ExplorationTools())
        }

        val agent = AIAgent(
            promptExecutor = executor,
            strategy = TestingStrategy.create(
                compressAbove = config.compressionThreshold.takeIf { config.compressHistory && model.supportsCompression },
                parallelTools = config.parallelToolCalls
            ),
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
                    ReportRecorder.recordProblems(CrashMonitor.poll())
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
            if (persona != null && deviceSetup != null) append(personaBrief(persona, deviceSetup))
            if (exploring) {
                appendLine("Action budget: $maxActions actions (taps, swipes, typing, back). Looking at the screen is free.")
            } else {
                appendLine("Steps:")
                steps.forEachIndexed { idx, step ->
                    appendLine("Step ${idx + 1}. $step")
                }
            }
        }

        val job = launch {
            try {
                val limit = options.timeoutSeconds
                val finished = if (limit == null) {
                    agent.run(testScenario)
                    true
                } else {
                    withTimeoutOrNull(limit.seconds) {
                        agent.run(testScenario)
                        true
                    }
                }
                if (finished == null) {
                    ReportRecorder.endRun("failed", error = "Timed out after $limit s")
                    resultDeferred.complete("Agent failed: timed out after $limit s")
                }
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
            LoopGuard.finish()
            currentJob = null
            executor.close()
        }
    }

    private fun personaBrief(persona: Persona, setup: DeviceSetup) = buildString {
        appendLine("Persona: ${persona.name}. ${persona.profile}")
        appendLine("The phone is set up for this persona: ${setup.applied.joinToString().ifEmpty { "nothing could be changed" }}.")
        if (setup.skipped.isNotEmpty()) appendLine("This phone did not accept: ${setup.skipped.joinToString()}.")
        appendLine("On-screen text may be in another language than the steps: match elements by meaning.")
    }

    fun updateConfiguration(newConfig: MobileTesterConfig) {
        config = newConfig
    }
}