package agent

import agent.executor.ApiKeys
import agent.executor.ModelProvider
import agent.reporting.ReportRecorder
import agent.tool.mobile.test.utils.AdbUtils
import agent.tool.mobile.test.utils.Device
import kotlinx.serialization.Serializable
import java.io.IOException

/** One thing a run needs. When it is missing, [detail] says what to do. */
@Serializable
data class SetupCheck(val name: String, val ok: Boolean, val detail: String)

@Serializable
data class SetupReport(val ready: Boolean, val checks: List<SetupCheck>)

/** Finds out why a run would not work, without starting one or calling a model. */
object SetupChecks {

    fun run(packageName: String?, deviceSerial: String?): SetupReport {
        val checks = buildList {
            add(model(MobileTestAgent.currentConfig.model.provider, ApiKeys::source))
            add(reports())
            val devices = try {
                AdbUtils.listDevices()
            } catch (e: IOException) {
                add(SetupCheck("device", false, "adb could not be run. Install Android Platform Tools and put adb on PATH"))
                return@buildList
            }
            add(device(devices, deviceSerial))
            val target = Device.choose(devices, deviceSerial)
            if (packageName != null && target != null) add(app(packageName, target.serial))
        }
        return SetupReport(checks.all { it.ok }, checks)
    }

    fun model(provider: ModelProvider, keySource: (ModelProvider) -> String?): SetupCheck {
        val source = keySource(provider)
        return when {
            provider.keyEnv == null -> SetupCheck("model", true, "${provider.label} needs no key")
            source == null -> SetupCheck("model", false, "No API key for ${provider.label}. Add it in Settings or set ${provider.keyEnv} in .env")
            else -> SetupCheck("model", true, "${provider.label} key found. It is not checked with the provider")
        }
    }

    fun device(devices: List<Device>, wanted: String?): SetupCheck {
        Device.choose(devices, wanted)?.let { return SetupCheck("device", true, listOfNotNull(it.serial, it.model).joinToString(", ")) }
        val problem = when (devices.firstOrNull { wanted == null || it.serial == wanted }?.state) {
            null -> if (wanted == null) "No device. Start an emulator, or plug in a phone with USB debugging on" else "$wanted is not connected"
            "unauthorized", "authorizing" -> "Unlock the phone and accept the USB debugging request"
            "offline" -> "The device is offline. Reconnect it, or restart the emulator"
            "no permissions" -> "This user may not use the USB device. On Linux, add udev rules for it"
            else -> "The device is not ready for tests. Restart it"
        }
        return SetupCheck("device", false, problem)
    }

    /** The recorder refuses to load without a folder, and says why. */
    private fun reports(): SetupCheck = try {
        val folder = ReportRecorder.store.root
        val existing = generateSequence(folder) { it.parentFile }.first { it.exists() }
        if (existing.isDirectory && existing.canWrite()) SetupCheck("reports", true, folder.path)
        else SetupCheck("reports", false, "Cannot write to $existing. Check HOME_PATH in .env")
    } catch (e: LinkageError) {
        SetupCheck("reports", false, "Set HOME_PATH in .env to a folder for reports")
    }

    private fun app(packageName: String, serial: String): SetupCheck {
        val installed = AdbUtils.runAdbOn(serial, "shell", "pm", "path", packageName).startsWith("package:")
        return SetupCheck("app", installed, if (installed) "$packageName is installed" else "$packageName is not installed on $serial")
    }
}
