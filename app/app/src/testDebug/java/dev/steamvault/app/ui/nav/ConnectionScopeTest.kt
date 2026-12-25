package dev.steamvault.app.ui.nav

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * WP SERVER-SWITCH-1: saved screen state survives a recreation and is
 * dropped on a switch, also on a recreation after an earlier switch. That
 * MainActivity restores its generation is pinned in
 * `MainActivityIntentWiringTest`; here the generation is simply kept.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ConnectionScopeTest {

    @get:Rule(order = 0)
    val hostActivity: TestRule = RegisterConnectionScopeHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `saved state survives a recreation and is dropped on a switch`() {
        var generation by mutableStateOf(0)
        lateinit var panel: MutableState<String>
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent {
            ConnectionScope(generation) {
                panel = rememberSaveable { mutableStateOf("closed") }
            }
        }

        composeRule.runOnIdle { panel.value = "open" }
        restoration.emulateSavedInstanceStateRestore()
        composeRule.runOnIdle { assertEquals("after a recreation", "open", panel.value) }

        composeRule.runOnIdle { generation = 1 }
        composeRule.runOnIdle { assertEquals("after a switch", "closed", panel.value) }

        composeRule.runOnIdle { panel.value = "open" }
        restoration.emulateSavedInstanceStateRestore()
        composeRule.runOnIdle { assertEquals("after a recreation that follows a switch", "open", panel.value) }
    }
}

/** Registers the bare host activity for the test only, before the compose
 * rule (order 0). Own name: a private top-level class still takes a JVM
 * class name in this package. */
private class RegisterConnectionScopeHostActivityRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            base.evaluate()
        }
    }
}
