package agent.strategy

import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.ReceivedToolResults
import ai.koog.agents.core.dsl.extension.nodeExecuteTools
import ai.koog.agents.core.dsl.extension.nodeLLMCompressHistory
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResults
import ai.koog.agents.core.dsl.extension.onTextMessage
import ai.koog.agents.core.dsl.extension.onToolCalls
import ai.koog.prompt.message.MessagePart

object TestingStrategy {
    private const val CHARS_PER_TOKEN = 4

    /** Trimming that ends just under the threshold would be needed again on the next turn. */
    private const val ENOUGH = 0.75

    private class Trimmed(val results: ReceivedToolResults, val enough: Boolean)

    /**
     * @param compressAbove token usage above which old screens are shortened and, when that frees too little,
     * the history is summarized. Null to never change the history.
     * @param hide applied to every tool result before the model gets it
     */
    fun create(compressAbove: Int?, parallelTools: Boolean, hide: (String) -> String = { it }) = strategy<String, String>("TestingStrategy") {
        val nodeCallLLM by nodeLLMRequest()
        val nodeExecuteToolMultiple by nodeExecuteTools(parallel = parallelTools)
        val nodeHideSecrets by node<ReceivedToolResults, ReceivedToolResults> { it.hiding(hide) }
        val nodeSendToolResultMultiple by nodeLLMSendToolResults()
        // Changing history costs the provider's prompt cache, so it happens only above the threshold, like compression.
        val nodeTrimScreens by node<ReceivedToolResults, Trimmed> { results ->
            llm.writeSession {
                val before = ScreenHistory.size(prompt.messages)
                prompt = prompt.withMessages { ScreenHistory.trim(it) }
                val saved = (before - ScreenHistory.size(prompt.messages)) / CHARS_PER_TOKEN
                Trimmed(results, prompt.latestTokenUsage - saved <= (compressAbove ?: 0) * ENOUGH)
            }
        }
        val nodeCompressHistory by nodeLLMCompressHistory<ReceivedToolResults>()

        edge(nodeStart forwardTo nodeCallLLM)

        // Tool-call edges come first: a reply can hold both text and tool calls, and the first match wins.
        edge(
            (nodeCallLLM forwardTo nodeExecuteToolMultiple)
                    onToolCalls { true }
        )

        edge(
            (nodeCallLLM forwardTo nodeFinish)
                    onTextMessage { true }
        )

        edge(nodeExecuteToolMultiple forwardTo nodeHideSecrets)

        edge(
            (nodeHideSecrets forwardTo nodeTrimScreens)
                    onCondition { llm.readSession { compressAbove != null && prompt.latestTokenUsage > compressAbove } }
        )

        edge(
            (nodeTrimScreens forwardTo nodeSendToolResultMultiple)
                    onCondition { it.enough }
                    transformed { it.results }
        )

        edge(
            (nodeTrimScreens forwardTo nodeCompressHistory)
                    onCondition { !it.enough }
                    transformed { it.results }
        )

        edge(nodeCompressHistory forwardTo nodeSendToolResultMultiple)

        edge(
            (nodeHideSecrets forwardTo nodeSendToolResultMultiple)
                    onCondition { llm.readSession { compressAbove == null || prompt.latestTokenUsage <= compressAbove } }
        )

        edge(
            (nodeSendToolResultMultiple forwardTo nodeExecuteToolMultiple)
                    onToolCalls { true }
        )

        edge(
            (nodeSendToolResultMultiple forwardTo nodeFinish)
                    onTextMessage { true }
        )
    }

    private fun ReceivedToolResults.hiding(hide: (String) -> String) = copy(toolResults.map { result ->
        result.copy(
            output = hide(result.output),
            parts = result.parts?.map { if (it is MessagePart.Text) it.copy(text = hide(it.text)) else it }
        )
    })
}
