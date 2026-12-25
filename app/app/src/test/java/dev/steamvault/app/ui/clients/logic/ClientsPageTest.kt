package dev.steamvault.app.ui.clients.logic

import dev.steamvault.app.net.model.ClientActivityOut
import dev.steamvault.app.net.model.ClientStatsOut
import dev.steamvault.app.net.model.ClientsOverviewOut
import dev.steamvault.app.net.model.EventFeedOut
import dev.steamvault.app.net.model.LoadingAppOut
import dev.steamvault.app.net.model.LoadingNowOut
import dev.steamvault.app.net.model.RecentAppOut
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * WP D15d: `ClientsPage.kt`, the port of web `lib/clients-page.js`. Every
 * expected string is a LITERAL in the web's words (web/tests/
 * clients-page.test.js), never derived from the code under test.
 */
class ClientsPageTest {
    private val now = Instant.parse("2026-10-14T12:00:00Z").toEpochMilli()
    private val gib = 1024L * 1024L * 1024L
    private val mib = 1024.0 * 1024.0

    private val agent = ClientActivityOut(
        key = "agent:demon",
        kind = "agent",
        client_id = "demon",
        addresses = listOf("10.0.0.20"),
        connected = true,
        last_active = "2026-10-14T11:56:00Z",
        installed_app_count = 12,
        stats = ClientStatsOut(bytes_served = 3 * gib, hit_rate = 0.9),
        loading_now = LoadingNowOut(
            loading = true,
            bytes_per_second = 40 * mib,
            apps = listOf(LoadingAppOut(appid = 10, name = "Graveyard Keeper 2", bytes_per_second = 40 * mib)),
        ),
        recent_apps = listOf(
            RecentAppOut(appid = 10, name = "Graveyard Keeper 2", bytes_served = 2 * gib),
            RecentAppOut(appid = 11, name = null, bytes_served = 300L * 1024 * 1024),
            RecentAppOut(appid = 12, name = "Third", bytes_served = 0),
            RecentAppOut(appid = 13, name = "Fourth", bytes_served = 1),
        ),
        recent_unattributed_bytes = gib,
    )

    private val address = ClientActivityOut(
        key = "addr:10.0.0.9",
        kind = "address",
        addresses = listOf("10.0.0.9"),
        connected = null,
        loading_now = null,
        stats = null,
        recent_apps = null,
    )

    @Test
    fun `names and kind lines`() {
        assertEquals("demon", clientName(agent))
        assertEquals("10.0.0.9", clientName(address))
        assertEquals("10.0.0.7", clientName(address.copy(addresses = emptyList(), key = "addr:10.0.0.7")))
        assertEquals("vault-agent · 10.0.0.20", clientKindText(agent))
        assertEquals("vault-agent · no address in the cache log", clientKindText(agent.copy(addresses = emptyList())))
        assertEquals("No agent · seen in the cache log", clientKindText(address))
    }

    private val runner = ClientActivityOut(
        key = "runner",
        kind = "runner",
        addresses = listOf("172.18.0.1"),
        connected = true,
        name = null,
        name_addr = null,
        display_name = "Prefill runner",
    )

    @Test
    fun `D15-NAMES the title is the server's display_name, the line keeps what it replaced`() {
        val named = agent.copy(name = "Living room PC", name_addr = "10.0.0.20", display_name = "Living room PC")
        assertEquals("Living room PC", clientName(named))
        assertEquals("vault-agent on \u2068demon\u2069 · 10.0.0.20", clientKindText(named))
        assertEquals(
            "vault-agent on \u2068demon\u2069 · no address in the cache log",
            clientKindText(named.copy(addresses = emptyList())),
        )
        // Unnamed, the server's display_name is the PC name: line unchanged.
        val unnamed = agent.copy(name = null, name_addr = "10.0.0.20", display_name = "demon")
        assertEquals("demon", clientName(unnamed))
        assertEquals("vault-agent · 10.0.0.20", clientKindText(unnamed))
        val namedAddr = address.copy(name = "frame", name_addr = "10.0.0.9", display_name = "frame")
        assertEquals("frame", clientName(namedAddr))
        assertEquals("No agent · 10.0.0.9 · seen in the cache log", clientKindText(namedAddr))
        assertEquals("No agent · seen in the cache log", clientKindText(namedAddr.copy(addresses = emptyList())))
        // An empty display_name (never sent, defensive) falls back.
        assertEquals("demon", clientName(agent.copy(display_name = "")))
        assertEquals("\u2068x\u2069", isolate("x"))
    }

    @Test
    fun `D15-RUNNER the runner is titled by the server and described as the server's prefill downloads`() {
        assertEquals("Prefill runner", clientName(runner))
        // WP RUNNER-NAME-1: the card shows the product's name; clientName keeps
        // the server's rule (web twin-pinned), clientTitle overrides the runner only.
        assertEquals("SteamHangar", clientTitle(runner))
        assertEquals("SteamHangar", clientTitle(runner.copy(display_name = "Anything else")))
        assertEquals(clientName(agent), clientTitle(agent))
        assertEquals("This server's prefill downloads · 172.18.0.1", clientKindText(runner))
        assertEquals("This server's prefill downloads", clientKindText(runner.copy(addresses = emptyList())))
        assertEquals(listOf(true, false, false), listOf(isRunnerClient(runner), isAgentClient(runner), isAddressClient(runner)))
        assertEquals(listOf(true, false), listOf(isAddressClient(address), isAddressClient(agent)))
        // The runner is not an agentless machine: no agentless note for it.
        assertFalse(showAgentlessNote(listOf(agent, runner)))
        assertTrue(showAgentlessNote(listOf(agent, runner, address)))
        // Counted like the web counts it (every overview entry).
        assertEquals("2 clients · 2 connected", clientsSummaryText(listOf(agent, runner)))
        val card = clientCardView(MergedClient(runner, null), "24h", null, now)
        assertEquals("SteamHangar", card.name)
        assertEquals("This server's prefill downloads · 172.18.0.1", card.meta)
        assertEquals(ClientKind.RUNNER, card.kind)
        assertEquals(listOf("loaded", "hitrate", "unlinked"), card.stats.map { it.key })
    }

    @Test
    fun `last active and the summary line`() {
        assertEquals("Last active 4 min ago", lastActiveText(agent, now))
        assertEquals("Last active: never", lastActiveText(address, now))
        assertEquals("2 clients · 1 connected", clientsSummaryText(listOf(agent, address)))
        assertEquals("1 client · 0 connected", clientsSummaryText(listOf(address)))
    }

    @Test
    fun `figures and the agentless note`() {
        val ok = ClientsOverviewOut(event_feed = EventFeedOut(enabled = true, state = "ok"), range = "7d")
        assertTrue(clientsHaveFigures(ok))
        assertTrue(clientsHaveFigures(ok.copy(event_feed = EventFeedOut(enabled = true, state = "stale"))))
        assertFalse(clientsHaveFigures(ok.copy(event_feed = EventFeedOut(enabled = false, state = "disabled"))))
        assertTrue(showAgentlessNote(listOf(agent, address)))
        assertFalse(showAgentlessNote(listOf(agent)))
    }

    @Test
    fun `the card model, the address card has no installed figure`() {
        val card = clientCardView(MergedClient(address, null), "24h", null, now)
        assertEquals("10.0.0.9", card.name)
        assertEquals(listOf("loaded", "hitrate", "unlinked"), card.stats.map { it.key })
        assertEquals("Last active: never", card.lastActive)
        val agentCard = clientCardView(MergedClient(agent, null), "24h", null, now)
        assertEquals(CardStat("installed", "Installed", "12", "games"), agentCard.stats.first())
    }

    @Test
    fun `loading now prefers live_now over the swept loading_now`() {
        val live = LoadingNowOut(loading = true, bytes_per_second = 4.5 * mib)
        assertEquals(
            NowBox.Loading("Content not linked to one game", "Loading into the cache", "4.5 MB/s"),
            nowBox(agent.copy(live_now = live)),
        )
        assertEquals(NowBox.Idle("Loading nothing right now"), nowBox(agent.copy(live_now = LoadingNowOut(loading = false))))
    }

    @Test
    fun `page constants are the web's`() {
        assertEquals(
            "Machines without vault-agent show their address and cache traffic only. A PC with vault-agent can also show up here by its address until the server can match the two.",
            AGENTLESS_NOTE,
        )
        assertEquals(
            "No clients to show. A machine appears here once it loads through the cache or runs vault-agent.",
            NO_CLIENTS_TEXT,
        )
        assertEquals("Loading clients…", LOADING_CLIENTS_TEXT)
        assertEquals("Could not load clients", COULD_NOT_LOAD_CLIENTS)
    }

    @Test
    fun `the PCs sheet says empty only after an answer (STATE-TRUTH-1-ANDROID)`() {
        assertEquals("Loading clients…", clientsSheetEmptyText(loaded = false, error = null, emptyText = "None."))
        assertEquals("the error line stands alone", null, clientsSheetEmptyText(loaded = false, error = "boom", emptyText = "None."))
        assertEquals("None.", clientsSheetEmptyText(loaded = true, error = null, emptyText = "None."))
        assertEquals("None.", clientsSheetEmptyText(loaded = true, error = "boom", emptyText = "None."))
    }
}
