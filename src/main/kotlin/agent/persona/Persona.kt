package agent.persona

import kotlinx.serialization.Serializable

/**
 * Someone the app has to work for, and how their phone is set up.
 *
 * @property goal what they want from the app when a run gives no goal of its own.
 * @property locale language of the app under test, as a BCP 47 tag. Null keeps the current one.
 */
@Serializable
data class Persona(
    val id: String,
    val name: String,
    val profile: String,
    val goal: String,
    val fontScale: Double = 1.0,
    val darkTheme: Boolean = false,
    val highContrast: Boolean = false,
    val locale: String? = null
)

object Personas {
    val all = listOf(
        Persona(
            id = "first-timer", name = "Sam",
            profile = "Installed the app a minute ago, reads the screen before tapping, gives up when a word is unclear.",
            goal = "Understand what the app is for and finish its main task without help."
        ),
        Persona(
            id = "large-text", name = "Rosa",
            profile = "71, low vision, uses the largest font size, scrolls slowly and looks for clear labels.",
            goal = "Read every screen on the way to the main task and finish it without zooming.",
            fontScale = 2.0, highContrast = true
        ),
        Persona(
            id = "in-a-hurry", name = "Dev",
            profile = "24, skips every text, taps the first button that looks right, keeps the phone in dark theme.",
            goal = "Reach the main feature as fast as possible, skipping whatever is optional.",
            darkTheme = true
        ),
        Persona(
            id = "right-to-left", name = "Noor",
            profile = "38, reads Arabic, expects text, icons and arrows to run from right to left.",
            goal = "Finish the main task and check that every screen is translated and mirrored.",
            fontScale = 1.15, locale = "ar-EG"
        ),
        Persona(
            id = "long-words", name = "Jürgen",
            profile = "46, reads German, whose long words break tight layouts, notices every cut-off label.",
            goal = "Go through the main screens and settings and check that every label fits.",
            fontScale = 1.3, locale = "de-DE"
        ),
        Persona(
            id = "edge-cases", name = "Mina",
            profile = "33, software tester, types accents, emoji and very long text, presses Back at the wrong moment.",
            goal = "Finish the main task, then try to break each form with odd input."
        )
    )

    fun find(id: String): Persona? = all.find { it.id == id }
}
