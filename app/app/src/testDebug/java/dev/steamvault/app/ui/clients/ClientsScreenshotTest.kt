package dev.steamvault.app.ui.clients

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dev.steamvault.app.demo.DemoTrafficSnapshot
import dev.steamvault.app.demo.demoClientsOverview
import dev.steamvault.app.demo.demoLive
import dev.steamvault.app.demo.demoSeries
import dev.steamvault.app.demo.demoThroughput
import dev.steamvault.app.net.model.ClientOut
import dev.steamvault.app.net.model.ClientsOverviewOut
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.InstalledOnEntry
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.LiveOut
import dev.steamvault.app.net.model.SeriesOut
import dev.steamvault.app.net.model.SettingsOut
import dev.steamvault.app.net.model.ThroughputOut
import dev.steamvault.app.repo.ClientsRepository
import dev.steamvault.app.repo.SettingsRepository
import dev.steamvault.app.repo.TrafficRepository
import dev.steamvault.app.ui.downloads.DownloadsStatsHeader
import dev.steamvault.app.ui.downloads.JobCard
import dev.steamvault.app.ui.downloads.JobSpeedLine
import dev.steamvault.app.ui.downloads.logic.JobCardAction
import dev.steamvault.app.ui.downloads.logic.JobCardMode
import dev.steamvault.app.ui.downloads.logic.JobCardModel
import dev.steamvault.app.ui.status.StatusKind
import dev.steamvault.app.ui.downloads.downloadsStatsPoll
import dev.steamvault.app.ui.library.ScreenshotGoldens
import dev.steamvault.app.ui.nav.Destination
import dev.steamvault.app.ui.nav.MainShell
import dev.steamvault.app.ui.theme.SteamVaultTheme
import dev.steamvault.app.ui.traffic.TrafficRanges
import java.time.Instant
import kotlinx.serialization.json.JsonElement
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

/**
 * Screenshot tests of the Clients page and the Downloads statistics header
 * (APP-TEST-2, after WP D15d), Roborazzi on Robolectric like
 * `LibraryScreenshotTest`, whose golden handling ([ScreenshotGoldens]) they
 * share. The CI golden refresh records every `*ScreenshotTest` class and
 * accepts the union of their shot names (the first argument of each
 * `shoot` call; keep it a string literal there).
 *
 * Data: the demo's traffic builders (`demo/DemoTraffic.kt`) over a FIXED
 * snapshot and a FIXED clock ([NOW], an evening, so the graph has a
 * shape), so every pixel is reproducible; the demo banner is shown as in
 * demo mode. Profiles: 411 dp at font 1.0 and 360 dp at font 1.3, dark.
 * WP ANDROID-DL-2: the statistics shots are tall enough for the "Loading
 * now" rows, the graph's axis captions and its legend (ANDROID-DL-1 review);
 * WP ANDROID-REDESIGN-1c: and for the hero's mini line and four tiles.
 * The Clients page is rendered in the real [MainShell], which also proves
 * the four bottom-nav labels stay on one line at 360 dp / 1.3.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class ClientsScreenshotTest {

    @get:Rule(order = 0)
    val hostActivity: TestRule = RegisterClientsHostActivityRule()

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun clients_411dp_font100_night() = shoot("clients_411dp_font100_night", widthDp = 411, heightDp = 891, fontScale = 1.0f, page = Page.CLIENTS)

    @Test
    fun clients_360dp_font130_night() = shoot("clients_360dp_font130_night", widthDp = 360, heightDp = 780, fontScale = 1.3f, page = Page.CLIENTS)

    /** WP ANDROID-REDESIGN-1a: the whole page (every card, the agentless
     * note and Manage PCs) in one tall shot, to compare with the rc20 design. */
    @Test
    fun clients_411dp_font100_night_full() =
        shoot("clients_411dp_font100_night_full", widthDp = 411, heightDp = FULL_PAGE_DP, fontScale = 1.0f, page = Page.CLIENTS)

    @Test
    fun downloads_stats_411dp_font100_night() =
        shoot("downloads_stats_411dp_font100_night", widthDp = 411, heightDp = 1000, fontScale = 1.0f, page = Page.STATS)

    @Test
    fun downloads_stats_360dp_font130_night() =
        shoot("downloads_stats_360dp_font130_night", widthDp = 360, heightDp = 1250, fontScale = 1.3f, page = Page.STATS)

    /** WP APP-DL-CARD-1 (operator report 2026-11-01): the Downloads job card,
     * the reported surface -- a held card with a long name and the long
     * CAP-503 hold note, a running card that pauses for a device (speed line,
     * client note, stop note), and a held GC card with its short pill label (WP DL-CARD-NITS-1). */
    @Test
    fun downloads_job_card_360dp_font130() =
        shoot("downloads_job_card_360dp_font130", widthDp = 360, heightDp = 1200, fontScale = 1.3f, page = Page.JOB_CARDS)

    @Test
    fun downloads_job_card_411dp_font100() =
        shoot("downloads_job_card_411dp_font100", widthDp = 411, heightDp = 891, fontScale = 1.0f, page = Page.JOB_CARDS)

    private enum class Page { CLIENTS, STATS, JOB_CARDS }

    private fun shoot(name: String, widthDp: Int, heightDp: Int, fontScale: Float, page: Page) {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp-night-420dpi")
        RuntimeEnvironment.setFontScale(fontScale)
        composeRule.activityRule.scenario.recreate()
        composeRule.runOnUiThread { composeRule.activity.enableEdgeToEdge() }

        val repo = FixedTrafficRepository()
        val agents = AgentRowsRepository()
        val controller = ClientsController(agents, NoStrings)
        composeRule.setContent {
            SteamVaultTheme {
                when (page) {
                    Page.CLIENTS -> MainShell(current = Destination.CLIENTS, pendingJobsCount = 1, onSelect = {}) {
                        ClientsScreen(
                            trafficRepository = repo,
                            ranges = remember { TrafficRanges() },
                            onManagePcs = {},
                            demoMode = true,
                            clock = { NOW },
                            clientsRepository = agents,
                            clientsController = controller,
                            settingsRepository = ServerVersionRepository,
                        )
                    }
                    Page.STATS -> Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                        val scope = rememberCoroutineScope()
                        // A persisted range, so the graph is the 1-minute tier (the default is live).
                        val poll = remember { downloadsStatsPoll(repo, "6h", nowMs = { NOW }) }
                        LaunchedEffect(poll) { poll.refreshOnce() }
                        Box(Modifier.statusBarsPadding().padding(12.dp)) { DownloadsStatsHeader(poll, scope, nowMs = { NOW }) }
                    }
                    // The Downloads list's insets: 12dp padding, 8dp between rows.
                    Page.JOB_CARDS -> Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                        Column(Modifier.statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            JobCard(model = HELD_CARD, speedLine = null, busy = false, holdNote = LONG_HOLD_NOTE, onPause = {}, onResume = {}, onCancel = {})
                            JobCard(
                                model = RUNNING_CARD,
                                speedLine = JobSpeedLine("31.5 MB/s · 8.8 GB loaded so far · about 6 min left", "Measured at the cache."),
                                busy = false,
                                clientNote = CLIENT_NOTE,
                                pausingNote = PAUSING_NOTE,
                                onPause = {},
                                onResume = {},
                                onCancel = {},
                            )
                            JobCard(model = GC_HELD_CARD, speedLine = null, busy = false, onPause = {}, onResume = {}, onCancel = {})
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        ScreenshotGoldens.capture(composeRule.onRoot(), name)
        // After the capture, so a failing check still leaves the image.
        when (page) {
            Page.CLIENTS -> assertClientsPage(wholePage = heightDp >= FULL_PAGE_DP)
            Page.STATS -> assertStatsHeader()
            Page.JOB_CARDS -> assertJobCards()
        }
    }

    /** [wholePage]: the tall shot composes every card; the phone-height
     * shots show the tiles and the first card only (the lazy list does not
     * compose cards below the viewport). */
    private fun assertClientsPage(wholePage: Boolean) {
        // The answer arrived: cards of both kinds are on screen.
        composeRule.onNode(hasText("vault-agent · 10.0.0.42", substring = true), useUnmergedTree = true).assertExists()
        // WP D15-RUNNER: the prefill runner is its own card (second: connected,
        // as recent as the online PC) and counts like the web counts it.
        if (wholePage) {
            composeRule.onNode(hasText("This server's prefill downloads · 172.18.0.1"), useUnmergedTree = true).assertExists()
        }
        composeRule.onNode(hasText("5 clients · 3 connected"), useUnmergedTree = true).assertExists()
        // WP ANDROID-GAPS-1: every card with a name_addr offers Rename (the runner has none).
        val renames = composeRule.onAllNodes(hasContentDescription("Rename ", substring = true)).fetchSemanticsNodes()
        assertTrue("expected Rename on the nameable cards, found ${renames.size}", renames.isNotEmpty())
        // WP ANDROID-REDESIGN-1a: the agent rows joined the cards (one card per
        // device): tiles, the outdated pill and box, health row, Remove agent.
        // Displayed, not only composed: the page opens at the top, tiles first.
        composeRule.onNode(hasText("Connected"), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Agent outdated"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("Agent version differs from the server"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("1 outdated"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("last seen 10 min ago · agent 0.1.0-rc18.1", substring = true), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasContentDescription("Remove agent demo-livingroom-pc")).assertExists()
        // Review item: with four items every nav label is ONE line -- the
        // long "Downloads" is as tall as the short "Settings".
        val downloads = composeRule.onNode(hasText("Downloads"), useUnmergedTree = true).fetchSemanticsNode().size.height
        val settings = composeRule.onNode(hasText("Settings"), useUnmergedTree = true).fetchSemanticsNode().size.height
        assertEquals("the Downloads nav label wrapped (height $downloads vs Settings $settings)", settings, downloads)
    }

    /** The three cards are composed with their pills, notes and actions. */
    private fun assertJobCards() {
        for (word in listOf("Paused", "Downloading", "Garbage collection paused")) {
            composeRule.onNode(hasContentDescription(word)).assertExists()
        }
        for (text in listOf(LONG_HOLD_NOTE, CLIENT_NOTE, PAUSING_NOTE)) {
            composeRule.onNode(hasText(text), useUnmergedTree = true).assertExists()
        }
        composeRule.onNode(hasContentDescription("31.5 MB/s · 8.8 GB loaded so far", substring = true)).assertExists()
    }

    private fun assertStatsHeader() {
        for (label in listOf("Current speed", "Average while loading", "Peak speed", "Served (cache + prefill)", "Loaded from the internet", "Hit rate", "Saved by the cache", "Loading now")) {
            composeRule.onNode(hasContentDescription("$label: ", substring = true)).assertExists()
        }
        // WP GRAPH-ZOOM: the 6 h range reads the 1-minute tier.
        val graph = composeRule.onNode(hasContentDescription("Average speed per minute in the last 6 hours.", substring = true))
        graph.assertExists()
        // WP ANDROID-DL-1: the pill from the `now` block (the demo runner downloads).
        // (The split graph's legend is decoration without semantics, like the axis; the golden shows it.)
        composeRule.onNode(hasContentDescription("Downloading")).assertExists()
        // WP ANDROID-DL-2 (NOW-LOADING-1): the "Loading now" rows name the
        // runner's job, the online PC and the loading address.
        // WP RUNNER-NAME-1: the runner row's detail starts with "this server".
        composeRule.onNode(hasText("this server · Wrenfield Static · job #901 · Downloading"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("demo-livingroom-pc"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("10.0.0.61"), useUnmergedTree = true).assertExists()
        assertTrue(composeRule.onAllNodes(hasContentDescription("Not available", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    /** The demo's traffic builders over a fixed snapshot and clock. */
    private class FixedTrafficRepository : TrafficRepository {
        override suspend fun throughput(range: String): ThroughputOut = demoThroughput(range, SNAPSHOT, NOW)
        override suspend fun series(range: String): SeriesOut = demoSeries(range, NOW)
        override suspend fun throughputLive(): LiveOut = demoLive(NOW, SNAPSHOT)
        override suspend fun clientsOverview(range: String): ClientsOverviewOut = demoClientsOverview(range, SNAPSHOT, NOW)
        override suspend fun jobHistory(range: String, limit: Int): List<JobSummary> = emptyList()
    }

    /** The agent rows the page merges into its cards (`GET /v1/clients`);
     * Rename and Remove are drawn but never used in a screenshot. */
    private class AgentRowsRepository : ClientsRepository {
        override suspend fun list(): List<ClientOut> = SNAPSHOT.agents
        override suspend fun remove(clientId: String) = error("not used in screenshots")
        override suspend fun setName(addr: String, name: String) = error("not used in screenshots")
        override suspend fun clearName(addr: String) = error("not used in screenshots")
    }

    private object NoStrings : ClientsStrings {
        override fun loadErrorFallback(): String = "load error"
    }

    /** A server one rc ahead of the living-room agent, so the outdated box shows. */
    private object ServerVersionRepository : SettingsRepository {
        override suspend fun get(): SettingsOut = SettingsOut(readonly = false, server_version = "0.1.0-rc19.2")
        override suspend fun patch(updates: Map<String, JsonElement?>): SettingsOut = error("not used in screenshots")
    }

    private companion object {
        /** Height of the whole-page shot (WP ANDROID-REDESIGN-1a). */
        const val FULL_PAGE_DP = 3000

        /** WP APP-DL-CARD-1: the job card shots' texts and cards. */
        const val LONG_HOLD_NOTE =
            "Paused to give workshop-livingroom-pc the full speed through the cache. Resumes by itself at about 12:02 " +
                "unless a device keeps loading. Resume runs it now, alongside workshop-livingroom-pc."
        const val CLIENT_NOTE = "Runs alongside workshop-livingroom-pc by your choice."
        const val PAUSING_NOTE = "Pausing to give workshop-livingroom-pc the full speed through the cache."
        private val HOLD_ACTIONS = JobCardAction(
            showPause = false, pauseEnabled = false, showResume = true, showCancel = true,
            cancelEnabled = true, pausing = false, cancelling = false,
        )
        val HELD_CARD = JobCardModel(
            jobId = 266, appid = 4_010_030, name = "The Long Dark Survival Edition: Wintermute Redux",
            kind = StatusKind.PAUSED, statusWord = "Paused", mode = JobCardMode.HELD, action = HOLD_ACTIONS,
        )
        val RUNNING_CARD = JobCardModel(
            jobId = 267, appid = 4_010_040, name = "Breathedge", kind = StatusKind.RUNNING, statusWord = "Downloading",
            mode = JobCardMode.ACTIVE,
            action = JobCardAction(
                showPause = true, pauseEnabled = false, showResume = false, showCancel = true,
                cancelEnabled = true, pausing = true, cancelling = false,
            ),
        )
        val GC_HELD_CARD = JobCardModel(
            jobId = 268, appid = 4_010_010, name = "Duskfall Array", kind = StatusKind.PAUSED,
            statusWord = "Garbage collection paused", mode = JobCardMode.HELD, action = HOLD_ACTIONS, gcHold = true,
        )

        /** An evening (UTC), so the demo's daily rhythm draws a real graph. */
        val NOW: Long = Instant.parse("2026-10-14T19:30:00Z").toEpochMilli()

        fun ago(seconds: Long): String = Instant.ofEpochMilli(NOW).minusSeconds(seconds).toString()

        val SNAPSHOT = DemoTrafficSnapshot(
            runningJobs = listOf(
                JobSummary(id = 901, appid = 4_010_030, type = "prefill", status = "running", created_at = ago(120), started_at = ago(90)),
            ),
            games = listOf(
                GameSummary(
                    appid = 4_010_010, name = "Duskfall Array", status = "done", depot_count = 1,
                    installed_on = listOf(InstalledOnEntry(client_id = "demo-livingroom-pc", reported_at = ago(600))),
                ),
                GameSummary(appid = 4_010_020, name = "Cobalt Isthmus", status = "idle", depot_count = 1),
                GameSummary(appid = 4_010_030, name = "Wrenfield Static", status = "running", depot_count = 1),
                GameSummary(appid = 4_010_040, name = "Halcyon Ledger", status = "done", depot_count = 1),
            ),
            agents = listOf(
                ClientOut(
                    client_id = "demo-livingroom-pc", first_seen = ago(30 * 86_400L), last_reported_at = ago(600),
                    source_addrs = listOf("10.0.0.42"), last_seen_in_cache_log = ago(600), presence = "online",
                    agent_version = "0.1.0-rc18.1",
                ),
                ClientOut(
                    client_id = "demo-steamdeck", first_seen = ago(10 * 86_400L), last_reported_at = ago(7_200),
                    source_addrs = listOf("10.0.0.57"), last_seen_in_cache_log = ago(7_200), presence = "offline",
                    agent_version = "0.1.0-rc19.2",
                ),
            ),
        )
    }
}

/** Same reason as `LibraryScreenshotTest`'s rule: register the bare host
 * activity with Robolectric for the test only, so the APK stays untouched.
 * Must run before the compose rule (order 0). */
private class RegisterClientsHostActivityRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val app = RuntimeEnvironment.getApplication()
            shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            base.evaluate()
        }
    }
}
