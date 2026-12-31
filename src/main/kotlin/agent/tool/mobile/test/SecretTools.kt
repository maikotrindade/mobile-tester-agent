package agent.tool.mobile.test

import agent.model.Credentials
import agent.tool.mobile.test.utils.TextInput
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

/** Types values the model must not see. */
class SecretTools(private val credentials: Credentials) : ToolSet {
    @Tool
    @LLMDescription(
        "Type a credential into a field, replacing what it holds. You give its name, never its value. " +
                "Returns 'OK: typed <name> into ...', 'NOT_FOUND: ...', 'AMBIGUOUS: ...' or 'ERROR: ...'. " +
                "Wherever the value is on screen, you see its name in angle brackets instead."
    )
    fun typeSecret(
        @LLMDescription("The field: a ref from perceiveScreen ('@e5'), or a text, content-desc, or resource-id fragment. Required.")
        fieldSelector: String = "",
        @LLMDescription("Name of the credential, exactly as listed in the user message. Required.")
        name: String = "",
        @LLMDescription("Attribute to match on: 'text', 'content-desc', 'resource-id', or 'any' (default).")
        selectorType: String = "any"
    ): String {
        if (fieldSelector.isBlank()) return "ERROR: typeSecret requires a non-empty 'fieldSelector'"
        val value = credentials[name]
            ?: return "ERROR: there is no credential named '$name'. Available: ${credentials.names.joinToString().ifEmpty { "none" }}"
        val result = TextInput.type(fieldSelector, value, selectorType)
        // This message quotes a character of the value.
        if (result.startsWith("ERROR: cannot type")) return "ERROR: $name has a character the device cannot type. Nothing was typed."
        return credentials.hide(SHOWN.replace(result, ", but the field shows something else"))
    }

    private companion object {
        /** An app may reformat the value ("1234 5678"), and then hiding it by comparison does not work. */
        val SHOWN = Regex(""", but the field shows '.*?'(?=\n|$)""", RegexOption.DOT_MATCHES_ALL)
    }
}
