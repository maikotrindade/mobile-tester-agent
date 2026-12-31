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
    val setup: AppSetup = AppSetup(),
    /** Device to run on. Null prefers an emulator, then the first one that is online. */
    val deviceSerial: String? = null,
    /** Values the agent types by name, without seeing them. */
    val credentials: Map<String, String> = emptyMap(),
    /** Only for a replay: the agent takes over from the first action that no longer works. */
    val heal: Boolean = false
) {
    /** Everything the report, the logs and the response must not show. */
    val masked: List<String> get() = secrets + credentials.values
}
