@file:OptIn(ExperimentalTime::class)

package agent

import agent.exploration.ExplorationTools
import agent.model.Credentials
import agent.model.MobileTesterConfig
import agent.model.RunOptions
import agent.persona.DeviceSetup
import agent.knowledge.AppMap
import agent.persona.Persona
import agent.persona.PersonaDevice
import agent.persona.Personas
import agent.prompt.EXPLORATION_PROMPT
import agent.prompt.HEALING_RULES
import agent.prompt.SCENARIO_PROMPT
import agent.prompt.healingBrief
import agent.replay.ReplayAction
import agent.replay.ReplayPlan
import agent.replay.Replayer
import agent.replay.ToolCaller
import agent.reporting.ReportManifest
import agent.reporting.ReportRecorder
import agent.reporting.StepVerdicts
import agent.reporting.ToolCall
import agent.reporting.Verdict
import agent.reporting.VerdictCheck
import agent.strategy.TestingStrategy
import agent.tool.mobile.health.AppHealthTools
import agent.tool.mobile.health.CrashMonitor
import agent.tool.mobile.health.LoopGuard
import agent.tool.mobile.test.DeviceSettings
import agent.tool.mobile.test.DeviceTools
import agent.tool.mobile.test.DialogTools
import agent.tool.mobile.test.GestureTools
import agent.tool.mobile.test.KnowledgeTools
import agent.tool.mobile.test.MobileTestTools
import agent.tool.mobile.test.SecretTools
import agent.tool.mobile.test.StateTools
import agent.tool.mobile.test.VisionTools
import agent.tool.mobile.test.WaitTools
import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.ScreenReader
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.feature.handler.agent.AgentStartingContext
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.features.eventHandler.feature.EventHandlerConfig
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.params.LLMParams
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.ExperimentalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

class AgentBusyException : IllegalStateException("A test is already running")

/** How a run ended. [runId] finds its report, also when another run has started since. */
data class RunResult(val runId: String, val message: String)

object MobileTestAgent {
    /** How many earlier runs of an app the agent learns its paths from. An older one may be from another version. */
    private const val KNOWN_RUNS = 10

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
    ): RunResult = exclusive { run(goal, packageName, steps, persona, options, maxActions = null) }

    /** Looks for problems on the way to [goal], with no steps. The findings are in the report. */
    suspend fun explore(goal: String, packageName: String, persona: Persona?, maxActions: Int, options: RunOptions): RunResult =
        exclusive { run(goal, packageName, steps = emptyList(), persona, options, maxActions) }

    /** One run at a time: they share the device, the report folder and the persona's settings. */
    private suspend fun exclusive(block: suspend () -> String): RunResult {
        if (!runLock.tryLock()) throw AgentBusyException()
        try {
            val message = ReportRecorder.redact(block())
            // Read before the lock is released: the next run replaces it.
            return RunResult(ReportRecorder.runId, message)
        } finally {
            restoreDevice()
            runLock.unlock()
        }
    }

    /**
     * Repeats the [actions] of a recorded run with no model. At the first one that no longer works it stops,
     * or lets the agent go on from there when the options ask to heal.
     */
    suspend fun replay(recorded: ReportManifest, actions: List<ReplayAction>, options: RunOptions) = exclusive {
        val persona = recorded.persona?.let(Personas::find)
        val steps = actions.map { it.describe() }
        prepare(recorded.scenario, recorded.packageName, steps, persona, options, "replay")?.let { return@exclusive it }
        // The path is known to end, so repeated screens are no reason to stop.
        LoopGuard.finish()
        supervisorScope {
            val job = async(Dispatchers.IO) {
                persona?.let { personaDevice.apply(it, recorded.packageName) }
                val credentials = Credentials(options.credentials)
                val toolSets = toolSets(credentials)
                val caller = ToolCaller(toolSets)
                val replayer = Replayer(call = caller::call)
                val limit = options.timeoutSeconds?.seconds ?: Duration.INFINITE
                val summary = withTimeoutOrNull(limit) {
                    repeatActions(actions, replayer) { failed, reason ->
                        if (options.heal) heal(healingBrief(recorded.scenario, actions, failed, reason), toolSets, credentials, failed + 1) else null
                    }
                }
                if (summary == null) ReportRecorder.endRun("failed", error = "Timed out after ${options.timeoutSeconds} s")
                else ReportRecorder.endRun("completed", finalOutput = summary)
            }
            currentJob = job
            try {
                job.await()
                "Replay finished"
            } catch (e: CancellationException) {
                ReportRecorder.endRun("stopped")
                currentCoroutineContext().ensureActive()
                "Replay stopped"
            } catch (e: Exception) {
                ReportRecorder.endRun("failed", error = e.message)
                "Replay failed: ${e.message}"
            } finally {
                currentJob = null
            }
        }
    }

    /** Goes on with a replay from [step], on the screen where it stopped. Returns the agent's summary of the rest. */
    private suspend fun heal(brief: String, toolSets: List<ToolSet>, credentials: Credentials, step: Int): String {
        ReportRecorder.recordHealing(step)
        val config = config
        val executor = config.model.createExecutor(config.llmMaxAttempts)
        LoopGuard.start()
        try {
            val tools = ToolRegistry { toolSets.forEach { tools(it) } }
            val agent = createAgent(config, executor, SCENARIO_PROMPT + HEALING_RULES, tools, credentials, config.maxAgentIterations)
            // The brief quotes the screen.
            return agent.run(credentials.hide(brief))
        } finally {
            LoopGuard.finish()
            executor.close()
        }
    }

    /**
     * Returns one line per action, in the format of the agent's own summary.
     *
     * @param onFailure gets the index of an action that no longer works and the reason. Returns the summary of
     * that action and the rest, or null to stop there. Not called when the app crashed or did not start.
     */
    private suspend fun repeatActions(
        actions: List<ReplayAction>,
        replayer: Replayer,
        onFailure: suspend (Int, String) -> String?
    ): String = buildString {
        actions.forEachIndexed { i, action ->
            currentCoroutineContext().ensureActive()
            val result = replayer.perform(action)
            ReportRecorder.recordToolCall(ToolCall(action.tool, action.args, result))
            ReportRecorder.captureScreenshot(action.tool)
            val problems = CrashMonitor.poll()
            ReportRecorder.recordProblems(problems)

            val worked = ReplayPlan.succeeded(result) || action.optional
            val reason = problems.firstOrNull()?.let { "the app had a problem: ${it.kind} ${it.detail}" } ?: result.lineSequence().first()
            val passed = worked && problems.isEmpty()
            if (!passed && problems.isEmpty() && action.tool != "startTestingScenario") {
                onFailure(i, reason)?.let {
                    appendLine(it)
                    return@buildString
                }
            }
            appendLine("Step ${i + 1}: ${if (passed) "PASS" else "FAIL"} — $reason")
            if (!passed) return@buildString
        }
    }

    private fun toolSets(credentials: Credentials): List<ToolSet> =
        listOf(MobileTestTools(), WaitTools(), GestureTools(), DialogTools(), StateTools(), DeviceTools(), AppHealthTools()) +
                if (credentials.names.isEmpty()) emptyList() else listOf(SecretTools(credentials))

    /** Opens the report and gets the device ready. Returns what is wrong, with the report closed, or null to go on. */
    private fun prepare(
        goal: String,
        packageName: String,
        steps: List<String>,
        persona: Persona?,
        options: RunOptions,
        mode: String
    ): String? {
        // Before the report starts, because the recording needs to know its device.
        val noDevice = AdbUtils.connect(options.deviceSerial)
        ReportRecorder.startRun(goal, packageName, steps, config, persona?.id, options, mode)
        LoopGuard.start()
        ScreenReader.open()
        val problem = noDevice ?: run {
            CrashMonitor.start(packageName)
            options.setup.apply(packageName)?.let { "Setup: $it" }
        }
        if (problem != null) {
            LoopGuard.finish()
            ReportRecorder.endRun("failed", error = problem)
        }
        return problem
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
        val credentials = Credentials(options.credentials)

        prepare(goal, appPackage, steps, persona, options, if (exploring) "explore" else "scenario")?.let { problem ->
            executor.close()
            return@supervisorScope "Agent failed: $problem"
        }
        val deviceSetup = persona?.let { personaDevice.apply(it, appPackage) }

        // Another persona can mean another language, and so other labels.
        val earlier = ReportRecorder.store.list().filter { it.packageName == appPackage && it.persona == persona?.id }
        val routes = AppMap.of(earlier.take(KNOWN_RUNS))
        val toolRegistry = ToolRegistry {
            toolSets(credentials).forEach { tools(it) }
            if (exploring) tools(ExplorationTools())
            if (routes.isNotEmpty()) tools(KnowledgeTools(routes))
            // A picture cannot be masked, so it would show the model a credential that is on screen.
            if (model.supportsVision && credentials.names.isEmpty()) tools(VisionTools(model, executor, llmParams(config)))
        }

        val agent = createAgent(
            config, executor, if (exploring) EXPLORATION_PROMPT else SCENARIO_PROMPT, toolRegistry, credentials,
            // Looking, acting and checking each cost a request and a tool call, plus room for the findings.
            maxIterations = maxOf(config.maxAgentIterations, (maxActions ?: 0) * 8)
        ) {
            onAgentStarting { eventContext: AgentStartingContext ->
                println("Starting strategy: ${(eventContext.agent as? GraphAIAgent<*, *>)?.strategy?.name ?: eventContext.agent.id}")
            }

            onAgentExecutionFailed { eventContext ->
                println("An error occurred: ${eventContext.error.message}\n${eventContext.error.stackTraceToString()}")
                // A cancelled run is closed as "stopped" by invokeOnCompletion below.
                if (eventContext.error !is CancellationException) {
                    ReportRecorder.endRun("failed", error = eventContext.error.message)
                }
            }

            onAgentCompleted { eventContext ->
                val checked = if (exploring) null else checkVerdicts(goal, eventContext.result?.toString().orEmpty(), config, credentials)
                ReportRecorder.endRun("completed", finalOutput = eventContext.result?.toString())
                resultDeferred.complete(
                    if (eventContext.result != null) {
                        "onAgentFinished: ${checked ?: eventContext.result.toString()}"
                    } else {
                        "Something went wrong."
                    }
                )
            }
        }

        val testScenario = buildString {
            appendLine("Goal: $goal")
            appendLine("App package (use this exact value for startTestingScenario): $appPackage")
            if (credentials.names.isNotEmpty()) appendLine("Credentials, to type with typeSecret by name: ${credentials.names.joinToString()}")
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
            resultDeferred.await()
        } finally {
            LoopGuard.finish()
            currentJob = null
            executor.close()
        }
    }

    /** Has a second model look at a run that passed. Returns the corrected summary when it disputes a step, or null. */
    private suspend fun checkVerdicts(goal: String, summary: String, config: MobileTesterConfig, credentials: Credentials): String? {
        val model = config.verdictModel ?: return null
        val (steps, calls) = ReportRecorder.claims(summary)
        // A step that failed or has no verdict already decides the outcome.
        if (steps.isEmpty() || steps.any { it.verdict != Verdict.PASS }) return null
        val disputes = VerdictCheck.disputes(model, config, goal, steps, calls, credentials)
        ReportRecorder.recordVerdictCheck(model.llm.id, disputes)
        return if (disputes.isEmpty()) null else StepVerdicts.summary(StepVerdicts.dispute(steps, disputes))
    }

    private fun llmParams(config: MobileTesterConfig) = LLMParams(
        temperature = config.llmTemperature.takeIf { config.model.supportsTemperature },
        maxTokens = config.maxOutputTokens ?: config.model.defaultMaxOutputTokens
    )

    /** An agent whose tool and model calls go to the report. [onEvents] adds what is particular to one kind of run. */
    private fun createAgent(
        config: MobileTesterConfig,
        executor: PromptExecutor,
        systemPrompt: String,
        tools: ToolRegistry,
        credentials: Credentials,
        maxIterations: Int,
        onEvents: EventHandlerConfig.() -> Unit = {}
    ): AIAgent<String, String> {
        val model = config.model
        return AIAgent(
            promptExecutor = executor,
            strategy = TestingStrategy.create(
                compressAbove = config.compressionThreshold.takeIf { config.compressHistory && model.supportsCompression },
                parallelTools = config.parallelToolCalls,
                hide = credentials::hide
            ),
            agentConfig = AIAgentConfig(
                prompt = prompt("mobileTester", llmParams(config)) { system(systemPrompt) },
                model = model.llm,
                maxAgentIterations = maxIterations
            ),
            toolRegistry = tools
        ) {
            handleEvents {
                recordCalls()
                onEvents()
            }
        }
    }

    private fun EventHandlerConfig.recordCalls() {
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