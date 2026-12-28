package dev.steamvault.app.ui.detail

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.CacheDeletionOut
import dev.steamvault.app.net.model.DeletePlanOut
import dev.steamvault.app.net.model.GameDetail
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.GcJobRef
import dev.steamvault.app.net.model.JobControlOut
import dev.steamvault.app.net.model.JobDetail
import dev.steamvault.app.net.model.JobMoveOut
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.MappingEntry
import dev.steamvault.app.net.model.PlanMemberOut
import dev.steamvault.app.net.model.PrefillJobRef
import dev.steamvault.app.net.model.RepairDepotOut
import dev.steamvault.app.net.model.RepairOut
import dev.steamvault.app.repo.CacheRepository
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.repo.JobsRepository
import dev.steamvault.app.repo.MappingRepository
import dev.steamvault.app.repo.OffCardInfoRepository
import dev.steamvault.app.ui.library.CacheDeletes
import dev.steamvault.app.ui.library.cacheDeleteSource
import dev.steamvault.app.ui.library.deletedOut
import dev.steamvault.app.ui.library.logic.RepairFlowState
import dev.steamvault.app.ui.library.processScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** WP DELETE-BG-1b and APP-DELETE-STALE-1: the detail sheet's delete. */
class DetailControllerDeleteTest {

    private fun notUsed(): Nothing = error("not used here")

    private fun row(appid: Int, bytes: Long) = GameSummary(appid = appid, name = "Game $appid", status = "idle", depot_count = 1, size_bytes = bytes)

    private inner class Games : GamesRepository {
        val details = mutableMapOf<Int, CompletableDeferred<GameDetail>>()
        var bytes = 5L
        var gone = false
        override suspend fun list(): List<GameSummary> = listOf(row(1, bytes))
        override suspend fun detail(appid: Int): GameDetail {
            if (gone) throw VaultApiError.NotFound("gone", 404)
            return details[appid]?.await() ?: GameDetail(appid = appid, name = "Game $appid", status = "done", size_bytes = bytes)
        }
    }

    private inner class Cache : CacheRepository {
        val log = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val plans = mutableMapOf<Int, CompletableDeferred<DeletePlanOut>>()
        override suspend fun delete(appid: Int): CacheDeletionOut {
            log += "delete $appid"
            gate.await()
            return deletedOut(appid, 1)
        }
        override suspend fun gc(appid: Int, execute: Boolean): GcJobRef = notUsed()
        val dryRun = CompletableDeferred<RepairOut>()
        override suspend fun repair(appid: Int, execute: Boolean): RepairOut = dryRun.await()
        override suspend fun deletePlan(appid: Int): DeletePlanOut = plans[appid]?.await() ?: plan(appid)
        override suspend fun deleteWithPackages(appid: Int, members: List<Int>): CacheDeletionOut {
            log += "delete $appid with $members"
            gate.await()
            return deletedOut(appid, 1)
        }
    }

    private fun plan(appid: Int) = DeletePlanOut(
        appid = appid,
        members = listOf(PlanMemberOut(appid, "parent"), PlanMemberOut(appid + 1, "package")),
    )

    /** Any prefill or verify fails the test: nothing here may start one. */
    private inner class Jobs : JobsRepository {
        override suspend fun list(limit: Int): List<JobSummary> = notUsed()
        override suspend fun detail(id: Int): JobDetail = notUsed()
        override suspend fun prefill(appids: List<Int>): List<PrefillJobRef> = notUsed()
        override suspend fun prefillCached(): List<PrefillJobRef> = notUsed()
        override suspend fun prefillVerify(appids: List<Int>): List<PrefillJobRef> = notUsed()
        override suspend fun cancel(id: Int): JobControlOut = notUsed()
        override suspend fun pause(id: Int): JobControlOut = notUsed()
        override suspend fun resume(id: Int): JobControlOut = notUsed()
        override suspend fun moveJob(id: Int, position: Int): JobMoveOut = notUsed()
    }

    private object EmptyMapping : MappingRepository {
        override suspend fun list(): List<MappingEntry> = emptyList()
    }

    private object Texts : DetailStrings {
        override fun queuedForDownload() = "queued"
        override fun pauseRequested() = "pause"
        override fun resuming() = "resume"
        override fun cancelRequested() = "cancel"
        override fun actionFailedFallback() = "failed"
        override fun loadErrorFallback() = "load failed"
    }

    private val games = Games()
    private val cache = Cache()

    private fun TestScope.controller() = DetailController(
        games, Jobs(), EmptyMapping, cache, OffCardInfoRepository, Texts,
        CacheDeletes(cacheDeleteSource(cache, games), processScope()),
    )

    private fun TestScope.opened(appid: Int = 1) = controller().also {
        it.open(this, appid, "Game $appid", isKnownToVault = true)
        advanceUntilIdle()
    }

    @Test
    fun `MUTATION PIN -- confirming closes the dialog, keeps the sheet and leaves the request to the owner`() = runTest {
        val c = opened()
        c.openDeleteConfirm()
        assertTrue(c.showDeleteConfirm)
        c.confirmDelete()
        assertFalse(c.showDeleteConfirm)
        assertEquals(1, c.openAppid)
        assertEquals("Deleting Game 1…", c.toast)
        advanceUntilIdle()
        assertEquals(listOf("delete 1"), cache.log)

        c.close() // leaving the sheet changes nothing
        cache.gate.complete(Unit)
        advanceUntilIdle()
        assertEquals("Deleted Game 1. Freed 1.0 GB.", c.deletes.notices.single().text)
    }

    @Test
    fun `MUTATION PIN -- a grouped delete sends exactly the plan's members`() = runTest {
        val c = opened()
        c.openGroupDeleteConfirm(this)
        advanceUntilIdle()
        c.confirmGroupDelete()
        assertTrue(c.groupDelete is GroupDeleteUiState.Hidden)
        assertTrue(c.deletes.isDeleting(2))
        advanceUntilIdle()
        assertEquals(listOf("delete 1 with [1, 2]"), cache.log)
    }

    @Test
    fun `MUTATION PIN -- a late plan does not reopen the dialog`() = runTest {
        val late = CompletableDeferred<DeletePlanOut>().also { cache.plans[1] = it }
        val c = opened()
        c.openGroupDeleteConfirm(this)
        advanceUntilIdle()
        c.closeGroupDeleteConfirm()
        late.complete(plan(1))
        advanceUntilIdle()
        assertTrue(c.groupDelete is GroupDeleteUiState.Hidden)
    }

    @Test
    fun `MUTATION PIN -- a late plan or its error never lands in the sheet of another game`() = runTest {
        for (failing in listOf(false, true)) {
            val late = CompletableDeferred<DeletePlanOut>().also { cache.plans[1] = it }
            val c = opened()
            c.openGroupDeleteConfirm(this)
            advanceUntilIdle()
            c.open(this, 7, "Game 7", isKnownToVault = true)
            c.openGroupDeleteConfirm(this)
            advanceUntilIdle()
            if (failing) late.completeExceptionally(VaultApiError.Server("boom", 500)) else late.complete(plan(1))
            advanceUntilIdle()
            assertEquals("failing=$failing", 7, (c.groupDelete as GroupDeleteUiState.Ready).plan.appid)
        }
    }

    @Test
    fun `MUTATION PIN -- a late detail answer never lands in the sheet of another game`() = runTest {
        val late = CompletableDeferred<GameDetail>().also { games.details[1] = it }
        val c = controller()
        c.open(this, 1, "Game 1", isKnownToVault = true)
        advanceUntilIdle()
        c.open(this, 7, "Game 7", isKnownToVault = true)
        advanceUntilIdle()
        late.complete(GameDetail(appid = 1, name = "Game 1", status = "done"))
        advanceUntilIdle()
        assertEquals(7, c.detail?.appid)
    }

    @Test
    fun `MUTATION PIN -- no download, update, verify or package retry of a game being deleted`() = runTest {
        val c = opened()
        c.openGroupDeleteConfirm(this)
        advanceUntilIdle()
        c.confirmGroupDelete()
        val attempts = listOf<() -> Unit>(
            { c.startDownload(this) },
            { c.startUpdate(this, listOf(1), emptyList()) },
            { c.startVerify(this, listOf(1)) },
            { c.retryPackage(this, 2) {} },
            { c.startRepair(this, 1, "Game 1") {} },
        )
        for (attempt in attempts) {
            c.dismissToast()
            attempt()
            advanceUntilIdle() // Jobs fails the test on any request
            assertEquals("This game is being deleted from the cache. Try again when that is done.", c.toast)
        }
    }

    @Test
    fun `after the delete the sheet takes the new state at once and reads the depots again`() = runTest {
        val c = opened()
        val gate = CompletableDeferred<GameDetail>().also { games.details[1] = it }
        val reload = launchReload(c, row(1, 0L))
        assertEquals("before the read", 0L, c.detail?.size_bytes)
        gate.complete(GameDetail(appid = 1, name = "Fresh", status = "idle"))
        advanceUntilIdle()
        assertEquals("Fresh", c.detail?.name)
        assertTrue(reload.isCompleted)

        games.gone = true
        c.reloadAfterDelete(null)
        assertTrue(c.notTracked)
    }

    private fun TestScope.launchReload(c: DetailController, row: GameSummary) =
        launch { c.reloadAfterDelete(row) }.also { testScheduler.runCurrent() }

    @Test
    fun `MUTATION PIN -- a repair check still running when the delete is confirmed opens no dialog`() = runTest {
        val c = opened()
        c.startRepair(this, 1, "Game 1") { error("nothing to re-read") }
        advanceUntilIdle()
        assertTrue(c.repair.state is RepairFlowState.Checking)
        c.openDeleteConfirm()
        c.confirmDelete()
        cache.dryRun.complete(
            RepairOut(appid = 1, damaged_chunks = 3, damaged_bytes = 9L, depots = listOf(RepairDepotOut(2, "1", 3, 9L))),
        )
        advanceUntilIdle()
        assertTrue(c.repair.state is RepairFlowState.Idle)
        assertEquals("Deleting Game 1…", c.toast)
        assertFalse(c.repairInFlight)
    }
}
