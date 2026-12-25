package dev.steamvault.app.ui.library

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.steamvault.app.R
import dev.steamvault.app.demo.DemoGamesRepository
import dev.steamvault.app.demo.DemoJobsRepository
import dev.steamvault.app.demo.DemoSettingsRepository
import dev.steamvault.app.demo.DemoState
import dev.steamvault.app.demo.DemoTrafficRepository
import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.LiveOut
import dev.steamvault.app.net.model.SettingsOut
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.repo.JobsRepository
import dev.steamvault.app.repo.SettingsRepository
import dev.steamvault.app.repo.TrafficRepository
import dev.steamvault.app.ui.downloads.DownloadsScreen
import dev.steamvault.app.ui.downloads.logic.NOT_LOADED_TEXT
import dev.steamvault.app.ui.library.logic.LIBRARY_ERROR_TEXT
import dev.steamvault.app.ui.library.logic.LibraryLayout
import dev.steamvault.app.ui.theme.SteamVaultTheme
import dev.steamvault.app.ui.traffic.TrafficRanges
import kotlinx.coroutines.CompletableDeferred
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
import org.robolectric.annotation.GraphicsMode

/**
 * WP STATE-TRUTH-NITS-2: the vault does not answer while a page opens for the
 * first time, so every request fails for the same reason. The page states
 * that reason once, in one polite live region, and still never says "empty".
 * Semantics only, no golden.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Tall, so that a lazy list composes every section.
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp-mdpi")
class FirstFailureTest {

    @get:Rule(order = 0)
    val hostActivity: TestRule = RegisterFirstFailureHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** Every request waits for this, so the page is seen loading first. */
    private val gate = CompletableDeferred<Unit>()
    private val demo = DemoState.fresh()

    private suspend fun fail(route: String): Nothing {
        gate.await()
        throw VaultApiError.Network("GET $route failed: $CAUSE")
    }

    private val games = object : GamesRepository by DemoGamesRepository(demo) {
        override suspend fun list(): List<GameSummary> = fail("/v1/games")
    }
    private val jobs = object : JobsRepository by DemoJobsRepository(demo) {
        override suspend fun list(limit: Int): List<JobSummary> = fail("/v1/jobs")
    }
    private val settings = object : SettingsRepository by DemoSettingsRepository(demo) {
        override suspend fun get(): SettingsOut = fail("/v1/settings")
    }
    private val traffic = object : TrafficRepository by DemoTrafficRepository(demo) {
        override suspend fun throughputLive(): LiveOut = fail("/v1/throughput/live")
        override suspend fun jobHistory(range: String, limit: Int): List<JobSummary> = fail("/v1/jobs")
    }

    private fun nodes(text: String): List<SemanticsNode> =
        composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes()

    /** Opens [page], lets every request fail, and checks the one announced cause. */
    private fun openAndFail(page: @Composable () -> Unit) {
        composeRule.setContent { SteamVaultTheme { page() } }
        composeRule.waitForIdle()
        assertEquals("precondition: no error while loading", 0, nodes(CAUSE).size)
        composeRule.runOnUiThread { gate.complete(Unit) }
        composeRule.waitUntil(timeoutMillis = 5_000) { nodes(CAUSE).isNotEmpty() }
        composeRule.waitForIdle()
        val stated = nodes(CAUSE)
        assertEquals("the cause is stated once", 1, stated.size)
        assertEquals("the cause is announced", LiveRegionMode.Polite, stated.single().config.getOrNull(SemanticsProperties.LiveRegion))
    }

    @Test
    fun `MUTATION TARGET -- the Library states a failed first load once`() {
        openAndFail {
            LibraryScreen(
                gamesRepository = games,
                jobsRepository = jobs,
                mappingRepository = EmptyMappingRepository(),
                cacheRepository = UnusedCacheRepository(),
                updatesRepository = FixedUpdatesRepository(),
                ownedLibrary = OwnedLibraryController(settings, FixedSteamRelayRepository(emptyList())),
                libraryPreferences = FixedLibraryPreferences(LibraryLayout.GRID_2),
                demoMode = false,
            )
        }
        assertEquals("the note in place of the cards", 1, nodes(LIBRARY_ERROR_TEXT).size)
        assertEquals("not an empty library", 0, nodes(composeRule.activity.getString(R.string.library_empty_no_filter)).size)
    }

    @Test
    fun `MUTATION TARGET -- Downloads states a failed first load once and calls no list empty`() {
        openAndFail {
            DownloadsScreen(
                jobsRepository = jobs,
                gamesRepository = games,
                trafficRepository = traffic,
                ranges = TrafficRanges(),
                ownedLibrary = null,
                demoMode = false,
            )
        }
        val rest = nodes(NOT_LOADED_TEXT)
        assertEquals("statistics, Active, Queue and History", 4, rest.size)
        for (node in rest) assertEquals("only the banner is announced", null, node.config.getOrNull(SemanticsProperties.LiveRegion))
        for (empty in listOf(R.string.downloads_active_empty, R.string.downloads_queue_empty)) {
            assertEquals("not an empty list", 0, nodes(composeRule.activity.getString(empty)).size)
        }
    }

    private companion object {
        const val CAUSE = "connection refused"
    }
}

/** Registers the empty host activity for the test only; own name, private
 * test classes share one JVM namespace per package (android.md). */
private class RegisterFirstFailureHostActivityRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            base.evaluate()
        }
    }
}
