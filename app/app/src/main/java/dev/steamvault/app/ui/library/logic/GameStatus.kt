package dev.steamvault.app.ui.library.logic

import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.ui.status.StatusKind

/**
 * Game display-status logic (WP 4b.4) — Kotlin port of
 * `web/js/lib/game-status.js`'s `dispKind`/`statusAct`/`hasContent` trio
 * (docs/design/vault-app-mockup.html, docs/design/vault-app-mockup-NOTES.md
 * round 5/6) onto the REAL `GET /v1/games` / `GET /v1/jobs` shapes
 * (`net/model/Games.kt`, `net/model/Jobs.kt`), same as the web port. Pure
 * functions only — no Compose, no network — every branch is unit-testable
 * on the plain JVM (`GameStatusTest`).
 *
 * Reuses [StatusKind] (WP 4b.1's status-icon enum) rather than introducing
 * a parallel kind type the way the web `KIND` object does — this module
 * only ever returns [StatusKind.CACHED]/[StatusKind.NONE]/
 * [StatusKind.RUNNING]/[StatusKind.UPDATING]/[StatusKind.VERIFY]/
 * [StatusKind.PAUSED]/[StatusKind.ERROR]/[StatusKind.NOTINUSE], the same
 * narrower set web/js/lib/game-status.js documents (no `stale` — see below).
 *
 * **Updating / Verifying (WP WEB-FEAT-6, user decision 2026-10-09).** The
 * API has no `verify` job status and no live phase field, so both kinds are
 * derived from the games row of an app whose prefill job is `running`
 * ([liveRunKind], port of web `liveRunKind`, whose module header has the
 * full reasoning): `last_prefill_at == null` -> RUNNING ("Downloading", a
 * first fill or a refill after this app's own cache was deleted);
 * `last_prefill_at` set and `needs_force` false -> UPDATING (a non-forced
 * run over a completed copy); `last_prefill_at` set and `needs_force` true
 * -> VERIFY (a `--force` run over a completed copy: SteamPrefill
 * re-requests every chunk, cached ones come back as local HITs). Never
 * `size_bytes`: it grows during a first fill, while the two fields used
 * hold still for the whole run (written only at a successful finish).
 * Cosmetic edge: the worker commits `last_prefill_at` just before it marks
 * a successful job done, so for up to ~2 s (one poll) the end of a first
 * fill may read Updating/Verifying.
 *
 * **Divergence 1 — no "stale" status, same as the web port.** `GameSummary`
 * (`net/model/Games.kt`) has no oracle/stale field folded in yet
 * (api/README.md: "a Phase-4 decision to make once the UI knows how it
 * wants to render it") — this WP ships without the "Update ready"
 * state/chip/glyph, matching the web's WP 4a.3 decision
 * (docs/WORKPACKAGES.md's recorded divergence). [StatusKind.STALE] exists
 * on the enum (WP 4b.1's fuller status-icon gallery) but [dispKind] never
 * returns it.
 *
 * **Divergence 2 — no live progress percentage.** `JobSummary` carries no
 * byte-level progress field (mirrors `web/js/lib/game-status.js`'s
 * documented divergence for the real `JobSummary` shape) — the capsule pill
 * shows the status icon alone while a job is running/paused, and the cached
 * size once `size_bytes` is real. `JobSummary`'s fields (`updated`/
 * `up_to_date`/`summary_parse_ok`) are only ever written once, at job
 * finish (`api/vault_api/jobs.py::finish_job`) — never mutated while a job
 * is `running`/`paused` — so, unlike the web port's `log_excerpt` concern
 * (that field isn't even in the polled list shape here — see
 * `net/model/Jobs.kt`'s `JobSummary` kdoc), two polls of a genuinely
 * unchanged running job already produce field-for-field IDENTICAL
 * [JobSummary] values. [isJobStateTransition] still exists (ported 1:1) as
 * the documented guard for the general case and to keep the two frontends'
 * decision logic symmetric — see `ui/library/logic/GameCardModel.kt`'s kdoc
 * for how this feeds Compose's own skip-on-equal-parameters mechanism.
 *
 * **Cache-content invariant, ported (mockup round 5, finding 6): "cached"
 * requires visible bytes.** A `GET /v1/games` row can legitimately report
 * `status: "done"` with `size_bytes: null` (api/README.md "Last cached
 * remnants") — [hasVisibleCacheContent] is what downgrades that to the
 * honest "Not cached" card instead of a green badge over nothing.
 *
 * Naming note (read before touching `MultiPlan.kt`): [hasVisibleCacheContent]
 * (BYTES-based, "does the grid show this as cached right now") is a
 * DIFFERENT predicate from [hasProtectedCacheContent] (STATUS-based, mirrors
 * `deletion._has_cache_content` / web's `hasProtectedCacheContent` — "does
 * this app's mapping protect a shared depot from deletion"). The two can
 * disagree (the remnant case above) — that is not a bug, it is why they are
 * two functions.
 */

/**
 * Steam tool apps (WP API-FIX-4) -- port of `web/js/lib/game-status.js`'s
 * tool-app helpers. `GET /v1/games` flags an app vault-api never prefills
 * (`api/vault_api/tool_apps.py`: 228980, "Steamworks Common
 * Redistributables", and since WP NOT-OWNED-1 250820, "SteamVR"; installed on every Windows PC, its depots cached
 * together with the games that use them) with `tool_app` +
 * `tool_app_name`. The server owns the list; the app only reads the flag.
 * Such a row maps to [StatusKind.NOTINUSE] (web's neutral dash kind; web
 * calls the display kind `KIND.TOOL` and draws it with "notinuse"), never
 * [StatusKind.ERROR] -- old failed jobs left `status: "error"` on its apps
 * row -- and never a download/retry action. A live job still wins.
 *
 * The two words are Kotlin literals, not `strings.xml` resources, for the
 * same reason `BulkPlan.kt` keeps its labels as literals: they are a
 * word-for-word port of web's `TOOL_APP_STATE_WORD` / `TOOL_APP_NOTE`, and
 * `ToolAppTest` reads the web source and pins them equal.
 */
const val TOOL_APP_STATE_WORD = "Steam tool package"

/** See [TOOL_APP_STATE_WORD]; web `TOOL_APP_NOTE`. */
const val TOOL_APP_NOTE = "Steam tool package — cached together with the games that use it."

/**
 * The status word for a display kind when it is NOT the kind's own label:
 * [TOOL_APP_STATE_WORD] for [StatusKind.NOTINUSE] (a tool app with no live
 * job), `null` for every other kind -- the caller then shows
 * `stringResource(kind.labelRes)`. Keyed on the computed kind, never on the
 * tool flag, so a live job on a tool app reads "Downloading"/"Paused" (web
 * `statusWordFor`).
 */
fun toolAppStateWordFor(kind: StatusKind, notOwned: Boolean = false): String? =
    if (kind != StatusKind.NOTINUSE) null else if (notOwned) NOT_OWNED_STATE_WORD else TOOL_APP_STATE_WORD

/**
 * WP NOT-OWNED-1 (web `NOT_OWNED_STATE_WORD`): the status word of an app whose
 * last prefill ended `not_owned` (SteamPrefill did not consider it). Drawn
 * with the neutral NOTINUSE kind like a tool app, never as an error; the word
 * is picked by [toolAppStateWordFor] when its `notOwned` flag is set.
 */
const val NOT_OWNED_STATE_WORD = "Not available to prefill (not owned)"

/** True for a games row whose last prefill ended `not_owned`. A tool app
 * is never reported as not owned (it has its own word). */
fun isNotOwned(game: GameSummary): Boolean =
    !isToolApp(game) && (game.status == "not_owned" || game.not_owned)

/** WP NOT-OWNED-2 (web `NOT_OWNED_LIBRARY_NOTE`): the small neutral note on a
 * row that stays Cached although its last prefill ended `not_owned`. */
const val NOT_OWNED_LIBRARY_NOTE = "Not part of your library"

/** WP NOT-OWNED-2 (web `showsNotOwnedNote`): known not owned, bytes on disk. */
fun showsNotOwnedNote(game: GameSummary): Boolean = isNotOwned(game) && hasVisibleCacheContent(game)

/** True for a games row the server flags as a Steam tool app. */
fun isToolApp(game: GameSummary): Boolean = game.tool_app

/** Display name: the vault's own name, else the tool app's name from the
 * server, else "Unknown app" (web `gameDisplayName`). */
fun gameDisplayName(game: GameSummary): String {
    game.name?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    if (isToolApp(game)) {
        game.tool_app_name?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return UNKNOWN_APP_NAME
}

/** Job statuses that occupy this app's card with a live indicator. Queued
 * jobs are deliberately excluded (mockup parity: a queued job shows in the
 * Downloads FIFO queue, WP 4b.5, not on the Library card). GC jobs are
 * excluded too: the download pill and its pause/resume are prefill-only
 * concepts (a running GC job answers `409` to pause; a queued one can be
 * parked by "Pause all" since WP ANDROID-PAUSE-GC-1 and is resumed from the
 * Downloads screen), so a GC job for this appid must never drive its
 * library card into a "running" or "paused" download state. */
private val LIVE_JOB_STATUSES = setOf("running", "paused")

/** Find the job (if any) that should drive this app's library card. */
fun findLiveJob(jobs: List<JobSummary>, appid: Int): JobSummary? =
    jobs.firstOrNull { it.appid == appid && it.type == "prefill" && it.status in LIVE_JOB_STATUSES }

/** Build an `appid -> liveJob` lookup once per tick instead of re-scanning
 * the jobs list per card (O(n) instead of O(cards*jobs)). */
fun indexLiveJobsByAppid(jobs: List<JobSummary>): Map<Int, JobSummary> {
    val map = LinkedHashMap<Int, JobSummary>()
    for (j in jobs) {
        if (j.type == "prefill" && j.status in LIVE_JOB_STATUSES) map[j.appid] = j
    }
    return map
}

/** Byte-based: does the grid have real content to show as cached right now?
 * See module kdoc for why this is distinct from [hasProtectedCacheContent]. */
fun hasVisibleCacheContent(game: GameSummary): Boolean =
    (game.size_bytes ?: 0L) > 0L

/**
 * Status-based: mirrors the server's own shared-depot protection predicate
 * (`deletion._has_cache_content`, already ported once as web's
 * `hasProtectedCacheContent`): an app "has cache content" unless it is
 * `idle`, has never been prefilled, AND has no active job. Used by
 * `MultiPlan.kt` to decide whether an OTHER app protects a shared depot
 * from a bulk delete — never for what the grid displays.
 */
fun hasProtectedCacheContent(status: String, lastPrefillAt: String?, hasActiveJob: Boolean): Boolean {
    val idle = status == "idle"
    val neverPrefilled = lastPrefillAt == null
    return !(idle && neverPrefilled && !hasActiveJob)
}

/** Overload taking a [GameSummary] directly, for callers that already have one. */
fun hasProtectedCacheContent(game: GameSummary, hasActiveJob: Boolean): Boolean =
    hasProtectedCacheContent(game.status, game.last_prefill_at, hasActiveJob)

/**
 * Does this appid have a real `apps` table row at all (WP 4b.4's
 * [dev.steamvault.app.ui.library.logic.GameCardModel.isKnownToVault] kdoc:
 * "reserved for the detail sheet (WP 4b.6) to decide whether a depot list /
 * delete action exists at all" -- extracted here, WP 4b.6, so
 * [GameCardModel]'s own `buildGameCardModel` and the detail sheet's
 * `DetailController.open` share exactly one formula instead of two
 * hand-copied ones drifting apart). A synthetic [mergeLibrary] row for a
 * Steam-owned-but-never-prefilled game is built with `depot_count = 0`,
 * `last_prefill_at = null`, `status = "idle"` specifically so this returns
 * `false` for it (api/README.md: "the apps row is created at enqueue") —
 * `GET /v1/games/{appid}` would 404 for such an appid today.
 */
fun isKnownToVault(game: GameSummary): Boolean =
    game.depot_count > 0 || game.last_prefill_at != null || game.status != "idle"

/**
 * Which kind a RUNNING prefill job for this app shows (WP WEB-FEAT-6, see
 * the file kdoc): RUNNING, UPDATING or VERIFY. Shared by the library card,
 * the detail sheet and the Downloads card (`activeJobKind` in
 * `ui/downloads/logic/JobPartition.kt`). A missing games row (not polled
 * yet) is RUNNING.
 */
fun liveRunKind(game: GameSummary?): StatusKind {
    if (game == null || game.last_prefill_at == null) return StatusKind.RUNNING
    return if (game.needs_force) StatusKind.VERIFY else StatusKind.UPDATING
}

/**
 * The status a card should SHOW: a live job overrides the cache state.
 * @param game GameSummary
 * @param liveJob from [indexLiveJobsByAppid], or `null`
 */
fun dispKind(game: GameSummary, liveJob: JobSummary?): StatusKind {
    if (liveJob != null) return if (liveJob.status == "paused") StatusKind.PAUSED else liveRunKind(game)
    // WP API-FIX-4: before the error check, so old failed jobs for a tool
    // app never make its card red.
    if (isToolApp(game)) return StatusKind.NOTINUSE
    // WP NOT-OWNED-1: a distinct outcome, never red and never a Retry.
    // WP NOT-OWNED-2: with cache bytes the app stays Cached (plus a note).
    if (isNotOwned(game)) return if (hasVisibleCacheContent(game)) StatusKind.CACHED else StatusKind.NOTINUSE
    if (game.status == "error") return StatusKind.ERROR
    return if (hasVisibleCacheContent(game)) StatusKind.CACHED else StatusKind.NONE
}

/** What tapping the capsule pill / list-row icon does — `null` when there is
 * no honest action (mirrors the mockup's rule: a non-actionable icon renders
 * as a plain, non-clickable icon, never a button). */
enum class StatusActionType { DOWNLOAD, RETRY, CHECK_AGAIN, PAUSE, RESUME }

data class StatusAction(val type: StatusActionType)

/**
 * @param selecting `true` while multi-select is active — a tap must toggle
 *   selection instead of firing the action (mockup parity).
 */
fun statusAction(game: GameSummary, liveJob: JobSummary?, selecting: Boolean): StatusAction? {
    if (selecting) return null
    if (game.deleteMark != null) return null // WP DELETE-BG-1b
    if (liveJob != null) {
        return when (liveJob.status) {
            "running" -> StatusAction(StatusActionType.PAUSE)
            "paused" -> StatusAction(StatusActionType.RESUME)
            else -> null
        }
    }
    // WP API-FIX-4: a tool app's dispKind is NOTINUSE, which falls to the
    // `else -> null` branch -- vault-api never prefills it (POST /v1/prefill
    // answers 422), so there is no honest download or retry to offer.
    return when (dispKind(game, null)) {
        StatusKind.NONE -> StatusAction(StatusActionType.DOWNLOAD)
        StatusKind.ERROR -> StatusAction(StatusActionType.RETRY)
        // WP NOT-OWNED-1 (web "Check again", muted): an explicit prefill
        // request, which the server answers by clearing the not_owned state.
        StatusKind.NOTINUSE -> if (isNotOwned(game)) StatusAction(StatusActionType.CHECK_AGAIN) else null
        else -> null // cached — never a silent re-download (mockup round 5 rule)
    }
}

/**
 * Round-7 rule, ported: decide whether a job transition on this appid is a
 * genuine STATE change (rebuild warranted) or a no-op update that must NOT
 * touch the card. See module kdoc, Divergence 2, for why this real API
 * shape rarely needs to fire on a running job, and
 * `ui/library/logic/GameCardModel.kt` for the mechanism that actually
 * protects the on-screen animation.
 */
fun isJobStateTransition(prevJob: JobSummary?, currJob: JobSummary?): Boolean {
    if (currJob == null) return true // job disappeared (finished/cancelled/removed) -- always structural
    if (prevJob == null) return true // brand-new job row -- always structural
    return prevJob.status != currJob.status
}
