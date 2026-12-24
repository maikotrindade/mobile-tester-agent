package agent.persona

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Answers like the phone's shell, and remembers what was set. */
private class FakePhone(
    val settings: MutableMap<String, String> = mutableMapOf("font_scale" to "1.0"),
    var night: String = "auto",
    var locales: String? = ""
) {
    val writes = mutableListOf<String>()

    fun run(args: List<String>): String {
        val command = args.drop(1)
        val line = command.joinToString(" ")
        val isRead = " get " in " $line " || "get-app-locales" in line || line == "cmd uimode night"
        if (!isRead) writes += line
        return when {
            line.startsWith("settings get") -> settings[command[3]] ?: "null"
            line.startsWith("settings put") -> "".also { settings[command[3]] = command[4] }
            line.startsWith("settings delete") -> "Deleted 1 rows".also { settings.remove(command[3]) }
            line == "cmd uimode night" -> "Night mode: $night"
            line.startsWith("cmd uimode night") -> "Night mode: ${command[3]}".also { night = command[3] }
            line.startsWith("cmd locale get") -> locales?.let { "Locales for app for user 0 are [$it]" } ?: "cmd: Can't find service: locale"
            line.startsWith("cmd locale set") -> "".also { locales = command.getOrElse(5) { "" } }
            else -> error("unexpected command: $line")
        }
    }

    fun state() = Triple(settings.toMap(), night, locales)
}

class PersonaDeviceTest {
    private val persona = Persona(
        id = "p", name = "P", profile = "", goal = "",
        fontScale = 2.0, darkTheme = true, highContrast = true, locale = "ar-EG"
    )

    @Test
    fun `applies every setting, then puts back exactly what was there`() {
        val phone = FakePhone()
        val before = phone.state()
        val device = PersonaDevice(phone::run)

        val setup = device.apply(persona, "com.example.app")

        assertEquals(listOf("font size 200%", "dark theme", "high contrast text", "app language ar-EG"), setup.applied)
        assertEquals(emptyList(), setup.skipped)
        assertEquals(Triple(mapOf("font_scale" to "2.0", "high_text_contrast_enabled" to "1"), "yes", "ar-EG"), phone.state())

        device.restore()
        assertEquals(before, phone.state())

        val writes = phone.writes.size
        device.restore()
        assertEquals(writes, phone.writes.size, "a second restore must not write")
    }

    @Test
    fun `leaves alone what cannot be read back`() {
        val phone = FakePhone(settings = mutableMapOf("font_scale" to "error: closed"), night = "unknown", locales = null)
        val setup = PersonaDevice(phone::run).apply(persona.copy(highContrast = false), "com.example.app")
        assertEquals(listOf("font size 200%", "dark theme", "app language ar-EG"), setup.skipped)
        assertEquals(emptyList(), phone.writes)
    }

    @Test
    fun `writes nothing when the phone already matches`() {
        val phone = FakePhone(night = "no")
        PersonaDevice(phone::run).apply(Persona("p", "P", "", ""), "com.example.app")
        assertEquals(emptyList(), phone.writes)
    }

    @Test
    fun `never puts an unsafe package name in a shell command`() {
        val phone = FakePhone()
        val setup = PersonaDevice(phone::run).apply(persona, "app; reboot")
        assertTrue("app language ar-EG" in setup.skipped)
        assertTrue(phone.writes.none { "reboot" in it })
    }

    @Test
    fun `names the font size without a rounding error`() {
        val setup = PersonaDevice(FakePhone()::run).apply(Persona("p", "P", "", "", fontScale = 1.15), "com.example.app")
        assertTrue("font size 115%" in setup.applied)
    }

    @Test
    fun `personas have unique ids that can be found`() {
        assertEquals(Personas.all.size, Personas.all.map { it.id }.toSet().size)
        assertNotNull(Personas.find("large-text"))
        assertNull(Personas.find("nobody"))
    }
}
