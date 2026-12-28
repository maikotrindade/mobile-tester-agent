package agent

import agent.executor.ModelProvider
import agent.tool.mobile.test.utils.Device
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class SetupChecksTest {
    private val phone = Device("phone", "device", "Pixel 6")
    private val emulator = Device("emulator-5554", "device")

    @Test
    fun `a model needs a key, unless it runs locally`() {
        val google = ModelProvider.entries.first { it.id == "google" }
        val ollama = ModelProvider.entries.first { it.id == "ollama" }
        assertEquals(true, SetupChecks.model(google) { "env" }.ok)
        assertEquals(true, SetupChecks.model(ollama) { null }.ok)
        val missing = SetupChecks.model(google) { null }
        assertEquals(false, missing.ok)
        assertContains(missing.detail, "GEMINI_API_KEY")
    }

    @Test
    fun `names the device a run would use`() {
        assertEquals("emulator-5554", SetupChecks.device(listOf(phone, emulator), null).detail)
        assertEquals("phone, Pixel 6", SetupChecks.device(listOf(phone, emulator), "phone").detail)
    }

    @Test
    fun `says what to do when no device can be used`() {
        fun problem(wanted: String?, vararg devices: Device) = SetupChecks.device(devices.toList(), wanted).also { assertEquals(false, it.ok) }.detail
        assertContains(problem(null), "No device")
        assertContains(problem("phone", emulator), "phone is not connected")
        assertContains(problem(null, phone.copy(state = "unauthorized")), "USB debugging request")
        assertContains(problem("phone", emulator, phone.copy(state = "offline")), "offline")
    }
}
