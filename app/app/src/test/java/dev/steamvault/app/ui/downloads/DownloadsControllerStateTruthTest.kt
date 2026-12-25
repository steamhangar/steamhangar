package dev.steamvault.app.ui.downloads

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.GameDetail
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.JobControlOut
import dev.steamvault.app.net.model.JobDetail
import dev.steamvault.app.net.model.JobMoveOut
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.PrefillJobRef
import dev.steamvault.app.polling.PollingIntervals
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.repo.JobsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class StateTruthJobs(var fail: Boolean) : JobsRepository {
    override suspend fun list(limit: Int): List<JobSummary> {
        if (fail) throw VaultApiError.Network("down")
        return listOf(JobSummary(id = 1, appid = 10, type = "prefill", status = "done", created_at = "2026-10-01T10:00:00Z"))
    }
    override suspend fun detail(id: Int): JobDetail = error("unused")
    override suspend fun prefill(appids: List<Int>): List<PrefillJobRef> = error("unused")
    override suspend fun prefillCached(): List<PrefillJobRef> = error("unused")
    override suspend fun prefillVerify(appids: List<Int>): List<PrefillJobRef> = error("unused")
    override suspend fun cancel(id: Int): JobControlOut = error("unused")
    override suspend fun pause(id: Int): JobControlOut = error("unused")
    override suspend fun resume(id: Int): JobControlOut = error("unused")
    override suspend fun moveJob(id: Int, position: Int): JobMoveOut = error("unused")
}

private class StateTruthGames : GamesRepository {
    override suspend fun list(): List<GameSummary> = emptyList()
    override suspend fun detail(appid: Int): GameDetail = error("unused")
}

private class StateTruthStrings : DownloadsStrings {
    override fun pauseRequested() = "pause"
    override fun resuming() = "resume"
    override fun cancelRequested() = "cancel"
    override fun actionFailedFallback() = "failed"
    override fun logFetchErrorFallback() = "log failed"
    override fun queuedForDownload() = "queued"
}

/** WP STATE-TRUTH-1-ANDROID: the controller knows whether a jobs answer is in. */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsControllerStateTruthTest {
    @Test
    fun `MUTATION PIN -- jobs are known only after an answer, and a later failure keeps them`() = runTest {
        val repo = StateTruthJobs(fail = true)
        val c = DownloadsController(repo, StateTruthGames(), StateTruthStrings())
        assertFalse(c.jobsKnown)
        assertNull(c.loadError)
        c.refreshJobsOnce()
        assertFalse("a failed poll is no answer", c.jobsKnown)
        assertEquals("down", c.loadError)

        repo.fail = false
        c.refreshJobsOnce()
        assertTrue(c.jobsKnown)
        assertNull(c.loadError)

        repo.fail = true
        c.refreshJobsOnce()
        assertTrue(c.jobsKnown)
        assertEquals("the older jobs survive", listOf(1), c.jobs.map { it.id })
    }

    @Test
    fun `MUTATION PIN -- onRecovered runs once, with the first answer after a failure, and not without one`() = runTest {
        val repo = StateTruthJobs(fail = true)
        val c = DownloadsController(repo, StateTruthGames(), StateTruthStrings())
        var recovered = 0
        c.onRecovered = {
            recovered++
            assertTrue("the answer is already in", c.jobsKnown)
        }
        c.refreshJobsOnce()
        assertTrue(c.firstLoadFailed)
        assertEquals(0, recovered)
        repo.fail = false
        c.refreshJobsOnce()
        assertFalse(c.firstLoadFailed)
        assertEquals(1, recovered)
        repo.fail = true
        c.refreshJobsOnce()
        assertFalse("older jobs are on screen", c.firstLoadFailed)
        repo.fail = false
        c.refreshJobsOnce()
        assertEquals("a later failure is no failed first load", 1, recovered)

        val healthy = DownloadsController(StateTruthJobs(fail = false), StateTruthGames(), StateTruthStrings())
        healthy.onRecovered = { recovered++ }
        healthy.refreshJobsOnce()
        assertEquals("nothing failed before", 1, recovered)
    }

    @Test
    fun `MUTATION PIN -- onAnswer runs after a poll that got through, also when nothing changed, not after a failure`() = runTest {
        val repo = StateTruthJobs(fail = true)
        val c = DownloadsController(repo, StateTruthGames(), StateTruthStrings())
        var answers = 0
        val poll = launch { c.pollJobsForever(onAnswer = { answers++ }) }
        runCurrent()
        assertEquals("the first poll failed", 0, answers)
        repo.fail = false
        advanceTimeBy(PollingIntervals.JOBS_SLOW_MS)
        runCurrent()
        assertEquals(1, answers)
        advanceTimeBy(PollingIntervals.JOBS_SLOW_MS)
        runCurrent()
        assertEquals("the same answer again", 2, answers)
        repo.fail = true
        advanceTimeBy(PollingIntervals.JOBS_SLOW_MS)
        runCurrent()
        assertEquals("an older answer does not count for a failed poll", 2, answers)
        poll.cancel()
    }
}
