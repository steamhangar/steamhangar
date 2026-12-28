package dev.steamvault.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.steamvault.app.ui.theme.VaultColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.steamvault.app.ui.theme.vaultDangerButtonBorder
import dev.steamvault.app.ui.theme.vaultDangerButtonColors
import dev.steamvault.app.ui.traffic.logic.HeroStatus
import dev.steamvault.app.ui.traffic.logic.jobFigureParts
import dev.steamvault.app.ui.downloads.logic.FailureHintView
import dev.steamvault.app.ui.downloads.logic.NEWER_JOB_LINE
import dev.steamvault.app.ui.downloads.logic.failureHintViewFor
import dev.steamvault.app.ui.library.CacheDeletes
import dev.steamvault.app.ui.library.DeleteNoticeHost
import dev.steamvault.app.ui.library.OwnedLibraryController
import dev.steamvault.app.ui.library.logic.anyJobLacksVaultName
import dev.steamvault.app.ui.library.logic.ownedNamesByAppid
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.steamvault.app.R
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.repo.CacheRepository
import dev.steamvault.app.repo.GamesRepository
import dev.steamvault.app.repo.HistoryRepository
import dev.steamvault.app.repo.JobsRepository
import dev.steamvault.app.repo.ScheduleRepository
import dev.steamvault.app.repo.SettingsRepository
import dev.steamvault.app.repo.TrafficRepository
import dev.steamvault.app.ui.status.StatusKind
import dev.steamvault.app.ui.theme.VaultSnackbar
import dev.steamvault.app.ui.theme.VaultToastMargin
import dev.steamvault.app.ui.theme.vaultCommandBox
import dev.steamvault.app.ui.theme.vaultJobCardBorder
import dev.steamvault.app.ui.theme.vaultJobCardColors
import dev.steamvault.app.ui.theme.vaultPanelCardBorder
import dev.steamvault.app.ui.theme.vaultPanelCardColors
import dev.steamvault.app.ui.traffic.RangeChips
import dev.steamvault.app.ui.traffic.logic.EtaSmoother
import dev.steamvault.app.ui.traffic.TrafficPoll
import dev.steamvault.app.ui.traffic.TrafficRanges
import dev.steamvault.app.ui.traffic.logic.filterJobsByRange
import dev.steamvault.app.ui.traffic.logic.mergeJobLists
import dev.steamvault.app.ui.traffic.logic.rateCapLine
import dev.steamvault.app.ui.demo.DemoModeBanner
import dev.steamvault.app.ui.downloads.logic.ExcerptState
import dev.steamvault.app.ui.downloads.logic.HISTORY_CAPPED_TEXT
import dev.steamvault.app.ui.downloads.logic.HistoryPage
import dev.steamvault.app.ui.downloads.logic.HistoryRowModel
import dev.steamvault.app.ui.downloads.logic.emptyHistoryBoxText
import dev.steamvault.app.ui.downloads.logic.emptyJobsText
import dev.steamvault.app.ui.downloads.logic.historyDeletedText
import dev.steamvault.app.ui.downloads.logic.historyPage
import dev.steamvault.app.ui.downloads.logic.historySubtitle
import dev.steamvault.app.ui.downloads.logic.isHistoryCapped
import dev.steamvault.app.ui.downloads.logic.jobsUnknownSubtitle
import dev.steamvault.app.ui.downloads.logic.partialHistoryText
import dev.steamvault.app.ui.downloads.logic.showMoreLabel
import dev.steamvault.app.ui.downloads.logic.showMoreText
import dev.steamvault.app.ui.downloads.logic.ClientPriorityNotes
import dev.steamvault.app.ui.downloads.logic.JobCardModel
import dev.steamvault.app.ui.downloads.logic.clientPriorityNotes
import dev.steamvault.app.ui.downloads.logic.PartitionedJobs
import dev.steamvault.app.ui.downloads.logic.QueueMove
import dev.steamvault.app.ui.downloads.logic.QueueRowModel
import dev.steamvault.app.ui.downloads.logic.buildHistoryRowModel
import dev.steamvault.app.ui.downloads.logic.buildJobCardModel
import dev.steamvault.app.ui.downloads.logic.buildQueueRowModel
import dev.steamvault.app.ui.downloads.logic.JOB_SHORT_WORD
import dev.steamvault.app.ui.downloads.logic.JobCardMode
import dev.steamvault.app.ui.downloads.logic.partitionJobs
import dev.steamvault.app.ui.downloads.logic.selectExcerptDisplay
import dev.steamvault.app.ui.downloads.logic.nameFor
import dev.steamvault.app.ui.downloads.logic.pendingUpdates
import dev.steamvault.app.ui.downloads.logic.pendingIncomplete
import dev.steamvault.app.ui.downloads.logic.incompleteScheduleNote
import dev.steamvault.app.ui.downloads.logic.scheduleNote
import dev.steamvault.app.ui.library.logic.formatBytesGB
import dev.steamvault.app.ui.status.StatusIcon
import dev.steamvault.app.ui.status.StatusIconSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay

/**
 * The Downloads screen (WP 4b.5 brief): Active job card(s) + Paused section
 * as INDEPENDENT sections (the slot-release divergence,
 * `ui/downloads/logic/JobPartition.kt`'s kdoc), a FIFO queue with
 * positions, and history newest-first with lazily-fetched log excerpts.
 * State/orchestration lives in [DownloadsController] (kept thin, same
 * `ui/library/LibraryController.kt` precedent); this file is rendering plus
 * the two foreground-only poll loops, gated by [Lifecycle.State.STARTED]
 * via `repeatOnLifecycle` -- no WorkManager involved (WP 4b.8's job).
 *
 * **Phase 4c guard (binding, per the WP brief).** Nothing on this screen
 * ever checks for or starts a download on its own initiative -- every job
 * shown here already exists on the server, and [onRefresh] only re-polls
 * `GET /v1/jobs`/`GET /v1/games`, exactly like `web`'s own
 * `store.refreshNow()` boundary.
 *
 * @param onJobsSnapshot fired whenever a fresh `GET /v1/jobs` poll lands --
 *   the seam `MainActivity` uses to keep the bottom-nav pip
 *   ([dev.steamvault.app.ui.downloads.logic.countPending]) live while this
 *   screen (rather than Library) is the one actually polling jobs. See
 *   `MainActivity.kt`'s kdoc for the honest scope limitation this implies
 *   (the pip is only live while a jobs-polling screen is visible; a
 *   background-independent pip needs WP 4b.8's WorkManager wiring).
 * @param trafficRepository WP D15d: the statistics header and graph
 *   (`DownloadsStats.kt`, polled every 30 s while this screen is STARTED),
 *   the speed line under a running job, and the History range filter.
 * @param scheduleRepository WP UPD-6: `GET /v1/schedule` for the "Updates
 *   available" section's note (read once per visit); `null` = no note.
 * @param cacheRepository WP ANDROID-DL-2: "Repair" on the "Incomplete" rows
 *   (`RepairFlow.kt`); `null` = no Repair button.
 * @param showJobRequest WP ANDROID-DL-2: a job to scroll to once it is on
 *   screen (the detail sheet's "Show job" after a repair);
 *   [onShowJobHandled] is called once it is taken over.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    jobsRepository: JobsRepository,
    gamesRepository: GamesRepository,
    trafficRepository: TrafficRepository,
    ranges: TrafficRanges,
    ownedLibrary: OwnedLibraryController?,
    onJobsSnapshot: (List<JobSummary>) -> Unit = {},
    demoMode: Boolean,
    scheduleRepository: ScheduleRepository? = null,
    settingsRepository: SettingsRepository? = null,
    /** WP ANDROID-GAPS-1: "Delete history"; `null` = no Delete action. */
    historyRepository: HistoryRepository? = null,
    cacheRepository: CacheRepository? = null,
    showJobRequest: Int? = null,
    onShowJobHandled: () -> Unit = {},
    /** WP DELETE-BG-1b: the app's running deletes (process-wide). */
    deletes: CacheDeletes,
) {
    val scope = rememberCoroutineScope()
    val resources = LocalContext.current.resources
    val controller = remember {
        DownloadsController(
            jobsRepository,
            gamesRepository,
            AndroidDownloadsStrings(resources),
            scheduleRepository,
            settingsRepository,
            cacheRepository,
            isDeleting = deletes::isDeleting,
        )
    }
    DisposableEffect(controller, deletes) {
        val unsubscribe = deletes.onFreshGames { controller.applyFreshGames(it) }
        onDispose { unsubscribe() }
    }
    LaunchedEffect(controller) { controller.loadSchedule() } // WP UPD-6
    LaunchedEffect(controller) { controller.loadRateCap() } // WP RATE-TILE

    // The History range chosen last survives a tab switch (WP D15d review, web parity).
    val historyFilter = remember(trafficRepository) { HistoryFilter(trafficRepository, ranges.history) }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, controller, historyFilter) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // WP STATE-TRUTH-1-ANDROID: a poll that got through retries a failed
            // History fetch, in the screen's scope: the next poll must not cancel it.
            controller.pollJobsForever(onAnswer = { historyFilter.retryIfDue(scope) })
        }
    }
    LaunchedEffect(lifecycleOwner, controller) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            controller.pollGamesForever()
        }
    }
    // WP CAP-503-FIX-1b: the client-priority hold, asked only while a job is active.
    LaunchedEffect(lifecycleOwner, controller) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            controller.pollClientPriorityForever()
        }
    }
    LaunchedEffect(controller.jobs) { onJobsSnapshot(controller.jobs) }

    // WP D15d: statistics header + per-job speed (one poll); its range survives a tab switch too.
    val statsPoll = remember(trafficRepository) { downloadsStatsPoll(trafficRepository, ranges.statistics) }
    // WP JOB-SIZE-1: smoothed ETA speeds, one per visit and cleared each
    // time the screen starts (web nit: no rate kept across visits).
    val etaSmoother = remember(trafficRepository) { EtaSmoother() }
    LaunchedEffect(lifecycleOwner, statsPoll) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            etaSmoother.clear()
            statsPoll.pollForever()
        }
    }
    LaunchedEffect(historyFilter) { historyFilter.load() }
    SideEffect {
        controller.onRecovered = {
            statsPoll.restart(scope)
            historyFilter.restart(scope)
        }
    }
    val historyDelete = remember(historyRepository) { historyRepository?.let { HistoryDeleteFlow(it) } }

    val gamesByAppid = remember(controller.games) { controller.games.associateBy { it.appid } }
    // WP APP-FIX-2: titles in appTitle's order -- vault name, then the owned
    // list's name, then "App <id>". This screen never polls the relay: it
    // uses the list the Library already loaded, and starts the ONE load
    // itself only when a job on screen has no vault name and nothing was
    // loaded in this session yet (web downloads.js::maybeLoadOwnedNames).
    val ownedState = ownedLibrary?.state
    val ownedNames = remember(ownedState) { ownedNamesByAppid(ownedState?.ownedGamesOrNull) }
    val jobAppids = remember(controller.jobs) { controller.jobs.map { it.appid } }
    LaunchedEffect(controller.gamesKnown, jobAppids, gamesByAppid) {
        if (controller.gamesKnown && anyJobLacksVaultName(jobAppids, gamesByAppid)) ownedLibrary?.loadIfNeverLoaded()
    }
    val partition = remember(controller.jobs) { partitionJobs(controller.jobs) }
    val activeModels = remember(partition, gamesByAppid, ownedNames) {
        partition.running.map { buildJobCardModel(it, gamesByAppid, JobCardMode.ACTIVE, ownedNames) }
    }
    val pausedModels = remember(partition, gamesByAppid, ownedNames) {
        partition.paused.map { buildJobCardModel(it, gamesByAppid, JobCardMode.HELD, ownedNames) }
    }
    // WP JOB-SIZE-1: no ETA on a Verifying card (web `card.dataset.dk === KIND.VERIFY`).
    val verifyingJobIds = remember(activeModels) {
        activeModels.filter { it.kind == StatusKind.VERIFY }.map { it.jobId }.toSet()
    }
    val speedLines = jobSpeedLines(statsPoll, verifyingJobIds, etaSmoother)
    // WP CAP-503-FIX-1b: hold texts (paused for a device, pausing, runs
    // alongside by choice, the queue waiting), from the jobs and the hold.
    // WP CAP503-NITS-1: the read time is a key, so a resume time that has
    // passed drops out of the texts although the answer did not change.
    val clientNotes = remember(partition, controller.clientPriority, controller.clientPriorityReadAt) {
        clientPriorityNotes(partition, controller.clientPriority, controller.clientPriorityReadAt)
    }
    val queueModels = remember(partition, gamesByAppid, ownedNames) {
        partition.queued.mapIndexed { index, job -> buildQueueRowModel(job, index + 1, gamesByAppid, ownedNames) }
    }
    // WP UPD-6: "Updates available" -- flagged games without an active job
    // (WP DELETE-BG-1b: nor one being deleted, here and in "Incomplete").
    val updateRows = remember(controller.gamesKnown, controller.games, controller.jobs, gamesByAppid, ownedNames, deletes.marks) {
        if (!controller.gamesKnown) {
            emptyList()
        } else {
            pendingUpdates(controller.games, controller.jobs) { nameFor(it.appid, gamesByAppid, ownedNames) }
                .filterNot { deletes.isDeleting(it.appid) }
                .map { g ->
                    UpdateRowModel(
                        appid = g.appid,
                        name = nameFor(g.appid, gamesByAppid, ownedNames),
                        sizeLabel = formatBytesGB(g.size_bytes) ?: UPDATE_SIZE_UNKNOWN,
                    )
                }
        }
    }
    // WP CACHE-COMPLETE-1c: "Incomplete" -- measured below 100 %, no active
    // job, no update flag.
    val incompleteRows = remember(controller.gamesKnown, controller.games, controller.jobs, gamesByAppid, ownedNames, deletes.marks) {
        if (!controller.gamesKnown) {
            emptyList()
        } else {
            pendingIncomplete(controller.games, controller.jobs) { nameFor(it.appid, gamesByAppid, ownedNames) }
                .filterNot { deletes.isDeleting(it.appid) }
                .map { g -> incompleteRowModel(g, nameFor(g.appid, gamesByAppid, ownedNames), controller.jobs) }
        }
    }
    // WP D15d: the History list for the chosen range -- the newest jobs
    // merged with the `?range=` fetch, filtered by the server's own rule.
    val historyJobs = remember(controller.jobs, historyFilter.jobs) { mergeJobLists(controller.jobs, historyFilter.jobs) }
    val finishedJobs = remember(historyJobs, historyFilter.range) {
        partitionJobs(filterJobsByRange(historyJobs, historyFilter.range)).history
    }
    // WP ANDROID-DL-1 (web DOWNLOADS-3): the first 10 rows, then 20 more per
    // "Show more"; the capped note once every row of a full fetch is shown.
    val historyPaging = historyPage(finishedJobs.size, historyFilter.shown, capped = isHistoryCapped(historyFilter.jobs.size))
    val historyModels = remember(finishedJobs, historyPaging.visible, gamesByAppid, ownedNames) {
        finishedJobs.take(historyPaging.visible).map { buildHistoryRowModel(it, gamesByAppid, ownedNames) }
    }
    // The idle subline counts the ranged History list, not the 20-job poll.
    // Without any jobs answer nothing is "Idle" (WP STATE-TRUTH-1-ANDROID).
    val idleLine = jobsUnknownSubtitle(controller.jobsKnown, controller.loadError)
        ?: historySubtitle(historyFilter.loaded, finishedJobs.size, historyFilter.jobs.size)

    // WP ANDROID-DL-2 (web `highlightJob`): "Show job" after a repair, from
    // this screen's dialog or the detail sheet, scrolls to the job's card in
    // Active / Paused or its Queue row once a jobs poll has it.
    val listState = rememberLazyListState()
    var showJobId by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(showJobRequest) {
        if (showJobRequest != null) {
            showJobId = showJobRequest
            onShowJobHandled()
        }
    }
    LaunchedEffect(showJobId) {
        val id = showJobId ?: return@LaunchedEffect
        controller.refreshJobsOnce()
        listState.scrollToJob(id)
        showJobId = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.downloads_title))
                        Text(
                            text = downloadsSubtitle(partition, idleLine),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            val toast = controller.toast
            toast?.let { message ->
                LaunchedEffect(message) {
                    delay(controller.toastMs)
                    controller.dismissToast()
                }
                VaultSnackbar(message, modifier = Modifier.padding(VaultToastMargin))
            }
            if (toast == null) DeleteNoticeHost(deletes, modifier = Modifier.padding(VaultToastMargin)) // WP DELETE-BG-1b
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (demoMode) DemoModeBanner()
            // WP STATE-TRUTH-NITS-2: the one place that states and announces the
            // cause; the lists below only say that they are not loaded.
            controller.loadError?.let { error ->
                Text(
                    text = stringResource(R.string.downloads_load_error, error),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            PauseAllDialog(controller, scope)
            controller.repair?.let { flow ->
                RepairDialog(flow, scope, onRefresh = controller::refreshAfterRepair, onShowJob = { showJobId = it })
            }
            if (historyDelete != null) {
                HistoryDeleteDialog(historyDelete, scope) { result ->
                    controller.showNotice(historyDeletedText(result))
                    historyFilter.clear()
                    // Jobs first: the History list merges the 20-job poll, so
                    // deleted rows must leave it before the ranged list answers.
                    controller.refreshJobsOnce()
                    historyFilter.load()
                    statsPoll.refreshOnce()
                }
            }
            DownloadsBody(
                partition = partition,
                clientNotes = clientNotes,
                activeModels = activeModels,
                pausedModels = pausedModels,
                updateRows = updateRows,
                incompleteRows = incompleteRows,
                queueModels = queueModels,
                historyModels = historyModels,
                historyPaging = historyPaging,
                historyJobs = historyJobs,
                controller = controller,
                scope = scope,
                statsPoll = statsPoll,
                speedLines = speedLines,
                historyFilter = historyFilter,
                ranges = ranges,
                historyDelete = historyDelete,
                listState = listState,
            )
        }
    }
}

@Composable
private fun DownloadsBody(
    partition: PartitionedJobs,
    clientNotes: ClientPriorityNotes,
    activeModels: List<JobCardModel>,
    pausedModels: List<JobCardModel>,
    updateRows: List<UpdateRowModel>,
    incompleteRows: List<IncompleteRowModel>,
    queueModels: List<QueueRowModel>,
    historyModels: List<HistoryRowModel>,
    historyPaging: HistoryPage,
    historyJobs: List<JobSummary>,
    controller: DownloadsController,
    scope: CoroutineScope,
    statsPoll: TrafficPoll<StatsAnswer>,
    speedLines: Map<Int, JobSpeedLine>,
    historyFilter: HistoryFilter,
    ranges: TrafficRanges,
    historyDelete: HistoryDeleteFlow? = null,
    listState: LazyListState,
) {
    // WP ANDROID-DL-2 (ANDROID-DL-1 review nit, web DOWNLOADS-3): after
    // "Show N more" focus moves to the first new row, not back to the top.
    val firstNewRow = remember { FocusRequester() }
    var focusRowAt by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(focusRowAt, historyModels.size) {
        val at = focusRowAt ?: return@LaunchedEffect
        if (historyModels.size > at) {
            focusFirstNewRow(firstNewRow)
            focusRowAt = null
        }
    }
    // WP ANDROID-REDESIGN-1c (web DOWNLOADS-2 at one column, docs/design/
    // rc20/downloads.html): the bulk bar, the hero, then Active (running and
    // paused jobs, a paused card carries Resume) and Queue, then Updates
    // available and Incomplete (only when non-empty), then History with its
    // range and Delete. Kit section heads (label, count badge);
    // 8 dp between rows plus 12 dp above each head (web 20 px between blocks).
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "bulk-bar") { DownloadsBulkBar(controller, scope) }
        item(key = "stats") {
            val rateCap = rateCapLine(controller.settings, controller.schedule, System.currentTimeMillis())
            DownloadsStatsHeader(
                statsPoll, scope, rateCap,
                onRangeChosen = { ranges.statistics = it },
                pageFailed = controller.firstLoadFailed,
                pagePending = !controller.jobsKnown && controller.loadError == null,
            )
        }

        // ---- Active: running, then paused (web folds Paused into Active) ----
        val activeCount = activeModels.size + pausedModels.size
        item(key = "active-heading") { SectionHead(stringResource(R.string.downloads_section_active), activeCount) }
        if (activeCount == 0) {
            item(key = "active-empty") {
                EmptyLine(emptyJobsText("downloads", stringResource(R.string.downloads_active_empty), controller.jobsKnown, controller.loadError))
            }
        } else {
            items(activeModels, key = { "active-${it.jobId}" }) { model ->
                JobCard(
                    model = model,
                    speedLine = speedLines[model.jobId],
                    clientNote = clientNotes.alongside[model.jobId],
                    pausingNote = clientNotes.pausing[model.jobId],
                    busy = model.jobId in controller.busyJobIds,
                    onPause = { controller.pause(scope, model.jobId) },
                    onResume = { controller.resume(scope, model.jobId) },
                    onCancel = { controller.cancel(scope, model.jobId) },
                )
            }
            items(pausedModels, key = { "paused-${it.jobId}" }) { model ->
                JobCard(
                    model = model,
                    speedLine = null,
                    holdNote = clientNotes.hold[model.jobId],
                    busy = model.jobId in controller.busyJobIds,
                    onPause = { controller.pause(scope, model.jobId) },
                    onResume = { controller.resume(scope, model.jobId) },
                    onCancel = { controller.cancel(scope, model.jobId) },
                )
            }
        }

        // ---- Queue ---------------------------------------------------------
        item(key = "queue-heading") {
            SectionHead(stringResource(R.string.downloads_section_queue), queueModels.size)
        }
        clientNotes.queue?.let { note ->
            item(key = "queue-hold-note") { ClientNote(note) }
        }
        if (queueModels.isEmpty()) {
            item(key = "queue-empty") {
                EmptyLine(emptyJobsText("the queue", stringResource(R.string.downloads_queue_empty), controller.jobsKnown, controller.loadError))
            }
        } else {
            items(queueModels, key = { "queue-${it.jobId}" }) { model ->
                QueueRow(
                    model = model,
                    total = queueModels.size,
                    busy = model.jobId in controller.busyJobIds,
                    moveBusy = controller.moveInFlight,
                    onMove = { move -> controller.moveQueued(scope, model.jobId, move) },
                    onRemove = { controller.cancel(scope, model.jobId) },
                )
            }
            item(key = "queue-hint") {
                val base = stringResource(R.string.downloads_queue_hint_base)
                val hint = if (partition.paused.isNotEmpty()) {
                    base + " " + stringResource(R.string.downloads_queue_hint_paused_suffix)
                } else {
                    base
                }
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // WP UPD-6: "Updates available", only when non-empty (web: the
        // middle column, after Active + Queue at one column).
        if (updateRows.isNotEmpty()) {
            item(key = "updates-heading") {
                UpdatesHeader(
                    rows = updateRows,
                    note = scheduleNote(controller.schedule),
                    inFlight = controller.updatesInFlight,
                    onUpdateAll = { controller.startUpdates(scope, updateRows.map { it.appid }, UPDATES_ALL) },
                )
            }
            items(updateRows, key = { "update-${it.appid}" }) { row ->
                UpdateRow(
                    model = row,
                    inFlight = controller.updatesInFlight,
                    onUpdateNow = { controller.startUpdates(scope, listOf(row.appid), row.appid) },
                )
            }
        }

        // WP CACHE-COMPLETE-1c: right after "Updates available" (web
        // order), only when non-empty.
        if (incompleteRows.isNotEmpty()) {
            item(key = "incomplete-heading") {
                IncompleteHeader(
                    rows = incompleteRows,
                    note = incompleteScheduleNote(controller.schedule),
                    inFlight = controller.incompleteInFlight,
                    onVerifyAll = { ids -> controller.startCompletion(scope, ids, VERIFY_ALL) },
                )
            }
            items(incompleteRows, key = { "incomplete-${it.appid}" }) { row ->
                IncompleteRow(
                    model = row,
                    inFlight = controller.incompleteInFlight,
                    onCompleteNow = { controller.startCompletion(scope, listOf(row.appid), row.appid) },
                    onRepair = { controller.startRepair(scope, row.appid, row.name) },
                )
            }
        }

        // ---- History: label + Delete in one head row, then its range -------
        item(key = "history-heading") {
            SectionHead(stringResource(R.string.downloads_section_history)) {
                if (historyDelete != null) HistoryDeleteButton(historyDelete)
            }
        }
        item(key = "history-range") {
            RangeChips(
                label = stringResource(R.string.traffic_range_history),
                selected = historyFilter.range,
                onSelect = {
                    historyFilter.selectRange(scope, it)
                    ranges.history = historyFilter.range
                },
            )
        }
        if (historyModels.isEmpty()) {
            item(key = "history-empty") { EmptyLine(emptyHistoryBoxText(historyFilter.range, historyFilter.loaded, historyFilter.error, controller.firstLoadFailed)) }
        } else {
            partialHistoryText(historyFilter.loaded, historyFilter.error)?.let { note ->
                item(key = "history-partial") { EmptyLine(note) }
            }
            itemsIndexed(historyModels, key = { _, m -> "history-${m.jobId}" }) { index, model ->
                Box(if (index == focusRowAt) Modifier.focusRequester(firstNewRow) else Modifier) {
                    HistoryRow(model = model, historyJobs = historyJobs, controller = controller, scope = scope)
                }
            }
            if (historyPaging.next > 0) {
                item(key = "history-more") {
                    val moreLabel = showMoreLabel(historyPaging.next, historyPaging.remaining)
                    TextButton(
                        onClick = {
                            focusRowAt = historyPaging.visible
                            historyFilter.showMore()
                        },
                        modifier = Modifier.semantics { contentDescription = moreLabel },
                    ) { Text(showMoreText(historyPaging.next)) }
                }
            } else if (historyPaging.capped) {
                item(key = "history-capped") { EmptyLine(HISTORY_CAPPED_TEXT) }
            }
        }
    }
}

/** Mirrors `web/js/views/downloads.js::subtitleText`: the non-empty
 * running/paused/queued counts joined with " · ", or [idleLine] ("Idle ·
 * N in history" over the ranged History list, `historySubtitle`, or the
 * loading/error line of `jobsUnknownSubtitle`) when nothing is in flight. */
@Composable
private fun downloadsSubtitle(partition: PartitionedJobs, idleLine: String): String {
    val bits = buildList {
        if (partition.running.isNotEmpty()) {
            add(pluralStringResource(R.plurals.downloads_count_running, partition.running.size, partition.running.size))
        }
        if (partition.paused.isNotEmpty()) {
            add(pluralStringResource(R.plurals.downloads_count_paused, partition.paused.size, partition.paused.size))
        }
        if (partition.queued.isNotEmpty()) {
            add(pluralStringResource(R.plurals.downloads_count_queued, partition.queued.size, partition.queued.size))
        }
    }
    return if (bits.isEmpty()) idleLine else bits.joinToString(" · ")
}

/**
 * A kit section head (web `.sechd`): the label (a heading) with an
 * optional count badge, and [actions] on the right (History's Delete).
 */
@Composable
private fun SectionHead(text: String, count: Int? = null, actions: (@Composable () -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 34.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionLabel(text)
        if (count != null && count > 0) {
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = VaultColors.Dim,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .background(VaultColors.Raised2, RoundedCornerShape(percent = 50))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (actions != null) {
            Box(Modifier.weight(1f)) { actions() }
        }
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Active/Paused job card. Only [model] drives the status pill's icon `kind`
 * -- [busy] (client in-flight state) only ever reaches the action
 * buttons below it, which is what keeps the icon's animation untouched by a
 * click's own busy/un-busy transition (same mechanism
 * `ui/library/logic/GameCardModel.kt`'s kdoc documents for the Library
 * grid, applied here to the one extra transient input this screen has).
 *
 * WP APP-DL-CARD-1 (design pass, operator report 2026-11-01; web twin
 * `components/job-row.js` + kit.css `.kit .job`): one hierarchy on both
 * platforms -- the title block (name as card title, mono meta) beside the
 * status pill the Throughput card uses, then the figures (the speed line
 * in mono with its figures bold, like the Throughput caption), the notes
 * (each behind the web's 2 dp rule), the actions (Cancel as the web's
 * danger button). One 12 dp rhythm between the blocks (web `gap:
 * var(--sp-3)`), padding 16 x 12 dp (web `var(--sp-3) var(--sp-4)`; the
 * Throughput card's 16 dp sides, so both cards' contents line up).
 * TalkBack order = this order; the pill reads its word once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JobCard(
    model: JobCardModel,
    speedLine: JobSpeedLine?,
    busy: Boolean,
    /** WP CAP-503-FIX-1b: a paused card's note when vault-api paused it for a
     * loading device (replaces the manual-pause note). */
    holdNote: String? = null,
    /** WP CAP-503-FIX-1b: "Runs alongside <device> by your choice." */
    clientNote: String? = null,
    /** WP CAP-503-FIX-1b: the stop note while vault-api pauses it for a device. */
    pausingNote: String? = null,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
) {
    // WP ANDROID-SHEET-BG-1: web `.kit .job` / `.job.held` (Raised, run-tinted border).
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = vaultJobCardColors(),
        border = vaultJobCardBorder(held = model.mode == JobCardMode.HELD),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = JOB_CARD_PADDING_H, vertical = JOB_CARD_PADDING_V),
            verticalArrangement = Arrangement.spacedBy(JOB_CARD_GAP),
        ) {
            // Title block and pill (web `.job .t`). WP WEB-FIX-9: the pill
            // centres on the name + job line block (web `align-items:center`);
            // the name takes the free width and wraps, so a long name never
            // pushes the pill out of the card. The title block is a traversal
            // group, so TalkBack reads name and meta before the pill (the pill
            // centred on the block would otherwise sort between them).
            // WP DL-CARD-NITS-1: a long GC word shows its short label while the
            // row is narrow (web `@container jobtitle`).
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val short = jobPillUsesShort(maxWidth, LocalDensity.current.fontScale)
                val pillLabel = JOB_SHORT_WORD[model.statusWord].takeIf { short } ?: model.statusWord
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(JOB_CARD_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).semantics { isTraversalGroup = true }) {
                        Text(model.name, style = jobCardTitleStyle())
                        Text(
                            stringResource(R.string.downloads_job_subtitle, model.jobId, model.appid),
                            style = JobCardMetaStyle,
                            color = VaultColors.Dim,
                        )
                    }
                    StatusPill(HeroStatus(model.kind, model.statusWord), shown = pillLabel)
                }
            }

            // WP D15d (D13 SPEED-1): the job's speed at the cache.
            // WP JOB-SIZE-1: the web's tooltip (jobSpeedNote) is read by
            // TalkBack after the line. WP APP-DL-CARD-1: web `.job .m2`
            // (mono, Dim) with the figures bold in Text (`.m2 b`).
            if (speedLine != null) {
                Text(
                    text = partsText(jobFigureParts(speedLine.text)),
                    style = JobCardFigureStyle,
                    color = VaultColors.Dim,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "${speedLine.text}. ${speedLine.note}" },
                )
            }

            // Web order: the hold note takes the speed line's place, then the
            // client note, then the stop note (components/job-row.js).
            if (model.mode == JobCardMode.HELD) {
                Text(
                    text = holdNote ?: stringResource(
                        if (model.gcHold) R.string.downloads_paused_hold_note_gc else R.string.downloads_paused_hold_note,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().jobNoteRule(),
                )
            }

            if (clientNote != null) ClientNote(clientNote, Modifier.fillMaxWidth().jobNoteRule())

            val action = model.action
            if (action.pausing) {
                StopNote(pausingNote ?: stringResource(R.string.downloads_stopnote_pausing))
            } else if (action.cancelling) {
                StopNote(stringResource(R.string.downloads_stopnote_cancelling))
            }

            // Web `.job .acts` (flex-wrap): the buttons wrap at large font scales.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (action.showResume) {
                    Button(onClick = onResume, enabled = !busy) { Text(stringResource(R.string.downloads_action_resume)) }
                }
                if (action.showPause) {
                    OutlinedButton(onClick = onPause, enabled = action.pauseEnabled && !busy) {
                        Text(
                            if (action.pausing) {
                                stringResource(R.string.downloads_action_pausing)
                            } else {
                                stringResource(R.string.downloads_action_pause)
                            },
                        )
                    }
                }
                if (action.showCancel) {
                    val cancelEnabled = action.cancelEnabled && !busy
                    // Web `ghost danger` (WP APP-DL-CARD-1).
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = cancelEnabled,
                        colors = vaultDangerButtonColors(),
                        border = vaultDangerButtonBorder(enabled = cancelEnabled),
                    ) {
                        Text(
                            if (action.cancelling) {
                                stringResource(R.string.downloads_action_cancelling)
                            } else {
                                stringResource(R.string.downloads_action_cancel)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** WP APP-DL-CARD-1: web `.kit .job{ padding:var(--sp-3) var(--sp-4); gap:var(--sp-3) }`, px = dp. */
internal val JOB_CARD_PADDING_H = 16.dp
internal val JOB_CARD_PADDING_V = 12.dp
internal val JOB_CARD_GAP = 12.dp

/** WP DL-CARD-NITS-1: the title row width from which the pill shows the full
 * word, web `@container jobtitle (width < 380px)`, px = dp. */
internal val JOB_PILL_FULL_MIN = 380.dp

/** Whether the pill shows its short label in a title row of [rowWidth]. The
 * width counts in text units: a 1.3 font scale needs 1.3 times the room,
 * like the web's page zoom, which shrinks the CSS width the same way. */
internal fun jobPillUsesShort(rowWidth: Dp, fontScale: Float): Boolean = rowWidth / fontScale < JOB_PILL_FULL_MIN

/** Web `.job .nm{ font-size:var(--fs-4); font-weight:500 }`: 15 sp Medium, like the
 * Clients card title (ClientCardViews.kt). */
@Composable
@ReadOnlyComposable
private fun jobCardTitleStyle(): TextStyle = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium)

/** Web `.job .meta{ font:var(--fs-1) var(--mono) }`: mono, 11 sp, regular. */
private val JobCardMetaStyle = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal, fontSize = 11.sp)

/** Web `.job .m2{ font:var(--fs-2) var(--mono) }`: mono, 12 sp, regular (figures Medium via [partsText]). */
private val JobCardFigureStyle = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Normal, fontSize = 12.sp)

/**
 * WP APP-DL-CARD-1: web `.kit .job .holdnote, .kit .job .stopnote{
 * border-left:2px solid var(--line); padding-left:var(--sp-2) }` -- the
 * card's notes stand behind a 2 dp rule on the start edge (one hairline,
 * DESIGN.md "one separator per level"). The queue's note has none (web:
 * the rule is scoped to `.job`).
 */
private fun Modifier.jobNoteRule(): Modifier = this
    .drawBehind {
        val w = JOB_NOTE_RULE.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) w / 2 else size.width - w / 2
        drawLine(VaultColors.Line, Offset(x, 0f), Offset(x, size.height), strokeWidth = w)
    }
    .padding(start = JOB_NOTE_INSET)

/** The note rule's width and the text inset behind it (web 2px, `--sp-2`). */
internal val JOB_NOTE_RULE = 2.dp
internal val JOB_NOTE_INSET = 8.dp

/** WP CAP-503-FIX-1b: a client-priority note (web `.hint.holdnote`): the
 * queue waiting for a device, or a job running alongside one by choice. */
@Composable
private fun ClientNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** The pause / cancel stop note (web `.hint.stopnote`: Dim behind the card's
 * note rule; WP APP-DL-CARD-1, was the error colour). */
@Composable
private fun StopNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().jobNoteRule(),
    )
}

/**
 * WP D20: a queue row with accessible move-up / move-down buttons (the app's
 * counterpart of web's drag handle). The first row cannot go up, the last
 * cannot go down, and a single queued job shows no move buttons; every move
 * button is disabled while one move request is in flight.
 */
@Composable
private fun QueueRow(
    model: QueueRowModel,
    total: Int,
    busy: Boolean,
    moveBusy: Boolean,
    onMove: (QueueMove) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "#${model.position}  ${model.name}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (total > 1) {
            val upLabel = stringResource(R.string.downloads_queue_move_up, model.name, model.position, total)
            val downLabel = stringResource(R.string.downloads_queue_move_down, model.name, model.position, total)
            IconButton(
                onClick = { onMove(QueueMove.UP) },
                enabled = !moveBusy && model.position > 1,
                modifier = Modifier.semantics { contentDescription = upLabel },
            ) { Text("▲") }
            IconButton(
                onClick = { onMove(QueueMove.DOWN) },
                enabled = !moveBusy && model.position < total,
                modifier = Modifier.semantics { contentDescription = downLabel },
            ) { Text("▼") }
        }
        OutlinedButton(onClick = onRemove, enabled = !busy) {
            Text(stringResource(R.string.downloads_action_remove))
        }
    }
}

/**
 * History row with a lazily-fetched log excerpt (WP 4b.5 brief: "one
 * JobDetail fetch per job on first expand, cached for the session").
 * Deliberately reads [DownloadsController.excerptVersion] -- see that
 * property's kdoc for why this is the mechanism that makes this composable
 * recompose when [ExcerptCache]'s plain-map state changes underneath it.
 */
@Composable
private fun HistoryRow(
    model: HistoryRowModel,
    historyJobs: List<JobSummary>,
    controller: DownloadsController,
    scope: CoroutineScope,
) {
    controller.excerptVersion // subscribe this scope to excerpt-cache mutations -- see kdoc above
    val excerptState = controller.excerptStateFor(model.jobId)
    val display = selectExcerptDisplay(excerptState)

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val expandDescription = if (excerptState.expanded) {
            stringResource(R.string.downloads_history_collapse)
        } else {
            stringResource(R.string.downloads_history_expand)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = expandDescription },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusIcon(kind = model.kind, size = StatusIconSize.SMALL)
                Column(modifier = Modifier.padding(start = 8.dp)) {
                    Text(model.name, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.downloads_history_subtitle, model.jobId, model.statusWord, model.finishedAtLabel),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = { controller.toggleHistoryRow(scope, model.jobId) }) {
                Text(if (excerptState.expanded) "▲" else "▼")
            }
        }

        when (display.state) {
            ExcerptState.COLLAPSED -> {}
            ExcerptState.LOADING -> Text(
                stringResource(R.string.downloads_log_loading),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 24.dp, top = 4.dp),
            )
            ExcerptState.ERROR -> Text(
                stringResource(R.string.downloads_log_error, display.message ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 24.dp, top = 4.dp),
            )
            ExcerptState.EMPTY -> Text(
                stringResource(R.string.downloads_log_empty),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 24.dp, top = 4.dp),
            )
            ExcerptState.READY -> Column(modifier = Modifier.padding(start = 24.dp, top = 4.dp)) {
                // WP APP-FIX-2: a known failure (not_logged_in, the public-IP
                // cache detection) shows the hint block + Retry first and the
                // raw output collapsed behind a toggle; every other failure
                // (prefill_failed included) shows the output as before.
                // WP D15d: the merged list, so an older row from the range
                // fetch still finds its job (and the newest-job rule sees it).
                val job = historyJobs.firstOrNull { it.id == model.jobId }
                val hintView = failureHintViewFor(job, excerptState.excerpt, historyJobs)
                val showOutput = if (hintView != null) {
                    FailureHintBlock(
                        view = hintView,
                        retryLabel = stringResource(R.string.downloads_action_retry_for, model.name),
                        retryBusy = model.appid in controller.retryBusyAppids,
                        onRetry = { controller.retry(scope, model.appid) },
                    )
                    val open = model.jobId in controller.rawOutputOpenJobIds
                    TextButton(onClick = { controller.toggleRawOutput(model.jobId) }) {
                        Text((if (open) "▲ " else "▼ ") + hintView.text.outputSummary)
                    }
                    open
                } else {
                    true
                }
                if (showOutput) {
                    if (display.truncated) {
                        Text(
                            stringResource(R.string.downloads_log_truncated_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Text(display.lines.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/**
 * WP APP-FIX-2: a known failure's hint block (text from
 * `ui/downloads/logic/JobFailure.kt`'s [FailureHintView], a verbatim port of
 * web `job-failure.js`'s `HINTS`). Retry only on the newest prefill job for
 * the app; an older failed row says a newer job exists instead. The command
 * box is selectable so it can be copied.
 */
@Composable
private fun FailureHintBlock(
    view: FailureHintView,
    retryLabel: String,
    retryBusy: Boolean,
    onRetry: () -> Unit,
) {
    val text = view.text
    // WP ANDROID-SHEET-BG-1: web `.kit .hpanel` (Surface, LineSoft border).
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = vaultPanelCardColors(),
        border = vaultPanelCardBorder(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text.title, style = MaterialTheme.typography.titleSmall)
            Text(text.body, style = MaterialTheme.typography.bodySmall)
            Text(text.codeIntro, style = MaterialTheme.typography.bodySmall)
            SelectionContainer {
                Text(
                    text.code,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    // WP ANDROID-SHEET-BG-1: web `.kit .hpanel .cmd` (Bg, 1px Line, 8dp corners).
                    modifier = Modifier
                        .fillMaxWidth()
                        .vaultCommandBox(),
                )
            }
            Text(text.after, style = MaterialTheme.typography.bodySmall)
            if (view.retryOffered) {
                Text(text.retry, style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = onRetry,
                    enabled = !retryBusy,
                    modifier = Modifier.semantics { contentDescription = retryLabel },
                ) { Text(stringResource(R.string.downloads_action_retry)) }
            } else {
                Text(NEWER_JOB_LINE, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
