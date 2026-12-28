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
import dev.steamvault.app.polling.PollingIntervals
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.repo.JobsRepository
import dev.steamvault.app.repo.SettingsRepository
import dev.steamvault.app.repo.TrafficRepository
import dev.steamvault.app.ui.downloads.COULD_NOT_LOAD_STATISTICS
import dev.steamvault.app.ui.downloads.DownloadsScreen
import dev.steamvault.app.ui.downloads.LOADING_STATISTICS_TEXT
import dev.steamvault.app.ui.downloads.logic.NOT_LOADED_TEXT
import dev.steamvault.app.ui.library.logic.LIBRARY_ERROR_TEXT
import dev.steamvault.app.ui.library.logic.LibraryLayout
import dev.steamvault.app.ui.theme.SteamVaultTheme
import dev.steamvault.app.ui.traffic.TrafficRanges
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
import java.net.SocketTimeoutException

/**
 * WP STATE-TRUTH-NITS-2: the vault does not answer while a page opens for the
 * first time, so every request fails for the same reason. The page states
 * that reason once, in one polite live region, and still never says "empty".
 * A failed poll later the text is the same, so TalkBack has nothing new.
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
    private var gate = CompletableDeferred<Unit>()
    private val demo = DemoState.fresh()

    /** How a request to a route fails. */
    private var failure: (String) -> VaultApiError = ::timeout

    /** Failed requests by route. */
    private val failures = sortedMapOf<String, Int>()
    private var jobsAnswer = false
    private var jobsAnswered = 0

    /** Android's connect timeout; the local port is another one on every try. */
    private fun timeout(route: String): VaultApiError = VaultApiError.network(
        "GET",
        route,
        SocketTimeoutException("failed to connect to /10.0.0.5 (port 8080) from /10.0.0.9 (port ${40_000 + failures.values.sum()}) after 10000ms"),
    )

    /** The server's own words in `detail`, which only the statistics show. */
    private fun unauthorized(route: String): VaultApiError =
        VaultApiError.forHttpStatus(401, "GET", route, "Missing or invalid X-Api-Key header")

    private suspend fun fail(route: String): Nothing {
        gate.await()
        failures[route] = failures.getOrDefault(route, 0) + 1
        throw failure(route)
    }

    private val games = object : GamesRepository by DemoGamesRepository(demo) {
        override suspend fun list(): List<GameSummary> = fail(GAMES)
    }
    private val jobs = object : JobsRepository by DemoJobsRepository(demo) {
        override suspend fun list(limit: Int): List<JobSummary> {
            if (!jobsAnswer) fail(JOBS)
            jobsAnswered++
            return emptyList()
        }
    }
    private val settings = object : SettingsRepository by DemoSettingsRepository(demo) {
        override suspend fun get(): SettingsOut = fail("/v1/settings")
    }
    private val traffic = object : TrafficRepository by DemoTrafficRepository(demo) {
        override suspend fun throughputLive(): LiveOut = fail("/v1/throughput/live")
        override suspend fun jobHistory(range: String, limit: Int): List<JobSummary> = fail("$JOBS?range=$range")
    }

    private fun nodes(text: String): List<SemanticsNode> =
        composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes()

    /** Every text on the page that states a cause, whichever way it fails. */
    private fun causes(): List<SemanticsNode> = listOf("failed to connect", "failed (401)", "X-Api-Key").flatMap { nodes(it) }

    /**
     * Lets the page's polls come round until [done], for two rounds at most.
     * `repeatOnLifecycle` runs its block in the calling context, so a poll's
     * `delay` waits on the compose test clock, not on the main looper.
     */
    private fun pollUntil(what: String, done: () -> Boolean) {
        val limit = 2 * maxOf(PollingIntervals.JOBS_SLOW_MS, PollingIntervals.GAMES_MS)
        var waited = 0L
        while (!done() && waited < limit) {
            composeRule.mainClock.advanceTimeBy(1_000L)
            composeRule.waitForIdle()
            waited += 1_000L
        }
        assertTrue("precondition: $what, not within $waited ms; failed so far $failures, jobs answers $jobsAnswered", done())
        composeRule.waitForIdle()
    }

    /** Opens [page], lets every request fail, and checks the one announced
     * cause, then that another failed poll of the page's own [route] does
     * not change it. */
    private fun openAndFail(route: String, page: @Composable () -> Unit) {
        composeRule.setContent { SteamVaultTheme { page() } }
        composeRule.waitForIdle()
        assertEquals("precondition: no error while loading", 0, causes().size)
        composeRule.runOnUiThread { gate.complete(Unit) }
        composeRule.waitUntil(timeoutMillis = 5_000) { causes().isNotEmpty() }
        composeRule.waitForIdle()
        val first = statedOnce()
        val before = failures[route] ?: 0
        assertTrue("precondition: $route failed once; failed so far $failures", before > 0)
        pollUntil("$route fails again") { (failures[route] ?: 0) > before }
        assertEquals("the text is the same after another failed poll", first, statedOnce())
    }

    /** The one cause on the page, checked to be the one that is announced. */
    private fun statedOnce(): String {
        val stated = causes()
        assertEquals("the cause is stated once; texts ${stated.map { it.config.getOrNull(SemanticsProperties.Text) }}", 1, stated.size)
        val config = stated.single().config
        assertEquals("the cause is announced", LiveRegionMode.Polite, config.getOrNull(SemanticsProperties.LiveRegion))
        return config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
    }

    private fun libraryFails() {
        openAndFail(GAMES) {
            LibraryScreen(
                gamesRepository = games,
                jobsRepository = jobs,
                mappingRepository = EmptyMappingRepository(),
                cacheRepository = UnusedCacheRepository(),
                updatesRepository = FixedUpdatesRepository(),
                ownedLibrary = OwnedLibraryController(settings, FixedSteamRelayRepository(emptyList())),
                libraryPreferences = FixedLibraryPreferences(LibraryLayout.GRID_2),
                demoMode = false,
                deletes = idleDeletes(),
            )
        }
        assertEquals("the note in place of the cards", 1, nodes(LIBRARY_ERROR_TEXT).size)
        assertEquals("not an empty library", 0, nodes(composeRule.activity.getString(R.string.library_empty_no_filter)).size)
    }

    @Test
    fun `MUTATION TARGET -- the Library states a connect timeout once`() = libraryFails()

    @Test
    fun `MUTATION TARGET -- the Library states a rejected key once`() {
        failure = ::unauthorized
        libraryFails()
    }

    private fun downloadsFail() {
        openAndFail(JOBS) {
            DownloadsScreen(
                jobsRepository = jobs,
                gamesRepository = games,
                trafficRepository = traffic,
                ranges = TrafficRanges(),
                ownedLibrary = null,
                demoMode = false,
                deletes = idleDeletes(),
            )
        }
        val rest = nodes(NOT_LOADED_TEXT)
        assertEquals("statistics, Active, Queue and History", 4, rest.size)
        for (node in rest) assertEquals("only the banner is announced", null, node.config.getOrNull(SemanticsProperties.LiveRegion))
        for (empty in listOf(R.string.downloads_active_empty, R.string.downloads_queue_empty)) {
            assertEquals("not an empty list", 0, nodes(composeRule.activity.getString(empty)).size)
        }
    }

    @Test
    fun `MUTATION TARGET -- Downloads states a connect timeout once and calls no list empty`() = downloadsFail()

    @Test
    fun `MUTATION TARGET -- Downloads states a rejected key once, whatever words the statistics have for it`() {
        failure = ::unauthorized
        downloadsFail()
    }

    @Test
    fun `MUTATION TARGET -- when the jobs answer again, no older failure of the statistics or History appears`() {
        downloadsFail()
        // From here the jobs answer; the other requests are out until the gate opens.
        gate = CompletableDeferred()
        jobsAnswer = true
        pollUntil("the jobs answer") { jobsAnswered > 0 }
        assertEquals("precondition: the jobs are in", 1, nodes(composeRule.activity.getString(R.string.downloads_active_empty)).size)
        assertEquals("no cause", 0, causes().size)
        assertEquals("nothing says it is not loaded", 0, nodes(NOT_LOADED_TEXT).size)
        assertEquals("the statistics load again", 1, nodes(LOADING_STATISTICS_TEXT).size)
        assertEquals("History loads again", 1, nodes("Loading history…").size)
        // A failure from now on is their own.
        composeRule.runOnUiThread { gate.complete(Unit) }
        composeRule.waitUntil(timeoutMillis = 5_000) { nodes(COULD_NOT_LOAD_STATISTICS).isNotEmpty() }
    }

    private companion object {
        const val JOBS = "/v1/jobs"
        const val GAMES = "/v1/games"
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
