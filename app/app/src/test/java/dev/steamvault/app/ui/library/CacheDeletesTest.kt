package dev.steamvault.app.ui.library

import dev.steamvault.app.net.model.CacheDeletionOut
import dev.steamvault.app.net.model.DeleteMark
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.polling.PollingIntervals
import dev.steamvault.app.ui.library.logic.DeleteEvent
import dev.steamvault.app.ui.library.logic.DeleteEventType
import dev.steamvault.app.ui.library.logic.DeleteItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** WP DELETE-BG-1b: which delete is out, in which order, how long a game is
 * marked. Every request is answered by the test. */
class CacheDeletesTest {

    private class Sent(val item: DeleteItem, val answer: CompletableDeferred<CacheDeletionOut> = CompletableDeferred())

    private class Rig(scope: TestScope) {
        val sent = mutableListOf<Sent>()
        val reads = mutableListOf<CompletableDeferred<List<GameSummary>>>()
        val results = mutableListOf<DeleteEvent>()
        val source = CacheDeleteSource(
            delete = { item -> Sent(item).also { sent += it }.answer.await() },
            games = { CompletableDeferred<List<GameSummary>>().also { reads += it }.await() },
        )
        val deletes = CacheDeletes(source, scope.processScope(), onResult = { results += it })
    }

    private fun item(appid: Int, members: List<Int>? = null) = DeleteItem(appid, "Game $appid", members)

    private fun row(appid: Int, bytes: Long) = GameSummary(appid = appid, status = "idle", depot_count = 1, size_bytes = bytes)

    @Test
    fun `MUTATION PIN -- one game is marked at once, the entry comes with the answer, the mark goes with fresh data`() = runTest {
        val rig = Rig(this)
        val deletes = rig.deletes
        val fresh = mutableListOf<Pair<List<GameSummary>, Boolean>>()
        deletes.onFreshGames { fresh += it to deletes.isDeleting(10) }

        val accepted = deletes.start(listOf(item(10)))
        assertEquals(mapOf(10 to DeleteMark.RUNNING), deletes.marks)
        assertEquals("Deleting Game 10…", deletes.startText(accepted))
        advanceUntilIdle()
        assertEquals(1, rig.sent.size)
        assertEquals("no list is asked for before the answer", 0, rig.reads.size)

        rig.sent[0].answer.complete(deletedOut(10, 2))
        advanceUntilIdle()
        assertEquals(listOf("Freed 2.0 GB."), rig.results.map { it.text })
        assertEquals(listOf("Deleted Game 10. Freed 2.0 GB."), deletes.notices.map { it.text })
        assertTrue("answered, but the games list is not fresh yet", deletes.isDeleting(10))

        rig.reads.single().complete(listOf(row(10, 0L)))
        advanceUntilIdle()
        assertFalse(deletes.hasActive)
        assertEquals("the screens get the list before the mark ends", listOf(listOf(row(10, 0L)) to true), fresh)
    }

    @Test
    fun `MUTATION PIN -- one request at a time, in order, and a failure in the middle does not stop the rest`() = runTest {
        val rig = Rig(this)
        val accepted = rig.deletes.start(listOf(item(1), item(2), item(3)))
        assertEquals("Deleting 3 games…", rig.deletes.startText(accepted))
        advanceUntilIdle()
        assertEquals(listOf(1), rig.sent.map { it.item.appid })
        assertEquals(mapOf(1 to DeleteMark.RUNNING, 2 to DeleteMark.QUEUED, 3 to DeleteMark.QUEUED), rig.deletes.marks)

        rig.sent[0].answer.complete(deletedOut(1, 1))
        advanceUntilIdle()
        assertEquals(listOf(1, 2), rig.sent.map { it.item.appid })
        assertEquals("a success waits for the end of the run", 0, rig.results.size)

        rig.sent[1].answer.completeExceptionally(deleteError(500, "disk error"))
        advanceUntilIdle()
        assertEquals(listOf(1, 2, 3), rig.sent.map { it.item.appid })
        assertEquals(listOf(DeleteEventType.FAILED), rig.results.map { it.type })
        assertTrue("a problem is a warning", rig.deletes.notices.single().warn)

        rig.sent[2].answer.complete(deletedOut(3, 2))
        advanceUntilIdle()
        assertEquals(listOf(DeleteEventType.FAILED, DeleteEventType.BULK_FINISHED), rig.results.map { it.type })
        assertEquals("2 games", rig.results.last().who)
        assertEquals("Freed 3.0 GB.", rig.results.last().text)
    }

    @Test
    fun `two separate deletes queue up, each run has its own entry`() = runTest {
        val rig = Rig(this)
        rig.deletes.start(listOf(item(1)))
        val second = rig.deletes.start(listOf(item(2)))
        assertEquals("Delete queued: Game 2", rig.deletes.startText(second))
        advanceUntilIdle()
        assertEquals(1, rig.sent.size)
        rig.sent[0].answer.complete(deletedOut(1, 1))
        advanceUntilIdle()
        rig.sent[1].answer.complete(deletedOut(2, 1))
        advanceUntilIdle()
        assertEquals(listOf<Int?>(1, 2), rig.results.map { it.appid })
    }

    @Test
    fun `MUTATION PIN -- a grouped delete marks and sends exactly the confirmed members`() = runTest {
        val rig = Rig(this)
        rig.deletes.start(listOf(item(20, members = listOf(20, 21, 22))))
        assertEquals(setOf(20, 21, 22), rig.deletes.marks.keys)
        advanceUntilIdle()
        assertEquals(listOf(20, 21, 22), rig.sent.single().item.members)

        rig.sent[0].answer.completeExceptionally(membersChanged())
        advanceUntilIdle()
        assertEquals("one entry, no second request", 1, rig.sent.size)
        assertEquals(20, rig.results.single().appid)
        assertEquals(DeleteEventType.FAILED, rig.results.single().type)
    }

    @Test
    fun `MUTATION PIN -- a game being deleted is not deleted again, also not as a member`() = runTest {
        val rig = Rig(this)
        rig.deletes.start(listOf(item(20, members = listOf(20, 21))))
        assertEquals(emptyList<DeleteItem>(), rig.deletes.start(listOf(item(20))))
        val accepted = rig.deletes.start(listOf(item(21), item(30, members = listOf(30, 21)), item(31)))
        assertEquals(listOf(31), accepted.map { it.appid })
        assertEquals(
            "This game is being deleted from the cache. Try again when that is done.",
            rig.deletes.startText(emptyList()),
        )
    }

    @Test
    fun `the queue does not wait for fresh data`() = runTest {
        val rig = Rig(this)
        rig.deletes.start(listOf(item(1), item(2)))
        advanceUntilIdle()
        rig.sent[0].answer.complete(deletedOut(1, 1))
        advanceUntilIdle()
        assertEquals("the second is out although the first list is still pending", 2, rig.sent.size)
        assertTrue(rig.deletes.isDeleting(1))
    }

    @Test
    fun `no answer is an entry of its own, and the mark stays until the list says more`() = runTest {
        val rig = Rig(this)
        rig.deletes.start(listOf(item(1)))
        advanceUntilIdle()
        rig.sent[0].answer.completeExceptionally(IOException("timeout"))
        advanceUntilIdle()
        assertEquals(DeleteEventType.NO_ANSWER, rig.results.single().type)
        assertTrue(rig.deletes.isDeleting(1))
        rig.reads.single().complete(listOf(row(1, 5L)))
        advanceUntilIdle()
        assertFalse(rig.deletes.isDeleting(1))
    }

    @Test
    fun `a failed read is repeated after a success, and ends the mark after a failure`() = runTest {
        val rig = Rig(this)
        rig.deletes.start(listOf(item(1)))
        runCurrent()
        rig.sent[0].answer.complete(deletedOut(1, 1))
        runCurrent()
        rig.reads[0].completeExceptionally(IOException("offline"))
        runCurrent()
        assertTrue("the old list would show the game as cached", rig.deletes.isDeleting(1))
        advanceTimeBy(PollingIntervals.GAMES_MS + 1)
        runCurrent()
        assertEquals(2, rig.reads.size)
        rig.reads[1].complete(listOf(row(1, 0L)))
        runCurrent()
        assertFalse(rig.deletes.isDeleting(1))

        rig.deletes.start(listOf(item(2)))
        runCurrent()
        rig.sent[1].answer.completeExceptionally(deleteError(500, "disk error"))
        runCurrent()
        rig.reads[2].completeExceptionally(IOException("offline"))
        runCurrent()
        assertFalse(rig.deletes.isDeleting(2))
    }

    @Test
    fun `MUTATION PIN -- with the server gone the reads get rarer and end, and so does the mark`() = runTest {
        val readAt = mutableListOf<Long>()
        val deletes = CacheDeletes(
            CacheDeleteSource(delete = { deletedOut(it.appid, 1) }, games = { readAt += currentTime; throw IOException("offline") }),
            processScope(),
        )
        deletes.start(listOf(item(1)))
        advanceUntilIdle() // would not return with endless reads
        assertEquals(listOf(0L, 1L, 3L, 7L, 15L, 31L).map { it * PollingIntervals.GAMES_MS }, readAt)
        assertFalse(deletes.hasActive)
    }

    @Test
    fun `MUTATION PIN -- connect says when it replaced another server, also after the demo`() = runTest {
        val source = Rig(this).source
        val holder = CacheDeletesHolder { processScope() }
        assertFalse("the first connection", holder.connect("https://a:443", source) {})
        assertFalse("a rotation", holder.connect("https://a:443", source) {})
        assertTrue(holder.connect("https://b:443", source) {})
        holder.connectDemo(source)
        assertFalse("back from the demo", holder.connect("https://b:443", source) {})
        holder.connectDemo(source)
        assertTrue(holder.connect("https://a:443", source) {})
        holder.disconnect()
        assertFalse("Disconnect has forgotten it already", holder.connect("https://b:443", source) {})
    }

    @Test
    fun `a list asked for earlier never replaces a newer one`() = runTest {
        val rig = Rig(this)
        val fresh = mutableListOf<List<GameSummary>>()
        rig.deletes.onFreshGames { fresh += it }
        rig.deletes.start(listOf(item(1), item(2)))
        advanceUntilIdle()
        rig.sent[0].answer.complete(deletedOut(1, 1))
        advanceUntilIdle()
        rig.sent[1].answer.complete(deletedOut(2, 1))
        advanceUntilIdle()
        val older = listOf(row(1, 0L), row(2, 5L))
        val newer = listOf(row(1, 0L), row(2, 0L))
        rig.reads[1].complete(newer)
        advanceUntilIdle()
        rig.reads[0].complete(older)
        advanceUntilIdle()
        assertEquals(listOf(newer), fresh)
        assertFalse(rig.deletes.hasActive)
    }

    @Test
    fun `an entry that cannot be posted does not stop the queue`() = runTest {
        val sent = mutableListOf<Int>()
        val deletes = CacheDeletes(
            CacheDeleteSource(delete = { sent += it.appid; throw deleteError(500, "x") }, games = { emptyList() }),
            processScope(),
            onResult = { error("no notification service") },
        )
        deletes.start(listOf(item(1), item(2)))
        advanceUntilIdle()
        assertEquals(listOf(1, 2), sent)
        assertEquals(2, deletes.notices.size)
        deletes.dismissNotice(deletes.notices.first().id)
        assertEquals(listOf("Game 2: x"), deletes.notices.map { it.text })
    }

    @Test
    fun `an unsubscribed screen gets nothing`() = runTest {
        val rig = Rig(this)
        var calls = 0
        val unsubscribe = rig.deletes.onFreshGames { calls++ }
        unsubscribe()
        rig.deletes.start(listOf(item(1)))
        advanceUntilIdle()
        rig.sent[0].answer.complete(deletedOut(1, 1))
        advanceUntilIdle()
        rig.reads[0].complete(emptyList())
        advanceUntilIdle()
        assertEquals(0, calls)
        assertFalse(rig.deletes.hasActive)
    }

    // ---- the process holder --------------------------------------------------

    @Test
    fun `MUTATION PIN -- the same server keeps its deletes and the next one uses the new client`() = runTest {
        val first = Rig(this)
        val second = Rig(this)
        val results = mutableListOf<DeleteEvent>()
        val holder = CacheDeletesHolder { processScope() }
        holder.connect("https://vault:443", first.source) { results += it }
        val deletes = holder.current!!
        deletes.start(listOf(item(1), item(2)))
        advanceUntilIdle()

        holder.connect("https://vault:443", second.source) { error("the first receiver stays") }
        assertSame(deletes, holder.current)
        first.sent[0].answer.complete(deletedOut(1, 1))
        advanceUntilIdle()
        assertEquals(1, first.sent.size)
        assertEquals(listOf(2), second.sent.map { it.item.appid })
        second.sent[0].answer.complete(deletedOut(2, 1))
        advanceUntilIdle()
        assertEquals("2 games", results.single().who)
    }

    @Test
    fun `MUTATION PIN -- another server, demo mode and Disconnect drop what waits`() = runTest {
        val rig = Rig(this)
        val holder = CacheDeletesHolder { processScope() }
        val results = mutableListOf<DeleteEvent>()
        holder.connect("https://a:443", rig.source) { results += it }
        val old = holder.current!!
        old.start(listOf(item(1), item(2)))
        advanceUntilIdle()

        holder.connect("https://b:443", rig.source) {}
        assertNotSame(old, holder.current)
        assertFalse(old.hasActive)
        rig.sent[0].answer.complete(deletedOut(1, 1))
        advanceUntilIdle()
        assertEquals("nothing is sent to the new server for the old one", 1, rig.sent.size)
        assertEquals(0, results.size)

        val b = holder.current
        holder.connectDemo(rig.source)
        assertNotSame(b, holder.current)
        val demo = holder.current
        holder.connectDemo(rig.source)
        assertNotSame("every demo session starts over", demo, holder.current)
        holder.disconnect()
        assertNull(holder.current)
    }
}
