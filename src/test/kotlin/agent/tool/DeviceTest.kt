package agent.tool

import agent.tool.mobile.test.utils.Device
import kotlin.test.Test
import kotlin.test.assertEquals

class DeviceTest {

    @Test
    fun `reads serial, state and model, and skips everything else`() {
        val output = """
            * daemon not running; starting now at tcp:5037
            * daemon started successfully
            List of devices attached
            emulator-5554          device product:sdk_gphone64 model:Pixel_9_Pro device:emu64xa transport_id:1
            192.168.1.5:5555       offline transport_id:2
            R58M                   unauthorized usb:1-2 transport_id:3
            ABC                    no permissions (missing udev rules); see [http://developer.android.com]

        """.trimIndent()

        val devices = Device.parse(output)

        assertEquals(
            listOf(
                Device("emulator-5554", "device", "Pixel 9 Pro"),
                Device("192.168.1.5:5555", "offline"),
                Device("R58M", "unauthorized"),
                Device("ABC", "no permissions")
            ),
            devices
        )
        assertEquals(listOf("emulator-5554"), devices.filter { it.online }.map { it.serial })
    }
}
