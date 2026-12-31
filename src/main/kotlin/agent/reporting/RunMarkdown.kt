package agent.reporting

import agent.exploration.Findings.plain

/** The run as a page to paste into a pull request or an issue. */
fun ReportManifest.toMarkdown(): String = buildString {
    appendLine("# ${plain(scenario)}: ${outcome ?: status}")
    appendLine()
    appendLine("- **App:** ${plain(packageName)}")
    persona?.let { appendLine("- **Persona:** ${plain(it)}") }
    appendLine("- **Started:** $startedAt")
    durationMs?.let { appendLine("- **Duration:** ${it / 1000} s") }
    model?.let { appendLine("- **Model:** ${plain(it)}") }
    verdictModel?.let { appendLine("- **Verdicts checked by:** ${plain(it)}") }
    appendLine("- **Cost:** ${usage.llmCalls} LLM calls, ${usage.totalTokens} tokens, ${toolCalls.values.sum()} tool calls")
    score?.let { appendLine("- **Score:** ${(it * 100).toInt()}%") }
    healedFrom?.let { appendLine("- **Healed:** the agent took over from step $it") }
    error?.let { appendLine("- **Error:** ${plain(it)}") }

    if (steps.isNotEmpty()) {
        appendLine("\n## Steps\n\n| # | Step | Verdict | Reason |\n|---|---|---|---|")
        steps.forEach { appendLine("| ${it.step} | ${plain(it.text)} | ${it.verdict} | ${plain(it.reason)} |") }
    }
    if (assertions.isNotEmpty()) {
        appendLine("\n## Assertions\n\n| Assertion | Result | Detail |\n|---|---|---|")
        assertions.forEach {
            appendLine("| ${plain(it.id)} | ${if (it.passed) "PASS" else "FAIL"} | ${plain(it.detail)} |")
        }
    }
    if (problems.isNotEmpty()) {
        appendLine("\n## Logged by Android\n")
        problems.forEach { appendLine("- ${plain(it.kind)}: ${plain(it.detail)}") }
    }
    if (findings.isNotEmpty()) {
        appendLine("\n## Findings\n\n| Severity | Finding | Screen | Actual | Expected | Evidence |\n|---|---|---|---|---|---|")
        findings.sortedBy { it.severity }.forEach {
            appendLine("| ${it.severity} | ${plain(it.title)} | ${plain(it.screen)} | ${plain(it.actual)} | ${plain(it.expected)} | ${it.evidence} |")
        }
    }
    if (toolCalls.isNotEmpty()) {
        appendLine("\n## Tool calls\n")
        toolCalls.entries.sortedByDescending { it.value }.forEach { appendLine("- ${plain(it.key)}: ${it.value}") }
    }
}
