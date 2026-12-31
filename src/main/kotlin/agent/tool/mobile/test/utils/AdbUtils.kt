package agent.tool.mobile.test.utils

import agent.tool.mobile.health.LoopGuard
import java.io.IOException

object AdbUtils {
    /** Serial of the device targeted for this test session. Set by connectDevice(). */
    var targetSerial: String? = null

    /** Serial the current run asked for. Null lets connectDevice() choose. */
    private var requestedSerial: String? = null

    /**
     * Runs an adb command with the given arguments, targeting [targetSerial] when set.
     * This ensures commands go to the right device when multiple are attached.
     */
    fun runAdb(vararg args: String): String {
        // Taps, swipes, text and keys all go through `input`: the one place to stop a looping agent.
        if (args.getOrNull(0) == "shell" && args.getOrNull(1)?.substringBefore(' ') == "input") {
            LoopGuard.refuse()?.let { return it }
        }
        return runAdbOn(targetSerial, *args)
    }

    /** Starts an adb command that keeps running, on [targetSerial] when set. Its error output is dropped. */
    fun startAdb(vararg args: String): Process =
        ProcessBuilder(listOf("adb") + targetSerial?.let { listOf("-s", it) }.orEmpty() + args)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()

    /** Runs adb on [serial] and leaves the device of the current run alone. */
    fun runAdbOn(serial: String?, vararg args: String): String {
        return try {
            val cmd = buildList {
                add("adb")
                serial?.let { add("-s"); add(it) }
                addAll(args.toList())
            }
            val process = ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            process.waitFor()
            output.trim()
        } catch (e: Exception) {
            "Error running adb ${args.joinToString(" ")}: ${e.message}"
        }
    }

    /** The screen of the target device as a PNG, or null when it could not be captured. */
    fun screenshot(): ByteArray? = try {
        val process = ProcessBuilder(listOf("adb") + targetSerial?.let { listOf("-s", it) }.orEmpty() + listOf("exec-out", "screencap", "-p"))
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val png = process.inputStream.readBytes()
        png.takeIf { process.waitFor() == 0 && it.isNotEmpty() }
    } catch (_: IOException) {
        null
    }

    /**
     * Gets the list of connected adb devices.
     *
     * @return A pair containing the raw output and a list of device identifiers.
     */
    fun getDevices(): Pair<String, List<String>> {
        val process = ProcessBuilder("adb", "devices").redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor()
        val devices = output.lines()
            .drop(1)
            .filter { it.isNotBlank() && !it.contains("List of devices attached") }
        return output to devices
    }

    /** Every device adb knows, whether it can be used or not. Throws when adb cannot be run. */
    fun listDevices(): List<Device> {
        val process = ProcessBuilder("adb", "devices", "-l").redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        process.waitFor()
        return Device.parse(output)
    }

    /** Targets [serial], or the usual choice when null. Returns why no device can be used, or null when one can. */
    fun connect(serial: String?): String? {
        requestedSerial = serial
        return connectDevice().takeIf { it.startsWith("No devices") || it.startsWith("Failed") || it.startsWith("Error") }
    }

    /**
     * Connects to a device, handling offline devices by restarting the adb server.
     *
     * @return A string summarizing the connection status.
     */
    fun connectDevice(): String {
        return try {
            var (output, devices) = getDevices()
            requestedSerial?.let { serial ->
                if ("$serial\tdevice" !in devices) return "Error connecting to device: $serial is not online"
                targetSerial = serial
                return "Targeting: $serial"
            }
            val offlineDevices = devices.filter { it.contains("offline") }
            if (offlineDevices.isNotEmpty()) {
                ProcessBuilder("adb", "kill-server").start().waitFor()
                ProcessBuilder("adb", "start-server").start().waitFor()
                Thread.sleep(1500)
                val result = getDevices()
                output = result.first
                devices = result.second
            }
            if (output.contains("List of devices attached")) {
                if (devices.isEmpty()) {
                    "No devices connected."
                } else {
                    val offline = devices.filter { it.contains("offline") }
                    val online = devices.filter { it.contains("device") && !it.contains("offline") }
                    // Pin the target: prefer emulator, otherwise first online device.
                    targetSerial = (online.firstOrNull { it.startsWith("emulator") } ?: online.firstOrNull())
                        ?.split("\t")?.first()
                    buildString {
                        if (online.isNotEmpty()) append("Connected devices:\n${online.joinToString("\n")}\n")
                        if (offline.isNotEmpty()) append("Devices offline (check connection):\n${offline.joinToString("\n")}")
                        targetSerial?.let { append("\nTargeting: $it") }
                    }.trim()
                }
            } else {
                "Failed to get device list: $output"
            }
        } catch (e: Exception) {
            "Error connecting to device: ${e.message}"
        }
    }

    /**
     * Gathers and returns detailed information about the connected device.
     *
     * @return A formatted string with device information, or an error message.
     */
    /**
     * Returns the package name of the current foreground activity, or null if it can't be read.
     */
    fun foregroundPackage(): String? {
        // Try several sources — Android exposes the focused app in different places
        // and `dumpsys activity top` can briefly still show the launcher mid-transition.
        val focus = runAdb("shell", "dumpsys", "window")
        Regex("mCurrentFocus=.*?\\s+([a-zA-Z0-9_.]+)/").find(focus)?.groups?.get(1)?.value?.let { return it }
        Regex("mFocusedApp=.*?\\s+([a-zA-Z0-9_.]+)/").find(focus)?.groups?.get(1)?.value?.let { return it }
        val top = runAdb("shell", "dumpsys", "activity", "top")
        return Regex("ACTIVITY\\s+([a-zA-Z0-9_.]+)/").findAll(top).lastOrNull()?.groups?.get(1)?.value
    }

    /** True if at least one process for [packageName] is alive on the device. */
    private fun isProcessRunning(packageName: String): Boolean {
        val out = runAdb("shell", "pidof", packageName)
        return out.isNotBlank() && !out.contains("Error") && out.trim().all { it.isDigit() || it == ' ' }
    }

    /**
     * Launches an app by package on its first screen, then verifies it reached the foreground.
     * Polls for up to ~6s; if the process is alive but foreground detection still races
     * (common on the Pixel launcher transition), treat it as success rather than a false alarm.
     */
    fun launchAndVerify(packageName: String): String {
        val launch = launchCleared(packageName) ?: runAdb(
            "shell", "monkey", "-p", packageName,
            "-c", "android.intent.category.LAUNCHER", "1"
        )
        if (launch.contains("Error") || launch.contains("No activities")) {
            return "ERROR: failed to launch '$packageName': $launch"
        }
        repeat(6) {
            Thread.sleep(1000)
            if (foregroundPackage() == packageName) {
                return "OK: launched $packageName (foreground confirmed)"
            }
        }
        if (isProcessRunning(packageName)) {
            return "OK: launched $packageName (process running; foreground check inconclusive)"
        }
        val fg = foregroundPackage() ?: "unknown"
        return "ERROR: launched '$packageName' but foreground is '$fg' after retry"
    }

    /**
     * Starts the app with a cleared task (NEW_TASK | CLEAR_TASK). A screen of another package on top of the
     * app's own, such as a browser tab, survives a force-stop, and monkey would bring it back to the front.
     * Returns null when the app has no single launcher activity.
     */
    private fun launchCleared(packageName: String): String? {
        val activity = runAdb(
            "shell", "cmd", "package", "resolve-activity", "--brief", "-c", "android.intent.category.LAUNCHER", packageName
        ).lines().last().trim()
        if (!activity.startsWith("$packageName/")) return null
        return runAdb(
            "shell", "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
                    "-f 0x10008000 -n ${TextInput.shellQuote(activity)}"
        )
    }

    fun deviceInformation(): String {
        return try {
            val manufacturer = runAdb("shell", "getprop", "ro.product.manufacturer")
            val model = runAdb("shell", "getprop", "ro.product.model")
            val androidVersion = runAdb("shell", "getprop", "ro.build.version.release")
            val sdk = runAdb("shell", "getprop", "ro.build.version.sdk")
            val platform = runAdb("shell", "getprop", "ro.board.platform")
            val memoryTotal = runAdb("shell", "cat", "/proc/meminfo")
                .lines().find { it.contains("MemTotal") } ?: "N/A"
            val batteryLevel = runAdb("shell", "dumpsys", "battery")
                .lines().find { it.contains("level") } ?: "N/A"
            val ipInfo = runAdb("shell", "ip", "addr", "show", "wlan0")
                .lines().find { it.trim().startsWith("inet ") } ?: "N/A"

            """
                |Manufacturer: $manufacturer
                |Model: $model
                |Android Version: $androidVersion
                |SDK: $sdk
                |Platform: $platform
                |Memory: $memoryTotal
                |Battery Level: $batteryLevel
                |IP Info: $ipInfo
            """.trimMargin()
        } catch (e: Exception) {
            "Error getting device info: ${e.message}"
        }
    }
}