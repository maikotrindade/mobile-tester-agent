package agent.reporting

/**
 * Masks secrets before anything is written to disk or printed.
 *
 * Three sources: values the caller declares, text typed into a password-like field, and
 * `key: value` pairs or URL queries that look like credentials.
 */
class Redactor(secrets: Collection<String> = emptyList()) {
    private var known = secrets.filter { it.isNotBlank() }.sortedByDescending { it.length }

    fun redact(text: String): String {
        var out = text
        known.forEach { out = out.replace(it, MASK) }
        out = AUTHORIZATION.replace(out, "$1$MASK")
        out = KEY_VALUE.replace(out, "$1$MASK")
        return URL_QUERY.replace(out, "$1$MASK")
    }

    /** Masks a call, and remembers what was typed into a secret field so later text is masked too. */
    fun redact(call: ToolCall): ToolCall {
        val typed = call.args["text"].orEmpty()
        val isSecret = call.name == "inputText" && typed.isNotBlank() &&
                SECRET_FIELD.containsMatchIn(call.args["fieldSelector"].orEmpty() + ' ' + call.result.substringAfter("' into '", ""))
        // Short values are common words or digits: masking them everywhere would ruin the report.
        if (isSecret && typed.length >= MIN_LEARNED_LENGTH && typed !in known) {
            known = (known + typed).sortedByDescending { it.length }
        }
        val args = if (isSecret) call.args + ("text" to MASK) else call.args
        val result = if (isSecret) call.result.replace("'$typed'", "'$MASK'").replace("\"$typed\"", "\"$MASK\"") else call.result
        return call.copy(args = args.mapValues { redact(it.value) }, result = redact(result))
    }

    companion object {
        const val MASK = "<redacted>"
        private const val MIN_LEARNED_LENGTH = 6

        private val SECRET_FIELD = Regex(
            """(?i)passw|passcode|passphrase|pwd|secret|token|cvv|cvc|(?<![a-z])(?:pin|otp)(?![a-z])"""
        )
        private val AUTHORIZATION = Regex("""(?i)(\bauthorization\s*[:=]\s*)[^\r\n"'\\]+""")
        private val KEY_VALUE = Regex(
            """(?i)(\b(?:api[_-]?key|token|secret|password)\s*[:=]\s*)(?!<redacted>)[^\s,;"'\\{}\[\]]+"""
        )
        private val URL_QUERY = Regex("""(\b[a-zA-Z][a-zA-Z0-9+.-]*://[^\s"'?#\\]+\?)[^\s"'#\\]+""")
    }
}
