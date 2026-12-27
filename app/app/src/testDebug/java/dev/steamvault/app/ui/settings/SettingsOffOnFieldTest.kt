package dev.steamvault.app.ui.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.steamvault.app.demo.DemoAboutRepository
import dev.steamvault.app.demo.DemoScheduleRepository
import dev.steamvault.app.demo.DemoState
import dev.steamvault.app.demo.DemoSteamRelayRepository
import dev.steamvault.app.net.model.SettingInfoOut
import dev.steamvault.app.net.model.SettingsOut
import dev.steamvault.app.repo.SettingsRepository
import dev.steamvault.app.storage.InMemoryCredentialStore
import dev.steamvault.app.ui.settings.logic.buildSettingsPatchDraft
import dev.steamvault.app.ui.theme.SteamVaultTheme
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WP FINISH-SWITCH-UI-1: the Off/On rows of the Download window panel, and
 * the older `sweep_include_cached` row on the Expert panel.
 * Semantics only, no screenshot and no golden. Set-up as in
 * [SettingsExpertSwitchTest].
 *
 * NATIVE graphics, because of the tap: the first and last segment round only
 * two corners, so Compose hit-tests their clip with `Path.op`. LEGACY
 * graphics does not implement `Path.op` (the result is always empty), and a
 * tap on such a segment never arrives. The window stays at Robolectric's
 * short default (320x470dp), so the tap also covers a row that has to be
 * scrolled into view.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class SettingsOffOnFieldTest {

    @get:Rule(order = 0)
    val hostActivity: TestRule = RegisterExpertSwitchHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `finish interrupted downloads is the second Off On row and sends the string false`() {
        val controller = render(listOf(offOn(AUTO), offOn(FINISH)))
        composeRule.onAllNodesWithText(FINISH_LABEL).assertCountEquals(1)
        composeRule.onAllNodesWithText("Off").assertCountEquals(2)
        choice("On", 1).assertIsSelected()
        choice("Off", 1).assertIsNotSelected()

        choice("Off", 1).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(
            "the tap on Off reached the setting",
            mapOf<String, JsonElement?>(FINISH to JsonPrimitive("false")),
            patchOf(controller),
        )
        choice("Off", 1).assertIsSelected()
        choice("On", 0).assertIsSelected()
    }

    @Test
    fun `each segment is spoken with the name of its setting`() {
        render(listOf(offOn(AUTO), offOn(FINISH)))
        assertSpoken("Complete cached games automatically", row = 0)
        assertSpoken(FINISH_LABEL, row = 1)
    }

    @Test
    fun `each segment of the sweep row is spoken with the name of its setting`() {
        render(listOf(offOn(SWEEP).copy(expert = true)), section = "expert")
        assertSpoken("Include cached games in the sweep", row = 0)
    }

    @Test
    fun `a tap on Reset shows the fallback and clears the stored value`() {
        assertResetClears(render(listOf(stored(FINISH))), FINISH)
    }

    @Test
    fun `a tap on Reset of the sweep row shows the fallback and clears the stored value`() {
        assertResetClears(render(listOf(stored(SWEEP).copy(expert = true)), section = "expert"), SWEEP)
    }

    @Test
    fun `Reset is offered for a stored value only`() {
        render(listOf(offOn(AUTO), offOn(FINISH)))
        composeRule.onAllNodesWithText("Reset").assertCountEquals(0)
    }

    @Test
    fun `Reset is not offered while the settings are read-only`() {
        render(listOf(stored(FINISH)), readonly = true)
        choice("Off", 0).assertIsSelected()
        composeRule.onAllNodesWithText("Reset").assertCountEquals(0)
    }

    @Test
    fun `an older server without the key shows no row and no error`() {
        val controller = render(listOf(offOn(AUTO)))
        composeRule.onAllNodesWithText(FINISH_LABEL).assertCountEquals(0)
        composeRule.onAllNodesWithText("Off").assertCountEquals(1)
        assertNull(controller.loadError)
    }

    @Test
    fun `read-only settings disable both choices`() {
        render(listOf(offOn(FINISH)), readonly = true)
        choice("Off", 0).assertIsNotEnabled()
        choice("On", 0).assertIsNotEnabled()
    }

    private fun choice(label: String, row: Int): SemanticsNodeInteraction = composeRule.onAllNodesWithText(label)[row]

    /** Name and choice in the description, the visible word once, role and state kept. */
    private fun assertSpoken(name: String, row: Int) {
        for (label in listOf("Off", "On")) {
            choice(label, row)
                .assertContentDescriptionEquals("$name, $label")
                .assertTextEquals(label)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        }
        choice("On", row).assertIsSelected()
        choice("Off", row).assertIsNotSelected()
    }

    /** One stored-off row with the fallback on: a tap on its Reset button. */
    private fun assertResetClears(controller: SettingsController, key: String) {
        choice("Off", 0).assertIsSelected()

        composeRule.onNodeWithText("Reset").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("the tap on Reset reached the setting", mapOf<String, JsonElement?>(key to null), patchOf(controller))
        choice("On", 0).assertIsSelected()
        choice("Off", 0).assertIsNotSelected()
    }

    private fun patchOf(controller: SettingsController): Map<String, JsonElement?> =
        buildSettingsPatchDraft(checkNotNull(controller.settingsResponse).settings, controller.drafts)

    /** An editable default-on entry as `GET /v1/settings` sends it (a JSON boolean). */
    private fun offOn(key: String) = SettingInfoOut(
        key = key,
        effective = JsonPrimitive(true),
        source = "default",
        fallback = JsonPrimitive(true),
        applies = "next_sweep",
        target = "api",
    )

    /** Off by a value stored in Settings, on without it. */
    private fun stored(key: String) = offOn(key).copy(effective = JsonPrimitive(false), source = "db")

    private fun render(
        settings: List<SettingInfoOut>,
        readonly: Boolean = false,
        section: String = "window",
    ): SettingsController {
        val demo = DemoState.fresh()
        val controller = SettingsController(
            OffOnFixedSettings(SettingsOut(readonly = readonly, settings = settings)),
            DemoScheduleRepository(demo),
            InMemoryCredentialStore(),
            ExpertSwitchNoIdentity(),
            ExpertSwitchStrings(),
            DemoSteamRelayRepository(demo),
            DemoAboutRepository(demo),
        ).also {
            if (section == "expert") it.setExpert(true)
            it.selectSection(section)
        }
        composeRule.setContent {
            SteamVaultTheme {
                SettingsScreen(
                    controller = controller,
                    onSignInSteamClick = {},
                    onReconnectClick = {},
                    onDisconnected = {},
                    onRequestNotificationPermission = {},
                    demoMode = false,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000) { controller.settingsResponse != null && !controller.loading }
        composeRule.waitForIdle()
        assertEquals("precondition: the panel is shown", section, controller.section)
        return controller
    }

    private companion object {
        const val AUTO = "auto_complete_cached"
        const val SWEEP = "sweep_include_cached"
        const val FINISH = "finish_interrupted_downloads"
        const val FINISH_LABEL = "Finish interrupted downloads"
    }
}

/** A settings answer that never changes. */
private class OffOnFixedSettings(private val answer: SettingsOut) : SettingsRepository {
    override suspend fun get(): SettingsOut = answer
    override suspend fun patch(updates: Map<String, JsonElement?>): SettingsOut = answer
}
