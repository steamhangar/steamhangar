package dev.steamvault.app.ui.downloads

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.ClientsOverviewOut
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.LiveOut
import dev.steamvault.app.net.model.SeriesOut
import dev.steamvault.app.net.model.ThroughputOut
import dev.steamvault.app.repo.TrafficRepository
import dev.steamvault.app.ui.downloads.logic.HISTORY_RETRY_MS
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WP ANDROID-DL-1 (web DOWNLOADS-3 `history` state): the History filter
 * knows when its range fetch has answered ([HistoryFilter.loaded], the
 * subline's "no number before that" rule) and how many rows are on screen
 * ([HistoryFilter.shown], 10 first, +20 per "Show more"); a range change
 * starts both again. WP STATE-TRUTH-1-ANDROID: a failed fetch is no answer
 * ([HistoryFilter.error]), keeps older rows and is retried with a gap.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HistoryFilterTest {

    private class FakeRepository(var fail: Boolean = false) : TrafficRepository {
        /** Holds every answer until completed. */
        var gate: CompletableDeferred<Unit>? = null
        val asked = mutableListOf<Pair<String, Int>>()
        override suspend fun throughput(range: String): ThroughputOut = error("unused")
        override suspend fun series(range: String): SeriesOut = error("unused")
        override suspend fun throughputLive(): LiveOut = error("unused")
        override suspend fun clientsOverview(range: String): ClientsOverviewOut = error("unused")
        override suspend fun jobHistory(range: String, limit: Int): List<JobSummary> {
            asked += range to limit
            gate?.await()
            if (fail) throw VaultApiError.Network("down")
            return (1..3).map { JobSummary(id = it, appid = 10 + it, type = "prefill", status = "done", created_at = "2026-10-30T10:00:00Z") }
        }
    }

    @Test
    fun `loaded flips on the first answer, shown grows by 20, a range change resets both`() = runTest {
        val repo = FakeRepository()
        val filter = HistoryFilter(repo, "all")
        assertFalse("no number before the range fetch answered", filter.loaded)
        assertEquals(10, filter.shown)
        filter.load()
        assertTrue(filter.loaded)
        assertEquals(listOf("all" to 200), repo.asked)
        assertEquals(3, filter.jobs.size)
        filter.showMore()
        assertEquals(30, filter.shown)
        filter.showMore()
        assertEquals(50, filter.shown)

        filter.selectRange(this, "7d")
        assertFalse("a new range has no answer yet", filter.loaded)
        assertEquals("a new range starts at the first page", 10, filter.shown)
        assertTrue(filter.jobs.isEmpty())
        testScheduler.advanceUntilIdle()
        assertTrue(filter.loaded)
        assertEquals("7d" to 200, repo.asked.last())
    }

    @Test
    fun `MUTATION PIN -- a failed first fetch is an error, not a loaded empty list`() = runTest {
        val filter = HistoryFilter(FakeRepository(fail = true), "24h")
        assertNull("still loading: neither an error", filter.error)
        assertFalse("nor an answer", filter.loaded)
        filter.load()
        assertFalse(filter.loaded)
        assertEquals("down", filter.error)
        assertTrue(filter.jobs.isEmpty())
    }

    @Test
    fun `MUTATION PIN -- a failed reload keeps the older rows, the next answer clears the error`() = runTest {
        val repo = FakeRepository()
        val filter = HistoryFilter(repo, "all")
        filter.load()
        repo.fail = true
        filter.load()
        assertEquals("the older rows survive", 3, filter.jobs.size)
        assertTrue(filter.loaded)
        assertEquals("down", filter.error)
        repo.fail = false
        filter.load()
        assertNull(filter.error)
    }

    @Test
    fun `MUTATION PIN -- a failed fetch is retried after the gap, never two at once, and not after a success`() = runTest {
        var now = 1_000L
        val repo = FakeRepository(fail = true)
        val filter = HistoryFilter(repo, "all", nowMs = { now })
        filter.retryIfDue(this)
        testScheduler.advanceUntilIdle()
        assertEquals("nothing failed yet", 0, repo.asked.size)
        filter.load()

        now += HISTORY_RETRY_MS - 1
        filter.retryIfDue(this)
        testScheduler.advanceUntilIdle()
        assertEquals("no retry within the gap", 1, repo.asked.size)

        now += 1
        val gate = CompletableDeferred<Unit>()
        repo.gate = gate
        filter.retryIfDue(this)
        testScheduler.advanceUntilIdle()
        assertEquals("one retry after the gap", 2, repo.asked.size)
        now += HISTORY_RETRY_MS
        filter.retryIfDue(this)
        testScheduler.advanceUntilIdle()
        assertEquals("none while one is out", 2, repo.asked.size)
        assertEquals("the error stays until the retry answers", "down", filter.error)

        repo.fail = false
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertTrue(filter.loaded)
        assertNull(filter.error)
        now += HISTORY_RETRY_MS
        filter.retryIfDue(this)
        testScheduler.advanceUntilIdle()
        assertEquals("no retry after a success", 2, repo.asked.size)
    }

    @Test
    fun `MUTATION PIN -- restart forgets a failure at once and asks again, and leaves an answer alone`() = runTest {
        val repo = FakeRepository(fail = true)
        val filter = HistoryFilter(repo, "all")
        filter.load()
        assertEquals("down", filter.error)
        repo.fail = false
        filter.restart(this)
        assertNull("loading again, before the new answer", filter.error)
        testScheduler.advanceUntilIdle()
        assertTrue(filter.loaded)
        assertEquals(2, repo.asked.size)
        filter.restart(this)
        testScheduler.advanceUntilIdle()
        assertTrue(filter.loaded)
        assertEquals("an answer is in: nothing to ask", 2, repo.asked.size)
    }

    @Test
    fun `MUTATION PIN -- a range change drops the error, and clear drops a late answer`() = runTest {
        val repo = FakeRepository(fail = true)
        val filter = HistoryFilter(repo, "all")
        filter.load()
        filter.selectRange(this, "7d")
        assertNull("the new range is loading", filter.error)
        testScheduler.advanceUntilIdle()
        assertEquals("down", filter.error)

        repo.fail = false
        val gate = CompletableDeferred<Unit>()
        repo.gate = gate
        launch { filter.load() }
        testScheduler.advanceUntilIdle()
        filter.clear()
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertFalse("the late answer is dropped", filter.loaded)
        assertTrue(filter.jobs.isEmpty())
    }

    @Test
    fun `MUTATION PIN -- a fetch still out when the range changes is dropped, whether it answers or fails`() = runTest {
        for (lateFails in listOf(false, true)) {
            val repo = FakeRepository()
            val filter = HistoryFilter(repo, "all")
            val left = CompletableDeferred<Unit>()
            repo.gate = left
            launch { filter.load() }
            testScheduler.advanceUntilIdle()
            val chosen = CompletableDeferred<Unit>()
            repo.gate = chosen
            filter.selectRange(this, "7d")
            testScheduler.advanceUntilIdle()
            assertEquals("both fetches are out", listOf("all" to 200, "7d" to 200), repo.asked)

            repo.fail = lateFails
            left.complete(Unit)
            testScheduler.advanceUntilIdle()
            assertFalse("the left range's answer is not the new one's", filter.loaded)
            assertTrue(filter.jobs.isEmpty())
            assertNull("nor is its error", filter.error)

            repo.fail = false
            chosen.complete(Unit)
            testScheduler.advanceUntilIdle()
            assertTrue(filter.loaded)
            assertEquals(3, filter.jobs.size)
        }
    }

    @Test
    fun `MUTATION PIN -- rows forgotten after Delete history do not come back when the re-read fails`() = runTest {
        val repo = FakeRepository()
        val filter = HistoryFilter(repo, "all")
        filter.load()
        filter.clear()
        assertTrue(filter.jobs.isEmpty())
        assertFalse(filter.loaded)
        repo.fail = true
        filter.load()
        assertTrue(filter.jobs.isEmpty())
        assertFalse(filter.loaded)
        assertEquals("down", filter.error)
    }
}
