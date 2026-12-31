package agent.strategy

import agent.reporting.MaestroFlow
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.MessagePart
import kotlinx.serialization.json.Json

/** Shortens old reads of the screen. They are most of a long history, and describe screens that are gone. */
object ScreenHistory {
    private const val REMOVED = "[older screen content removed, call perceiveScreen for the current screen]"
    private val READS = setOf("perceiveScreen", "getScreenDump", "findUiElementsByText")

    /** [messages] with every screen shortened but the last. What was done and how it ended stays. */
    fun trim(messages: List<Message>): List<Message> {
        val screens = messages.flatMap { it.parts }.filterIsInstance<MessagePart.Tool.Result>().filter { shorten(it) != null }
        val latest = screens.lastOrNull() ?: return messages
        return messages.map { message ->
            if (message !is Message.User) message
            else message.copy(parts = message.parts.map { part ->
                if (part is MessagePart.Tool.Result && part !== latest) shorten(part) ?: part else part
            })
        }
    }

    fun size(messages: List<Message>) = messages.sumOf { message ->
        message.parts.sumOf { if (it is MessagePart.Tool.Result) it.output.length else 0 }
    }

    /** Null when [result] holds no screen, or is short already. */
    private fun shorten(result: MessagePart.Tool.Result): MessagePart.Tool.Result? {
        val text = result.parts.singleOrNull() as? MessagePart.Text ?: return null
        val short = shorten(result.tool, text.text) ?: return null
        return result.copy(parts = listOf(text.copy(text = short)))
    }

    /** @param output what a tool returned, as plain text or as a JSON string */
    fun shorten(tool: String, output: String): String? {
        val plain = if (output.startsWith('"')) runCatching { Json.decodeFromString<String>(output) }.getOrNull() else null
        val text = plain ?: output
        val kept = if (tool in READS) text.lineSequence().first().take(MAX_FIRST_LINE) else MaestroFlow.withoutChanges(text)
        val short = "$kept\n$REMOVED"
        if (short.length >= text.length) return null
        return if (plain == null) short else Json.encodeToString(short)
    }

    /** A raw screen dump is one single line. */
    private const val MAX_FIRST_LINE = 120
}
