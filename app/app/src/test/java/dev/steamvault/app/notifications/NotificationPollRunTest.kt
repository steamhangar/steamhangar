package dev.steamvault.app.notifications

import dev.steamvault.app.net.VaultApiClient
import dev.steamvault.app.net.buildVaultApiClient
import dev.steamvault.app.net.serverAddressOf
import dev.steamvault.app.storage.InMemoryCredentialStore
import dev.steamvault.app.storage.ProfileKind
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** What the tray shows: posted event keys, emptied by [cancelAll]. */
private class PollRunTray : NotificationPoster {
    val shown = mutableListOf<String>()
    var cancels = 0
    var onPost: () -> Unit = {}

    override fun post(event: NotificationEvent, foregroundActive: Boolean) {
        shown += event.key
        onPost()
    }

    override fun cancelAll() {
        cancels++
        shown.clear()
    }
}

/**
 * WP NOTIFY-SWITCH-1: a snapshot belongs to one server. Runs the real poll
 * ([runNotificationPoll]) with real clients against two servers whose job
 * and client ids overlap.
 */
class NotificationPollRunTest {
    private lateinit var first: MockWebServer
    private lateinit var second: MockWebServer
    private val credentials = InMemoryCredentialStore()
    private val snapshots = InMemoryNotificationSnapshotStore()
    private val tray = PollRunTray()

    @Before
    fun setUp() {
        first = MockWebServer()
        second = MockWebServer()
        first.start()
        second.start()
    }

    @After
    fun tearDown() {
        first.shutdown()
        second.shutdown()
    }

    private fun MockWebServer.answer(jobStatus: String, bypass: Boolean = false, beforeClients: () -> Unit = {}) {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val body = when {
                    path.startsWith("/v1/jobs") ->
                        """[{"id":1,"appid":42,"type":"prefill","status":"$jobStatus","created_at":"2026-08-10T00:00:00Z"}]"""
                    path.startsWith("/v1/clients") -> {
                        beforeClients()
                        """[{"client_id":"pc","first_seen":"2026-08-10T00:00:00Z",""" +
                            """"last_reported_at":"2026-08-10T00:00:00Z","bypass_suspected":$bypass}]"""
                    }
                    else -> "[]"
                }
                return MockResponse().setBody(body)
            }
        }
    }

    private fun MockWebServer.base(): String = url("/").toString().trimEnd('/')
    private fun MockWebServer.address(): String = serverAddressOf(base())

    private fun connect(server: MockWebServer) =
        credentials.setConnection(server.base(), ProfileKind.SYSTEM_VPN, "key")

    /** What Settings' Disconnect does, in its order. */
    private fun disconnect() {
        credentials.clear()
        forgetNotifiedServer(snapshots, tray)
    }

    private fun currentClient(): VaultApiClient = checkNotNull(buildVaultApiClient(credentials))

    private suspend fun poll(client: VaultApiClient = currentClient(), store: NotificationSnapshotStore = snapshots) =
        runNotificationPoll(client, credentials, store, tray, isForeground = { false })

    @Test
    fun `the same server -- a job that finished between two polls is reported once`() = runTest {
        connect(first)
        first.answer("running")
        poll()
        assertEquals(emptyList<String>(), tray.shown)

        first.answer("done", bypass = true)
        poll()
        poll()
        assertEquals(listOf("job:1:done", "client:pc:suspected"), tray.shown)
        assertEquals(0, tray.cancels)
        assertEquals(first.address(), snapshots.load()?.server)
    }

    @Test
    fun `MUTATION PIN -- the first poll after a switch only records, the next one reports`() = runTest {
        connect(first)
        first.answer("running")
        poll()

        connect(second)
        second.answer("done", bypass = true)
        poll()
        assertEquals("the new server's old jobs and warnings are not news", emptyList<String>(), tray.shown)
        assertEquals(second.address(), snapshots.load()?.server)

        second.answer("done", bypass = false)
        poll()
        assertEquals("a real change on the new server is reported", listOf("client:pc:resolved"), tray.shown)
    }

    @Test
    fun `MUTATION PIN -- a switch takes down the old server's notifications`() = runTest {
        connect(first)
        first.answer("running")
        poll()
        first.answer("done")
        poll()
        assertEquals(listOf("job:1:done"), tray.shown)

        connect(second)
        second.answer("running")
        poll()
        assertEquals(emptyList<String>(), tray.shown)
        assertEquals(1, tray.cancels)
    }

    @Test
    fun `MUTATION PIN -- after a disconnect the same server starts from scratch`() = runTest {
        connect(first)
        first.answer("running")
        poll()

        disconnect()
        assertNull(snapshots.load())

        connect(first)
        first.answer("done")
        poll()
        assertEquals(emptyList<String>(), tray.shown)
    }

    @Test
    fun `MUTATION PIN -- a snapshot without a server only records, and keeps what is shown`() = runTest {
        connect(first)
        snapshots.save(NotificationSnapshot(jobs = listOf(JobSnapshotEntry(1, 42, "prefill", "running"))))
        first.answer("done")
        poll()
        assertEquals(emptyList<String>(), tray.shown)
        assertEquals(0, tray.cancels)
        assertEquals(first.address(), snapshots.load()?.server)
    }

    @Test
    fun `MUTATION PIN -- a switch while the poll fetches drops the old server's answers`() = runTest {
        connect(first)
        first.answer("running")
        poll()
        val before = snapshots.load()

        first.answer("done", beforeClients = { connect(second) })
        poll()
        assertEquals("nothing of the old server is posted", emptyList<String>(), tray.shown)
        assertEquals("nothing is saved", before, snapshots.load())

        second.answer("done")
        poll()
        assertEquals("the new server starts from scratch", emptyList<String>(), tray.shown)
        assertEquals(second.address(), snapshots.load()?.server)
    }

    @Test
    fun `MUTATION PIN -- a disconnect while the poll fetches leaves no snapshot`() = runTest {
        connect(first)
        first.answer("done", beforeClients = { disconnect() })
        poll()
        assertNull(snapshots.load())
        assertEquals(emptyList<String>(), tray.shown)
    }

    @Test
    fun `MUTATION PIN -- a disconnect just before the save leaves no snapshot`() = runTest {
        connect(first)
        first.answer("running")
        val racing = object : NotificationSnapshotStore by snapshots {
            override fun save(snapshot: NotificationSnapshot) {
                disconnect()
                snapshots.save(snapshot)
            }
        }
        poll(store = racing)
        assertNull(snapshots.load())
    }

    @Test
    fun `MUTATION PIN -- a switch while posting takes the old server's notification down again`() = runTest {
        connect(first)
        first.answer("running")
        poll()
        first.answer("done")
        tray.onPost = { connect(second) }
        poll()
        assertEquals(emptyList<String>(), tray.shown)
        assertNull(snapshots.load())
    }

    @Test
    fun `a failed fetch keeps the snapshot`() = runTest {
        connect(first)
        first.answer("running")
        poll()
        val before = snapshots.load()
        first.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = MockResponse().setResponseCode(500)
        }
        poll()
        assertEquals(before, snapshots.load())
    }

    @Test
    fun `MUTATION PIN -- results forgotten at the switch are gone at once, the new server's own stay (DELETE-BG-1b)`() = runTest {
        connect(first)
        first.answer("running")
        poll()
        tray.shown += "delete:old"

        connect(second)
        forgetNotifiedServer(snapshots, tray) // what connecting another server does
        assertEquals(emptyList<String>(), tray.shown)
        tray.shown += "delete:new"
        second.answer("done")
        poll()
        poll()
        assertEquals(listOf("delete:new"), tray.shown)
    }
}
