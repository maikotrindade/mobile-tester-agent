package server.model

import agent.model.AppSetup
import kotlin.test.Test
import kotlin.test.assertEquals

class ScenarioValidationTest {
    private val good = AgentRequest("Login", "com.example.app", listOf("Tap 'Login'", "Verify 'Home' is visible"))

    @Test
    fun `accepts a good scenario without remarks`() {
        assertEquals(ValidationResult(true, emptyList(), emptyList()), good.validate())
    }

    @Test
    fun `reports every error at once`() {
        val result = AgentRequest(" ", "", listOf("ok", " ")).validate()
        assertEquals(listOf("Missing goal", "Missing packageName", "Step 2 is blank"), result.errors)
        assertEquals(listOf("Missing steps"), good.copy(steps = emptyList()).validate().errors)
    }

    @Test
    fun `rejects package names a shell could interpret`() {
        listOf("com.app; reboot", "com.app\nid", "app", "com..app", "\$(id).app").forEach {
            assertEquals(listOf("Invalid packageName: $it"), good.copy(packageName = it).validate().errors, it)
        }
        listOf("com.app", "org.my_app.v2", "com.my-company.app").forEach {
            assertEquals(true, good.copy(packageName = it).validate().valid, it)
        }
    }

    @Test
    fun `rejects a time limit that ends the run at once`() {
        assertEquals(listOf("timeoutSeconds must be a positive number"), good.copy(timeoutSeconds = 0).validate().errors)
        assertEquals(true, good.copy(timeoutSeconds = 1).validate().valid)
    }

    @Test
    fun `rejects permissions a shell could interpret`() {
        val setup = AppSetup(grantPermissions = listOf("android.permission.CAMERA", "a.b; reboot"))
        assertEquals(listOf("Invalid permission: a.b; reboot"), good.copy(setup = setup).validate().errors)
    }

    @Test
    fun `warns about scenarios that tend to be unreliable`() {
        val steps = listOf("Open the app") + List(10) { "Tap 'Next'" }
        val result = good.copy(steps = steps).validate()
        assertEquals(true, result.valid)
        assertEquals(3, result.warnings.size)
    }
}
