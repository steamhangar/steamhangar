/**
 * Library view (WP 4a.3).
 *
 * Grid 2/3/list, search + filter chips (ANDed), the card's status line
 * with its quick action (WP LIBRARY-2 replaced the round-7 capsule pill;
 * card anatomy in components/game-card.js), multi-select with bulk download
 * split semantics and bulk delete with the set-aware multiPlan arithmetic,
 * and in-place progress patching per the round-7 mockup rule. First ported
 * from docs/design/vault-app-mockup.html's Library screen, restyled on the
 * UI kit since rc20 (docs/design/rc20/library.html); see the module headers
 * in js/lib/game-status.js, js/lib/bulk-plan.js and js/lib/multiplan.js for
 * the documented divergences from the mockup's fake data model (multiPlan
 * is assembled from real per-call data instead of one in-memory array).
 * The sections below are dated per WP; a later WP's section wins.
 *
 * Data flows exclusively through the WP 4a.2 store (store-singleton.js) —
 * no parallel poll loop is created here. Detail-sheet / single-game delete
 * (mockup's `openDetail`) is WP 4a.4's scope: `onOpen` below opens
 * `components/game-detail-sheet.js`'s sheet, this file's one and only
 * reach into that module (this WP finally owns library.js — see WP 4a.4's
 * brief).
 *
 * DOM is rebuilt from scratch on every real state change (search, chip,
 * layout, selection, a `GET /v1/games` diff, or a job actually
 * transitioning status) and left COMPLETELY untouched on a no-op poll tick
 * (round-7 rule: never rebuild — and thereby restart the CSS status-icon
 * animation of — a card whose displayed state hasn't changed). See the
 * `store.subscribe("games", ...)` / `store.subscribe("jobs", ...)` calls
 * near the bottom of this file for exactly what counts as a real change.
 *
 * **"Check & update all cached games" (Phase 4c, WP 4c-web) — the
 * `doRefresh()` divergence, resolved.** `docs/design/vault-app-mockup-
 * NOTES.md`'s `doRefresh()` (this app's `store.refreshNow()`, wired to the
 * `visibilitychange` nudge in store.js and called after every mutating
 * action below) only re-polls vault-api for what it already knows — it
 * makes zero outbound requests to Steam and can never start a download.
 * `docs/PROJECT_PLAN.md` §7 Phase 4c calls a refresh gesture that CAN start
 * downloads a trap, and this WP keeps that boundary: the header button
 * below is a SEPARATE control that calls the new `POST /v1/prefill/cached`
 * (`api.prefillCached`), never folded into `store.refreshNow()`/pull-to-
 * refresh. `onCheckAndUpdate()` calls `store.refreshNow()` itself only
 * AFTER the real request already queued whatever it queued — same as every
 * other action in this file, to pull the fresh job rows onto screen sooner,
 * not as a substitute for the Steam-contacting call. Decision recorded here
 * per the plan's request; `docs/PROJECT_PLAN.md` ticks the corresponding
 * item, and `docs/WORKPACKAGES.md`'s Phase 4a divergence register (review
 * round 1, S3) carries the same two facts — a mockup-absent full-width
 * header row, and the `doRefresh()` resolution — for the user's veto and
 * the Android port's benefit.
 *
 * The mixed-outcome partition/wording (including the forced-run heads-up,
 * scoped and gated inside that module after review round 1's blocker —
 * see its header) and the in-flight guard are pulled into
 * `js/lib/cached-prefill-outcome.js` (DOM-free, unit-tested) — this file
 * only wires a button click to it and a real API call, same posture as
 * every other decision-logic extraction in this codebase (job-partition.js,
 * gc-flow.js, ...).
 *
 * **WP 4e.2 (desktop layout, D-3/D-4):** `css/app.css`'s BP-L block
 * turns `.grid` into a `repeat(auto-fill, minmax(var(--tile-min),1fr))`
 * density grid instead of the fixed 2/3-column switch. In this file the change
 * is purely wording: `LAYOUT_LABEL` and the segmented control's own
 * button titles/aria-labels, relabeled from a literal column count
 * ("Two columns"/"Three columns") to an honest density description
 * ("Comfortable"/"Compact") now that the actual on-screen column count is
 * derived from viewport width, not fixed by this control — see the D-3
 * comment at `LAYOUT_LABEL`'s definition and `docs/WORKPACKAGES.md`'s
 * Phase 4a divergence register.
 *
 * **WP WEB-FEAT-1 (owned Steam games).** The grid shows the vault's games
 * PLUS every game the stored library SteamID64 owns
 * (`lib/owned-library.js`: merge, header wording, error text, loader). The
 * owned list is fetched on library open and on the notice line's "Reload
 * Steam library" button only, never on a poll tick (the relay hits Steam).
 * Owned games the vault does not know show as "Not cached" with no card
 * quick action and are never a bulk-download target; their download lives
 * in the detail sheet (its existing "not tracked" branch). A relay failure
 * leaves the vault games on screen and says why in the notice line.
 *
 * **WP UPD-2 ("Check updates", D14).** A second button calls `POST /v1/updates/check` (oracle refresh for every cached game, never
 * a download), then polls `GET /v1/updates/status` until the run ends and
 * re-reads the games. All decisions (phases, bounded polling, detach on
 * view change, toast wording, the status line) live in
 * `lib/update-check.js`; this file paints them. The "Check & update all
 * cached games" button and its flow are unchanged. Cards show an "Update
 * available" badge from `update_available` (components/game-card.js), and
 * the "Updates" chip filters on it (lib/library-filters.js).
 *
 * **WP WEB-FIX-UPD-VIS (user layout 2026-10-13).** The toolbar is one row,
 * `.lib-bar`: `.lib-filters` (search, chips) on the left and
 * `.lib-checkbtns` ("Check updates" as the primary button, "Check & update
 * all cached games" as a plain filled button because it downloads) on the
 * right; the status lines sit under it in `.lib-status`. The section's
 * in-flow children are now `.lib-head`/`.lib-bar`/`.lib-status`/`.grid`/
 * `.hint` (the WP 4e.2 note above describes the earlier six-child BP-L
 * grid, which is gone: the row lays itself out with flexbox).
 *
 * **WP LIBRARY-1 (rc20 redesign).** The toolbar is `.lib-bar`: search and
 * `.lib-tools` on the first row, the chips in their own row under both
 * (DESIGN-NITS-1, audit D-15; DOM and tab order search, tools, chips;
 * before, search and chips sat in a `.lib-filters` box on the left).
 * `.lib-tools` holds the sort select plus an icon-only direction button,
 * layout segments, the Filters popover holding the metadata filters, and a
 * labelled Select button that replaces
 * the old permanent long-press hint; long-press / right-click on a card
 * still select. "Check updates" and "Check & update all cached games" are
 * one split button in `.lib-head` (the second is the caret menu's only
 * entry; without the primary the caret stays as the sole entry point).
 * `lib/disclosure.js` supplies the menu / popover behaviour.
 *
 * **WP LIBRARY-2 (rc20 rework, docs/design/rc20/library.html + kit).** The
 * section carries `kit` and composes from css/kit.css; the head, toolbar row
 * and status line are built by `components/library-toolbar.js`, this file
 * wires and paints them. In-flow children are `.lib-head` (a `.page-head`),
 * `.lib-bar`, `.lib-stat` (ONE status line: update check · owned-library
 * notice · Reload), `.grid` and `.bulk`. The chips are kit `.fchip`s and
 * wrap; the Filters button is always visible (a popover note says when no
 * game has metadata); "Check updates" is always the split's primary half
 * (loading until the status answers, hidden only on a vault-api without the
 * route). The layout classes are "" / `compact` / `list` on `.grid`, plus
 * `selecting` in select mode. The WEB-FIX-UPD-VIS and WP 4e.2 notes above
 * describe earlier toolbar and grid CSS that is gone.
 *
 * **WP TOOL-APPS-2c (content packages, ADR-0022).** `state.games` is the
 * GROUPED list (`lib/content-groups.js` `groupGames`): a game with content
 * packages is one card, its packages are hidden from the grid and listed in
 * the detail sheet. `state.rawGames` keeps the ungrouped rows for every
 * per-app decision: bulk download expands a picked group card into the
 * parent and every package and classifies each one exactly as it would be
 * ungrouped (`expandSelection`), names and the forced-run lookup read the
 * raw rows. A games tick on a package patches or rebuilds its group card
 * (`displayDiff`); a package moving in or out of a group re-renders. The
 * group size is the server's `group_size_bytes` on the parent row.
 */

import { store } from "../store-singleton.js";
import { api, getStoredApiKey, isDemoMode, NO_GAME_ID_TEXT } from "../api.js";
import { UNKNOWN_APP_NAME } from "../lib/app-names.js";
import { showToast } from "../components/toast.js";
import { buildCard, cardCompletenessKey, cardStructuralKey, patchCardVolatile } from "../components/game-card.js";
import { indexLiveJobsByGameId, isJobStateTransition } from "../lib/game-status.js";
import {
  DEFAULT_SORT,
  SORT_DIR,
  SORT_DIR_LABEL,
  SORT_KEY,
  SORT_LABEL,
  SORT_NAME_DIR_LABEL,
  availableSortOptions,
  defaultDirFor,
  lastPlayedAvailable,
  metaAvailable,
  normalizeSort,
  sortGames,
} from "../lib/library-sort.js";
import {
  CATEGORY_OPTIONS,
  DEFAULT_META_FILTER,
  FILTER_LABELS,
  RATING_STEPS,
  applyMetaFilter,
  availableGenres,
  metaChanged,
  metaFilterActive,
  activeFilterCount,
  normalizeMetaFilter,
  unknownNote,
} from "../lib/library-meta.js";
import { chipCounts, normalizeQuery, visibleGames } from "../lib/library-filters.js";
import { ACTIVE_JOB_STATUSES } from "../lib/job-status.js";
import {
  classifyBulkSelection,
  buildBulkDownloadPlan,
  classifyBulkDeleteEligibility,
} from "../lib/bulk-plan.js";
import { buildMultiPlan } from "../lib/multiplan.js";
import { createBulkHeightWatcher } from "../lib/bulk-room.js";
import {
  summarizeCachedPrefillOutcome,
  describeCachedPrefillError,
  createCheckAndUpdateAction,
} from "../lib/cached-prefill-outcome.js";
import { planGamesUpdate } from "../lib/render-plan.js";
import {
  CHECK_UPDATES_LABEL,
  CHECK_UPDATES_BUSY_LABEL,
  UPDATE_DISABLED_TEXT,
  UPDATE_GAVE_UP_TEXT,
  UPDATE_PHASE,
  createUpdateCheckRunner,
  describeUpdateOutcome,
  updateFlagsChanged,
  updateStatusLine,
} from "../lib/update-check.js";
import { formatBytesGB } from "../lib/format.js";
import { onViewChange, navigateTo } from "../router.js";
import { openDetail } from "../components/game-detail-sheet.js";
import {
  librarySubtitle,
  mergeOwnedLibrary,
  withOwnedPlaytime,
  withOwnedLastPlayed,
  ownedNotice,
  NOTICE_ACTION,
  OWNED_STATUS,
} from "../lib/owned-library.js";
import { createDisclosure } from "../lib/disclosure.js";
import {
  SORT_ASC_SVG,
  SORT_DESC_SVG,
  buildLibraryToolbar,
  paintChips,
  paintFiltersButton as paintFiltersCount,
} from "../components/library-toolbar.js";
import { ownedLibrary } from "../owned-singleton.js";
import {
  expandSelection,
  failedPackages,
  groupCardKey,
  groupGames,
  groupHasCacheContent,
  isGroup,
} from "../lib/content-groups.js";
import { isPlanBlocked, planMemberIds } from "../lib/group-delete.js";
import { cacheDeletes } from "../delete-singleton.js";
import { deletingText, markDeleting, KEEP_OPEN_TEXT } from "../lib/cache-delete.js";
import { buildGroupDeletePlan, groupDeleteIntro } from "../components/group-delete-plan.js";
import { buildIntroNodes, buildPlanNodes, createDeleteConfirm } from "../components/delete-confirm.js";

const LAYOUT_STORAGE_KEY = "steamvault.libraryLayout";
const SORT_STORAGE_KEY = "steamvault.librarySort";
const META_FILTER_STORAGE_KEY = "steamvault.libraryMetaFilter";
const LAYOUT_CLASS = { grid2: "", grid3: "compact", list: "list" };
// D-3 (docs/WORKPACKAGES.md, user-approved 2026-08-18): this control ships
// literal column-count wording ("Two columns"/"Three columns") since the
// WP 4a.3 mockup port, which was true only as long as the grid itself was a
// fixed 2-or-3-column switch. WP 4e.2 makes the desktop column count derive
// from viewport width via `auto-fill` (css/app.css's BP-L block) — "two
// columns" stops being a true description of what pressing this button
// does the moment a wide screen renders seven of them. Rather than ship an
// aria-label that quietly lies at desktop widths (worse than a wording that
// simply differs from Android's, which nothing pins as parity — see the
// register entry), the control is honestly relabeled as what it actually
// is below BP-L too, not just above it: a DENSITY choice (fewer, larger
// tiles vs. more, smaller ones), not a literal count. "List" is unchanged —
// it never claimed a column count.
const LAYOUT_LABEL = { grid2: "Comfortable", grid3: "Compact", list: "List" };

// "Check & update", never "Check" (docs/PROJECT_PLAN.md §7 Phase 4c) —
// pressing this can consume real bandwidth; a label implying a read-only
// check would misrepresent what happens. The busy label carries the SAME
// rule (review round 1, S2): it is also this button's accessible name while
// it is focused mid-action — the one string a screen-reader user hears
// during the exact window the honesty mandate is about — so "Checking…"
// alone (missing the "& update" half) is not good enough here either.
const CHECK_UPDATE_DELETING_TITLE = "Possible again when the running deletes are done.";
const CHECK_UPDATE_LABEL = "Check & update all cached games";
const CHECK_UPDATE_BUSY_LABEL = "Checking & updating…";
// The paused-dedupe outcome is the one result that needs the user to go DO
// something (resume or cancel) — toast.js's default 2.6s is tuned for
// acknowledge-and-move-on messages, so this gets a longer, but still
// auto-dismissing, window (toast.js has no sticky/manual-dismiss mode —
// see the review-round-1 N3 note at this constant's one call site).
const CHECK_UPDATE_WARN_TOAST_MS = 6000;

function readStoredLayout() {
  try {
    const v = window.localStorage.getItem(LAYOUT_STORAGE_KEY);
    return v && Object.prototype.hasOwnProperty.call(LAYOUT_CLASS, v) ? v : "grid2";
  } catch {
    return "grid2";
  }
}
function writeStoredLayout(v) {
  try {
    window.localStorage.setItem(LAYOUT_STORAGE_KEY, v);
  } catch {
    // Same posture as api.js's localStorage helpers: a storage failure must
    // never break the layout switch itself, just its persistence.
  }
}

// WP LIB-SORT: the stored choice is raw ({key, dir}); it is normalized
// against the live "last played" flag at every use, so a stored "played"
// falls back to Name A-Z while the flag is off and comes back when it is on.
function readStoredSort() {
  try {
    const raw = window.localStorage.getItem(SORT_STORAGE_KEY);
    const v = raw ? JSON.parse(raw) : null;
    return v && typeof v === "object" ? { key: v.key, dir: v.dir } : { ...DEFAULT_SORT };
  } catch {
    return { ...DEFAULT_SORT };
  }
}
function writeStoredSort(v) {
  try {
    window.localStorage.setItem(SORT_STORAGE_KEY, JSON.stringify({ key: v.key, dir: v.dir }));
  } catch {
    // Persistence only; the sort itself must still work.
  }
}

// WP D23: the metadata filter is stored raw and normalized at every read.
function readStoredMetaFilter() {
  try {
    const raw = window.localStorage.getItem(META_FILTER_STORAGE_KEY);
    return normalizeMetaFilter(raw ? JSON.parse(raw) : null);
  } catch {
    return normalizeMetaFilter(null);
  }
}
function writeStoredMetaFilter(v) {
  try {
    window.localStorage.setItem(META_FILTER_STORAGE_KEY, JSON.stringify(v));
  } catch {
    // Persistence only; the filter itself must still work.
  }
}

function errorText(err) {
  if (err && typeof err.detail === "string" && err.detail) return err.detail;
  return (err && err.message) || "Request failed";
}

function namesFor(gameIds, gamesByGameId) {
  return gameIds.map((id) => gamesByGameId.get(id)?.name || UNKNOWN_APP_NAME).join(", ");
}

// ---------------------------------------------------------------------
// Module-level state. Persists across re-mounts (navigating away and back
// to Library within the same session) — matches the mockup's single global
// STATE object; only `selecting`/`picked` reset on navigating away (see
// the onViewChange listener at the bottom), same as the mockup's
// nav-dismisses-transient-surfaces rule.
// ---------------------------------------------------------------------
const state = {
  // `vaultGames` is the raw `GET /v1/games` list; `games` is what the grid
  // shows: vault rows plus the owned-only rows (WP WEB-FEAT-1,
  // lib/owned-library.js's mergeOwnedLibrary). Every reader below uses
  // `games`; only the merge itself reads `vaultGames`.
  vaultGames: store.snapshot("games") || [],
  // WP TOOL-APPS-2c: `rawGames` is the merged list before grouping (one row
  // per app); `games` the grouped one the grid shows; `parentOf` maps a
  // grouped package's game_id to its parent's.
  rawGames: store.snapshot("games") || [],
  games: store.snapshot("games") || [],
  // WP WEB-FIX-20.2: false until a `GET /v1/games` answer is in. Before
  // that (first load, a failed fetch while vault-api restarts) the chips
  // and the subtitle say "loading", never "0".
  gamesKnown: Array.isArray(store.snapshot("games")),
  // WP STATE-TRUTH-1: the last failed poll's text while no answer is in;
  // null = still loading.
  gamesError: null,
  otherVersion: false, // WP LP-5: the last games answer had no game ids
  parentOf: new Map(),
  jobs: store.snapshot("jobs") || [],
  query: "",
  filterKey: "all",
  layout: readStoredLayout(),
  sort: readStoredSort(),
  metaFilter: readStoredMetaFilter(),
  selecting: false,
  picked: new Set(),
  visibleGameIds: new Set(),
};

let liveJobsByGameId = indexLiveJobsByGameId(state.jobs);

// ---------------------------------------------------------------------
// Owned Steam games (WP WEB-FEAT-1). The loader has no timer: `load()` runs
// on library open (renderLibrary) and on the notice line's "Reload" button,
// never from a store subscription — the relay hits Steam, the poll interval
// must not. Module-level like `state`, so the last owned list survives a
// navigate-away-and-back until the reload that the re-open triggers lands.
// ---------------------------------------------------------------------
// After a SteamID change (Settings), the previous owned list stays on screen
// until the new load lands — accepted: it is replaced, not merged, then.
// WP WEB-FIX-4: the loader itself lives in `owned-singleton.js` so other
// views can use its names; this view is still the one that loads it.
let mergedOwnedGames = null; // the owned list `state.games` was last merged with
ownedLibrary.subscribe((owned) => {
  if (owned.games === mergedOwnedGames) {
    // Only the status changed (a reload started): header + notice, no
    // grid rebuild.
    if (mounted()) {
      updateSubtitle();
      renderOwnedNotice();
    }
    return;
  }
  remerge();
  fullRender();
});

function remerge() {
  mergedOwnedGames = ownedLibrary.current().games;
  // WP WEB-FEAT-SUGGEST-2: playtime (ADR-0010 gate) for the card's
  // "Never played" pill.
  state.rawGames = withOwnedPlaytime(mergeOwnedLibrary(state.vaultGames, mergedOwnedGames), mergedOwnedGames);
  // WP LIB-SORT: last played (relay_expose_last_played gate) for the sort.
  state.rawGames = withOwnedLastPlayed(state.rawGames, mergedOwnedGames);
  // WP DELETE-BG-1a: last, so every row built from here on carries it.
  state.rawGames = markDeleting(state.rawGames, cacheDeletes);
  // WP TOOL-APPS-2c: group content packages under their parent game.
  const grouped = groupGames(state.rawGames);
  state.games = grouped.rows;
  state.parentOf = grouped.parentOf;
}

/** Raw (ungrouped) rows by game_id, for names and per-app decisions. */
function rawByGameId() {
  return new Map(state.rawGames.map((g) => [g.game_id, g]));
}

/** How many of a group card's packages failed (0 for a plain card). */
function failedCountFor(game) {
  return failedPackages(game, liveJobsByGameId).length;
}

// Module-level, not per-mount: an in-flight "Check & update" call must stay
// locked across a navigate-away-and-back (buildSection() reads
// checkAndUpdateAction.isInFlight() below to paint a freshly-built button's
// initial state correctly), same posture as `state` above.
const checkAndUpdateAction = createCheckAndUpdateAction({ fetcher: () => api.prefillCached() });

// WP UPD-2: module-level like the action above, so a running check's state
// survives a navigate-away-and-back. Polling itself stops on leaving the
// view (onViewChange -> detach) and resumes on the next renderLibrary.
const updateCheck = createUpdateCheckRunner({
  startCheck: () => api.checkUpdates(),
  fetchStatus: () => api.updatesStatus(),
  onChange: () => paintUpdateCheck(),
  onDone: (done) => {
    if (done.kind === "finished") {
      // Re-read GET /v1/games so badges and the "Updates" chip follow the
      // new verdicts — whoever started the run.
      store.refreshNow();
      if (done.announce) {
        const desc = describeUpdateOutcome(done.status);
        showToast(desc.message, { warn: desc.warn, duration: desc.warn ? CHECK_UPDATE_WARN_TOAST_MS : undefined });
      }
    } else if (done.announce) {
      showToast(UPDATE_GAVE_UP_TEXT, { duration: CHECK_UPDATE_WARN_TOAST_MS });
    }
  },
});

// The bulk bar's live height -> `--bulk-h` on <html> (WP WEB-FIX-6,
// lib/bulk-room.js): css/app.css turns it into select-mode scroll room so
// the last row of cards can scroll above the fixed bar. No-op without
// ResizeObserver (fake DOM, old browsers): theme.css's fallback applies.
const bulkHeight = createBulkHeightWatcher({
  rootStyle: document.documentElement?.style,
  ResizeObserverImpl: globalThis.ResizeObserver,
});

/** The currently-mounted <section>, or null. Store-subscription callbacks
 * check this before touching the DOM so a background tick while a
 * DIFFERENT view is showing (or after this one was navigated away from) is
 * a cheap no-op — the `onViewChange` listener near the bottom of this file
 * is what nulls `sectionEl` out the instant the user leaves Library, which
 * is the ONLY staleness signal this needs.
 *
 * Deliberately NOT also checking `sectionEl.isConnected` (fixed here —
 * WP 4a.4, tracked fix from WP 4a.5's twin bug in downloads.js, never
 * landed for this file): `renderLibrary()` builds the section, assigns it
 * to `sectionEl`, and calls `fullRender()` synchronously, all BEFORE
 * `app.js`'s `viewRoot.replaceChildren(render())` has attached it to the
 * document — so at that exact moment `isConnected` is still `false` even
 * though this genuinely is the current, about-to-be-shown section. Gating
 * on `isConnected` made the very first paint of every navigation to this
 * view silently no-op, and — since the WP 4a.3 per-card planner turned
 * store ticks into patch/rebuild decisions gated on `mounted()` — the bug
 * stopped self-healing: re-navigating to Library on an idle vault (no games
 * or jobs tick ever arriving to trigger a fallback full render) left the
 * grid empty until something else forced a `fullRender()`. See
 * `views/downloads.js`'s identical fix/rationale (WP 4a.5) for the sibling
 * bug found and corrected there but never ported here. */
let sectionEl = null;
function mounted() {
  return sectionEl !== null;
}

/** DOM refs for the currently-built section, reassigned by buildSection().
 * Bulk-bar/dialog target ids captured alongside for the click handlers
 * that are wired ONCE per mount (buildSection runs once per render). */
let els = null;
let currentBulkPrimaryTargets = [];
let currentBulkSecondaryTargets = [];
let currentBulkDeleteIds = [];
let pendingDeleteIds = null;
// WP TOOL-APPS-2c: game_id -> the grouped-delete plan the dialog shows for a
// picked group card (members confirmed on Delete), and a token so a
// superseded plan fetch drops its answer.
let pendingGroupPlans = new Map();
let deletePlanGeneration = 0;

// ---------------------------------------------------------------------
// Bulk-delete confirm dialog — the shared components/delete-confirm.js
// (WP LIBRARY-DETAIL-1; the detail sheet uses the same component), created
// ONCE at module load. Its backdrop is appended directly to `document.body`
// (a sibling of `#app`), NOT to the per-mount `<section>` `buildSection()`
// rebuilds on every navigation: `pushModal` marks `#app` inert, which would
// make a dialog living inside it unfocusable (WP 4a.8 bug found live).
// ---------------------------------------------------------------------
const deleteConfirm = createDeleteConfirm({ onConfirm: confirmDelete, onClose: onDeleteConfirmClosed });

// ---------------------------------------------------------------------
// Selection mode
// ---------------------------------------------------------------------

function enterSelect(gameId) {
  state.selecting = true;
  document.body.classList.add("selecting");
  if (gameId != null) state.picked.add(gameId);
  fullRender();
}

function exitSelect() {
  state.selecting = false;
  state.picked.clear();
  document.body.classList.remove("selecting");
  fullRender();
}

function onToggle(gameId) {
  if (state.picked.has(gameId)) state.picked.delete(gameId);
  else state.picked.add(gameId);
  if (state.picked.size === 0) {
    exitSelect();
    return;
  }
  fullRender();
}

function onOpen(gameId) {
  const game = state.games.find((g) => g.game_id === gameId);
  if (game) openDetail(game, game.name);
}

// ---------------------------------------------------------------------
// Per-card actions (the status line's quick-action icon)
// ---------------------------------------------------------------------

async function onAction(gameId, actionType) {
  try {
    if (actionType === "download") {
      await api.prefill([gameId]);
      showToast("Queued for download");
    } else if (actionType === "pause") {
      const job = liveJobsByGameId.get(gameId);
      if (!job) return;
      await api.pauseJob(job.id);
      showToast("Pause requested", { warn: true });
    } else if (actionType === "resume") {
      const job = liveJobsByGameId.get(gameId);
      if (!job) return;
      await api.resumeJob(job.id);
      showToast("Resuming — back in the queue");
    }
    store.refreshNow();
  } catch (err) {
    showToast(errorText(err), { warn: true });
  }
}

// ---------------------------------------------------------------------
// "Check & update all cached games" (Phase 4c, WP 4c-web) — see this file's
// module header for the doRefresh() divergence this deliberately does NOT
// fold into. The mixed-outcome wording, error classification and the
// in-flight guard itself all live in js/lib/cached-prefill-outcome.js
// (DOM-free, unit-tested); this function is the DOM-side glue: paint the
// busy state, call the guarded action, paint the result.
// ---------------------------------------------------------------------

/** WP DELETE-BG-1a: also off while a delete runs or waits, the sweep would
 * queue a download of a game that is about to go. */
function gateCheckUpdateButton(btn, busy) {
  const deleting = cacheDeletes.hasActive();
  btn.disabled = busy || deleting;
  btn.title = deleting ? CHECK_UPDATE_DELETING_TITLE : "";
}

function paintCheckUpdateButton(busy) {
  if (!mounted()) return;
  gateCheckUpdateButton(els.checkUpdateBtn, busy);
  els.checkUpdateBtn.textContent = busy ? CHECK_UPDATE_BUSY_LABEL : CHECK_UPDATE_LABEL;
}

async function onCheckAndUpdate() {
  if (cacheDeletes.hasActive()) return;
  // Belt: the real button is already `disabled` the instant this handler
  // starts (see the click listener in buildSection()), so a second click
  // cannot even reach here while one is in flight. Suspenders: the guard
  // itself lives in cached-prefill-outcome.js's createCheckAndUpdateAction,
  // independent of any button state — `run()` below no-ops if it is
  // already busy regardless of how it was invoked.
  paintCheckUpdateButton(true);
  const result = await checkAndUpdateAction.run();
  paintCheckUpdateButton(false);

  if (result.skipped) return; // already running — this press changed nothing

  if (result.ok) {
    // The forced-run note (if any) is composed INSIDE summarizeCachedPrefillOutcome
    // now, gated on the response's OWN `queued` bucket and scoped to only
    // those game ids — review round 1 blocker: this used to be computed here
    // from `state.games` regardless of what the server actually queued,
    // which could (and did, live-reproduced) claim forced work was starting
    // on an empty or all-deduplicated outcome. `state.games` is passed
    // through only as the best-effort `needs_force` lookup table; the
    // module itself decides whether it applies at all.
    const summary = summarizeCachedPrefillOutcome(result.refs, state.rawGames);
    // N3 (review round 1 nitpick): `summary.warn` means "the user needs to
    // go DO something" (a paused dedupe — resume or cancel it) — the one
    // outcome of this whole action that requires a follow-up action, not
    // just a status update. toast.js's default 2.6 s auto-dismiss is tuned
    // for "acknowledge and move on" messages; this one gets the longer
    // duration the component already supports rather than a new surface.
    showToast(summary.message, {
      warn: summary.warn,
      duration: summary.warn ? CHECK_UPDATE_WARN_TOAST_MS : undefined,
    });
    store.refreshNow();
  } else {
    const desc = describeCachedPrefillError(result.err);
    showToast(desc.message, { warn: true });
    // README's mid-loop-5xx honesty rule: re-read GET /v1/jobs rather than
    // implying the press did nothing — describeCachedPrefillError sets
    // `refresh` only for that one error kind.
    if (desc.refresh) store.refreshNow();
  }
}

// ---------------------------------------------------------------------
// "Check updates" (WP UPD-2) — DOM glue for lib/update-check.js.
// ---------------------------------------------------------------------

function paintUpdateCheck() {
  if (!mounted()) return;
  const { phase, status } = updateCheck.snapshot();
  const btn = els.checkUpdatesBtn;
  // WP LIBRARY-2: the primary half is always shown (OLD-SERVER-FALLBACK-1:
  // the route ships with this web, so there is no "hidden" state). Until
  // GET /v1/updates/status answers it shows as a loading, aria-disabled
  // button.
  const loading = phase === UPDATE_PHASE.UNKNOWN;
  els.checkSplit.classList.toggle("loading", loading);
  const busy = updateCheck.isBusy();
  // While busy: aria-disabled, never `disabled` — a disabled button drops
  // keyboard focus to <body> (LEARNINGS, WP WEB-FEAT-1); the runner's own
  // in-flight guard ignores the click. Real `disabled` only while the oracle
  // is off (nothing to do here at all; the line below says why).
  btn.disabled = phase === UPDATE_PHASE.DISABLED;
  btn.setAttribute("aria-disabled", String(busy || loading));
  btn.textContent = busy ? CHECK_UPDATES_BUSY_LABEL : CHECK_UPDATES_LABEL;
  const line = updateStatusLine(phase, status);
  if (els.updLine.textContent !== line) els.updLine.textContent = line;
  els.updLine.hidden = !line;
  syncStatLine();
}

/** The one status line under the toolbar hides only when every part of it
 * (update line, owned notice, its buttons) is empty or hidden. */
function syncStatLine() {
  const { statLine, updLine, ownedText, ownedSettingsBtn, ownedReloadBtn } = els;
  statLine.hidden = updLine.hidden && !ownedText.textContent && ownedSettingsBtn.hidden && ownedReloadBtn.hidden;
}

async function onCheckUpdates() {
  // Still loading the status (aria-disabled, never `disabled`, so focus
  // stays): nothing to start yet.
  if (updateCheck.snapshot().phase === UPDATE_PHASE.UNKNOWN) return;
  const res = await updateCheck.run();
  if (res.skipped) return;
  if (res.result === "disabled") {
    showToast(UPDATE_DISABLED_TEXT, { warn: true, duration: CHECK_UPDATE_WARN_TOAST_MS });
  } else if (res.result === "already_running") {
    showToast("An update check is already running — its result follows when it finishes.");
  } else if (res.result === "error") {
    showToast(res.message, { warn: true });
  }
}

// ---------------------------------------------------------------------
// Rendering
// ---------------------------------------------------------------------

/** WP WEB-FIX-20.2: the chip count and subtitle while no games answer is in. */
export const COUNT_LOADING_TEXT = "…";
export const LIBRARY_LOADING_TEXT = "Loading library…";
export const LIBRARY_ERROR_TEXT = "Could not load the library";

/** WP STATE-TRUTH-1: what stands in for the games while none are known. */
function gamesUnknownText() {
  return state.gamesError ? `${LIBRARY_ERROR_TEXT}: ${state.gamesError}` : LIBRARY_LOADING_TEXT;
}

function renderChips() {
  const counts = chipCounts(metaFiltered().games, { query: state.query, liveJobsByGameId });
  // WP WEB-FIX-20.2: an unknown count is not zero.
  if (!state.gamesKnown) for (const c of counts) c.count = COUNT_LOADING_TEXT;
  paintChips(els.chips, counts, state.filterKey);
}

function renderEmptyState() {
  if (state.query) {
    const wrap = document.createElement("div");
    wrap.className = "noresult";
    const p = document.createElement("p");
    p.appendChild(document.createTextNode("No game in your library matches "));
    const b = document.createElement("b");
    b.textContent = `"${state.query}"`;
    p.appendChild(b);
    p.appendChild(
      document.createTextNode(state.filterKey !== "all" ? " with this filter." : "."),
    );
    wrap.appendChild(p);
    const clearBtn = document.createElement("button");
    clearBtn.type = "button";
    clearBtn.className = "btn sm";
    clearBtn.textContent = "Clear search";
    clearBtn.addEventListener("click", clearSearch);
    wrap.appendChild(clearBtn);
    return wrap;
  }
  const p = document.createElement("p");
  p.className = "empty";
  p.textContent = "Nothing here with this filter.";
  return p;
}

/** The games the grid shows now, in order (metadata filter, search, chip,
 * sort). */
function gridGames() {
  // WP STATE-TRUTH-1: no answer yet means no cards either: owned-only rows
  // would all read "not downloaded" without the vault having said so.
  return !state.gamesKnown ? [] : sortGames(
    visibleGames(metaFiltered().games, {
      query: state.query,
      filterKey: state.filterKey,
      liveJobsByGameId,
    }),
    currentSort(),
    liveJobsByGameId,
  );
}

// **DOM node count is independent of column count (WP 4e.1 finding, worth
// pinning here in a comment rather than re-discovering it in Phase 4e's next
// package).** `renderGrid` below builds one `buildCard(...)` node per VISIBLE
// game regardless of `state.layout` — 2 columns, 3 columns and list all run
// the exact same loop over the exact same `list`; only `els.grid.className`
// changes, which is a CSS `grid-template-columns` concern, not a DOM-size
// one. Concretely: a library of 400 already-visible games builds 400 card
// nodes TODAY, in every layout, on every desktop-viewport width — the
// desktop-layout phase (docs/PROJECT_PLAN.md §7 Phase 4e) that eventually
// raises the on-screen COLUMN count via an `auto-fill` grid (`--tile-min`,
// css/theme.css) does not change this function's node count at all, only
// how those existing 400 nodes are arranged. No virtualization/windowing
// exists here regardless of column count — see the coder's WP 4e.1 report
// for the measured cost of a full rebuild at N=400 (~30ms synchronous).
function renderGrid() {
  const list = gridGames();
  // In painted order: applyMetaTick compares against it.
  state.visibleGameIds = new Set(list.map((g) => g.game_id));
  // `selecting` shows the pick circles (css/kit.css, Library block).
  els.grid.className = ["grid", LAYOUT_CLASS[state.layout], state.selecting ? "selecting" : ""].filter(Boolean).join(" ");
  // WP DELETE-BG-1a: a poll's full render must not drop a focused card's
  // keyboard focus to <body>.
  const at = document.activeElement;
  const focusedGameId = at?.dataset?.gameId && els.grid.contains(at) ? at.dataset.gameId : null;
  els.grid.replaceChildren();

  if (list.length === 0) {
    if (!state.gamesKnown) {
      const p = document.createElement("p");
      p.className = "empty";
      p.dataset.role = state.gamesError ? "library-error" : "library-loading";
      p.textContent = gamesUnknownText();
      els.grid.appendChild(p);
      return;
    }
    els.grid.appendChild(renderEmptyState());
    return;
  }

  for (const game of list) {
    els.grid.appendChild(
      buildCard(game, {
        liveJob: liveJobsByGameId.get(game.game_id),
        picked: state.picked.has(game.game_id),
        selecting: state.selecting,
        onOpen,
        onLongPress: enterSelect,
        onToggle,
        onAction,
        failedPackageCount: failedCountFor(game),
      }),
    );
  }
  if (focusedGameId) els.grid.querySelector(`.card[data-game-id="${focusedGameId}"]`)?.focus({ preventScroll: true });
}

function setButtonEnabled(btn, enabled, label) {
  btn.disabled = !enabled;
  btn.classList.toggle("pri", enabled);
  btn.textContent = label;
}

function syncBulk() {
  els.bulkBar.classList.toggle("up", state.selecting);
  els.selectBtn.classList.toggle("on", state.selecting);
  els.bulkCount.textContent = String(state.picked.size);
  const hiddenCount = [...state.picked].filter((id) => !state.visibleGameIds.has(id)).length;
  els.bulkHidden.textContent = hiddenCount ? ` · ${hiddenCount} out of view` : "";

  if (!state.selecting) {
    currentBulkPrimaryTargets = [];
    currentBulkSecondaryTargets = [];
    currentBulkDeleteIds = [];
    return;
  }

  const gamesByGameId = new Map(state.games.map((g) => [g.game_id, g]));
  const pickedGames = [...state.picked].map((id) => gamesByGameId.get(id)).filter(Boolean);
  // WP TOOL-APPS-2c (ADR-0022 §4): a picked group card is its parent plus
  // every package, each classified as it would be ungrouped, so the targets
  // equal those of the same rows picked one by one.
  const memberGames = expandSelection(pickedGames, rawByGameId());

  const classification = classifyBulkSelection(memberGames, state.jobs);
  const plan = buildBulkDownloadPlan(classification, memberGames.length);

  setButtonEnabled(els.bulkPrimary, plan.primaryEnabled, plan.primaryLabel);
  currentBulkPrimaryTargets = plan.primaryTargets;
  els.bulkNote.textContent = plan.note;

  if (plan.secondaryLabel) {
    els.bulkSecondary.style.display = "";
    els.bulkSecondary.textContent = plan.secondaryLabel;
    currentBulkSecondaryTargets = plan.secondaryTargets;
  } else {
    els.bulkSecondary.style.display = "none";
    currentBulkSecondaryTargets = [];
  }

  // Bulk delete eligibility lives in bulk-plan.js (js/lib/bulk-plan.js's
  // classifyBulkDeleteEligibility) — has-cache-content, not "status is not
  // none" (an `error` app with zero visible bytes has no depot mappings
  // left and would just 404; see that function's docstring).
  // WP TOOL-APPS-2c: a group card is deletable when any member has bytes
  // and no member is busy (the grouped delete answers 409 otherwise).
  const busyMembers = new Set(classification.busy.map((g) => g.game_id));
  const deletable = [
    ...classifyBulkDeleteEligibility(pickedGames.filter((g) => !isGroup(g)), state.jobs),
    ...pickedGames.filter(
      (g) => isGroup(g) && g.deleting !== true && groupHasCacheContent(g) && ![g.game_id, ...g.packages.map((p) => p.game_id)].some((id) => busyMembers.has(id)),
    ),
  ];
  if (deletable.length) {
    els.bulkDelete.style.display = "";
    els.bulkDelete.textContent =
      deletable.length < pickedGames.length
        ? `Delete ${deletable.length} of ${pickedGames.length}`
        : `Delete ${deletable.length === 1 ? "1 game" : deletable.length + " games"}`;
    currentBulkDeleteIds = deletable.map((g) => g.game_id);
  } else {
    els.bulkDelete.style.display = "none";
    currentBulkDeleteIds = [];
  }
}

function updateSubtitle() {
  // WP WEB-FEAT-1: "owned" only when the owned list really loaded — see
  // lib/owned-library.js's header for both wordings and the count choice.
  if (!state.gamesKnown) {
    els.sub.textContent = state.gamesError ? `${LIBRARY_ERROR_TEXT}.` : LIBRARY_LOADING_TEXT;
    return;
  }
  els.sub.textContent = librarySubtitle({
    games: state.games,
    liveJobsByGameId,
    owned: ownedLibrary.current(),
  });
}

const NOTICE_BUTTON_LABEL = {
  [NOTICE_ACTION.SETTINGS]: "Open Settings",
  [NOTICE_ACTION.RELOAD]: "Reload Steam library",
};

function renderOwnedNotice() {
  const owned = ownedLibrary.current();
  // A page older or newer than the server cannot refresh its list: said here
  // while the last list stays (WP LP-5). No "Reload Steam library" next to it.
  const notice = state.otherVersion ? { text: NO_GAME_ID_TEXT, actions: [], warn: true } : ownedNotice(owned);
  const { statLine, ownedText, ownedSettingsBtn, ownedReloadBtn } = els;
  // The nodes are built once per mount (buildSection) and only UPDATED
  // here — never replaced — so a focused "Reload" button keeps focus across
  // its own reload cycle. The live region is the text span alone, and its
  // text is written only when it changes, so a re-render (search keystroke,
  // chip click, loading flip) announces nothing new.
  const text = notice ? notice.text : "";
  // The span itself is NEVER hidden (an empty span renders nothing): a
  // screen reader may ignore a live region that becomes visible in the same
  // render as its new text (e.g. loaded OK -> reload fails). Only the whole status line
  // is hidden, and only when every part of it is empty (syncStatLine).
  if (ownedText.textContent !== text) ownedText.textContent = text;
  statLine.classList.toggle("warn", !!(notice && notice.warn));

  const actions = notice ? notice.actions : owned.status === OWNED_STATUS.READY ? [NOTICE_ACTION.RELOAD] : [];
  ownedSettingsBtn.hidden = !actions.includes(NOTICE_ACTION.SETTINGS);
  ownedReloadBtn.hidden = !actions.includes(NOTICE_ACTION.RELOAD);
  // aria-disabled, not `disabled`: a disabled button drops focus to <body>.
  // The click handler checks the loader state itself.
  ownedReloadBtn.setAttribute("aria-disabled", String(!!owned.loading));
  syncStatLine();
}

function noticeButton(action) {
  const btn = document.createElement("button");
  btn.type = "button";
  btn.className = "linkbtn";
  btn.dataset.action = action;
  btn.textContent = NOTICE_BUTTON_LABEL[action];
  btn.hidden = true;
  if (action === NOTICE_ACTION.RELOAD) {
    btn.setAttribute("aria-disabled", "false");
    btn.addEventListener("click", () => {
      if (ownedLibrary.current().loading) return; // a reload is already in flight
      ownedLibrary.load();
    });
  } else {
    btn.addEventListener("click", () => navigateTo("settings"));
  }
  return btn;
}

function fullRender() {
  if (!mounted()) return;
  updateSubtitle();
  renderOwnedNotice();
  // Chips before the grid: renderChips may reset a filter that vanished.
  renderChips();
  renderSortControl();
  renderMetaPanel();
  renderGrid();
  syncBulk();
  paintUpdateCheck();
}

// ---------------------------------------------------------------------
// Search / chips / layout
// ---------------------------------------------------------------------

function applySearch(rawValue) {
  state.query = normalizeQuery(rawValue);
  els.searchWrap.classList.toggle("filled", els.searchInput.value.length > 0);
  fullRender();
}
function clearSearch() {
  els.searchInput.value = "";
  applySearch("");
  els.searchInput.focus();
}

/** The sort in force: the stored choice made safe against the live flag. */
function currentSort() {
  return normalizeSort(state.sort, {
    lastPlayed: lastPlayedAvailable(state.rawGames),
    meta: metaAvailable(state.rawGames),
  });
}

/** Paint the sort control from `currentSort()` (options, selection, toggle). */
function renderSortControl() {
  const { sortSelect, sortDirBtn } = els;
  const lastPlayed = lastPlayedAvailable(state.rawGames);
  const cur = currentSort();
  const opts = availableSortOptions({ lastPlayed, meta: metaAvailable(state.rawGames) });
  const shown = sortSelect.children;
  if (shown.length !== opts.length || opts.some((o, i) => shown[i].value !== o.key)) {
    sortSelect.replaceChildren(
      ...opts.map((o) => {
        const opt = document.createElement("option");
        opt.value = o.key;
        opt.textContent = o.label;
        return opt;
      }),
    );
  }
  sortSelect.value = cur.key;
  const labels = cur.key === SORT_KEY.NAME ? SORT_NAME_DIR_LABEL : SORT_DIR_LABEL;
  const text = labels[cur.dir];
  sortDirBtn.innerHTML = cur.dir === SORT_DIR.ASC ? SORT_ASC_SVG : SORT_DESC_SVG;
  sortDirBtn.title = text;
  sortDirBtn.setAttribute("aria-label", `${SORT_LABEL} direction: ${text}`);
}

/**
 * The metadata filter in force: the stored choice, but a no-op while no game
 * carries metadata (so a stored filter never hides games of a vault whose
 * metadata is off or empty).
 */
function metaFiltered() {
  if (!metaAvailable(state.rawGames)) return { games: state.games, unknownExcluded: 0 };
  return applyMetaFilter(state.games, state.metaFilter);
}

function setMetaFilter(next) {
  state.metaFilter = normalizeMetaFilter(next);
  writeStoredMetaFilter(state.metaFilter);
  fullRender();
}

function el(tag, cls, text) {
  const n = document.createElement(tag);
  if (cls) n.className = cls;
  if (text !== undefined) n.textContent = text;
  return n;
}

/** Without metadata on any game the popover says so instead of offering
 * filters that could only hide everything. */
const NO_META_TEXT =
  "No game in this library carries store metadata yet, so there is nothing to filter by.";

/** Paint the metadata filter panel. The Filters button is always visible
 * (WP LIBRARY-2): without metadata the popover holds one note instead of
 * the controls, and the button counts 0. */
function renderMetaPanel() {
  const panel = els.metaPanel;
  if (!panel) return;
  const available = metaAvailable(state.rawGames);
  paintFiltersButton();
  if (!available) {
    const note = el("p", "lib-meta-note", state.gamesKnown ? NO_META_TEXT : gamesUnknownText());
    note.dataset.role = "no-meta";
    els.metaControls = null;
    // The controls go away: keep the focus off <body>.
    if (panel.contains(document.activeElement)) els.filtersBtn.focus();
    panel.replaceChildren(note);
    return;
  }
  if (!els.metaControls) {
    els.metaControls = buildMetaControls();
    panel.replaceChildren(...els.metaControls.nodes);
  }
  paintMetaControls(els.metaControls);
}

/** The filter controls, built once per mount and patched in place by
 * `paintMetaControls` (DESIGN-FIX-1b). Rebuilding them on every change
 * dropped the keyboard focus out of a year field, swallowed the tap that
 * ended typing a year, and would drop a half-typed year on a poll. */
function buildMetaControls() {
  const apply = (patch) => setMetaFilter({ ...state.metaFilter, ...patch });

  const cats = el("div", "lib-meta-cats");
  cats.setAttribute("role", "group");
  cats.setAttribute("aria-label", FILTER_LABELS.category);
  const catButtons = CATEGORY_OPTIONS.map((o) => {
    const b = el("button", "fchip", o.label);
    b.type = "button";
    b.dataset.cat = o.key;
    b.addEventListener("click", () => {
      const on = state.metaFilter.categories;
      apply({ categories: on.includes(o.key) ? on.filter((k) => k !== o.key) : [...on, o.key] });
    });
    cats.appendChild(b);
    return b;
  });

  const genreSel = el("select", "lib-sort-sel");
  genreSel.setAttribute("aria-label", FILTER_LABELS.genre);
  genreSel.dataset.role = "genre";
  genreSel.addEventListener("change", () => apply({ genres: genreSel.value ? [Number(genreSel.value)] : [] }));

  const ratingSel = el("select", "lib-sort-sel");
  ratingSel.setAttribute("aria-label", FILTER_LABELS.rating);
  ratingSel.dataset.role = "rating";
  ratingSel.append(option("", FILTER_LABELS.anyRating), ...RATING_STEPS.map((n) => option(String(n), `${n}%+`)));
  ratingSel.addEventListener("change", () => apply({ minRating: ratingSel.value ? Number(ratingSel.value) : null }));

  const years = [
    ["yearFrom", FILTER_LABELS.yearFrom],
    ["yearTo", FILTER_LABELS.yearTo],
  ].map(([field, label]) => {
    const inp = el("input", "lib-meta-year");
    inp.type = "number";
    inp.inputMode = "numeric";
    inp.min = "1970";
    inp.max = "2100";
    inp.placeholder = label;
    inp.setAttribute("aria-label", label);
    inp.dataset.role = field;
    inp.addEventListener("change", () => {
      // Without metadata the controls are on their way out (renderMetaPanel):
      // the blur that causes is not an edit.
      if (!els.metaControls) return;
      const typed = inp.value;
      // Only an emptied field clears the stored year. A partial year (Escape
      // in the middle of typing) or other bad input (value "") changes nothing.
      const cleared = typed === "" && !inp.validity?.badInput;
      if (cleared || normalizeMetaFilter({ [field]: typed })[field] !== null) apply({ [field]: cleared ? null : typed });
      paintYear(inp, field); // even while focused: show what was kept
    });
    // "-" typed into an empty field fires no `change` (its value stays ""),
    // so the stray character is cleared on the way out.
    inp.addEventListener("blur", () => {
      if (els.metaControls) paintYear(inp, field);
    });
    return inp;
  });

  const unk = el("label", "lib-meta-unk");
  const cb = el("input");
  cb.type = "checkbox";
  cb.dataset.role = "include-unknown";
  cb.addEventListener("change", () => apply({ includeUnknown: cb.checked }));
  unk.append(cb, document.createTextNode(" " + FILTER_LABELS.includeUnknown));

  const clear = el("button", "btn sm", FILTER_LABELS.clear);
  clear.type = "button";
  clear.dataset.role = "clear-meta";
  // Pressing the button must not move the focus: a year field losing it fires
  // `change`, and if that was the last filter, the button hides before the
  // click arrives and the focus drops to <body>.
  clear.addEventListener("mousedown", (e) => e.preventDefault());
  clear.addEventListener("click", () => {
    // The button hides once it has done its job: hand focus to the popover
    // trigger. First, so that a half-typed year is committed before the reset.
    els.filtersBtn.focus();
    setMetaFilter({ ...DEFAULT_META_FILTER });
  });

  const note = el("p", "lib-meta-note");
  note.setAttribute("role", "status");

  return { nodes: [cats, genreSel, ratingSel, ...years, unk, clear, note], catButtons, genreSel, genreKey: null, ratingSel, years, cb, clear, note };
}

function option(value, label) {
  const o = el("option", "", label);
  o.value = value;
  return o;
}

function paintYear(inp, field) {
  const v = state.metaFilter[field];
  inp.value = v === null ? "" : String(v);
}

function paintMetaControls(c) {
  const f = state.metaFilter;
  for (const b of c.catButtons) b.setAttribute("aria-pressed", String(f.categories.includes(b.dataset.cat)));
  // The chosen genre stays an option when no game carries it any more: the
  // filter is still in force, and "Any genre" must stay a change away.
  const genres = availableGenres([...state.rawGames, { meta: { genres: f.genres } }]);
  const key = JSON.stringify(genres);
  if (key !== c.genreKey) {
    c.genreKey = key;
    c.genreSel.replaceChildren(option("", FILTER_LABELS.anyGenre), ...genres.map((g) => option(String(g.id), g.label)));
  }
  c.genreSel.value = f.genres.length === 1 ? String(f.genres[0]) : "";
  c.ratingSel.value = f.minRating !== null && RATING_STEPS.includes(f.minRating) ? String(f.minRating) : "";
  // A year field with the focus may hold a half-typed value.
  for (const inp of c.years) if (document.activeElement !== inp) paintYear(inp, inp.dataset.role);
  c.cb.checked = f.includeUnknown;
  c.clear.hidden = !(metaFilterActive(f) || f.includeUnknown);
  const note = unknownNote(metaFiltered().unknownExcluded);
  c.note.textContent = note;
  c.note.hidden = !note;
}

/** Filters button: label stays "Filters", the count is always shown (0
 * included, WP LIBRARY-2). Without metadata nothing can be active. */
function paintFiltersButton() {
  const active = metaAvailable(state.rawGames) ? activeFilterCount(state.metaFilter) : 0;
  paintFiltersCount(els, active, (n) => (n > 0 ? `Filters, ${n} active` : "Filters"));
}

function setSort(next) {
  state.sort = normalizeSort(next, {
    lastPlayed: lastPlayedAvailable(state.rawGames),
    meta: metaAvailable(state.rawGames),
  });
  writeStoredSort(state.sort);
  fullRender();
}

function setLayout(value, announce) {
  if (!Object.prototype.hasOwnProperty.call(LAYOUT_CLASS, value)) return;
  state.layout = value;
  writeStoredLayout(value);
  for (const btn of els.layoutSegs.querySelectorAll("button[data-layout]")) {
    btn.setAttribute("aria-pressed", String(btn.dataset.layout === value));
  }
  fullRender();
  if (announce) showToast(`${LAYOUT_LABEL[value]} layout`);
}

// ---------------------------------------------------------------------
// Bulk-delete confirm dialog (multiPlan)
// ---------------------------------------------------------------------

function renderDeletePlan(plan, ids, gamesByGameId) {
  const subject = ids.length > 1 ? `${ids.length} games` : gamesByGameId.get(ids[0])?.name || UNKNOWN_APP_NAME;
  deleteConfirm.setIntro(buildIntroNodes(subject, plan, { many: ids.length > 1 }));
  deleteConfirm.setNote(buildPlanNodes(plan, gamesByGameId, namesFor));
}

async function openDeleteConfirm(ids) {
  const myGen = ++deletePlanGeneration;
  pendingDeleteIds = ids;
  pendingGroupPlans = new Map();
  // WP TOOL-APPS-2c: names from the raw rows (packages too).
  const gamesByGameId = rawByGameId();
  const groupIds = ids.filter((id) => isGroup(state.games.find((g) => g.game_id === id)));
  // Focus, modal stack and the inert background live in the shared
  // component (components/delete-confirm.js).
  deleteConfirm.open(
    ids.length > 1 ? `Delete ${ids.length} games from cache?` : "Delete from cache?",
    ids.length > 1 ? KEEP_OPEN_TEXT : "",
  );

  if (groupIds.length) {
    await openMixedDeleteConfirm(ids, groupIds, gamesByGameId, myGen);
    return;
  }

  try {
    const [details, mapping] = await Promise.all([
      Promise.all(ids.map((id) => api.game(id))),
      api.mapping(),
    ]);
    if (myGen !== deletePlanGeneration) return;
    const activeJobGameIds = new Set(
      state.jobs.filter((j) => ACTIVE_JOB_STATUSES.has(j.status)).map((j) => j.game_id),
    );
    const plan = buildMultiPlan(ids, { details, mapping, gamesByGameId, activeJobGameIds });
    renderDeletePlan(plan, ids, gamesByGameId);
    deleteConfirm.setConfirmEnabled(true);
  } catch (err) {
    if (myGen !== deletePlanGeneration) return;
    deleteConfirm.showError(errorText(err));
  }
}

/**
 * WP TOOL-APPS-2c (ADR-0022 §4): the confirmation when the selection holds
 * group cards. Each group is previewed by the server
 * (`GET /v1/cache/{appid}/delete-plan?with_packages=true`) and listed with
 * every content package it removes; the plain games keep the multiPlan
 * preview above them. Delete stays disabled while a group member has a job
 * in flight.
 */
async function openMixedDeleteConfirm(ids, groupIds, gamesByGameId, myGen) {
  const plainIds = ids.filter((id) => !groupIds.includes(id));
  const nameFor = (id, serverName) => gamesByGameId.get(id)?.name || serverName || UNKNOWN_APP_NAME;
  try {
    const activeJobGameIds = new Set(
      state.jobs.filter((j) => ACTIVE_JOB_STATUSES.has(j.status)).map((j) => j.game_id),
    );
    const [plans, plain] = await Promise.all([
      Promise.all(groupIds.map((id) => api.deletePlan(id))),
      plainIds.length
        ? Promise.all([Promise.all(plainIds.map((id) => api.game(id))), api.mapping()]).then(([details, mapping]) =>
            buildMultiPlan(plainIds, { details, mapping, gamesByGameId, activeJobGameIds }),
          )
        : Promise.resolve(null),
    ]);
    if (myGen !== deletePlanGeneration) return;
    let freed = 0;
    let blocked = false;
    let noteNodes = [];
    if (plain) {
      // The plain picks' multiPlan preview, as without groups, under a
      // heading naming them (review nit).
      freed += plain.freedBytes;
      const heading = document.createElement("p");
      heading.className = "cflabel";
      heading.dataset.role = "plain-heading";
      heading.textContent = namesFor(plainIds, gamesByGameId);
      noteNodes = [heading, ...buildPlanNodes(plain, gamesByGameId, namesFor)];
    }
    const blocks = plans.map((plan) => buildGroupDeletePlan(plan, nameFor, { showSubject: ids.length > 1 }));
    for (const [i, block] of blocks.entries()) {
      noteNodes.push(block.node);
      freed += block.freedBytes;
      blocked = blocked || block.blocked;
      pendingGroupPlans.set(groupIds[i], plans[i]);
    }
    deleteConfirm.setNote(noteNodes);
    deleteConfirm.setIntro(
      ids.length === 1
        ? groupDeleteIntro(blocks[0].subject, freed)
        : `Deleting ${ids.length} games and their content packages frees about ${formatBytesGB(freed) || "0 GB"}.`,
    );
    deleteConfirm.setConfirmEnabled(!(blocked || plans.some(isPlanBlocked)));
  } catch (err) {
    if (myGen !== deletePlanGeneration) return;
    deleteConfirm.showError(errorText(err));
  }
}

/** Runs on every close of the shared dialog (Keep, Escape, after a delete):
 * drops the pending plans and invalidates an in-flight plan fetch. */
function onDeleteConfirmClosed() {
  deletePlanGeneration++;
  pendingGroupPlans = new Map();
  pendingDeleteIds = null;
}

function closeDeleteConfirm() {
  deleteConfirm.close();
}

/**
 * WP DELETE-BG-1a: Delete closes the dialog and ends the selection at once;
 * the deletes run in the background (lib/cache-delete.js: one after the
 * other, "Deleting…" on every card, results under Notifications). A group
 * card is deleted with exactly the members its plan listed (WP TOOL-APPS-2c).
 */
function confirmDelete() {
  const ids = pendingDeleteIds;
  if (!ids) return;
  const gamesByGameId = rawByGameId();
  const items = ids.map((gameId) => ({
    game_id: gameId,
    appid: gamesByGameId.get(gameId)?.appid,
    name: gamesByGameId.get(gameId)?.name || UNKNOWN_APP_NAME,
    members: pendingGroupPlans.has(gameId) ? planMemberIds(pendingGroupPlans.get(gameId)) : null,
  }));
  closeDeleteConfirm();
  exitSelect();
  // The button that opened the dialog went away with the bulk bar.
  if (mounted()) els.selectBtn.focus();
  cacheDeletes.start(items);
  showToast(deletingText(items, cacheDeletes.isQueued(items[0].game_id)));
}

/** WP DELETE-BG-1a: a delete started or ended somewhere. Only the cards
 * concerned are rebuilt; every other one, and its animation, stays. */
cacheDeletes.subscribe("change", ({ gameIds }) => {
  remerge();
  paintCheckUpdateButton(checkAndUpdateAction.isInFlight());
  if (!mounted()) return;
  const keys = currentCardKeys();
  for (const gameId of new Set(gameIds.map((id) => state.parentOf.get(id) ?? id))) {
    const game = state.games.find((g) => g.game_id === gameId);
    if (game && keys.has(gameId) && keys.get(gameId) !== computeCardKey(game)) rebuildCard(gameId);
  }
  syncBulk();
});

// ---------------------------------------------------------------------
// Static DOM construction (rebuilt fresh on every mount — see mounted());
// the head, toolbar row and status line come from
// components/library-toolbar.js, this file wires them.
// ---------------------------------------------------------------------

function buildSection() {
  document.body.classList.toggle("selecting", state.selecting);

  // `kit`: this page composes from css/kit.css (ADR-0028, WP LIBRARY-2).
  const section = document.createElement("section");
  section.className = "view view-library kit";

  // "Check & update all cached games" (Phase 4c, WP 4c-web): its visible
  // wording IS the honesty guarantee ("Check & update", never "Check"), so
  // it stays a labelled menu entry, never a glyph. "Check updates" (WP
  // UPD-2, oracle only, never a download) is the primary half of the split
  // button (WP LIBRARY-1); the entry that DOWNLOADS sits behind the caret.
  const ownedSettingsBtn = noticeButton(NOTICE_ACTION.SETTINGS);
  const ownedReloadBtn = noticeButton(NOTICE_ACTION.RELOAD);
  const startsBusy = checkAndUpdateAction.isInFlight();
  const t = buildLibraryToolbar({
    query: state.query,
    layout: state.layout,
    layoutLabels: LAYOUT_LABEL,
    checkUpdatesLabel: CHECK_UPDATES_LABEL,
    checkAndUpdateLabel: startsBusy ? CHECK_UPDATE_BUSY_LABEL : CHECK_UPDATE_LABEL,
    settingsBtn: ownedSettingsBtn,
    reloadBtn: ownedReloadBtn,
  });
  gateCheckUpdateButton(t.checkAndUpdateBtn, startsBusy);
  // Until GET /v1/updates/status answers, the primary half shows as a
  // loading, aria-disabled button (paintUpdateCheck), never caret-only.
  t.checkUpdatesBtn.setAttribute("aria-disabled", "true");
  t.split.classList.add("loading");
  const splitDisclosure = createDisclosure({ trigger: t.more, panel: t.menu, menu: true });

  // The metadata filters live in a popover behind the always-visible
  // Filters button (WP LIBRARY-1, LIBRARY-2).
  const { filtersBtn, metaPanel } = t;
  filtersBtn.setAttribute("aria-haspopup", "true");
  metaPanel.setAttribute("aria-label", "Metadata filters");
  const filtersDisclosure = createDisclosure({ trigger: filtersBtn, panel: metaPanel });

  t.sortSelect.setAttribute("aria-label", SORT_LABEL);

  const grid = document.createElement("div");
  grid.className = "grid";

  // ---- bulk bar ----
  const bulkBar = document.createElement("div");
  bulkBar.className = "bulk";
  const bulkHead = document.createElement("div");
  bulkHead.className = "bulkhead";
  const count = document.createElement("span");
  count.className = "count";
  const bulkCount = document.createElement("b");
  bulkCount.textContent = "0";
  const bulkHidden = document.createElement("span");
  bulkHidden.className = "hid";
  count.append(bulkCount, " selected", bulkHidden);
  const bulkCancel = document.createElement("button");
  bulkCancel.type = "button";
  bulkCancel.className = "btn ghost sm";
  bulkCancel.textContent = "Cancel";
  bulkHead.append(count, bulkCancel);
  const bulkNote = document.createElement("p");
  bulkNote.className = "bulknote";
  const bulkBtns = document.createElement("div");
  bulkBtns.className = "bulkbtns";
  const bulkDelete = document.createElement("button");
  bulkDelete.type = "button";
  bulkDelete.className = "btn danger sm";
  bulkDelete.style.display = "none";
  const bulkSecondary = document.createElement("button");
  bulkSecondary.type = "button";
  bulkSecondary.className = "btn ghost sm";
  bulkSecondary.style.display = "none";
  const bulkPrimary = document.createElement("button");
  bulkPrimary.type = "button";
  bulkPrimary.className = "btn pri sm";
  bulkPrimary.textContent = "Download";
  bulkBtns.append(bulkDelete, bulkSecondary, bulkPrimary);
  bulkBar.append(bulkHead, bulkNote, bulkBtns);
  bulkHeight.watch(bulkBar);

  // The delete-confirm dialog is NOT built here — see the module-level
  // block near the top of this file (WP 4a.8: it must be a `document.body`
  // sibling of `#app`, not a child of this per-mount `<section>`, or
  // marking `#app` inert would also make the dialog itself inert).
  // Section child order: head, toolbar row, status line, grid, bulk bar.
  // DOM order is the visual and Tab order.
  section.append(t.head, t.bar, t.stat, grid, bulkBar);

  els = {
    metaPanel,
    filtersWrap: t.filtersWrap,
    filtersBtn,
    filtersCount: t.filtersCount,
    filtersDisclosure,
    checkSplit: t.split,
    splitDisclosure,
    sub: t.sub,
    statLine: t.stat,
    ownedText: t.ownedText,
    ownedSettingsBtn,
    ownedReloadBtn,
    layoutSegs: t.layoutSegs,
    sortSelect: t.sortSelect,
    sortDirBtn: t.sortDirBtn,
    selectBtn: t.selectBtn,
    checkUpdateBtn: t.checkAndUpdateBtn,
    checkUpdatesBtn: t.checkUpdatesBtn,
    updLine: t.updLine,
    searchWrap: t.searchWrap,
    searchInput: t.searchInput,
    qClear: t.qClear,
    chips: t.chips,
    grid,
    bulkBar,
    bulkCount,
    bulkHidden,
    bulkCancel,
    bulkNote,
    bulkDelete,
    bulkSecondary,
    bulkPrimary,
  };
  const { searchInput, qClear, chips, layoutSegs, sortSelect, sortDirBtn, selectBtn } = els;
  const checkUpdateBtn = els.checkUpdateBtn;
  const checkUpdatesBtn = els.checkUpdatesBtn;

  // ---- static listeners (wired once per mount — see mounted()) ----
  searchInput.addEventListener("input", (e) => applySearch(e.target.value));
  searchInput.addEventListener("keydown", (e) => {
    if (e.key === "Escape") {
      e.stopPropagation();
      clearSearch();
    }
  });
  qClear.addEventListener("click", clearSearch);

  chips.addEventListener("click", (e) => {
    const btn = e.target.closest(".fchip");
    if (!btn) return;
    state.filterKey = btn.dataset.f;
    fullRender();
  });

  layoutSegs.addEventListener("click", (e) => {
    const btn = e.target.closest("button[data-layout]");
    if (!btn) return;
    setLayout(btn.dataset.layout, true);
  });

  sortSelect.addEventListener("change", () => {
    const key = sortSelect.value;
    const cur = currentSort();
    // Rating/year start best/newest first; moving between the two groups
    // resets the direction, the other keys keep it.
    const dir = defaultDirFor(key) !== defaultDirFor(cur.key) ? defaultDirFor(key) : cur.dir;
    setSort({ key, dir });
  });
  sortDirBtn.addEventListener("click", () => {
    const cur = currentSort();
    setSort({ key: cur.key, dir: cur.dir === SORT_DIR.ASC ? SORT_DIR.DESC : SORT_DIR.ASC });
  });

  selectBtn.addEventListener("click", () => {
    if (state.selecting) exitSelect();
    else enterSelect(null);
  });

  checkUpdateBtn.addEventListener("click", onCheckAndUpdate);
  checkUpdatesBtn.addEventListener("click", onCheckUpdates);

  bulkCancel.addEventListener("click", exitSelect);

  bulkPrimary.addEventListener("click", async () => {
    if (!currentBulkPrimaryTargets.length) return;
    const targets = currentBulkPrimaryTargets;
    const skipped = state.picked.size - targets.length;
    try {
      await api.prefill(targets);
      // "skipped", not "already cached" (WP WEB-FEAT-1): the skipped picks
      // can be busy or owned-only games too — the bulk note above already
      // said which.
      showToast(
        `${targets.length} job${targets.length > 1 ? "s" : ""} queued` +
          (skipped ? ` · ${skipped} skipped` : ""),
      );
      exitSelect();
      store.refreshNow();
    } catch (err) {
      showToast(errorText(err), { warn: true });
    }
  });

  bulkSecondary.addEventListener("click", async () => {
    if (!currentBulkSecondaryTargets.length) return;
    const targets = currentBulkSecondaryTargets;
    try {
      await api.prefill(targets);
      showToast(`${targets.length} re-download${targets.length > 1 ? "s" : ""} queued`);
      exitSelect();
      store.refreshNow();
    } catch (err) {
      showToast(errorText(err), { warn: true });
    }
  });

  bulkDelete.addEventListener("click", () => {
    if (currentBulkDeleteIds.length) openDeleteConfirm(currentBulkDeleteIds);
  });

  return section;
}

// ---------------------------------------------------------------------
// Games-tick patch/rebuild (WP 4a.3 review fix, blocker B1)
//
// The round-7 mockup rule ("rebuild DOM only when a card's STATE changes...
// patch the volatile values in place... touch no animated node") is
// binding for the GAMES poll too, not just the jobs one — the 15 s games
// poll drifts `size_bytes` upward for a running download independently of
// the jobs poll, and a naive "any updated row -> rebuild" would recreate
// the animated status-icon `<svg>` subtree (restarting its CSS animation)
// on every such tick. `js/lib/render-plan.js`'s `planGamesUpdate` is the
// pure decision (structural key changed -> rebuild; unchanged -> patch);
// everything below is the DOM-side execution of that decision.
// ---------------------------------------------------------------------

/** game_id -> the `data-dk` currently painted on that game_id's card, for
 * every card ON SCREEN right now. Read fresh from the live grid each time
 * (cheap — a handful of cards) rather than kept as separate bookkeeping
 * state that could drift from what is actually painted. */
function currentCardKeys() {
  const map = new Map();
  if (!els) return map;
  for (const card of els.grid.querySelectorAll(".card[data-game-id]")) {
    // WP TOOL-APPS-2c: the group part (`data-gk`) is structural too, and
    // WP CACHE-COMPLETE-1c the completeness overlay (`data-ck`).
    map.set(card.dataset.gameId, `${card.dataset.dk}|${card.dataset.gk || ""}|${card.dataset.ck || ""}`);
  }
  return map;
}

function computeCardKey(game) {
  const liveJob = liveJobsByGameId.get(game.game_id);
  return `${cardStructuralKey(game, liveJob)}|${groupCardKey(game, liveJobsByGameId)}|${cardCompletenessKey(game, liveJob)}`;
}

/**
 * WP TOOL-APPS-2c: the raw `GET /v1/games` diff in terms of the CARDS on
 * screen. A package's row change becomes a change of its group card; a row
 * whose `parent_game_id` changed moves between cards, so the answer is a full
 * render (`null`). Added/removed rows pass through (planGamesUpdate renders
 * fully for them anyway).
 */
function displayDiff(diff) {
  if (!diff || diff.isFirst) return diff;
  const byGameId = new Map(state.games.map((g) => [g.game_id, g]));
  const updated = new Map();
  for (const { prev, curr } of diff.updated || []) {
    if ((prev?.parent_game_id ?? null) !== (curr?.parent_game_id ?? null)) return null;
    const id = state.parentOf.get(curr.game_id) ?? curr.game_id;
    const row = byGameId.get(id);
    if (row) updated.set(id, { prev: row, curr: row });
  }
  return { isFirst: false, added: diff.added, removed: diff.removed, updated: [...updated.values()] };
}

/** Would `game` still be part of the currently visible (search + chip
 * filtered) list? Used to bail a per-card rebuild out to a full render
 * when a structural transition would also change GRID MEMBERSHIP (e.g.
 * the active chip is "Failed" and this game just stopped being an error) —
 * reuses the same tested predicate the initial render is built from
 * (library-filters.js), so there is only one definition of "visible" in
 * this file. */
function stillMatchesCurrentView(game) {
  return (
    visibleGames([game], {
      query: state.query,
      filterKey: state.filterKey,
      liveJobsByGameId,
    }).length === 1
  );
}

/** Rebuild exactly one card (a genuine structural transition) — every
 * OTHER card on screen, including one that is actively animating, is left
 * completely untouched. */
function rebuildCard(gameId) {
  const game = state.games.find((g) => g.game_id === gameId);
  const cardEl = els.grid.querySelector(`.card[data-game-id="${gameId}"]`);
  if (!game || !cardEl) return;
  const newCard = buildCard(game, {
    liveJob: liveJobsByGameId.get(gameId),
    picked: state.picked.has(gameId),
    selecting: state.selecting,
    onOpen,
    onLongPress: enterSelect,
    onToggle,
    onAction,
    failedPackageCount: failedCountFor(game),
  });
  // WP DELETE-BG-1a: a rebuild must not drop the keyboard focus to <body>.
  const hadFocus = document.activeElement === cardEl;
  cardEl.replaceWith(newCard);
  if (hadFocus) newCard.focus();
}

/** Patch exactly one card's volatile text (no node created/removed/
 * replaced — the status-icon subtree, and any animation running on it, is
 * never touched). Only ever called for a game_id `render-plan.js` has
 * already established has an UNCHANGED structural key. */
function patchCard(gameId) {
  const game = state.games.find((g) => g.game_id === gameId);
  const cardEl = els.grid.querySelector(`.card[data-game-id="${gameId}"]`);
  if (!game || !cardEl) return;
  patchCardVolatile(cardEl, game, cardEl.dataset.dk);
}

/**
 * WP META-PANEL-STALE-1: metadata that arrives with a poll. No card shows
 * metadata, so the filter panel and the sort options are patched and the
 * grid stays, unless an active metadata filter or a rating/year sort now
 * yields other cards or another order.
 * @returns {boolean} true when it rendered everything itself
 */
function applyMetaTick(diff) {
  if (!metaChanged(diff)) return false;
  const filtering = metaFilterActive(state.metaFilter);
  if (filtering || state.sort.key === SORT_KEY.RATING || state.sort.key === SORT_KEY.YEAR) {
    const next = gridGames();
    const painted = [...state.visibleGameIds];
    if (next.length !== painted.length || next.some((g, i) => g.game_id !== painted[i])) {
      fullRender();
      return true;
    }
  }
  // The chips also count games the current chip or search hides.
  if (filtering) renderChips();
  renderSortControl();
  renderMetaPanel();
  return false;
}

/** One `GET /v1/games` tick: patch/rebuild exactly the cards that need it,
 * or fall back to a full render when the plan says so or when a
 * structural transition would also change which cards the current
 * filter/search shows. */
function applyGamesTick(diff) {
  // WP UPD-2: `update_available` is not part of the structural key, but a
  // flip changes the badge, the "Updates" chip count and that chip's grid
  // membership — rare (after a check), so a full render is the simple
  // correct answer.
  if (updateFlagsChanged(diff)) {
    fullRender();
    return;
  }
  const cardDiff = displayDiff(diff);
  if (cardDiff === null) {
    fullRender();
    return;
  }
  const plan = planGamesUpdate(cardDiff, currentCardKeys(), computeCardKey);
  if (plan.full) {
    fullRender();
    return;
  }
  if (applyMetaTick(diff)) return;
  for (const gameId of plan.rebuild) {
    const game = state.games.find((g) => g.game_id === gameId);
    if (!game || !stillMatchesCurrentView(game)) {
      // A structural change that also moves this card in or out of the
      // active filter/chip view — grid MEMBERSHIP, not just this card's
      // own content. Bail to a full render for the whole tick, same as
      // the mockup's own structural-mismatch fallback
      // (`patchGridProgress`'s `if (card.dataset.dk !== dispKind(...))
      // renderGrid()`).
      fullRender();
      return;
    }
    rebuildCard(gameId);
  }
  for (const gameId of plan.patch) patchCard(gameId);

  if (plan.rebuild.length) {
    // Only a REBUILT card can have changed `dispKind` (a patch-only update
    // is, by definition, the same structural key), so the chip counts and
    // "N on the cache" subtitle only need refreshing when something was
    // rebuilt — cheap either way (chips carry no animation to protect) but
    // no reason to touch them on a pure size-drift tick.
    renderChips();
    updateSubtitle();
    syncBulk();
  }
}

// ---------------------------------------------------------------------
// Store subscriptions — set up ONCE at module load, never per mount (see
// store-singleton.js's header for why: views are re-created on every
// navigation with no unmount hook, so subscribing per-render would stack
// duplicate listeners). Every callback is a safe no-op while a different
// view is mounted.
// ---------------------------------------------------------------------

store.subscribe("games", ({ items, diff, error }) => {
  if (!Array.isArray(items)) {
    // {error} payload: games already on screen stay. WP STATE-TRUTH-1: with
    // none ever received, say so instead of "loading" for good.
    const text = errorText(error);
    if (state.gamesKnown && text === NO_GAME_ID_TEXT && !state.otherVersion) {
      state.otherVersion = true;
      if (mounted()) renderOwnedNotice();
    }
    if (state.gamesKnown || state.gamesError === text) return;
    state.gamesError = text;
    fullRender();
    return;
  }
  state.vaultGames = items;
  const firstAnswer = !state.gamesKnown;
  state.gamesKnown = true;
  state.gamesError = null;
  const wasOtherVersion = state.otherVersion;
  state.otherVersion = false;
  // Re-merge with the owned list the loader already holds — a games tick
  // never re-fetches it (WP WEB-FEAT-1, no relay polling).
  remerge();
  if (!mounted()) return;
  if (wasOtherVersion) renderOwnedNotice();
  // The first answer replaces the loading state everywhere (chips,
  // subtitle, grid), whatever the diff says.
  if (firstAnswer) fullRender();
  else applyGamesTick(diff);
});

store.subscribe("jobs", ({ items, diff }) => {
  if (!Array.isArray(items)) return;
  const prevLive = liveJobsByGameId;
  const newLive = indexLiveJobsByGameId(items);
  state.jobs = items;

  let structuralChange = !diff || diff.isFirst;
  if (!structuralChange) {
    const gameIds = new Set([...prevLive.keys(), ...newLive.keys()]);
    for (const gameId of gameIds) {
      if (isJobStateTransition(prevLive.get(gameId), newLive.get(gameId))) {
        structuralChange = true;
        break;
      }
    }
  }
  liveJobsByGameId = newLive;
  // The bulk bar's busy/queued classification also depends on non-live
  // (queued) jobs, so it is always kept in sync even when nothing
  // structural happened to a card (cheap: only touches the bar, no cards).
  if (mounted()) syncBulk();
  if (structuralChange) fullRender();
});

onViewChange((view) => {
  if (view === "library") return;
  if (state.selecting) {
    state.selecting = false;
    state.picked.clear();
    document.body.classList.remove("selecting");
  }
  // Navigation dismisses transient surfaces (mockup rule) — the delete
  // dialog is now a `document.body`-level sibling of `#app` (module-level
  // construction block, WP 4a.8 fix) so it survives this view's own DOM
  // being torn down, and closing it here is purely the UX rule, not a
  // leak-prevention measure the way it would have been before that fix
  // (when the dialog was destroyed WITH the section, silently leaving
  // `lib/modal-stack.js`'s stack referencing a detached element and `#app`
  // stuck `inert` forever). Safe to call unconditionally — a no-op when the
  // dialog was not open (see closeDeleteConfirm()).
  closeDeleteConfirm();
  // WP UPD-2: stop polling the update-check status off-view.
  updateCheck.detach();
  // Open popovers hold document listeners while open: unbind them.
  els?.filtersDisclosure.dispose();
  els?.splitDisclosure.dispose();
  // Release the detached DOM tree — app.js's replaceChildren() already
  // detached it, but this module held its own reference in `sectionEl`
  // (mounted()'s isConnected check would already report false, this just
  // stops the tree from being reachable, and therefore keepable by the
  // GC, through this module for no reason once we've navigated away).
  sectionEl = null;
  // Same release for the bulk bar the height watcher observed (WP
  // WEB-FIX-6): stop observing the detached bar until the next mount.
  bulkHeight.unwatch();
});

/** The update check's current phase (lib/update-check.js UPDATE_PHASE), for
 * the bell's "update check due" entry: it may point at the "Check updates"
 * button only while that button exists (WP WEB-FEAT-SUGGEST-2 review). */
export function currentUpdateCheckPhase() {
  return updateCheck.snapshot().phase;
}

export function renderLibrary() {
  const section = buildSection();
  sectionEl = section;
  fullRender();
  // WP WEB-FIX-20.2: games, jobs and the rail's cache summary as fresh as a
  // page reload, not the last snapshot of the store's 15 s loops.
  if (getStoredApiKey() || isDemoMode()) store.refresh("games", "jobs", "cache");
  // WP WEB-FEAT-1: the one "view open" fetch of the stored SteamID64 and its
  // owned list. The other caller of load() is the Reload button.
  ownedLibrary.load();
  // WP UPD-2: status read on view open ("last checked",
  // resume polling of a running check). No timer while the view is closed.
  updateCheck.attach();
  return section;
}
