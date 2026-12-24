package agent.persona

import agent.tool.mobile.test.utils.AdbUtils
import kotlin.math.roundToInt

/** What the phone accepted ([applied]) and what it did not ([skipped]), in words for the agent and the log. */
data class DeviceSetup(val applied: List<String>, val skipped: List<String>)

/**
 * Sets the phone up like a persona's, and puts back what was there before.
 *
 * The phone may be the developer's own, so nothing is changed unless its current value could be read,
 * and [restore] also runs when the JVM shuts down. A JVM killed outright leaves the settings as they are.
 */
class PersonaDevice(private val adb: (List<String>) -> String = { AdbUtils.runAdb(*it.toTypedArray()) }) {
    private val undo = ArrayDeque<List<String>>()

    @Synchronized
    fun apply(persona: Persona, packageName: String): DeviceSetup {
        val applied = mutableListOf<String>()
        val skipped = mutableListOf<String>()

        fun set(label: String, target: String, read: () -> String?, write: (String) -> List<String>) {
            val before = read()
            if (before == null) {
                skipped += label
                return
            }
            if (before != target) {
                undo.addFirst(write(before))
                shell(write(target))
            }
            (if (read() == target) applied else skipped) += label
        }

        set("font size ${(persona.fontScale * 100).roundToInt()}%", persona.fontScale.toString(),
            read = { readSetting("system", "font_scale") { it.toDoubleOrNull()?.toString() } },
            write = { writeSetting("system", "font_scale", it) })

        set(if (persona.darkTheme) "dark theme" else "light theme", if (persona.darkTheme) "yes" else "no",
            read = { NIGHT_MODE.find(shell(listOf("cmd", "uimode", "night")))?.groupValues?.get(1) },
            write = { listOf("cmd", "uimode", "night", it) })

        if (persona.highContrast) {
            set("high contrast text", "1",
                read = { readSetting("secure", "high_text_contrast_enabled") { it } },
                write = { writeSetting("secure", "high_text_contrast_enabled", it) })
        }

        persona.locale?.let { locale ->
            set("app language $locale", locale,
                read = {
                    // The name goes into a command the device shell parses.
                    if (!PACKAGE.matches(packageName)) null
                    else APP_LOCALES.find(shell(listOf("cmd", "locale", "get-app-locales", packageName)))?.groupValues?.get(1)
                },
                write = {
                    listOf("cmd", "locale", "set-app-locales", packageName) +
                            if (it.isEmpty()) emptyList() else listOf("--locales", it)
                })
        }
        return DeviceSetup(applied, skipped)
    }

    /** Puts every changed setting back, last one first. Safe to call twice. */
    @Synchronized
    fun restore() {
        while (undo.isNotEmpty()) shell(undo.removeFirst())
    }

    private fun shell(command: List<String>) = adb(listOf("shell") + command).trim()

    /** [UNSET] when the phone has no value, null when it could not be read or [parse] refuses it. */
    private fun readSetting(space: String, key: String, parse: (String) -> String?): String? {
        val value = shell(listOf("settings", "get", space, key))
        return if (value == UNSET) UNSET else parse(value)?.takeIf { SETTING.matches(it) }
    }

    private fun writeSetting(space: String, key: String, value: String) =
        if (value == UNSET) listOf("settings", "delete", space, key)
        else listOf("settings", "put", space, key, value)

    private companion object {
        const val UNSET = "null"
        val SETTING = Regex("""[\d.]+""")
        val PACKAGE = Regex("""[A-Za-z0-9._]+""")
        // Modes the same command can write back. In any other mode the theme is left alone.
        val NIGHT_MODE = Regex("""Night mode: (yes|no|auto|custom_schedule|custom_bedtime)\s*$""")
        val APP_LOCALES = Regex("""are \[([\w,-]*)]""")
    }
}
