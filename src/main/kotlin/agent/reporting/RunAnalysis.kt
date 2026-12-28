package agent.reporting

import kotlinx.serialization.Serializable

/** A step or an assertion whose verdict differs. [before] or [after] is null when only one run has it. */
@Serializable
data class CheckChange(val check: String, val before: Verdict?, val after: Verdict?)

/** What changed from [baseline] to [current]. Every delta is current minus baseline. */
@Serializable
data class RunComparison(
    val baseline: RunSummary,
    val current: RunSummary,
    /** The baseline passed and the current run did not, or a check that passed no longer does. */
    val regressed: Boolean,
    val changes: List<CheckChange>,
    val durationMsDelta: Long?,
    val totalTokensDelta: Int,
    val toolCallsDelta: Map<String, Int>,
    val scoreDelta: Double?
)

fun compareRuns(baseline: ReportManifest, current: ReportManifest): RunComparison {
    val before = baseline.checks()
    val after = current.checks()
    val changes = (before.keys + after.keys)
        .filter { before[it] != after[it] }
        .map { CheckChange(it, before[it], after[it]) }
    return RunComparison(
        baseline = baseline.summary(),
        current = current.summary(),
        regressed = (baseline.outcome == Outcome.PASSED && current.outcome != Outcome.PASSED) ||
                changes.any { it.before == Verdict.PASS && it.after != null },
        changes = changes,
        durationMsDelta = delta(baseline.durationMs, current.durationMs) { a, b -> b - a },
        totalTokensDelta = current.usage.totalTokens - baseline.usage.totalTokens,
        toolCallsDelta = (baseline.toolCalls.keys + current.toolCalls.keys)
            .associateWith { (current.toolCalls[it] ?: 0) - (baseline.toolCalls[it] ?: 0) }
            .filterValues { it != 0 },
        scoreDelta = delta(baseline.score, current.score) { a, b -> b - a }
    )
}

private fun <T : Any> delta(before: T?, after: T?, minus: (T, T) -> T): T? =
    if (before == null || after == null) null else minus(before, after)

/** Keyed by text, not by number, so a step added in between does not shift the ones after it. */
private fun ReportManifest.checks(): Map<String, Verdict> = buildMap {
    steps.groupBy { it.text }.forEach { (text, same) ->
        same.forEachIndexed { i, step ->
            put("Step: $text" + if (i > 0) " (${i + 1})" else "", step.verdict)
        }
    }
    assertions.forEach { put("Assertion: ${it.id}", if (it.passed) Verdict.PASS else Verdict.FAIL) }
}

/** How the finished runs of a scenario behave over time. Replays are left out: they do not test the agent. */
@Serializable
data class RunTrend(
    /** Share of the runs that passed, or null without runs. */
    val passRate: Double?,
    /** How often a run passed right after one that did not, or the reverse. Many flips mean a flaky test. */
    val flips: Int,
    val medianDurationMs: Long?,
    val medianTotalTokens: Int?,
    /** Oldest first. */
    val runs: List<RunSummary>
)

fun trendOf(newestFirst: List<RunSummary>): RunTrend {
    val runs = newestFirst.filter { it.outcome != null && it.mode != "replay" }.reversed()
    val passed = runs.map { it.outcome == Outcome.PASSED }
    return RunTrend(
        passRate = if (runs.isEmpty()) null else passed.count { it }.toDouble() / runs.size,
        flips = passed.zipWithNext().count { (a, b) -> a != b },
        medianDurationMs = runs.mapNotNull { it.durationMs }.median(),
        medianTotalTokens = runs.map { it.totalTokens }.median(),
        runs = runs
    )
}

/** The lower of the two middle values when there is an even number of them. */
private fun <T : Comparable<T>> List<T>.median(): T? = sorted().getOrNull((size - 1) / 2)
