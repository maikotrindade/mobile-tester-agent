package server.model

import agent.assertion.Assertions
import agent.model.AppSetup
import agent.model.Credentials
import kotlinx.serialization.Serializable

@Serializable
data class ValidationResult(val valid: Boolean, val errors: List<String>, val warnings: List<String>)

private const val MAX_RELIABLE_STEPS = 10

// The name ends up in `adb shell` commands, so nothing a shell could interpret is allowed.
internal val PACKAGE_NAME = Regex("""[A-Za-z][A-Za-z0-9_-]*(\.[A-Za-z0-9_-]+)+""")
private val CHECK = Regex("""(?i)\b(verify|check|confirm|assert|ensure|expect|visible|shown|displayed)""")
private val OPENS_APP = Regex("""(?i)\b(open|launch|start) the app\b""")

/** What is wrong with the options that every kind of run takes. */
internal fun runErrors(setup: AppSetup, timeoutSeconds: Int?): List<String> = buildList {
    setup.grantPermissions.filterNot(AppSetup.PERMISSION::matches).forEach { add("Invalid permission: $it") }
    if (timeoutSeconds != null && timeoutSeconds <= 0) add("timeoutSeconds must be a positive number")
}

/** Checks a scenario without a device or an LLM. Errors stop a run; warnings only predict trouble. */
fun AgentRequest.validate(): ValidationResult {
    val errors = buildList {
        if (goal.isBlank()) add("Missing goal")
        if (packageName.isBlank()) add("Missing packageName")
        else if (!PACKAGE_NAME.matches(packageName)) add("Invalid packageName: $packageName")
        if (steps.isEmpty()) add("Missing steps")
        addAll(runErrors(setup, timeoutSeconds))
        addAll(Credentials.errors(credentials, texts = steps + goal))
        steps.forEachIndexed { i, step -> if (step.isBlank()) add("Step ${i + 1} is blank") }
        addAll(Assertions.validate(assertions))
    }
    val warnings = buildList {
        if (errors.isNotEmpty()) return@buildList
        if (steps.size > MAX_RELIABLE_STEPS) {
            add("${steps.size} steps: long runs lose track of the current step, so consider splitting the scenario")
        }
        if (!CHECK.containsMatchIn(steps.last())) add("The last step checks nothing; end on a visible result")
        if (OPENS_APP.containsMatchIn(steps.first())) add("Step 1 opens the app, but it is already open when step 1 begins")
    }
    return ValidationResult(errors.isEmpty(), errors, warnings)
}
