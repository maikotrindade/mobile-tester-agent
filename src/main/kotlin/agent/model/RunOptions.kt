package agent.model

import agent.assertion.Assertion

/** Optional settings of a single run. Unlike [MobileTesterConfig], they do not outlive it. */
data class RunOptions(
    /** Values to mask in the report, the logs and the response. */
    val secrets: List<String> = emptyList(),
    /** Checked against the recorded run once the agent is done. */
    val assertions: List<Assertion> = emptyList(),
    /** Longest time the agent may work. Null means no limit. */
    val timeoutSeconds: Int? = null,
    val setup: AppSetup = AppSetup()
)
