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
    /**
     * @param compressAbove token usage that triggers history compression, or null to never compress
     * @param hide applied to every tool result before the model gets it
     */
    fun create(compressAbove: Int?, parallelTools: Boolean, hide: (String) -> String = { it }) = strategy<String, String>("TestingStrategy") {
        val nodeCallLLM by nodeLLMRequest()
        val nodeExecuteToolMultiple by nodeExecuteTools(parallel = parallelTools)
        val nodeHideSecrets by node<ReceivedToolResults, ReceivedToolResults> { it.hiding(hide) }
        val nodeSendToolResultMultiple by nodeLLMSendToolResults()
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
            (nodeHideSecrets forwardTo nodeCompressHistory)
                    onCondition { llm.readSession { compressAbove != null && prompt.latestTokenUsage > compressAbove } }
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
