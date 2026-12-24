package agent.tool.mobile.health

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoopGuardTest {
    @BeforeTest fun start() = LoopGuard.start()
    @AfterTest fun finish() = LoopGuard.finish()

    private fun screen(text: String, clock: String = "10:00") = LoopGuard.onScreen(
        """<hierarchy><node package="com.android.systemui" text="$clock"/><node package="app" text="$text"/></hierarchy>"""
    )

    private fun act(times: Int, text: String = "home") = repeat(times) {
        assertNull(LoopGuard.refuse())
        screen(text, clock = "10:0$it")
    }

    @Test
    fun `warns once, then stops`() {
        screen("home")
        act(LoopGuard.WARN_AFTER)
        assertContains(assertNotNull(LoopGuard.refuse()), "LOOP")
        act(LoopGuard.STOP_AFTER - LoopGuard.WARN_AFTER)
        assertContains(assertNotNull(LoopGuard.refuse()), "STOP")
        assertTrue(LoopGuard.stopped)
    }

    @Test
    fun `a new screen starts the count again`() {
        screen("home")
        act(LoopGuard.WARN_AFTER - 1)
        act(1, text = "details")
        act(LoopGuard.WARN_AFTER - 1)
        assertNull(LoopGuard.refuse())
    }

    @Test
    fun `reading the same screen many times is not a loop`() {
        repeat(30) { screen("home") }
        assertNull(LoopGuard.refuse())
    }

    @Test
    fun `does nothing outside a run`() {
        screen("home")
        act(LoopGuard.WARN_AFTER)
        LoopGuard.finish()
        assertNull(LoopGuard.refuse())
        assertFalse(LoopGuard.stopped)
    }
}
