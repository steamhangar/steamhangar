package dev.steamvault.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.steamvault.app.R
import dev.steamvault.app.net.model.DeleteMark
import dev.steamvault.app.net.model.GameDetail
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.polling.PollingIntervals.ACTIVE_JOB_STATUSES
import dev.steamvault.app.ui.demo.DemoModeBanner
import dev.steamvault.app.ui.detail.logic.CoOwnerRow
import dev.steamvault.app.ui.detail.logic.ConfirmedCurrentWording
import dev.steamvault.app.ui.detail.logic.DepotPresentation
import dev.steamvault.app.ui.detail.logic.DepotShareTag
import dev.steamvault.app.ui.detail.logic.DetailJobAction
import dev.steamvault.app.ui.detail.logic.GcFlowState
import dev.steamvault.app.ui.detail.logic.GcLogSummary
import dev.steamvault.app.ui.detail.logic.buildDepotPresentation
import dev.steamvault.app.ui.detail.logic.confirmedCurrentWording
import dev.steamvault.app.ui.detail.logic.detailJobActions
import dev.steamvault.app.ui.detail.logic.findTrackedJob
import dev.steamvault.app.ui.detail.logic.headerLiveJob
import dev.steamvault.app.ui.detail.logic.showsExpectedBlock
import dev.steamvault.app.ui.downloads.RepairDialog
import dev.steamvault.app.ui.downloads.logic.UpdatesWording
import dev.steamvault.app.ui.downloads.logic.formatTimestamp
import dev.steamvault.app.ui.downloads.logic.sheetUpdateAppids
import dev.steamvault.app.ui.library.CoverArtImage
import dev.steamvault.app.ui.library.DeleteNoticeHost
import dev.steamvault.app.ui.library.GroupDeletePlanBlock
import dev.steamvault.app.ui.library.installedDetailLineText
import dev.steamvault.app.ui.library.logic.CompletenessWording
import dev.steamvault.app.ui.library.logic.InstalledBadge
import dev.steamvault.app.ui.library.logic.MultiPlan
import dev.steamvault.app.ui.library.logic.NOT_OWNED_LIBRARY_NOTE
import dev.steamvault.app.ui.library.logic.PACKAGES_HEADING
import dev.steamvault.app.ui.library.logic.PACKAGE_RETRY_LABEL
import dev.steamvault.app.ui.library.logic.RepairWording
import dev.steamvault.app.ui.library.logic.StatusActionType
import dev.steamvault.app.ui.library.logic.TOOL_APP_NOTE
import dev.steamvault.app.ui.library.logic.appTitle
import dev.steamvault.app.ui.library.logic.buildMultiPlan
import dev.steamvault.app.ui.library.logic.cardIconKind
import dev.steamvault.app.ui.library.logic.completenessLine
import dev.steamvault.app.ui.library.logic.completenessOverlay
import dev.steamvault.app.ui.library.logic.coverArtUrl
import dev.steamvault.app.ui.library.logic.deletingWord
import dev.steamvault.app.ui.library.logic.describeGroupPlan
import dev.steamvault.app.ui.library.logic.dispKind
import dev.steamvault.app.ui.library.logic.fallbackHues
import dev.steamvault.app.ui.library.logic.findLiveJob
import dev.steamvault.app.ui.library.logic.formatBytesGB
import dev.steamvault.app.ui.library.logic.groupCompletenessLine
import dev.steamvault.app.ui.library.logic.groupDeleteIntro
import dev.steamvault.app.ui.library.logic.groupDeleteMark
import dev.steamvault.app.ui.library.logic.groupGames
import dev.steamvault.app.ui.library.logic.groupHasCacheContent
import dev.steamvault.app.ui.library.logic.hasProtectedCacheContent
import dev.steamvault.app.ui.library.logic.hasVisibleCacheContent
import dev.steamvault.app.ui.library.logic.installedBadgeFor
import dev.steamvault.app.ui.library.logic.isNotOwned
import dev.steamvault.app.ui.library.logic.isPlanBlocked
import dev.steamvault.app.ui.library.logic.isToolApp
import dev.steamvault.app.ui.library.logic.offersPackageRetry
import dev.steamvault.app.ui.library.logic.packageFactsText
import dev.steamvault.app.ui.library.logic.packageFullName
import dev.steamvault.app.ui.library.logic.packagesTotalText
import dev.steamvault.app.ui.library.logic.repairNoteFor
import dev.steamvault.app.ui.library.logic.repairSpokenLabel
import dev.steamvault.app.ui.library.logic.shortPackageName
import dev.steamvault.app.ui.library.logic.showsCompletenessBlock
import dev.steamvault.app.ui.library.logic.showsNotOwnedNote
import dev.steamvault.app.ui.library.logic.showsRepair
import dev.steamvault.app.ui.library.logic.showsUpdateState
import dev.steamvault.app.ui.library.logic.statusAction
import dev.steamvault.app.ui.library.logic.toolAppStateWordFor
import dev.steamvault.app.ui.library.logic.vaultCoverUrl
import dev.steamvault.app.ui.library.logic.verifyAppids
import dev.steamvault.app.ui.library.logic.verifySpokenLabel
import dev.steamvault.app.ui.status.StatusIcon
import dev.steamvault.app.ui.status.StatusIconSize
import dev.steamvault.app.ui.status.StatusKind
import dev.steamvault.app.ui.status.pillGroundColor
import dev.steamvault.app.ui.status.pillTextColor
import dev.steamvault.app.ui.status.toneFor
import dev.steamvault.app.ui.theme.VaultColors
import dev.steamvault.app.ui.theme.VaultDetailGripColor
import dev.steamvault.app.ui.theme.VaultDialogShape
import dev.steamvault.app.ui.theme.VaultMiniCoverShape
import dev.steamvault.app.ui.theme.VaultScrim
import dev.steamvault.app.ui.theme.VaultSheetDragHandle
import dev.steamvault.app.ui.theme.VaultSheetShape
import dev.steamvault.app.ui.theme.VaultSnackbar
import dev.steamvault.app.ui.theme.vaultDangerButtonBorder
import dev.steamvault.app.ui.theme.vaultDetailSheetPadding
import dev.steamvault.app.ui.theme.vaultDialogBorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The game detail sheet (WP 4b.6 brief): cover/name/status, sizes, the
 * honest last-download/confirmed-current wording, per-depot sharing,
 * download/pause/resume/cancel, delete with a per-depot freed/kept preview,
 * and the dry-run -> confirm -> execute GC flow. State/orchestration lives
 * in [DetailController] (kept thin, same `LibraryController`/
 * `DownloadsController` precedent) -- this file is rendering only.
 *
 * **Compose `ModalBottomSheet`, justified (WP brief: "or equivalent,
 * justify").** `web/js/components/sheet-dialog.js` hand-rolls
 * `role="dialog"` + `aria-modal` + focus-on-open + Escape-to-close +
 * backdrop-tap-to-close for the same class of transient surface on that
 * frontend. `ModalBottomSheet` gets the Android-native equivalent of every
 * one of those for free, and more reliably: it is hosted in its own
 * platform `Dialog`/window, so TalkBack announces a new pane and moves
 * focus into it automatically, the system back gesture dismisses it without
 * any app-level key listener, and tapping the scrim calls [onDismissRequest]
 * -- wired to [DetailController.close] below -- exactly like the backdrop
 * click the web version wires up by hand. A real focus TRAP (Tab-order
 * wrapping) is out of scope here too, same deferral `sheet-dialog.js`'s
 * kdoc records for web (full trap deferred past this WP on both frontends)
 * -- Android's own focus system does not need one for a single-window modal
 * the way a DOM overlay does. What this file adds on top: `heading()`
 * semantics on the game name (the sheet's accessible title) and an explicit
 * `contentDescription` on every icon-only control (the expand/collapse
 * chevrons), matching the pattern `ui/downloads/DownloadsScreen.kt`'s
 * `HistoryRow` already uses.
 *
 * **Depot sharing is computed, never stored, live (mockup-notes.md round
 * 3).** The sharing plan/presentation is derived INLINE in this composable
 * using [games]/[jobs] as passed in by the caller every recomposition --
 * when those update from `LibraryController`'s own poll ticks while the
 * sheet stays open, the sharing wording recomputes on the next frame with
 * no extra network call (see [DetailController]'s kdoc).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameDetailSheet(
    controller: DetailController,
    games: List<GameSummary>,
    jobs: List<JobSummary>,
    scope: CoroutineScope,
    onLibraryChanged: () -> Unit,
    demoMode: Boolean,
    onShowJob: (Int) -> Unit = {},
) {
    val appid = controller.openAppid ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = { controller.close() },
        sheetState = sheetState,
        // WP ANDROID-SHEET-BG-1: web `.sheet-backdrop` (Bg 62 %), `.sheet` corners and `.kit.game-detail .grab` (38 x 4, Text 45 %).
        shape = VaultSheetShape,
        scrimColor = VaultScrim,
        dragHandle = { VaultSheetDragHandle(VaultDetailGripColor) },
    ) {
        // WP APP-DEMO review round 3 (F2): the banner is called directly
        // here, in THIS top-level public composable, rather than delegated
        // into GameDetailSheetBody -- ModalBottomSheet's `content` lambda
        // is typed `ColumnScope.() -> Unit` (M3 already wraps it in a
        // non-scrolling Column), so this banner call and the
        // GameDetailSheetBody() call below are siblings in THAT Column,
        // with no extra wrapper Column of this file's own needed. This
        // also closes the "extract a tiny DemoBannerRow-style helper and
        // call it from inside the scrolling body" regression the reviewer
        // demonstrated against round 2's version: there is no helper for
        // that refactor to hide behind, because the real call site IS the
        // screen's own top-level function.
        if (demoMode) DemoModeBanner()
        GameDetailSheetBody(
            controller = controller,
            appid = appid,
            games = games,
            jobs = jobs,
            scope = scope,
            onLibraryChanged = onLibraryChanged,
        )
    }

    val detail = controller.detail
    if (controller.showDeleteConfirm && detail != null) {
        val gamesByAppid = remember(games) { games.associateBy { it.appid } }
        val activeAppids = remember(jobs) { activeJobAppids(jobs) }
        val plan = remember(detail, controller.mapping, gamesByAppid, activeAppids) {
            buildMultiPlan(listOf(appid), listOf(detail), controller.mapping, gamesByAppid, activeAppids)
        }
        DetailDeleteConfirmDialog(
            plan = plan,
            onConfirm = { controller.confirmDelete() },
            onDismiss = { controller.closeDeleteConfirm() },
        )
    }

    // WP TOOL-APPS-2d: the grouped-delete confirmation (a game with content
    // packages).
    if (controller.groupDelete !is GroupDeleteUiState.Hidden) {
        GroupDeleteConfirmDialog(
            state = controller.groupDelete,
            games = games,
            onConfirm = { controller.confirmGroupDelete() },
            onDismiss = { controller.closeGroupDeleteConfirm() },
        )
    }

    val gcState = controller.gcState
    if (gcState is GcFlowState.ConfirmExecute) {
        GcExecuteConfirmDialog(
            summary = gcState.summary,
            onConfirm = { controller.confirmGcExecute(scope) },
            onDismiss = { controller.dismissGcExecuteConfirm() },
        )
    }

    // WP ANDROID-DL-2 (web `startSheetRepair`): the Repair dialog; "Show job"
    // closes the sheet and goes to the job on Downloads.
    RepairDialog(
        flow = controller.repair,
        scope = scope,
        onRefresh = { onLibraryChanged() },
        // WP ANDROID-REDESIGN-1b (sheet motion): the sheet slides down
        // first, like a scrim tap or back gesture, then the screen switches.
        onShowJob = { jobId ->
            scope.launch { sheetState.hide() }.invokeOnCompletion {
                controller.close()
                onShowJob(jobId)
            }
        },
    )
}

/** Appids with a prefill job that is queued/running/paused right now
 * (the shared `PollingIntervals.ACTIVE_JOB_STATUSES`) -- same helper as
 * `ui/library/logic/BulkPlan.kt`'s (private) `busyAppidsFromJobs`,
 * duplicated here for the same reason `ui/detail/logic/DetailJob.kt`'s kdoc
 * gives for its own second copy of a similar helper: this module needs it
 * standalone, not exported from a screen it otherwise has no dependency on. */
private fun activeJobAppids(jobs: List<JobSummary>): Set<Int> =
    jobs.filter { it.type == "prefill" && it.status in ACTIVE_JOB_STATUSES }
        .mapTo(HashSet()) { it.appid }

/** `GameDetail` -> `GameSummary` for the status-logic helpers
 * ([dispKind]/[statusAction]/[hasVisibleCacheContent]/[hasProtectedCacheContent]),
 * which all take the LIST shape -- the two carry the same status fields
 * (`GameDetail` is the list shape plus `depots`), so this is a lossless
 * field copy, not an approximation. */
private fun gameSummaryFrom(detail: GameDetail): GameSummary = GameSummary(
    appid = detail.appid,
    name = detail.name,
    status = detail.status,
    last_prefill_at = detail.last_prefill_at,
    last_manifest_check = detail.last_manifest_check,
    depot_count = detail.depots.size,
    size_bytes = detail.size_bytes,
    needs_force = detail.needs_force,
    installed_on = detail.installed_on,
    tool_app = detail.tool_app,
    not_owned = detail.not_owned,
    tool_app_name = detail.tool_app_name,
    cover_url = detail.cover_url,
    cover_cached_url = detail.cover_cached_url,
    // WP CACHE-COMPLETE-1c: the completeness figure travels too.
    cache_complete_pct = detail.cache_complete_pct,
    cache_expected_bytes = detail.cache_expected_bytes,
    cache_present_bytes = detail.cache_present_bytes,
    cache_complete_checked_at = detail.cache_complete_checked_at,
    cache_missing_chunks = detail.cache_missing_chunks,
    group_cache_complete_pct = detail.group_cache_complete_pct,
    group_cache_unmeasured_depots = detail.group_cache_unmeasured_depots,
    group_cache_unmeasured_bytes = detail.group_cache_unmeasured_bytes,
)

/**
 * The sheet's content (header, tabs, the chosen tab): what [GameDetailSheet]
 * shows inside its `ModalBottomSheet`. Internal (WP ANDROID-REDESIGN-1c, the
 * REDESIGN-1b review): Robolectric's root capture does not include the
 * sheet's dialog window, so `DetailSheetScreenshotTest` renders this
 * composable directly; [initialTab] lets it shoot each tab. The sheet itself
 * always opens on Overview.
 */
@Composable
internal fun GameDetailSheetBody(
    controller: DetailController,
    appid: Int,
    games: List<GameSummary>,
    jobs: List<JobSummary>,
    scope: CoroutineScope,
    onLibraryChanged: () -> Unit,
    initialTab: DetailTab = DetailTab.OVERVIEW,
) {
    val name = controller.displayName

    // WP DELETE-BG-1b: the depots on show are gone once a delete of this game
    // ended (the mark ends with the server's fresh games list).
    val deleting = controller.deletes.isDeleting(appid)
    var sawDelete by remember(appid) { mutableStateOf(false) }
    val currentRow by rememberUpdatedState(games.firstOrNull { it.appid == appid })
    LaunchedEffect(appid, deleting) {
        if (deleting) {
            sawDelete = true
        } else if (sawDelete) {
            sawDelete = false
            controller.reloadAfterDelete(currentRow)
        }
    }

    // WP APP-DEMO review round 3 (F2): no wrapper Column of this file's
    // own -- the banner (WP brief constraint 1) now lives one level up, in
    // GameDetailSheet's own ModalBottomSheet content lambda, which is
    // already a non-scrolling ColumnScope (see that call site's kdoc).
    // This function stays exactly what it was before demo mode touched it:
    // one scrolling Column.
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val sheetWidth = maxWidth
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vaultDetailSheetPadding(sheetWidth)),
        ) {
            // WP UPD-6 review fix: the row whose update flag the header shows --
            // the group row (OR over its members, like the Library card) or the
            // game's own row (web `currentUpdateRow`).
            val updateRow = remember(games, appid) {
                groupGames(games).rows.firstOrNull { it.appid == appid } ?: games.firstOrNull { it.appid == appid }
            }
            // WP CACHE-COMPLETE-1c: a game with content packages shows the
            // group's completeness figure in the header (like its card).
            val isGroup = remember(games, appid) { groupGames(games).packagesByParent.containsKey(appid) }
            DetailHeader(appid = appid, name = name, detail = controller.detail, jobs = jobs, isGroup = isGroup, updateRow = updateRow)
            Spacer(Modifier.height(12.dp))
            // WP ANDROID-REDESIGN-1b (web LIBRARY-2 tabs): Overview / Depots /
            // Maintenance; every open starts on Overview (web resets `activeTab`
            // in open()), a rotation keeps the choice.
            var tab by rememberSaveable(appid) { mutableStateOf(initialTab) }

            when {
                controller.notTracked -> NotTrackedBody(controller = controller, scope = scope)
                controller.loadError != null -> Text(
                    text = stringResource(R.string.detail_load_error, controller.loadError ?: ""),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                controller.detail == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                }
                else -> LoadedDetailBody(
                    controller = controller,
                    appid = appid,
                    title = name,
                    detail = controller.detail!!,
                    games = games,
                    jobs = jobs,
                    scope = scope,
                    onLibraryChanged = onLibraryChanged,
                    tab = tab,
                    onTab = { tab = it },
                )
            }

            controller.toast?.let { message ->
                LaunchedEffect(message) {
                    delay(2500)
                    controller.dismissToast()
                }
                Spacer(Modifier.height(8.dp))
                VaultSnackbar(message)
            }
            // WP DELETE-BG-1b: a result while the sheet covers the screen's own snackbar.
            if (controller.toast == null && controller.deletes.notices.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                DeleteNoticeHost(controller.deletes)
            }
        }
    }
}

@Composable
private fun DetailHeader(
    appid: Int,
    name: String,
    detail: GameDetail?,
    jobs: List<JobSummary>,
    updateRow: GameSummary?,
    isGroup: Boolean,
) {
    Row(verticalAlignment = Alignment.Top) {
        CoverArtImage(
            coverUrl = coverArtUrl(appid, detail?.cover_url),
            cachedCoverUrl = vaultCoverUrl(appid, detail?.cover_cached_url),
            name = name,
            fallbackHues = fallbackHues(appid),
            shape = VaultMiniCoverShape,
            modifier = Modifier.size(width = 64.dp, height = 96.dp),
        )
        Column(modifier = Modifier.padding(start = 12.dp)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics(mergeDescendants = true) { heading() },
            )
            // WP ANDROID-REDESIGN-1b (web `.gd-sub`): "App N" in the dim mono
            // caption, then the status as a pill (kit `.pill`).
            Text(
                text = stringResource(R.string.detail_app_id, appid),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = VaultColors.Dim2,
                modifier = Modifier.padding(top = 2.dp),
            )
            if (detail != null) {
                // WP WEB-FEAT-6 review: no queued job in the header state.
                val liveJob = headerLiveJob(jobs, appid)
                val kind = dispKind(gameSummaryFrom(detail), liveJob)
                // WP API-FIX-4: a tool app without a live job reads
                // "Steam tool package" (from the kind, not the flag).
                // WP UPD-6 review fix: the Library card's "Update
                // available" overlay (orange glyph and word) for a
                // cached game whose row -- the group row for a game with
                // packages -- is flagged.
                val row = updateRow ?: gameSummaryFrom(detail)
                val updateState = showsUpdateState(row, kind)
                // WP CACHE-COMPLETE-1c (web `buildDetailStatusRow` via
                // `cardDisplay`): the card's completeness overlay.
                val overlay = completenessOverlay(row, kind, isGroup)
                val mark = row.deleteMark // WP DELETE-BG-1b
                val word = when {
                    mark != null -> deletingWord(mark)
                    updateState -> stringResource(R.string.library_update_available_badge)
                    overlay != null -> overlay.word
                    else -> toolAppStateWordFor(kind, isNotOwned(row)) ?: stringResource(kind.labelRes)
                }
                // WP PILL-TONE-1 (web `createPill`'s default tone): word and
                // ground take the disc's tone, one tone per state.
                val tone = toneFor(cardIconKind(row, kind, isGroup))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .background(pillGroundColor(tone), RoundedCornerShape(percent = 50))
                        .padding(start = 4.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                ) {
                    StatusIcon(kind = cardIconKind(row, kind, isGroup), size = StatusIconSize.SMALL, spokenLabel = word)
                    Text(
                        text = word,
                        style = MaterialTheme.typography.bodyMedium,
                        color = pillTextColor(tone),
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                Text(
                    text = formatBytesGB(detail.size_bytes) ?: stringResource(R.string.detail_depot_size_unknown),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun NotTrackedBody(controller: DetailController, scope: CoroutineScope) {
    Text(
        text = stringResource(R.string.detail_not_tracked_title),
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        text = stringResource(R.string.detail_not_tracked_body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
    )
    // WP D19: store details, then the expected depots (web renderNotTracked).
    controller.store?.let { StoreDetailsBlock(it) }
    controller.preview?.takeIf { showsExpectedBlock(it, controller.detail) }?.let {
        ExpectedDepotsBlock(it)
        Spacer(Modifier.height(12.dp))
    }
    Button(onClick = { controller.startDownload(scope) }) {
        Text(stringResource(R.string.detail_action_download))
    }
}

@Composable
private fun LoadedDetailBody(
    controller: DetailController,
    appid: Int,
    title: String,
    detail: GameDetail,
    games: List<GameSummary>,
    jobs: List<JobSummary>,
    scope: CoroutineScope,
    onLibraryChanged: () -> Unit,
    tab: DetailTab,
    onTab: (DetailTab) -> Unit,
) {
    val gameSummary = remember(games, detail) {
        games.firstOrNull { it.appid == appid } ?: gameSummaryFrom(detail)
    }
    // WP TOOL-APPS-2d: this game's content packages (the same grouping the
    // Library uses), empty for a game without any.
    val packages = remember(games, appid) { groupGames(games).packagesOf(appid) }
    val verifyIds = verifyAppids(listOf(gameSummary) + packages)
    // WP DELETE-BG-1b: while the game (or one of its packages) is being
    // deleted, only a running job can still be controlled.
    val mark = groupDeleteMark(listOf(gameSummary) + packages)
    val completenessKnown = showsCompletenessBlock(gameSummary, packages)
    val completenessShown = mark == null && completenessKnown

    // ---- header actions (WP ANDROID-REDESIGN-1b, web `.gd-acts`) -------------
    // Verify, Repair, then the primary action: they are about the game, not
    // about one tab, so they sit above the tab row on every tab.
    val trackedJob = findTrackedJob(jobs, appid)
    HeadActionsRow(
        title = title,
        verifyIds = if (completenessShown) verifyIds else emptyList(),
        verifyInFlight = controller.verifyInFlight,
        onVerify = { ids -> controller.startVerify(scope, ids) },
        headRepair = completenessShown && showsRepair(gameSummary, jobs),
        repairInFlight = controller.repairInFlight,
        onHeadRepair = { controller.startRepair(scope, appid, title, onLibraryChanged) },
    ) {
        // ---- job control / download trigger ---------------------------------
        if (trackedJob != null) {
            JobControlRow(
                job = trackedJob,
                onPause = { controller.pauseJob(scope, trackedJob.id) },
                onResume = { controller.resumeJob(scope, trackedJob.id) },
                onCancel = { controller.cancelJob(scope, trackedJob.id) },
            )
        } else if (mark == null) {
            val action = statusAction(gameSummary, null, selecting = false)
            if (action != null) {
                val labelRes = if (action.type == StatusActionType.RETRY) {
                    R.string.detail_action_retry
                } else if (action.type == StatusActionType.CHECK_AGAIN) {
                    R.string.detail_action_check_again
                } else {
                    R.string.detail_action_download
                }
                Button(onClick = { controller.startDownload(scope) }) {
                    Text(stringResource(labelRes))
                }
            } else {
                // WP UPD-6 review fix (web `buildUpdateNowButton`): a flagged
                // cached game (or group) offers its update.
                val updateAppids = sheetUpdateAppids(listOf(gameSummary) + packages, jobs)
                if (updateAppids.isNotEmpty()) {
                    Button(
                        onClick = { controller.startUpdate(scope, updateAppids, games) },
                        enabled = !controller.updateInFlight,
                    ) {
                        Text(if (controller.updateInFlight) UpdatesWording.STARTING else UpdatesWording.UPDATE_NOW)
                    }
                }
            }
        }
    }

    DetailTabRow(selected = tab, onSelect = onTab)
    Spacer(Modifier.height(12.dp))

    when (tab) {
        DetailTab.OVERVIEW -> {
            // ---- the GAME block, first on Overview (WP CARD-LAYOUT-1) ------------
            // Store details (WP D19-1c) first, then everything about the hangar
            // below; absent when the lookup is off or unavailable (web render()).
            controller.store?.let { StoreDetailsBlock(it) }

            // ---- Steam tool app note (WP API-FIX-4) -------------------------------
            // Where a game offers Download/Retry, a tool app says why it has none
            // (web buildToolAppNote). statusAction is null for it, so no button.
            if (isToolApp(gameSummary)) {
                Text(
                    text = TOOL_APP_NOTE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            // ---- facts (web LIBRARY-2 `.gd-facts`) -------------------------------
            DetailBox {
                Text(
                    text = detail.last_prefill_at?.let { stringResource(R.string.detail_last_download, formatTimestamp(it)) }
                        ?: stringResource(R.string.detail_never_downloaded),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = when (confirmedCurrentWording(detail.last_prefill_at, detail.last_manifest_check)) {
                        ConfirmedCurrentWording.NEVER_CONFIRMED -> stringResource(R.string.detail_not_confirmed_current)
                        ConfirmedCurrentWording.CONFIRMED ->
                            stringResource(R.string.detail_confirmed_current, formatTimestamp(detail.last_manifest_check))
                        ConfirmedCurrentWording.CONFIRMED_BEFORE_CACHE_CLEARED ->
                            stringResource(R.string.detail_confirmed_current_before_cleared, formatTimestamp(detail.last_manifest_check))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (detail.needs_force && !detail.tool_app) { // WP API-FIX-4: no "next download" for a tool app
                    Text(
                        text = stringResource(R.string.detail_needs_force_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                // LIBRARY-DETAIL-1 (web "Cache" fact): the cache status stays
                // visible on Overview; Verify and Repair live in Maintenance and
                // in the header actions.
                if (completenessKnown) {
                    Text(
                        text = completenessLine(gameSummary),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    // WP ANDROID-REDESIGN-1c (REDESIGN-1b review nit): the
                    // group's figure under the game's own, as on Maintenance.
                    val groupRow = if (packages.isNotEmpty()) groupGames(games).rows.firstOrNull { it.appid == appid } else null
                    groupCompletenessLine(groupRow, isGroup = groupRow != null)?.let { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag(DETAIL_OVERVIEW_GROUP_LINE_TAG),
                        )
                    }
                    val damaged = repairNoteFor(gameSummary)
                    if (damaged.isNotEmpty()) {
                        Text(text = damaged, style = MaterialTheme.typography.bodySmall, color = VaultColors.StatusStale)
                    }
                }
            }

            // ---- installed-state (WP AG-3) ---------------------------------------
            val installedBadge = installedBadgeFor(gameSummary)
            // "Installed on <client> (as of ...)" in both states; the not-cached
            // fact is the warning right below (web: "Installed on" rows, then
            // the note; ANDROID-INSTALLED-WORDING-1).
            installedDetailLineText(installedBadge)?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (installedBadge is InstalledBadge.InstalledNotCached) {
                // The explicit statement the whole `installed_on` field exists for:
                // a game a gaming PC currently has installed, with no cached bytes
                // on this vault (api/README.md "Installed state per app"). No
                // client argument: the badge line above already names it, and the
                // text is the web note's (ANDROID-INSTALLED-WORDING-1).
                Text(
                    text = stringResource(R.string.detail_installed_not_cached_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            // ---- content packages (WP TOOL-APPS-2d) ------------------------------
            if (packages.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
                PackagesSection(
                    parentName = gameSummary.name,
                    groupSizeBytes = gameSummary.group_size_bytes,
                    packages = packages,
                    jobs = jobs,
                    retrying = controller.retryingAppids,
                    onRetry = { pkg -> controller.retryPackage(scope, pkg.appid, onLibraryChanged) },
                )
            }
        }

        DetailTab.DEPOTS -> {
            if (detail.depots.isEmpty()) {
                // WP D19: the oracle's EXPECTED depots stand in for "unknown" until
                // the first download maps the observed ones (web buildDepotsSection).
                val expected = controller.preview?.takeIf { showsExpectedBlock(it, detail) }
                if (expected != null) {
                    Text(text = stringResource(R.string.detail_depots_heading), style = MaterialTheme.typography.titleSmall)
                    ExpectedDepotsBlock(expected)
                } else {
                    Text(
                        text = stringResource(R.string.detail_depots_unknown),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val gamesByAppid = remember(games) { games.associateBy { it.appid } }
                val activeAppids = remember(jobs) { activeJobAppids(jobs) }
                val plan = remember(detail, controller.mapping, gamesByAppid, activeAppids) {
                    buildMultiPlan(listOf(appid), listOf(detail), controller.mapping, gamesByAppid, activeAppids)
                }
                val thisAppIsHolder = remember(gameSummary, activeAppids) {
                    hasProtectedCacheContent(gameSummary, appid in activeAppids)
                }
                val presentations = remember(plan, gamesByAppid, thisAppIsHolder) {
                    plan.rows.map { buildDepotPresentation(it, gamesByAppid, thisAppIsHolder) }
                }
                Text(text = stringResource(R.string.detail_depots_heading), style = MaterialTheme.typography.titleSmall)
                for (row in presentations) {
                    DepotRow(row)
                }
            }
        }

        DetailTab.MAINTENANCE -> {
            // Web `buildMaintenancePanel`: Verify (with Repair), garbage
            // collection, then the red "Delete from cache" zone; boxes that do
            // not apply are left out. All of it waits for a running delete.
            if (mark != null) {
                DeletingBox(mark)
                return
            }
            var anyBox = false
            // ---- cache completeness (WP CACHE-COMPLETE-1c) ---------------------
            if (showsCompletenessBlock(gameSummary, packages)) {
                anyBox = true
                DetailBox(title = CompletenessWording.VERIFY_LABEL) {
                    CompletenessSection(
                        game = gameSummary,
                        groupRow = if (packages.isNotEmpty()) groupGames(games).rows.firstOrNull { it.appid == appid } else null,
                        verifyIds = verifyAppids(listOf(gameSummary) + packages),
                        title = title,
                        inFlight = controller.verifyInFlight,
                        onVerify = { ids -> controller.startVerify(scope, ids) },
                        // WP ANDROID-DL-2: "Repair" for a game short only of wrong-size chunks.
                        showsRepair = showsRepair(gameSummary, jobs),
                        repairInFlight = controller.repairInFlight,
                        onRepair = { controller.startRepair(scope, appid, title, onLibraryChanged) },
                    )
                }
            }

            // ---- garbage collection ---------------------------------------------
            if (detail.depots.isNotEmpty()) {
                anyBox = true
                DetailBox { GcSection(controller = controller, scope = scope) }
            }

            // ---- delete -----------------------------------------------------------
            // WP TOOL-APPS-2d: a game with content packages is deleted with them
            // (the server's plan lists every app first), also when only a package
            // holds bytes.
            val groupDelete = packages.isNotEmpty() && groupHasCacheContent(gameSummary, packages)
            if (groupDelete || hasVisibleCacheContent(gameSummary)) {
                anyBox = true
                DetailBox(title = stringResource(R.string.detail_action_delete), danger = true) {
                    Text(
                        text = stringResource(R.string.detail_delete_zone_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            if (groupDelete) controller.openGroupDeleteConfirm(scope) else controller.openDeleteConfirm()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = VaultColors.StatusDanger),
                        border = vaultDangerButtonBorder(enabled = true),
                        modifier = Modifier.padding(top = 6.dp),
                    ) {
                        Text(stringResource(R.string.detail_action_delete))
                    }
                }
            }
            if (!anyBox) {
                Text(
                    text = stringResource(R.string.detail_maintenance_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** WP DELETE-BG-1b: the Maintenance tab while the game is being deleted --
 * the "Delete from cache" zone with a note instead of its button. */
@Composable
private fun DeletingBox(mark: DeleteMark) {
    DetailBox(title = stringResource(R.string.detail_action_delete), danger = true) {
        Text(
            text = stringResource(
                if (mark == DeleteMark.QUEUED) R.string.detail_delete_queued_note else R.string.detail_deleting_note,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * WP CACHE-COMPLETE-1c (twin of web `buildCompletenessSection`): the game's
 * own completeness line ("80% complete — 3.2 of 4.0 GB on disk · checked
 * …" or "Completeness unknown …"), the group's figure for a game with
 * content packages, the damaged-chunks note for a game short only of
 * wrong-size chunks, and "Verify" -- a forced prefill of [verifyIds] that
 * fetches whatever is missing (no button when there is nothing it could
 * help). The explanation is visible text under the button; the button is
 * spoken "Verify — <game>".
 */
@Composable
private fun CompletenessSection(
    game: GameSummary,
    groupRow: GameSummary?,
    verifyIds: List<Int>,
    title: String,
    inFlight: Boolean,
    onVerify: (List<Int>) -> Unit,
    showsRepair: Boolean = false,
    repairInFlight: Boolean = false,
    onRepair: () -> Unit = {},
) {
    Column(modifier = Modifier.padding(top = 6.dp)) {
        Text(
            text = completenessLine(game),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.testTag(DETAIL_COMPLETE_LINE_TAG),
        )
        groupCompletenessLine(groupRow, isGroup = groupRow != null)?.let { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // WP ANDROID-DL-2 (web `repairNoteFor`): why this game offers Repair
        // and not Verify, or why it cannot be repaired.
        val repairNote = repairNoteFor(game)
        if (repairNote.isNotEmpty()) {
            Text(
                text = repairNote,
                style = MaterialTheme.typography.bodySmall,
                color = VaultColors.StatusStale,
            )
        }
        if (showsRepair) {
            val spoken = if (repairInFlight) RepairWording.CHECKING_LABEL else repairSpokenLabel(title)
            OutlinedButton(
                onClick = onRepair,
                enabled = !repairInFlight,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .semantics { contentDescription = spoken },
            ) {
                Text(if (repairInFlight) RepairWording.CHECKING_LABEL else RepairWording.LABEL)
            }
            Text(
                text = RepairWording.HINT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (verifyIds.isNotEmpty()) {
            val spoken = if (inFlight) UpdatesWording.STARTING else verifySpokenLabel(title)
            OutlinedButton(
                onClick = { onVerify(verifyIds) },
                enabled = !inFlight,
                modifier = Modifier
                    .padding(top = 4.dp)
                    .semantics { contentDescription = spoken },
            ) {
                Text(if (inFlight) UpdatesWording.STARTING else CompletenessWording.VERIFY_LABEL)
            }
            Text(
                text = CompletenessWording.VERIFY_HINT,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Test tag of the detail sheet's completeness line. */
internal const val DETAIL_COMPLETE_LINE_TAG = "detail-complete-line"

/** Test tag of the group figure in the Overview "Cache" fact. */
internal const val DETAIL_OVERVIEW_GROUP_LINE_TAG = "detail-overview-group-line"

/** WP ANDROID-REDESIGN-1b: the sheet's tabs (web LIBRARY-2 `createTabs`). */
internal enum class DetailTab { OVERVIEW, DEPOTS, MAINTENANCE }

/** Test tag of the detail sheet's tab row. */
internal const val DETAIL_TABS_TAG = "detail-tabs"

/**
 * WP ANDROID-REDESIGN-1b: Overview / Depots / Maintenance as a Material tab
 * row. Scrollable (MOBILE-1 "scrolling tabs"): at 200 % text the three
 * labels slide sideways instead of wrapping.
 */
@Composable
private fun DetailTabRow(selected: DetailTab, onSelect: (DetailTab) -> Unit) {
    val labels = listOf(
        DetailTab.OVERVIEW to stringResource(R.string.detail_tab_overview),
        DetailTab.DEPOTS to stringResource(R.string.detail_tab_depots),
        DetailTab.MAINTENANCE to stringResource(R.string.detail_tab_maintenance),
    )
    ScrollableTabRow(
        selectedTabIndex = selected.ordinal,
        edgePadding = 0.dp,
        containerColor = Color.Transparent,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag(DETAIL_TABS_TAG),
    ) {
        for ((tab, label) in labels) {
            Tab(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                text = { Text(label, maxLines = 1, softWrap = false) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * A titled box of the sheet (web `.detail-box`, `.detail-box-danger` for the
 * red "Delete from cache" zone).
 */
@Composable
private fun DetailBox(
    title: String? = null,
    danger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(if (danger) VaultColors.StatusDanger.copy(alpha = 0.06f) else VaultColors.Raised, shape)
            .border(1.dp, if (danger) VaultColors.StatusDanger.copy(alpha = 0.45f) else VaultColors.Line, shape)
            .padding(12.dp),
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = if (danger) VaultColors.StatusDanger else Color.Unspecified,
                modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
            )
        }
        content()
    }
}

/**
 * WP ANDROID-REDESIGN-1b (web `.gd-acts`: `buildHeadVerifyButton`,
 * `buildHeadRepairButton`, then the primary action): the header's actions,
 * shown above the tabs on every tab. Verify only where the Maintenance tab's
 * Verify box offers it ([verifyIds] empty otherwise), Repair where that box
 * offers Repair; both run the same flows as the box. [primary] is the job
 * control row, the download or the update button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeadActionsRow(
    title: String,
    verifyIds: List<Int>,
    verifyInFlight: Boolean,
    onVerify: (List<Int>) -> Unit,
    headRepair: Boolean,
    repairInFlight: Boolean,
    onHeadRepair: () -> Unit,
    primary: @Composable () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (verifyIds.isNotEmpty()) {
            val spoken = if (verifyInFlight) UpdatesWording.STARTING else verifySpokenLabel(title)
            OutlinedButton(
                onClick = { onVerify(verifyIds) },
                enabled = !verifyInFlight,
                modifier = Modifier.semantics { contentDescription = spoken },
            ) {
                Text(if (verifyInFlight) UpdatesWording.STARTING else CompletenessWording.VERIFY_LABEL)
            }
        }
        if (headRepair) {
            val spoken = if (repairInFlight) RepairWording.CHECKING_LABEL else repairSpokenLabel(title)
            OutlinedButton(
                onClick = onHeadRepair,
                enabled = !repairInFlight,
                modifier = Modifier.semantics { contentDescription = spoken },
            ) {
                Text(if (repairInFlight) RepairWording.CHECKING_LABEL else RepairWording.LABEL)
            }
        }
        primary()
    }
}

@Composable
private fun JobControlRow(
    job: JobSummary,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
) {
    val actions = detailJobActions(job)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (DetailJobAction.RESUME in actions) {
            Button(onClick = onResume) { Text(stringResource(R.string.downloads_action_resume)) }
        }
        if (DetailJobAction.PAUSE in actions) {
            OutlinedButton(onClick = onPause) { Text(stringResource(R.string.downloads_action_pause)) }
        }
        if (DetailJobAction.CANCEL in actions) {
            OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.downloads_action_cancel)) }
        }
    }
}

@Composable
private fun DepotRow(presentation: DepotPresentation) {
    var expanded by remember(presentation.depotid) { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(presentation.depotid.toString(), style = MaterialTheme.typography.bodyMedium)
                depotTagLabel(presentation.tag)?.let { tag ->
                    Text(tag, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                text = formatBytesGB(presentation.sizeBytes) ?: stringResource(R.string.detail_depot_size_unknown),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (presentation.coOwners.isNotEmpty()) {
                val expandDescription = if (expanded) {
                    stringResource(R.string.detail_depot_collapse)
                } else {
                    stringResource(R.string.detail_depot_expand)
                }
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.semantics { contentDescription = expandDescription },
                ) {
                    Text(if (expanded) "▲" else "▼")
                }
            }
        }

        if (presentation.coOwners.isNotEmpty()) {
            depotNoteLabel(presentation.tag)?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (expanded) {
                Column(modifier = Modifier.padding(start = 12.dp, top = 4.dp)) {
                    for (coOwner in presentation.coOwners) {
                        CoOwnerLine(coOwner)
                    }
                }
            }
        }
    }
}

@Composable
private fun depotTagLabel(tag: DepotShareTag): String? = when (tag) {
    DepotShareTag.EXCLUSIVE -> null
    DepotShareTag.SOLE_HOLDER -> stringResource(R.string.detail_depot_tag_sole_holder)
    DepotShareTag.PROTECTED -> stringResource(R.string.detail_depot_tag_shared)
    DepotShareTag.ORPHANED -> stringResource(R.string.detail_depot_tag_orphaned)
}

@Composable
private fun depotNoteLabel(tag: DepotShareTag): String? = when (tag) {
    DepotShareTag.EXCLUSIVE -> null
    DepotShareTag.SOLE_HOLDER -> stringResource(R.string.detail_depot_note_sole_holder)
    DepotShareTag.PROTECTED -> stringResource(R.string.detail_depot_note_protected)
    DepotShareTag.ORPHANED -> stringResource(R.string.detail_depot_note_orphaned)
}

@Composable
private fun CoOwnerLine(coOwner: CoOwnerRow) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(coOwner.name, style = MaterialTheme.typography.bodySmall)
        Text(
            text = if (coOwner.cached) {
                stringResource(R.string.detail_depot_coowner_cached)
            } else {
                stringResource(R.string.detail_depot_coowner_not_cached)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (coOwner.cached) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Single-game delete confirm -- literally [MultiPlan] for one id (the
 * caller builds it with `listOf(appid)`), rendered with the SAME row/total
 * wording `LibraryBulkBar.kt`'s `DeletePlanBody` uses (shared
 * `library_delete_*` string resources) so bulk and single-game delete never
 * describe the same arithmetic two different ways. */
@Composable
private fun DetailDeleteConfirmDialog(
    plan: MultiPlan,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        shape = VaultDialogShape,
        modifier = Modifier.vaultDialogBorder(),
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.library_delete_title, 1, 1)) },
        text = {
            Column {
                for (row in plan.sharedRows) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(row.depotid.toString(), style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = if (row.free) {
                                stringResource(R.string.library_delete_row_freed)
                            } else {
                                stringResource(R.string.library_delete_row_kept)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (row.free) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        )
                        Text(formatBytesGB(row.sizeBytes) ?: "—", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    text = stringResource(
                        R.string.library_delete_freed_kept,
                        formatBytesGB(plan.freedBytes) ?: "0 GB",
                        formatBytesGB(plan.keptBytes) ?: "0 GB",
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.library_delete_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_delete_cancel)) } },
    )
}

// ---- content packages (WP TOOL-APPS-2d) -------------------------------------------

/** Test tag of the "Content packages" section. */
internal const val PACKAGES_SECTION_TAG = "packages-section"

/**
 * The "Content packages" section (WP TOOL-APPS-2d, ADR-0022 §3, user
 * decisions Q4 A and Q3 B variant; twin of web `components/package-list.js`):
 * the group's total size, then per package its short name (the full name is
 * the spoken one), facts (app id, type, size, where installed), status word,
 * and "Retry download" for a package that failed.
 */
@Composable
private fun PackagesSection(
    parentName: String?,
    groupSizeBytes: Long?,
    packages: List<GameSummary>,
    jobs: List<JobSummary>,
    retrying: Set<Int>,
    onRetry: (GameSummary) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().testTag(PACKAGES_SECTION_TAG)) {
        Text(text = PACKAGES_HEADING, style = MaterialTheme.typography.titleSmall)
        packagesTotalText(groupSizeBytes)?.let { total ->
            Text(
                text = total,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        for (pkg in packages) {
            val liveJob = findLiveJob(jobs, pkg.appid)
            val kind = dispKind(pkg, liveJob)
            val full = packageFullName(pkg)
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .semantics(mergeDescendants = true) { contentDescription = full },
                ) {
                    Text(
                        text = shortPackageName(full, parentName),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = packageFactsText(pkg),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // WP NOT-OWNED-2: stays Cached, with a small neutral note.
                    if (showsNotOwnedNote(pkg)) {
                        Text(
                            text = NOT_OWNED_LIBRARY_NOTE,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // WP UPD-6 review fix: a cached, flagged package says so.
                val pkgUpdate = showsUpdateState(pkg, kind)
                val word = pkg.deleteMark?.let { deletingWord(it) } ?: if (pkgUpdate) {
                    stringResource(R.string.library_update_available_badge)
                } else {
                    toolAppStateWordFor(kind, isNotOwned(pkg)) ?: stringResource(kind.labelRes)
                }
                Text(
                    text = word,
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        pkg.deleteMark != null -> MaterialTheme.colorScheme.onSurfaceVariant
                        kind == StatusKind.ERROR -> MaterialTheme.colorScheme.error
                        pkgUpdate -> VaultColors.StatusStale
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(start = 8.dp),
                )
                if (offersPackageRetry(pkg, liveJob, findTrackedJob(jobs, pkg.appid))) {
                    val retryDescription = "$PACKAGE_RETRY_LABEL — $full"
                    TextButton(
                        onClick = { onRetry(pkg) },
                        enabled = pkg.appid !in retrying,
                        modifier = Modifier.semantics { contentDescription = retryDescription },
                    ) {
                        Text(PACKAGE_RETRY_LABEL)
                    }
                }
            }
        }
    }
}

/** WP TOOL-APPS-2d: the grouped-delete confirmation -- every app the delete
 * removes ([GroupDeletePlanBlock]); Delete disabled while a member has a job in flight. */
@Composable
private fun GroupDeleteConfirmDialog(
    state: GroupDeleteUiState,
    games: List<GameSummary>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val namesByAppid = remember(games) { games.associate { it.appid to it.name } }
    val nameFor: (Int, String?) -> String = { id, serverName -> appTitle(id, namesByAppid[id], serverName) }
    AlertDialog(
        shape = VaultDialogShape,
        modifier = Modifier.vaultDialogBorder(),
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.library_delete_title, 1, 1)) },
        text = {
            when (state) {
                is GroupDeleteUiState.Loading, GroupDeleteUiState.Hidden -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                    Text(stringResource(R.string.library_delete_calculating))
                }
                is GroupDeleteUiState.Error -> Text(stringResource(R.string.library_delete_error, state.message))
                is GroupDeleteUiState.Ready -> Column(
                    modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                ) {
                    val subject = describeGroupPlan(state.plan, nameFor).subject
                    Text(groupDeleteIntro(subject, state.plan.total_bytes), style = MaterialTheme.typography.bodyMedium)
                    GroupDeletePlanBlock(plan = state.plan, nameFor = nameFor)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = state is GroupDeleteUiState.Ready && !isPlanBlocked(state.plan),
                onClick = onConfirm,
            ) {
                Text(stringResource(R.string.library_delete_confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.library_delete_cancel)) } },
    )
}

// ---- garbage collection --------------------------------------------------------

@Composable
private fun GcSection(controller: DetailController, scope: CoroutineScope) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        Text(text = stringResource(R.string.detail_gc_heading), style = MaterialTheme.typography.titleSmall)
        when (val state = controller.gcState) {
            is GcFlowState.Idle ->
                OutlinedButton(onClick = { controller.startGcDryRun(scope) }) {
                    Text(stringResource(R.string.detail_action_gc))
                }

            is GcFlowState.Cancelled -> {
                Text(
                    text = stringResource(R.string.detail_gc_cancelled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = { controller.startGcDryRun(scope) },
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Text(stringResource(R.string.detail_action_gc))
                }
            }

            is GcFlowState.RequestingDryRun, is GcFlowState.PollingDryRun ->
                if (state is GcFlowState.PollingDryRun && state.paused) {
                    GcPausedText()
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(16.dp))
                        Text(stringResource(R.string.detail_action_gc_running), style = MaterialTheme.typography.bodyMedium)
                    }
                }

            is GcFlowState.DryRunPlan, is GcFlowState.ConfirmExecute -> {
                val (jobId, log, summary) = when (state) {
                    is GcFlowState.DryRunPlan -> Triple(state.jobId, state.job.log_excerpt, state.summary)
                    is GcFlowState.ConfirmExecute -> Triple(state.jobId, state.job.log_excerpt, state.summary)
                    else -> error("unreachable")
                }
                GcPlanBody(jobId = jobId, log = log, summary = summary, dryRun = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(
                        onClick = { controller.requestGcExecute() },
                        enabled = (summary?.wouldDeleteCount ?: 1) != 0,
                    ) {
                        Text(stringResource(R.string.detail_action_gc_execute))
                    }
                    OutlinedButton(onClick = { controller.restartGcDryRun(scope) }) {
                        Text(stringResource(R.string.detail_action_gc_again))
                    }
                }
            }

            is GcFlowState.RequestingExecute, is GcFlowState.PollingExecute ->
                if (state is GcFlowState.PollingExecute && state.paused) {
                    GcPausedText()
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp).size(16.dp))
                        Text(stringResource(R.string.detail_action_gc_executing), style = MaterialTheme.typography.bodyMedium)
                    }
                }

            is GcFlowState.ExecuteDone -> {
                GcPlanBody(jobId = state.jobId, log = state.job.log_excerpt, summary = state.summary, dryRun = false)
                OutlinedButton(onClick = { controller.restartGcDryRun(scope) }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.detail_action_gc_again))
                }
            }

            is GcFlowState.Error -> {
                Text(
                    text = stringResource(R.string.detail_gc_error, state.message),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = { controller.restartGcDryRun(scope) }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(stringResource(R.string.detail_action_gc_again))
                }
            }
        }
    }
}

/** WP ANDROID-PAUSE-GC-1: the polled GC job is paused (web GC_PAUSED_TEXT);
 * no spinner, since nothing moves until it is resumed on Downloads. */
@Composable
private fun GcPausedText() {
    Text(
        text = stringResource(R.string.detail_gc_paused),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun GcPlanBody(jobId: Int, log: String?, summary: GcLogSummary?, dryRun: Boolean) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        val headline = summary?.let {
            if (dryRun) {
                val count = it.wouldDeleteCount ?: 0
                if (count == 0) {
                    stringResource(R.string.detail_gc_dry_run_none)
                } else {
                    pluralStringResource(R.plurals.detail_gc_would_delete, count, formatBytesGB(it.wouldDeleteBytes) ?: "0 GB", count)
                }
            } else {
                val count = it.chunksRemoved ?: 0
                pluralStringResource(
                    R.plurals.detail_gc_executed,
                    count,
                    formatBytesGB(it.totalBytesFreed ?: it.bytesFreed) ?: "0 GB",
                    count,
                )
            }
        }
        headline?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        val heldBackCount = summary?.heldBackCount ?: 0
        if (heldBackCount > 0) {
            Text(
                text = pluralStringResource(
                    R.plurals.detail_gc_held_back,
                    heldBackCount,
                    formatBytesGB(summary?.heldBackBytes) ?: "0 GB",
                    heldBackCount,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!log.isNullOrBlank()) {
            Text(
                text = stringResource(R.string.detail_gc_log_heading, jobId),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            Box(modifier = Modifier.fillMaxWidth()) {
                Text(log, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun GcExecuteConfirmDialog(
    summary: GcLogSummary?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        shape = VaultDialogShape,
        modifier = Modifier.vaultDialogBorder(),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.detail_gc_confirm_title)) },
        text = {
            val bytes = summary?.wouldDeleteBytes
            val count = summary?.wouldDeleteCount
            Text(
                if (bytes != null && count != null) {
                    pluralStringResource(R.plurals.detail_gc_confirm_body_known, count, formatBytesGB(bytes) ?: "0 GB", count)
                } else {
                    stringResource(R.string.detail_gc_confirm_body_unknown)
                },
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.detail_gc_confirm_confirm)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.detail_gc_confirm_cancel)) } },
    )
}
