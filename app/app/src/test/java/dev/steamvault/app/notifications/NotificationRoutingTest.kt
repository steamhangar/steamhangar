package dev.steamvault.app.notifications

import dev.steamvault.app.ui.library.logic.DeleteEvent
import dev.steamvault.app.ui.library.logic.DeleteEventType
import dev.steamvault.app.ui.nav.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Literal-pinned event -> channel/destination mapping (WP 4b.8 brief:
 * "notification-routing mapping (event type → channel + destination,
 * literal-pinned)"). Expected values are hand-transcribed literals, never
 * derived from [NotificationRouting]/[NotificationChannelDef]/[Destination]
 * themselves -- same rule `docs/LEARNINGS.md`'s Android section requires
 * for every wire-format/status-word contract, applied here to an
 * intra-app contract that a careless enum rename could silently break.
 */
class NotificationRoutingTest {

    @Test
    fun `job_finished routes to the downloads channel and the Downloads destination`() {
        val event = NotificationEvent.JobFinished(jobId = 1, appid = 42, jobType = "prefill")
        assertEquals("downloads", NotificationRouting.channelFor(event).id)
        assertEquals(Destination.DOWNLOADS, NotificationRouting.destinationFor(event))
        assertFalse(NotificationRouting.opensClientsSheetFor(event))
    }

    @Test
    fun `job_failed routes to the downloads channel and the Downloads destination`() {
        val event = NotificationEvent.JobFailed(jobId = 1, appid = 42, jobType = "prefill")
        assertEquals("downloads", NotificationRouting.channelFor(event).id)
        assertEquals(Destination.DOWNLOADS, NotificationRouting.destinationFor(event))
        assertFalse(NotificationRouting.opensClientsSheetFor(event))
    }

    @Test
    fun `update_ready routes to the updates channel and the Library destination`() {
        val event = NotificationEvent.UpdateReady(appid = 42, name = "Aurora Cascade")
        assertEquals("updates", NotificationRouting.channelFor(event).id)
        assertEquals(Destination.LIBRARY, NotificationRouting.destinationFor(event))
        assertFalse(NotificationRouting.opensClientsSheetFor(event))
    }

    // -----------------------------------------------------------------
    // WP 4b.10 closes the WP 4b.8 recorded routing gap: bypass events used
    // to route to Destination.SETTINGS with no clients detail to show
    // there. MUTATION TARGET: destinationFor must be null (not SETTINGS,
    // not any other Destination) AND opensClientsSheetFor must be true --
    // either one alone regressing to the old Settings-routing behaviour
    // must fail one of these two assertions.
    // -----------------------------------------------------------------

    @Test
    fun `bypass_suspected opens the clients sheet directly and names no destination`() {
        val event = NotificationEvent.BypassSuspected(clientId = "workshop-pc")
        assertEquals("bypass", NotificationRouting.channelFor(event).id)
        assertNull(NotificationRouting.destinationFor(event))
        assertNotEquals(Destination.SETTINGS, NotificationRouting.destinationFor(event))
        assertTrue(NotificationRouting.opensClientsSheetFor(event))
    }

    @Test
    fun `bypass_resolved opens the clients sheet directly and names no destination`() {
        val event = NotificationEvent.BypassResolved(clientId = "workshop-pc")
        assertEquals("bypass", NotificationRouting.channelFor(event).id)
        assertNull(NotificationRouting.destinationFor(event))
        assertNotEquals(Destination.SETTINGS, NotificationRouting.destinationFor(event))
        assertTrue(NotificationRouting.opensClientsSheetFor(event))
    }

    @Test
    fun `EXTRA_DESTINATION is the pinned literal string`() {
        assertEquals("dev.steamvault.app.notification.destination", NotificationRouting.EXTRA_DESTINATION)
    }

    @Test
    fun `EXTRA_OPEN_CLIENTS_SHEET is the pinned literal string`() {
        assertEquals(
            "dev.steamvault.app.notification.open_clients_sheet",
            NotificationRouting.EXTRA_OPEN_CLIENTS_SHEET,
        )
    }

    @Test
    fun `notificationId is stable for the same event key and differs across event keys`() {
        val a = NotificationEvent.JobFinished(jobId = 1, appid = 42, jobType = "prefill")
        val b = NotificationEvent.JobFinished(jobId = 1, appid = 42, jobType = "prefill")
        val c = NotificationEvent.JobFinished(jobId = 2, appid = 42, jobType = "prefill")

        assertEquals(NotificationRouting.notificationId(a), NotificationRouting.notificationId(b))
        assertNotEquals(NotificationRouting.notificationId(a), NotificationRouting.notificationId(c))
    }

    // WP DELETE-BG-1b
    @Test
    fun `a cache delete result uses the downloads channel and opens its game in the Library`() {
        val one = cacheDeleteNotification(DeleteEvent(DeleteEventType.FAILED, "Aurora Cascade", "disk error", appid = 42), at = 7L)
        assertEquals("delete:42", one.key)
        assertEquals("Delete failed: Aurora Cascade", one.title)
        assertEquals("disk error", one.text)
        assertEquals("downloads", NotificationRouting.channelFor(one).id)
        assertEquals(Destination.LIBRARY, NotificationRouting.destinationFor(one))
        assertFalse(NotificationRouting.opensClientsSheetFor(one))
        assertEquals(42, NotificationRouting.openAppidFor(one))
        assertEquals("dev.steamvault.app.notification.open_appid", NotificationRouting.EXTRA_OPEN_APPID)
    }

    @Test
    fun `a summary of several games opens no game and never replaces another run's`() {
        val event = DeleteEvent(DeleteEventType.BULK_FINISHED, "12 games", "Freed 30.0 GB.")
        val first = cacheDeleteNotification(event, at = 7L)
        assertEquals("Deleted: 12 games", first.title)
        assertNull(NotificationRouting.openAppidFor(first))
        assertEquals(Destination.LIBRARY, NotificationRouting.destinationFor(first))
        assertNotEquals(first.key, cacheDeleteNotification(event, at = 8L).key)
        assertNull(NotificationRouting.openAppidFor(NotificationEvent.UpdateReady(appid = 42, name = null)))
    }
}
