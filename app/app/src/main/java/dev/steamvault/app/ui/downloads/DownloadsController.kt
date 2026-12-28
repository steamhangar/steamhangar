package dev.steamvault.app.ui.downloads

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.ClientPriorityOut
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.ScheduleOut
import dev.steamvault.app.net.model.SettingsOut
import dev.steamvault.app.polling.PollingIntervals
import dev.steamvault.app.repo.CacheRepository
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.repo.JobsRepository
import dev.steamvault.app.repo.ScheduleRepository
import dev.steamvault.app.repo.SettingsRepository
import dev.steamvault.app.ui.library.logic.BEING_DELETED_TEXT
import dev.steamvault.app.ui.downloads.logic.BULK_TOAST_MS
import dev.steamvault.app.ui.downloads.logic.CLIENT_PRIORITY_POLL_MS
import dev.steamvault.app.ui.downloads.logic.BulkKind
import dev.steamvault.app.ui.downloads.logic.QueueMove
import dev.steamvault.app.ui.downloads.logic.TOAST_MS
import dev.steamvault.app.ui.downloads.logic.ExcerptCache
import dev.steamvault.app.ui.downloads.logic.ExcerptFetchState
import dev.steamvault.app.ui.downloads.logic.bulkBarState
import dev.steamvault.app.ui.downloads.logic.bulkPauseTargets
import dev.steamvault.app.ui.downloads.logic.bulkResumeTargets
import dev.steamvault.app.ui.downloads.logic.bulkSummary
import dev.steamvault.app.ui.downloads.logic.VerifyMode
import dev.steamvault.app.ui.downloads.logic.describeUpdateStartError
import dev.steamvault.app.ui.downloads.logic.describeVerifyStartError
import dev.steamvault.app.ui.downloads.logic.summarizeVerifyStart
import dev.steamvault.app.ui.downloads.logic.summarizeUpdateStart
import dev.steamvault.app.ui.downloads.logic.withQueuePositions
import dev.steamvault.app.ui.downloads.logic.moveTargetIndex
import dev.steamvault.app.ui.downloads.logic.partitionJobs
import dev.steamvault.app.ui.downloads.logic.reorderIds
import dev.steamvault.app.ui.downloads.logic.runBulkPause
import dev.steamvault.app.ui.downloads.logic.runBulkResume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

/** WP CAP-503-FIX-1b: how often an idle hold poll looks for an active job
 * (no request is made while nothing is active). */
private const val IDLE_HOLD_CHECK_MS = 1000L

/**
 * Everything the Downloads screen needs (WP 4b.5 brief) — same thin-glue
 * shape `ui/library/LibraryController.kt` documents: state + suspend
 * orchestration only, every DECISION delegates to `ui/downloads/logic/`
 * pure functions. Not an `androidx.lifecycle.ViewModel` (same house
 * pattern), held via `remember` in `DownloadsScreen.kt`, so it does not
 * survive leaving the Downloads tab — a fresh poll on next visit, same
 * accepted trade `LibraryController` documents.
 *
 * **Job control is non-optimistic (WP brief).** [pause]/[resume]/[cancel]
 * never mutate [jobs] locally on success — the next `GET /v1/jobs` poll
 * tick (kicked early by [refreshJobsOnce] right after the call, mirroring
 * `web`'s `store.refreshNow()`) is what actually updates what is on
 * screen. This matches `web/js/views/downloads.js`'s documented "server
 * confirms" pattern exactly, and it is why [busyJobIds] — not a locally
 * guessed job status — is what disables a button for the duration of its
 * own network call (WP brief: "busy-state on buttons during the call").
 */
class DownloadsController(
    private val jobsRepository: JobsRepository,
    private val gamesRepository: GamesRepository,
    private val strings: DownloadsStrings,
    /** WP UPD-6: `GET /v1/schedule` for the "Updates available" note;
     * `null` = no note (nothing to read it from). */
    private val scheduleRepository: ScheduleRepository? = null,
    /** WP RATE-TILE: `GET /v1/settings` for the upstream rate cap line on
     * "Current speed"; `null` = no line. */
    private val settingsRepository: SettingsRepository? = null,
    /** WP ANDROID-DL-2: `POST /v1/cache/{appid}/repair` for the
     * "Incomplete" rows' "Repair"; `null` = no Repair button. */
    cacheRepository: CacheRepository? = null,
    /** WP CAP503-NITS-1: the clock behind [clientPriorityReadAt] (tests). */
    private val now: () -> Instant = { Instant.now() },
    /** WP DELETE-BG-1b: whether an app is being deleted from the cache
     * (`CacheDeletes.isDeleting`): no Retry, update, completion or repair
     * for it then. The rows offer none; a tap can still race the mark. */
    private val isDeleting: (Int) -> Boolean = { false },
) {
    /** WP ANDROID-DL-2: the Repair flow of the "Incomplete" rows
     * (`RepairFlow.kt`), `null` without a cache repository. */
    val repair: RepairFlow? = cacheRepository?.let { RepairFlow(it) }

    var jobs by mutableStateOf<List<JobSummary>>(emptyList())
        private set

    /** WP STATE-TRUTH-1-ANDROID: `true` once one `GET /v1/jobs` poll
     * succeeded; before that an empty [jobs] says nothing. */
    var jobsKnown by mutableStateOf(false)
        private set
    var games by mutableStateOf<List<GameSummary>>(emptyList())
        private set
    var loadError by mutableStateOf<String?>(null)
        private set

    /** WP STATE-TRUTH-NITS-2: no jobs answer yet and the last poll failed.
     * The banner states the cause; the rest of the page only says that it
     * is not loaded. */
    val firstLoadFailed: Boolean get() = !jobsKnown && loadError != null

    /** Runs with the jobs answer that ends [firstLoadFailed], in the same
     * step, so the page never shows an older failure of its other requests. */
    var onRecovered: () -> Unit = {}
    var toast by mutableStateOf<String?>(null)
        private set

    /** WP CAP-503-FIX-1b: the last `GET /v1/client-priority` answer while a
     * job is queued, running or paused; `null` = not known, nothing active,
     * or an older server without the route (no hold texts then). */
    var clientPriority by mutableStateOf<ClientPriorityOut?>(null)
        private set

    /** WP CAP503-NITS-1: when [clientPriority] was read. The hold texts drop
     * a resume time that has passed, measured against this: an unchanged
     * answer would not repaint them, a new read time does. */
    var clientPriorityReadAt by mutableStateOf(now())
        private set

    /** How long the screen shows [toast]; the aggregate bulk toast may carry
     * a server reason, so it stays longer (web `BULK_TOAST_MS`). */
    var toastMs: Long = TOAST_MS
        private set

    /** Job ids with a job-control call currently in flight FROM THIS
     * SCREEN — client-side only, cleared in the action's `finally` block
     * regardless of outcome. Deliberately not part of
     * `ui/downloads/logic/JobCardModel.kt`'s `JobCardModel` — see that
     * file's kdoc for why keeping it separate is what makes the
     * stop_request-only-diff stability guarantee provable at all. */
    var busyJobIds by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** `true` once one `GET /v1/games` poll succeeded -- gates the owned-
     * names load below (web `state.gamesKnown`): before the first games
     * poll every job "lacks a vault name" and would trigger it for nothing. */
    var gamesKnown by mutableStateOf(false)
        private set

    /** WP APP-FIX-2: appids with a failure-hint Retry call in flight. */
    var retryBusyAppids by mutableStateOf<Set<Int>>(emptySet())
        private set

    /** WP APP-FIX-2: history rows whose collapsed raw SteamPrefill output
     * (under a failure hint) the user opened. Closed by default, kept per
     * job for the life of this screen (web `st.rawOpen`). */
    var rawOutputOpenJobIds by mutableStateOf<Set<Int>>(emptySet())
        private set

    fun toggleRawOutput(jobId: Int) {
        rawOutputOpenJobIds = if (jobId in rawOutputOpenJobIds) rawOutputOpenJobIds - jobId else rawOutputOpenJobIds + jobId
    }

    private val excerptCache = ExcerptCache(fetchExcerpt = { jobId ->
        try {
            Result.success(jobsRepository.detail(jobId).log_excerpt ?: "")
        } catch (e: VaultApiError) {
            Result.failure(Exception(e.message ?: strings.logFetchErrorFallback(), e))
        }
    })

    /** Bumped after every [excerptCache] mutation so a composable that
     * reads it (alongside [excerptStateFor]) is scheduled to recompose --
     * see `DownloadsScreen.kt`'s `HistoryRow` for the read site. Needed
     * because [ExcerptCache] itself is a plain (Compose-free, by design --
     * see its kdoc) class, so its internal map mutations are not
     * Snapshot-observable on their own. `mutableIntStateOf` rather than the
     * generic `mutableStateOf<Int>` -- avoids the autoboxing a generic
     * `Int` snapshot state incurs (AGP lint's `AutoboxingStateCreation`
     * check). */
    var excerptVersion by mutableIntStateOf(0)
        private set

    fun excerptStateFor(jobId: Int): ExcerptFetchState = excerptCache.stateFor(jobId)

    /** Toggle a history row's expansion; kicks off the lazy fetch only when
     * the row is now expanded (mirrors `web`'s `toggleHistoryRow`). */
    fun toggleHistoryRow(scope: CoroutineScope, jobId: Int) {
        val next = excerptCache.toggleExpanded(jobId)
        excerptVersion++
        if (next.expanded) {
            scope.launch {
                excerptCache.ensureLoaded(jobId)
                excerptVersion++
            }
        }
    }

    // ---- polling (called from LaunchedEffect + repeatOnLifecycle in DownloadsScreen.kt) --

    /** Adaptive-cadence poll (fast while a job is active), same decision
     * [PollingIntervals.nextJobsIntervalMs] already makes for the rest of
     * the app. [onAnswer] runs after every poll the server
     * answered, not after a failed one or one skipped for a move in flight. */
    suspend fun pollJobsForever(onAnswer: () -> Unit = {}) {
        while (true) {
            if (readJobs()) onAnswer()
            delay(PollingIntervals.nextJobsIntervalMs(jobs))
        }
    }

    /** Slow, fixed-cadence poll — this screen only needs `games` for name
     * lookups (`nameFor` in `ui/downloads/logic/JobCardModel.kt`), same
     * cadence `LibraryController.pollGamesForever` uses. */
    suspend fun pollGamesForever() {
        while (true) {
            refreshGamesOnce()
            delay(PollingIntervals.GAMES_MS)
        }
    }

    /** WP CAP-503-FIX-1b (web `holdPoll`): the client-priority hold every
     * 5 s, asked only while a job is active ([refreshClientPriorityOnce]).
     * An idle tick asks nothing, so it looks again after a second: a job
     * that appears (the first jobs poll of a visit included) gets its hold
     * text at once, like the web's nudge when a job becomes active.
     *
     * Returns when the server has no such route (`404`, older than schema
     * v34; WP CAP503-NITS-1): nothing more is asked until the screen starts
     * again. The web has no such stop: it ships with its API (ADR-0022,
     * addendum 2026-11-21), the app updates on its own. */
    suspend fun pollClientPriorityForever() {
        try {
            while (true) {
                if (!refreshClientPriorityOnce()) return
                delay(if (PollingIntervals.hasActiveJob(jobs)) CLIENT_PRIORITY_POLL_MS else IDLE_HOLD_CHECK_MS)
            }
        } finally {
            // The screen stopped (left or backgrounded): no stale hold text
            // when it starts again before the next read.
            clientPriority = null
        }
    }

    /** One hold read: nothing is asked while no job is queued, running or
     * paused (nothing can be held or waiting then); a failed read shows no
     * hold text rather than a stale one. Returns `false` only for a `404`
     * (an older server without the route: asking again is pointless); any
     * other failure is worth a retry. */
    suspend fun refreshClientPriorityOnce(): Boolean {
        if (!PollingIntervals.hasActiveJob(jobs)) {
            clientPriority = null
            return true
        }
        try {
            val answer = jobsRepository.clientPriority()
            clientPriorityReadAt = now()
            clientPriority = answer
        } catch (e: VaultApiError) {
            clientPriority = null
            return e !is VaultApiError.NotFound
        }
        return true
    }

    suspend fun refreshJobsOnce() {
        readJobs()
    }

    /** One `GET /v1/jobs`; `true` only when the server answered. */
    private suspend fun readJobs(): Boolean {
        // WP D20: while a move request is in flight the optimistic order must
        // not be overwritten by a poll that may predate the move; the
        // request's own refresh follows it.
        if (moveInFlight) return false
        try {
            jobs = jobsRepository.list()
            val recovered = firstLoadFailed
            jobsKnown = true
            loadError = null
            if (recovered) onRecovered()
        } catch (e: VaultApiError) {
            loadError = e.message
            return false
        }
        return true
    }

    private var gamesEpoch = 0

    /** WP DELETE-BG-1b: the games list read after a delete ended, see
     * `LibraryController.applyFreshGames`. */
    fun applyFreshGames(rows: List<GameSummary>) {
        gamesEpoch++
        games = rows
        gamesKnown = true
    }

    suspend fun refreshGamesOnce() {
        val epoch = gamesEpoch
        try {
            val rows = gamesRepository.list()
            if (epoch == gamesEpoch) games = rows // an older answer never replaces a fresh list
            gamesKnown = true
        } catch (_: VaultApiError) {
            // A games-poll hiccup degrades name lookups to "Unknown app"
            // (nameFor's own fallback) rather than blanking the screen --
            // this screen's own error banner is owned by the jobs poll.
        }
    }

    /** Every toast goes through here, so a regular toast always resets the
     * duration a preceding bulk toast raised. */
    private fun showToast(text: String, durationMs: Long = TOAST_MS) {
        toastMs = durationMs
        toast = text
    }

    fun dismissToast() {
        toast = null
        toastMs = TOAST_MS
    }

    /** WP ANDROID-GAPS-1: a note from a flow outside this controller
     * ("Delete history"), shown through the same toast. */
    fun showNotice(text: String) = showToast(text)

    // ---- job control ----------------------------------------------------

    fun pause(scope: CoroutineScope, jobId: Int) = runControl(scope, jobId) {
        jobsRepository.pause(jobId)
        strings.pauseRequested()
    }

    fun resume(scope: CoroutineScope, jobId: Int) = runControl(scope, jobId) {
        jobsRepository.resume(jobId)
        strings.resuming()
    }

    fun cancel(scope: CoroutineScope, jobId: Int) = runControl(scope, jobId) {
        jobsRepository.cancel(jobId)
        strings.cancelRequested()
    }

    /**
     * WP APP-FIX-2: a failure hint's Retry -- a new prefill for the same app
     * (`POST /v1/prefill`; vault-api dedupes an in-flight one), then an
     * out-of-cadence jobs refresh. Mirrors web `downloads.js::onRetry`.
     */
    fun retry(scope: CoroutineScope, appid: Int) {
        if (appid in retryBusyAppids) return
        if (isDeleting(appid)) return showToast(BEING_DELETED_TEXT)
        retryBusyAppids = retryBusyAppids + appid
        scope.launch {
            try {
                jobsRepository.prefill(listOf(appid))
                showToast(strings.queuedForDownload())
                refreshJobsOnce()
            } catch (e: VaultApiError) {
                showToast(e.message ?: strings.actionFailedFallback())
            } finally {
                retryBusyAppids = retryBusyAppids - appid
            }
        }
    }

    // ---- Updates available (WP UPD-6, web downloads.js startUpdates) ----

    /** `GET /v1/schedule`, read once per screen visit ([loadSchedule]);
     * `null` = not known (not read yet, or the read failed): no note. */
    var schedule by mutableStateOf<ScheduleOut?>(null)
        private set

    /** WP RATE-TILE: `GET /v1/settings`, read once per screen visit
     * ([loadRateCap]); `null` = not known: no cap line rather than a guess. */
    var settings by mutableStateOf<SettingsOut?>(null)
        private set

    suspend fun loadRateCap() {
        val repo = settingsRepository ?: return
        settings = try {
            repo.get()
        } catch (_: VaultApiError) {
            null
        }
    }

    /** What an update request in flight is for: [UPDATES_ALL], an appid, or
     * `null`. One request at a time; every update button is disabled
     * meanwhile, the pressed one reads "Starting…". */
    var updatesInFlight by mutableStateOf<Int?>(null)
        private set

    suspend fun loadSchedule() {
        val repo = scheduleRepository ?: return
        schedule = try {
            repo.get()
        } catch (_: VaultApiError) {
            null // unknown: no note rather than a guess
        }
    }

    /** [appids] without the ones being deleted; says so when none is left. */
    private fun notDeleting(appids: List<Int>): List<Int> {
        val free = appids.filterNot(isDeleting)
        if (free.isEmpty()) showToast(BEING_DELETED_TEXT)
        return free
    }

    /**
     * "Update now" ([which] = the appid) or "Update all" ([which] =
     * [UPDATES_ALL]): `POST /v1/prefill` with exactly [appids] -- the
     * non-forced enqueue "Check & update" uses; the games then move into
     * the normal queue. Then an out-of-cadence jobs refresh.
     */
    fun startUpdates(scope: CoroutineScope, appids: List<Int>, which: Int) {
        if (updatesInFlight != null || appids.isEmpty()) return
        val free = notDeleting(appids)
        if (free.isEmpty()) return
        updatesInFlight = which
        scope.launch {
            try {
                val outcome = try {
                    summarizeUpdateStart(jobsRepository.prefill(free), games)
                } catch (e: VaultApiError) {
                    describeUpdateStartError(e)
                }
                showToast(outcome.message, if (outcome.long) BULK_TOAST_MS else TOAST_MS)
                if (outcome.refresh) refreshJobsOnce()
            } finally {
                updatesInFlight = null
            }
        }
    }

    // ---- Incomplete (WP CACHE-COMPLETE-1c, web downloads.js startCompletion) --

    /** What a completion request in flight is for: [VERIFY_ALL], an
     * appid, or `null`. One request at a time; every button of the section
     * is disabled meanwhile, the pressed one reads "Starting…". */
    var incompleteInFlight by mutableStateOf<Int?>(null)
        private set

    /**
     * "Complete now" ([which] = the appid) or "Verify all" ([which] =
     * [VERIFY_ALL]): `POST /v1/prefill/verify` with exactly [appids] (for
     * "Verify all": the listed rows "Complete now" is offered for, never
     * the server's own selection), a forced run per game. Then an
     * out-of-cadence jobs refresh, which moves the games into the queue.
     */
    fun startCompletion(scope: CoroutineScope, appids: List<Int>, which: Int) {
        if (incompleteInFlight != null || appids.isEmpty()) return
        val free = notDeleting(appids)
        if (free.isEmpty()) return
        incompleteInFlight = which
        scope.launch {
            try {
                val outcome = try {
                    summarizeVerifyStart(jobsRepository.prefillVerify(free), VerifyMode.COMPLETE)
                } catch (e: VaultApiError) {
                    describeVerifyStartError(e)
                }
                showToast(outcome.message, if (outcome.long) BULK_TOAST_MS else TOAST_MS)
                if (outcome.refresh) refreshJobsOnce()
            } finally {
                incompleteInFlight = null
            }
        }
    }

    /**
     * WP ANDROID-DL-2 (web `startRowRepair`): "Repair" on a row short only of
     * wrong-size chunks. The row's button reads "Checking…" while the dry run
     * is in flight ([incompleteInFlight] = the appid; a row offers either
     * "Verify" or "Repair", never both); the dialog takes over from there.
     */
    fun startRepair(scope: CoroutineScope, appid: Int, title: String) {
        val flow = repair ?: return
        if (incompleteInFlight != null || notDeleting(listOf(appid)).isEmpty()) return
        incompleteInFlight = appid
        scope.launch {
            try {
                flow.start(appid, title, onToast = { showToast(it) }, onRefresh = ::refreshAfterRepair)
            } finally {
                incompleteInFlight = null
            }
        }
    }

    /** After a repair answer: the figure and the queue changed (web
     * `store.refreshNow()`). */
    suspend fun refreshAfterRepair() {
        refreshGamesOnce()
        refreshJobsOnce()
    }

    // ---- Pause all / Resume all (WP WEB-FEAT-5, web downloads.js runBulk) --

    /** The bulk run in flight, or null. Both bulk buttons are disabled
     * while it is set. */
    var bulkBusy by mutableStateOf<BulkKind?>(null)
        private set

    /** Whether the Pause all confirm dialog is up. */
    var pauseAllConfirmOpen by mutableStateOf(false)
        private set

    /** Pause all's button: asks first (the dialog names the count). */
    fun requestPauseAll() {
        if (bulkBusy != null || !bulkBarState(jobs).pauseVisible) return
        pauseAllConfirmOpen = true
    }

    fun dismissPauseAll() {
        pauseAllConfirmOpen = false
    }

    /** The dialog's "Pause all". Targets are taken from [jobs] as they are
     * NOW, so anything that finished while the dialog was up is not sent. */
    fun confirmPauseAll(scope: CoroutineScope) {
        pauseAllConfirmOpen = false
        runBulk(scope, BulkKind.PAUSE)
    }

    /** Resume all's button: no confirmation. */
    fun resumeAll(scope: CoroutineScope) = runBulk(scope, BulkKind.RESUME)

    private fun runBulk(scope: CoroutineScope, kind: BulkKind) {
        if (bulkBusy != null) return
        val pauseTargets = bulkPauseTargets(jobs)
        val resumeTargets = bulkResumeTargets(jobs)
        val total = if (kind == BulkKind.PAUSE) pauseTargets.count else resumeTargets.size
        if (total == 0) return
        bulkBusy = kind
        scope.launch {
            try {
                val results = if (kind == BulkKind.PAUSE) {
                    runBulkPause(pauseTargets, { id -> jobsRepository.pause(id) })
                } else {
                    runBulkResume(resumeTargets, { id -> jobsRepository.resume(id) })
                }
                showToast(bulkSummary(kind, results).text, BULK_TOAST_MS)
            } finally {
                bulkBusy = null
            }
            refreshJobsOnce() // out-of-cadence refresh, mirrors store.refreshNow()
        }
    }

    // ---- queue reorder (WP D20, web downloads.js moveQueued) ---------------

    /** `true` while a `POST /v1/jobs/{id}/move` is in flight: one move at a
     * time, every move button is disabled meanwhile. */
    var moveInFlight by mutableStateOf(false)
        private set

    /**
     * Move the queued job [jobId] one place [move]. The list is reordered at
     * once (optimistic, [withQueuePositions]) and the request sent; on a
     * failure the previous list is restored and the reason toasted. The
     * server's answer is authoritative, so a jobs refresh follows either way.
     * Non-queued jobs, edge moves and a move already in flight are ignored.
     */
    fun moveQueued(scope: CoroutineScope, jobId: Int, move: QueueMove) {
        if (moveInFlight) return
        val ids = partitionJobs(jobs).queued.map { it.id }
        val from = ids.indexOf(jobId)
        if (from == -1) return
        val to = moveTargetIndex(move, from, ids.size) ?: return
        val next = reorderIds(ids, jobId, to)
        val before = jobs
        jobs = withQueuePositions(before, next)
        moveInFlight = true
        scope.launch {
            try {
                jobsRepository.moveJob(jobId, next.indexOf(jobId))
            } catch (e: VaultApiError) {
                jobs = before
                showToast(e.message ?: strings.actionFailedFallback())
            } finally {
                moveInFlight = false
            }
            refreshJobsOnce() // the server is authoritative, mirrors store.refreshNow()
        }
    }

    private fun runControl(scope: CoroutineScope, jobId: Int, action: suspend () -> String) {
        if (jobId in busyJobIds) return
        busyJobIds = busyJobIds + jobId
        scope.launch {
            try {
                showToast(action())
                refreshJobsOnce() // out-of-cadence refresh, mirrors store.refreshNow()
            } catch (e: VaultApiError) {
                showToast(e.message ?: strings.actionFailedFallback())
            } finally {
                busyJobIds = busyJobIds - jobId
            }
        }
    }
}

/** [DownloadsController.updatesInFlight] while "Update all" is in flight
 * (never a real appid). */
const val UPDATES_ALL = -1

/** [DownloadsController.incompleteInFlight] while "Verify all" is in
 * flight (never a real appid). */
const val VERIFY_ALL = -1
