package dev.steamvault.app.ui.library

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.BlockingJobOut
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
import dev.steamvault.app.repo.CacheRepository
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.repo.JobsRepository
import dev.steamvault.app.repo.MappingRepository
import dev.steamvault.app.storage.InMemoryLibraryPreferences
import dev.steamvault.app.ui.library.logic.DeleteItem
import dev.steamvault.app.ui.library.logic.ScriptedUpdates
import dev.steamvault.app.ui.library.logic.StatusActionType
import dev.steamvault.app.ui.library.logic.UpdateCheckNotice
import dev.steamvault.app.ui.library.logic.finishedStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** WP DELETE-BG-1b and APP-DELETE-STALE-1: the Library's delete dialog. */
class LibraryControllerDeleteTest {

    private fun notUsed(): Nothing = error("not used here")

    /** 1 and 2 are plain games, 20 has the package 21. */
    private val rows = listOf(
        GameSummary(appid = 1, name = "One", status = "done", depot_count = 1, size_bytes = 5L),
        GameSummary(appid = 2, name = "Two", status = "done", depot_count = 1, size_bytes = 5L),
        GameSummary(appid = 20, name = "Group", status = "done", depot_count = 1, size_bytes = 5L),
        GameSummary(appid = 21, name = "Pack", status = "done", depot_count = 1, size_bytes = 5L, parent_appid = 20, app_type = "dlc"),
    )

    private inner class Games : GamesRepository {
        val lists = mutableListOf<CompletableDeferred<List<GameSummary>>>()
        var gated = false
        val details = mutableMapOf<Int, CompletableDeferred<GameDetail>>()
        override suspend fun list(): List<GameSummary> =
            if (gated) CompletableDeferred<List<GameSummary>>().also { lists += it }.await() else rows
        override suspend fun detail(appid: Int): GameDetail =
            details[appid]?.await() ?: GameDetail(appid = appid, status = "done")
    }

    private inner class Cache : CacheRepository {
        val log = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        var blocked = false
        override suspend fun delete(appid: Int): CacheDeletionOut {
            log += "delete $appid"
            gate.await()
            return deletedOut(appid, 1)
        }
        override suspend fun gc(appid: Int, execute: Boolean): GcJobRef = notUsed()
        override suspend fun deletePlan(appid: Int) = DeletePlanOut(
            appid = appid,
            members = listOf(PlanMemberOut(20, "parent"), PlanMemberOut(21, "package")),
            blocked_by = if (blocked) listOf(BlockingJobOut(21, 5, "prefill", "running")) else emptyList(),
        )
        override suspend fun deleteWithPackages(appid: Int, members: List<Int>): CacheDeletionOut {
            log += "delete $appid with $members"
            gate.await()
            return deletedOut(appid, 1)
        }
    }

    private inner class Jobs : JobsRepository {
        val prefills = mutableListOf<List<Int>>()
        var cachedCalls = 0
        override suspend fun list(limit: Int): List<JobSummary> = emptyList()
        override suspend fun detail(id: Int): JobDetail = notUsed()
        override suspend fun prefill(appids: List<Int>): List<PrefillJobRef> = emptyList<PrefillJobRef>().also { prefills += appids }
        override suspend fun prefillCached(): List<PrefillJobRef> = emptyList<PrefillJobRef>().also { cachedCalls++ }
        override suspend fun prefillVerify(appids: List<Int>): List<PrefillJobRef> = notUsed()
        override suspend fun cancel(id: Int): JobControlOut = notUsed()
        override suspend fun pause(id: Int): JobControlOut = notUsed()
        override suspend fun resume(id: Int): JobControlOut = notUsed()
        override suspend fun moveJob(id: Int, position: Int): JobMoveOut = notUsed()
    }

    private object EmptyMapping : MappingRepository {
        override suspend fun list(): List<MappingEntry> = emptyList()
    }

    private object Texts : LibraryStrings {
        override fun queuedForDownload() = "queued"
        override fun pauseRequested() = "pause"
        override fun resuming() = "resuming"
        override fun actionFailedFallback() = "failed"
        override fun deletePlanErrorFallback() = "plan failed"
        override fun jobsQueued(count: Int) = "$count queued"
        override fun updateCheckNotice(notice: UpdateCheckNotice) = notice.toString()
    }

    private val games = Games()
    private val cache = Cache()
    private val jobs = Jobs()

    private fun TestScope.owner() = CacheDeletes(cacheDeleteSource(cache, games), processScope())

    private fun controller(deletes: CacheDeletes) = LibraryController(
        games, jobs, EmptyMapping, cache, ScriptedUpdates(statuses = listOf(finishedStatus())),
        InMemoryLibraryPreferences(), Texts, deletes,
    )

    private fun nameFor(id: Int) = rows.first { it.appid == id }.name!!

    @Test
    fun `MUTATION PIN -- confirming closes the dialog at once and sends the plan's members, one at a time`() = runTest {
        val deletes = owner()
        val c = controller(deletes)
        c.refreshGamesOnce()
        c.enterSelect(1)
        c.toggleSelect(20)
        c.openDeleteConfirm(this, listOf(20, 1))
        advanceUntilIdle()

        c.confirmDelete(::nameFor)
        assertTrue("closed without waiting for the server", c.deletePlan is DeletePlanUiState.Hidden)
        assertFalse(c.selecting)
        assertEquals("Deleting 2 games…", c.toast?.message)
        assertEquals(setOf(20, 21, 1), deletes.marks.keys)
        advanceUntilIdle()
        assertEquals(listOf("delete 20 with [20, 21]"), cache.log)

        cache.gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("delete 20 with [20, 21]", "delete 1"), cache.log)
        assertEquals("Deleted 2 games. Freed 2.0 GB.", deletes.notices.single().text)
        assertFalse(deletes.hasActive)
    }

    @Test
    fun `a blocked plan is not confirmed`() = runTest {
        cache.blocked = true
        val deletes = owner()
        val c = controller(deletes)
        c.refreshGamesOnce()
        c.openDeleteConfirm(this, listOf(20))
        advanceUntilIdle()
        c.confirmDelete(::nameFor)
        assertTrue(c.deletePlan is DeletePlanUiState.Ready)
        assertFalse(deletes.hasActive)
    }

    @Test
    fun `MUTATION PIN -- a plan that arrives after its dialog was closed does not reopen it`() = runTest {
        val late = CompletableDeferred<GameDetail>().also { games.details[1] = it }
        val c = controller(owner())
        c.refreshGamesOnce()
        c.openDeleteConfirm(this, listOf(1))
        advanceUntilIdle()
        c.closeDeleteConfirm()
        late.complete(GameDetail(appid = 1, status = "done"))
        advanceUntilIdle()
        assertTrue(c.deletePlan is DeletePlanUiState.Hidden)
    }

    @Test
    fun `MUTATION PIN -- a late plan or its error does not replace the dialog of another game`() = runTest {
        for (failing in listOf(false, true)) {
            val late = CompletableDeferred<GameDetail>().also { games.details[1] = it }
            val c = controller(owner())
            c.refreshGamesOnce()
            c.openDeleteConfirm(this, listOf(1))
            advanceUntilIdle()
            c.closeDeleteConfirm()
            c.openDeleteConfirm(this, listOf(2))
            advanceUntilIdle()
            if (failing) late.completeExceptionally(VaultApiError.Server("boom", 500)) else late.complete(GameDetail(appid = 1, status = "done"))
            advanceUntilIdle()
            assertEquals("failing=$failing", listOf(2), (c.deletePlan as DeletePlanUiState.Ready).ids)
        }
    }

    @Test
    fun `MUTATION PIN -- no download and no check and update while a game is being deleted`() = runTest {
        val deletes = owner()
        val c = controller(deletes)
        c.refreshGamesOnce()
        c.openDeleteConfirm(this, listOf(1))
        advanceUntilIdle()
        c.confirmDelete(::nameFor)
        c.onCardAction(this, 1, StatusActionType.DOWNLOAD)
        c.checkAndUpdateCachedGames(this)
        advanceUntilIdle()
        assertEquals(emptyList<List<Int>>(), jobs.prefills)
        assertEquals(0, jobs.cachedCalls)
        assertEquals("This game is being deleted from the cache. Try again when that is done.", c.toast?.message)
        c.onCardAction(this, 2, StatusActionType.DOWNLOAD)
        advanceUntilIdle()
        assertEquals("another game is free", listOf(listOf(2)), jobs.prefills)
    }

    @Test
    fun `MUTATION PIN -- a games answer asked for before the delete ended never replaces the fresh list`() = runTest {
        val c = controller(owner())
        games.gated = true
        launch { c.refreshGamesOnce() }
        advanceUntilIdle()
        val fresh = rows.drop(1)
        c.applyFreshGames(fresh)
        games.lists.single().complete(rows)
        advanceUntilIdle()
        assertEquals(fresh, c.games)
    }

    @Test
    fun `MUTATION PIN -- a bulk download leaves out what is being deleted`() = runTest {
        val deletes = owner()
        val c = controller(deletes)
        deletes.start(listOf(DeleteItem(1, "One")))
        c.startBulkDownload(this, listOf(1))
        advanceUntilIdle()
        assertEquals("This game is being deleted from the cache. Try again when that is done.", c.toast?.message)
        c.startBulkDownload(this, listOf(1, 2))
        advanceUntilIdle()
        assertEquals(listOf(listOf(2)), jobs.prefills)
        assertEquals("1 queued", c.toast?.message)
    }
}
