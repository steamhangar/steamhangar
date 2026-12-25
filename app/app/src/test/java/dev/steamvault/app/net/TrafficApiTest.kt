package dev.steamvault.app.net

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.profile.SystemVpnProfile
import dev.steamvault.app.ui.clients.logic.clientKindText
import dev.steamvault.app.ui.clients.logic.clientName
import dev.steamvault.app.ui.clients.logic.isRunnerClient
import dev.steamvault.app.ui.clients.logic.showAgentlessNote
import dev.steamvault.app.ui.traffic.logic.headerTiles
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * WP D15d: the traffic endpoints over a real HTTP round trip -- the request
 * line (path + `range`), decoding of the server's shapes (WP D15b,
 * `api/vault_api/routers/traffic.py`) including the feed-disabled form
 * where every figure is `null`, and the old-server 404 the screens turn
 * into "no statistics" (`TrafficPoll`). WP D15-NAMES / D15-RUNNER: each
 * endpoint also gets a body in the current server shape (name fields, the
 * `kind: "runner"` row, the runner figures), asserted on decoded values;
 * the older bodies stay as the old-server case (those fields absent).
 */
class TrafficApiTest {
    private lateinit var server: MockWebServer
    private lateinit var client: VaultApiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = VaultApiClient(SystemVpnProfile(server.url("/").toString().trimEnd('/')), apiKeyProvider = { "k" })
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val okFeed =
        """{"enabled":true,"state":"ok","last_sweep_at":"2026-10-14T11:59:00Z","sweep_interval_minutes":5,"traffic_since":"2026-10-01T00:00:00Z"}"""

    @Test
    fun `throughput -- path, range and the ok shape of a server older than D15-RUNNER`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"7d","tier":"1h","bucket_seconds":3600,"range_start":"2026-10-07T12:00:00Z",
                "active_window_minutes":15,
                "current":{"bytes_per_second":41943040.0,"window_start":"2026-10-14T11:54:00Z","window_end":"2026-10-14T11:59:00Z","window_seconds":300},
                "active_clients_now":2,
                "summary":{"bytes_served":5368709120,"hit_bytes":4294967296,"miss_bytes":1073741824,"requests":10,"hits":8,"misses":2,
                  "errors":0,"hit_rate":0.8,"byte_hit_rate":0.8,"average_bytes_per_second":2.0E7,"peak_bytes_per_second":6.0E7,"active_clients":3},
                "jobs":[{"job_id":7,"appid":10,"name":"G","started_at":"2026-10-14T11:00:00Z","bytes_per_second":null,"bytes_since_start":null,"exclusive_depots":0}]}""",
            ),
        )
        val t = client.throughput("7d")
        val req = server.takeRequest()
        assertEquals("/v1/throughput?range=7d", req.path)
        assertEquals("k", req.getHeader("X-Api-Key"))
        assertEquals(41943040.0, t.current!!.bytes_per_second, 0.0)
        assertEquals(5368709120L, t.summary!!.bytes_served)
        assertEquals(0, t.jobs.single().exclusive_depots)
        assertNull(t.jobs.single().bytes_per_second)
        // Older server: the D15-RUNNER fields are absent and decode as null.
        assertNull(t.runner_active_now)
        assertNull(t.summary!!.client_bytes_served)
        assertNull(t.summary!!.prefill_runner)
        assertNull(headerTiles(t)!!.first { it.key == "loaded" }.detail)
    }

    @Test
    fun `throughput -- the D15-RUNNER shape decodes the runner's figures`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"24h","tier":"5m","bucket_seconds":300,"range_start":"2026-10-13T12:00:00Z",
                "active_window_minutes":15,
                "current":{"bytes_per_second":1048576.0,"window_start":"2026-10-14T11:54:00Z","window_end":"2026-10-14T11:59:00Z","window_seconds":300,"runner_bytes_per_second":524288.0},
                "active_clients_now":1,"runner_active_now":true,
                "summary":{"bytes_served":5368709120,"hit_bytes":858993459,"miss_bytes":214748365,"requests":10,"hits":8,"misses":2,
                  "errors":0,"hit_rate":0.8,"byte_hit_rate":0.8,"average_bytes_per_second":2.0E7,"peak_bytes_per_second":6.0E7,"active_clients":1,
                  "client_bytes_served":1073741824,"internet_bytes":5000000000,
                  "prefill_runner":{"bytes_served":4294967296,"hit_bytes":1000,"miss_bytes":4294966296,"requests":7,"hits":1,"misses":6,"errors":2,"byte_hit_rate":0.0002}},
                "jobs":[]}""",
            ),
        )
        val t = client.throughput("24h")
        assertEquals("/v1/throughput?range=24h", server.takeRequest().path)
        assertEquals(true, t.runner_active_now)
        val summary = t.summary!!
        assertEquals(1073741824L, summary.client_bytes_served)
        val runner = summary.prefill_runner!!
        assertEquals(4294967296L, runner.bytes_served)
        assertEquals(1000L, runner.hit_bytes)
        assertEquals(4294966296L, runner.miss_bytes)
        assertEquals(7L, runner.requests)
        assertEquals(1L, runner.hits)
        assertEquals(6L, runner.misses)
        assertEquals(2L, runner.errors)
        assertEquals(summary.bytes_served, summary.client_bytes_served!! + runner.bytes_served)
        assertEquals("4.0 GB by SteamHangar, < 1 MB of that from the cache", headerTiles(t)!!.first { it.key == "loaded" }.detail)
        assertEquals(5000000000L, summary.internet_bytes)
        assertEquals(524288.0, t.current!!.runner_bytes_per_second!!, 0.0)
        assertEquals(0.0002, runner.byte_hit_rate!!, 0.0)
    }

    @Test
    fun `WP GRAPH-ZOOM -- the 1h and 6h ranges, the 1-minute tier and traffic_1m_since`() = runTest {
        val feed1m = okFeed.dropLast(1) + ""","traffic_1m_since":"2026-10-14T06:30:00Z"}"""
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$feed1m,"range":"6h","tier":"1m","bucket_seconds":60,"range_start":"2026-10-14T06:00:00Z",
                "points":[{"t":"2026-10-14T06:30:00Z","bytes_served":6000,"hit_bytes":6000,"miss_bytes":0,"requests":1,
                "bytes_per_second":100.0,"peak_bytes_per_second":100.0}]}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"1h","tier":"5m","bucket_seconds":300,"range_start":"2026-10-14T11:00:00Z",
                "points":[]}""",
            ),
        )
        val s = client.throughputSeries("6h")
        assertEquals("/v1/throughput/series?range=6h", server.takeRequest().path)
        assertEquals("1m", s.tier)
        assertEquals(60, s.bucket_seconds)
        assertEquals("2026-10-14T06:30:00Z", s.event_feed.traffic_1m_since)
        // The server falls back to the 5m tier until the 1m tier covers the window.
        val fallback = client.throughputSeries("1h")
        assertEquals("/v1/throughput/series?range=1h", server.takeRequest().path)
        assertEquals(300, fallback.bucket_seconds)
        // An older server (or an empty 1m tier) sends no stamp: null.
        assertNull(fallback.event_feed.traffic_1m_since)
    }

    @Test
    fun `throughput -- the feed-disabled shape decodes and yields no tiles`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":{"enabled":false,"state":"disabled","last_sweep_at":null,"sweep_interval_minutes":5,"traffic_since":null},
                "range":"24h","tier":"5m","bucket_seconds":300,"range_start":null,"active_window_minutes":15,
                "current":null,"active_clients_now":null,"summary":null,"jobs":[]}""",
            ),
        )
        assertNull(headerTiles(client.throughput("24h")))
    }

    @Test
    fun `series and clients overview -- paths and shapes of a server older than D15-NAMES and D15-RUNNER`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"30d","tier":"1h","bucket_seconds":3600,"range_start":"2026-09-14T12:00:00Z",
                "points":[{"t":"2026-09-14T12:00:00Z","bytes_served":3600,"hit_bytes":3000,"miss_bytes":600,"requests":2,
                "bytes_per_second":1.0,"peak_bytes_per_second":2.0}]}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"all","tier":"1d","range_start":null,"active_window_minutes":15,"clients":[
                {"key":"addr:10.0.0.9","kind":"address","client_id":null,"addresses":["10.0.0.9"],"connected":true,
                 "agent_presence":null,"cache_active":true,"last_active":"2026-10-14T11:58:00Z","last_seen_in_cache_log":"2026-10-14T11:58:00Z",
                 "last_reported_at":null,"installed_appids":null,"installed_app_count":null,
                 "stats":{"bytes_served":1,"hit_bytes":1,"miss_bytes":0,"requests":1,"hits":1,"misses":0,"hit_rate":1.0},
                 "loading_now":{"loading":false,"bytes_per_second":0.0,"apps":[],"unattributed_bytes_per_second":0.0},
                 "recent_apps":[{"appid":10,"name":null,"bytes_served":1,"last_seen":"2026-10-14T11:58:00Z"}],"recent_unattributed_bytes":0}]}""",
            ),
        )
        val s = client.throughputSeries("30d")
        assertEquals("/v1/throughput/series?range=30d", server.takeRequest().path)
        assertEquals(1, s.points.size)
        val o = client.clientsOverview("all")
        assertEquals("/v1/clients/overview?range=all", server.takeRequest().path)
        assertEquals("address", o.clients.single().kind)
        assertNull(o.clients.single().installed_app_count)
        // Older server: no runner share, no name fields.
        assertEquals(0L, s.points.single().runner_bytes)
        val c = o.clients.single()
        assertNull(c.name)
        assertNull(c.name_addr)
        assertNull(c.display_name)
        assertEquals("10.0.0.9", clientName(c))
    }

    @Test
    fun `series and clients overview -- the D15-NAMES and D15-RUNNER shapes`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"24h","tier":"5m","bucket_seconds":300,"range_start":"2026-10-13T12:00:00Z",
                "points":[{"t":"2026-10-14T11:55:00Z","bytes_served":3600,"hit_bytes":2000,"miss_bytes":600,"requests":2,"runner_bytes":1000,
                "bytes_per_second":12.0,"peak_bytes_per_second":12.0}]}""",
            ),
        )
        val stats = """"stats":{"bytes_served":1,"hit_bytes":1,"miss_bytes":0,"requests":1,"hits":1,"misses":0,"hit_rate":1.0},
                 "loading_now":{"loading":false,"bytes_per_second":0.0,"apps":[],"unattributed_bytes_per_second":0.0},
                 "recent_apps":[],"recent_unattributed_bytes":0"""
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"7d","tier":"1h","range_start":null,"active_window_minutes":15,"clients":[
                {"key":"agent:demon","kind":"agent","client_id":"demon","addresses":["10.0.0.5"],"connected":true,
                 "agent_presence":"online","cache_active":true,"last_active":"2026-10-14T11:58:00Z","last_seen_in_cache_log":"2026-10-14T11:58:00Z",
                 "last_reported_at":"2026-10-14T11:50:00Z","installed_appids":[10],"installed_app_count":1,$stats,
                 "name":"Living room PC","name_addr":"10.0.0.5","display_name":"Living room PC"},
                {"key":"addr:10.0.0.9","kind":"address","client_id":null,"addresses":["10.0.0.9"],"connected":false,
                 "agent_presence":null,"cache_active":false,"last_active":"2026-10-14T10:00:00Z","last_seen_in_cache_log":"2026-10-14T10:00:00Z",
                 "last_reported_at":null,"installed_appids":null,"installed_app_count":null,$stats,
                 "name":null,"name_addr":"10.0.0.9","display_name":"10.0.0.9"},
                {"key":"runner","kind":"runner","client_id":null,"addresses":["172.18.0.1"],"connected":true,
                 "agent_presence":null,"cache_active":true,"last_active":"2026-10-14T11:59:00Z","last_seen_in_cache_log":"2026-10-14T11:59:00Z",
                 "last_reported_at":null,"installed_appids":null,"installed_app_count":null,$stats,
                 "name":null,"name_addr":null,"display_name":"Prefill runner"}]}""",
            ),
        )
        val s = client.throughputSeries("24h")
        assertEquals("/v1/throughput/series?range=24h", server.takeRequest().path)
        val p = s.points.single()
        assertEquals(1000L, p.runner_bytes)
        assertEquals(p.bytes_served, p.hit_bytes + p.miss_bytes + p.runner_bytes)
        val o = client.clientsOverview("7d")
        assertEquals("/v1/clients/overview?range=7d", server.takeRequest().path)
        val (agent, address, runner) = o.clients
        assertEquals("Living room PC", agent.name)
        assertEquals("10.0.0.5", agent.name_addr)
        assertEquals("Living room PC", agent.display_name)
        assertEquals("Living room PC", clientName(agent))
        assertEquals("vault-agent on \u2068demon\u2069 · 10.0.0.5", clientKindText(agent))
        assertNull(address.name)
        assertEquals("10.0.0.9", address.name_addr)
        assertEquals("10.0.0.9", address.display_name)
        assertEquals("No agent · seen in the cache log", clientKindText(address))
        assertEquals("runner", runner.key)
        assertTrue(isRunnerClient(runner))
        assertNull(runner.name)
        assertNull(runner.name_addr)
        assertEquals("Prefill runner", clientName(runner))
        assertEquals("This server's prefill downloads · 172.18.0.1", clientKindText(runner))
        assertTrue(showAgentlessNote(o.clients))
        assertFalse(showAgentlessNote(listOf(agent, runner)))
    }

    @Test
    fun `history fetch sends limit and range`() = runTest {
        server.enqueue(MockResponse().setBody("[]"))
        assertTrue(client.jobsInRange("24h", 200).isEmpty())
        val path = server.takeRequest().path!!
        assertTrue(path, path.startsWith("/v1/jobs?") && "limit=200" in path && "range=24h" in path)
    }

    @Test
    fun `an old server's 404 surfaces as NotFound`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"detail":"Not Found"}"""))
        try {
            client.clientsOverview("7d")
            fail("expected NotFound")
        } catch (e: VaultApiError.NotFound) {
            assertEquals(404, e.status)
        }
    }

    @Test
    fun `WP GRAPH-LIVE -- the live endpoint decodes the stitched series and the live current`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"live","tier":"live","watcher_window_seconds":30,
                "live_since":"2026-10-14T11:45:00Z","range_start":"2026-10-14T11:00:00Z",
                "current":{"bytes_per_second":1048576.0,"runner_bytes_per_second":524288.0,
                  "window_start":"2026-10-14T11:59:42Z","window_end":"2026-10-14T12:00:00Z","window_seconds":18},
                "points":[
                  {"t":"2026-10-14T11:00:00Z","bucket_seconds":60,"source":"persisted","bytes_served":6000,"hit_bytes":5000,
                   "miss_bytes":1000,"requests":3,"runner_bytes":0,"bytes_per_second":100.0,"peak_bytes_per_second":150.0},
                  {"t":"2026-10-14T11:59:55Z","bucket_seconds":5,"source":"live","bytes_served":500,"hit_bytes":500,
                   "miss_bytes":0,"requests":1,"runner_bytes":100,"bytes_per_second":100.0,"peak_bytes_per_second":100.0}]}""",
            ),
        )
        val live = client.throughputLive()
        val req = server.takeRequest()
        assertEquals("/v1/throughput/live", req.path)
        assertEquals("k", req.getHeader("X-Api-Key"))
        assertEquals("live", live.range)
        assertEquals(30, live.watcher_window_seconds)
        assertEquals("2026-10-14T11:45:00Z", live.live_since)
        assertEquals(listOf(60, 5), live.points.map { it.bucket_seconds })
        assertEquals(listOf("persisted", "live"), live.points.map { it.source })
        assertEquals(100L, live.points.last().runner_bytes)
        assertEquals(18, live.current!!.window_seconds)
        assertEquals(524288.0, live.current!!.runner_bytes_per_second, 0.0)
    }

    @Test
    fun `WP GRAPH-LIVE -- the feed-disabled live answer has no current and no points, a 404 is an old server`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":{"enabled":false,"state":"disabled"},"range":"live","tier":"live","watcher_window_seconds":30,
                "live_since":null,"range_start":null,"current":null,"points":[]}""",
            ),
        )
        val off = client.throughputLive()
        assertNull(off.current)
        assertTrue(off.points.isEmpty())
        assertEquals("disabled", off.event_feed.state)
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"detail":"Not Found"}"""))
        try {
            client.throughputLive()
            fail("expected NotFound")
        } catch (e: VaultApiError.NotFound) {
            assertEquals(404, e.status)
        }
    }

    @Test
    fun `ANDROID-DL-1 -- throughput decodes the now block and the runner split, series points their runner HITs`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"1h","tier":"1m","bucket_seconds":60,"range_start":"2026-10-14T11:01:00Z",
                "active_window_minutes":15,
                "current":{"bytes_per_second":9437184.0,"window_start":"2026-10-14T11:50:00Z","window_end":"2026-10-14T11:59:00Z","window_seconds":487,
                  "runner_bytes_per_second":9437184.0,"runner_hit_bytes_per_second":0.0,"runner_miss_bytes_per_second":9437184.0},
                "active_clients_now":0,"runner_active_now":true,
                "summary":null,"jobs":[],
                "now":{"current":{"bytes_per_second":71303168.0,"runner_bytes_per_second":71303168.0,"runner_hit_bytes_per_second":71303168.0,
                  "runner_miss_bytes_per_second":0.0,"window_start":"2026-10-14T11:59:43Z","window_end":"2026-10-14T12:00:00Z","window_seconds":17},
                  "active_clients":1,"runner_active":true,"window_seconds":17,"live_since":"2026-10-14T11:45:00Z"}}""",
            ),
        )
        val t = client.throughput("1h")
        assertEquals("/v1/throughput?range=1h", server.takeRequest().path)
        assertEquals(0.0, t.current!!.runner_hit_bytes_per_second!!, 0.0)
        assertEquals(9437184.0, t.current!!.runner_miss_bytes_per_second!!, 0.0)
        val now = t.now!!
        assertEquals(71303168.0, now.current!!.runner_hit_bytes_per_second!!, 0.0)
        assertEquals(1, now.active_clients)
        assertEquals(true, now.runner_active)
        assertEquals(17, now.window_seconds)
        assertEquals("2026-10-14T11:45:00Z", now.live_since)
        // Never on the wire: the app sets them in mergeLive / mergeNow.
        assertFalse(t.live)
        assertNull(t.active_window_seconds)

        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"1h","tier":"1m","bucket_seconds":60,"range_start":"2026-10-14T11:01:00Z",
                "points":[{"t":"2026-10-14T11:01:00Z","bytes_served":1000,"hit_bytes":200,"miss_bytes":100,"requests":3,"runner_bytes":700,
                  "bytes_per_second":16.7,"peak_bytes_per_second":16.7,"source":"live","runner_hit_bytes":400,"runner_miss_bytes":300,"covered_seconds":42},
                  {"t":"2026-10-14T11:02:00Z","bytes_served":0,"hit_bytes":0,"miss_bytes":0,"requests":0,"runner_bytes":0,
                  "bytes_per_second":0.0,"peak_bytes_per_second":0.0}]}""",
            ),
        )
        val s = client.throughputSeries("1h")
        assertEquals(400L, s.points.first().runner_hit_bytes)
        assertEquals(300L, s.points.first().runner_miss_bytes)
        // A server before rc21: the split is absent, not zero.
        assertNull(s.points.last().runner_hit_bytes)
        assertNull(s.points.last().runner_miss_bytes)
        // WP DL-STATS-NITS-1: absent on an older server.
        assertEquals(42, s.points.first().covered_seconds)
        assertNull(s.points.last().covered_seconds)
    }

    @Test
    fun `ANDROID-DL-1 -- an rc20 throughput answer has no now block, the live answer its active_clients`() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"6h","tier":"1m","bucket_seconds":60,"range_start":null,"active_window_minutes":15,
                "current":{"bytes_per_second":1.0,"window_start":"a","window_end":"b","window_seconds":300,"runner_bytes_per_second":0.0},
                "active_clients_now":2,"runner_active_now":false,"summary":null,"jobs":[]}""",
            ),
        )
        val old = client.throughput("6h")
        assertNull(old.now)
        assertNull(old.current!!.runner_hit_bytes_per_second)
        server.enqueue(
            MockResponse().setBody(
                """{"event_feed":$okFeed,"range":"live","tier":"live","watcher_window_seconds":60,"live_since":null,"range_start":null,
                "current":{"bytes_per_second":1048576.0,"runner_bytes_per_second":0.0,"runner_hit_bytes_per_second":0.0,"runner_miss_bytes_per_second":0.0,
                  "window_start":"a","window_end":"b","window_seconds":18},
                "active_clients":3,"active_window_seconds":18,"active_window_minutes":1,"points":[]}""",
            ),
        )
        val live = client.throughputLive()
        assertEquals(60, live.watcher_window_seconds)
        assertEquals(3, live.active_clients)
        assertEquals(18, live.active_window_seconds)
        assertEquals(1, live.active_window_minutes)
        assertEquals(0.0, live.current!!.runner_hit_bytes_per_second!!, 0.0)
    }
}
