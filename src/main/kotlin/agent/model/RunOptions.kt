package agent.model

/** Optional settings of a single run. Unlike [MobileTesterConfig], they do not outlive it. */
data class RunOptions(
    /** Values to mask in the report, the logs and the response. */
    val secrets: List<String> = emptyList()
)
