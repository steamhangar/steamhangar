package dev.steamvault.app.ui.library.logic

import dev.steamvault.app.net.model.DeleteMark
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.InstalledOnEntry
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.ui.status.StatusKind

/**
 * The card's render-diff decision: everything a `GameCard`/list row needs to
 * draw itself, and NOTHING else -- a plain, structurally-equal `data class`
 * on purpose (WP 4b.4 brief: "the DECISION functions for 'did this row
 * structurally change' should still exist for stable keys/animation
 * preservation").
 *
 * **How this replaces the mockup's DOM-patching machinery (round 7).** The
 * web mockup had to hand-write `repaintAll()` vs `tickProgress()` /
 * `patchGridProgress()` because reassigning `innerHTML` destroys and
 * recreates the animated `<svg>` node on every tick (docs/design/
 * vault-app-mockup-NOTES.md round 7: "the animated svg was a different node
 * on every tick"). Compose does not have that failure mode by construction:
 * a `@Composable` function with only stable, `equals()`-comparable
 * parameters is SKIPPED entirely on recomposition when its new arguments
 * equal its previous ones (the compiler infers "skippable" for a function
 * whose parameter types are all stable, and [GameCardModel] -- a data class
 * of primitives/String/enum/nullable primitives -- qualifies). So the real
 * mechanism this WP relies on is:
 *
 *   1. `LazyVerticalGrid`/`LazyColumn` items are keyed by `appid`
 *      (`items(models, key = { it.appid })` in `LibraryScreen.kt`) -- item
 *      IDENTITY survives a list reorder/refresh, which is what lets Compose
 *      match "the same row" across two poll ticks at all.
 *   2. [buildGameCardModel] is a pure function of `(game, liveJob,
 *      selected)` -- given the SAME inputs it returns an EQUAL
 *      [GameCardModel] (not the same instance, but `==`), because every
 *      field is a value type.
 *   3. `GameCard(model, ...)`'s body -- including the `StatusIcon` composable
 *      that owns the `rememberInfiniteTransition` animation -- is therefore
 *      never re-executed for a row whose derived model didn't change, even
 *      though the PARENT recomposed (a fresh jobs/games poll always
 *      produces new List/JobSummary instances). The animation's
 *      `Animation` object lives inside `StatusIcon`'s own composition scope
 *      and is untouched as long as Compose does not re-enter that scope.
 *
 * [isJobStateTransition] (`GameStatus.kt`) and this file's equality
 * guarantee are the same class of proof for two different layers: the
 * former says "the SERVER-level state didn't change", the latter says
 * "therefore the UI-level model didn't change either, so Compose will
 * skip". `GameCardModelTest` pins exactly this: building the model twice
 * from two functionally-identical-but-distinct `GameSummary`/`JobSummary`
 * list instances (simulating two poll ticks that returned the same data)
 * produces `==` models -- the precondition Compose's skip mechanism relies
 * on. A true Compose recomposition-count assertion needs the Compose UI
 * test harness, which needs a device/Robolectric (neither available in
 * this environment, same constraint every other Compose file in this
 * module documents) -- this is the JVM-provable half of the guarantee.
 */
data class GameCardModel(
    val appid: Int,
    val name: String,
    val kind: StatusKind,
    /** `null` when there is nothing honest to print (never-cached game, or
     * a cached game whose size is momentarily unknown) -- see
     * [formatBytesGB]'s kdoc. */
    val sizeLabel: String?,
    val coverUrl: String,
    /** WP D10: vault-api's stored copy of the cover ([vaultCoverUrl]),
     * tried before [coverUrl]; null when the vault has none. A String, not a
     * list, so this class stays a data class of stable value types (see the
     * kdoc above). */
    val cachedCoverUrl: String? = null,
    val fallbackHues: FallbackHues,
    val fallbackPattern: Int,
    val action: StatusAction?,
    val selected: Boolean,
    /** `false` for a synthetic Steam-owned-but-never-prefilled row
     * ([mergeLibrary]) -- reserved for the detail sheet (WP 4b.6) to decide
     * whether a depot list / delete action exists at all, not used by the
     * Library grid itself yet. */
    val isKnownToVault: Boolean,
    /** WP AG-3: which of the three `installed_on` states applies to this
     * row -- see `InstalledState.kt`'s `installedBadgeFor` for the decision
     * and its copy-rule kdoc (an empty list is "no fresh signal", never
     * "not installed anywhere"). */
    val installedBadge: InstalledBadge,
    /** WP API-FIX-4: a Steam tool app -- the card shows
     * [TOOL_APP_STATE_WORD] instead of [kind]'s label, and is drawn muted
     * (shown, not hidden). */
    val toolApp: Boolean = false,
    /** WP NOT-OWNED-1: last prefill ended `not_owned` (word, not a tool app). */
    val notOwned: Boolean = false,
    /** WP UPD-3: `GameSummary.update_available` (WP UPD-1), straight from
     * the row (a group row ORs it over its members, [groupGames]). */
    val updateAvailable: Boolean = false,
    /** WP UPD-6 (twin of web `showsUpdateState`): a CACHED card whose row is
     * flagged -- the status icon draws the orange "stale" refresh glyph
     * ([cardIconKind]) and the status word reads "Update available" instead
     * of "Current". A DISPLAY overlay only: [kind] stays [StatusKind.CACHED]
     * (the copy on disk is valid, just not the newest), so the pill keeps
     * its size and the chips keep counting the game as Cached. */
    val updateState: Boolean = false,
    /** WP TOOL-APPS-2d: how many content packages this group card holds
     * (0 = a plain card) -- the "+N content packages" line. */
    val packageCount: Int = 0,
    /** WP TOOL-APPS-2d: how many of them show as Failed -- the "· N
     * failed" warning on the card (user decision Q3 B variant). */
    val failedPackageCount: Int = 0,
    /** WP TOOL-APPS-2d (twin of web WEB-FEAT-SUGGEST-2): the "Never played"
     * pill ([showsNeverPlayed]). */
    val neverPlayed: Boolean = false,
    /** WP CACHE-COMPLETE-1c (twin of web `cardDisplay`): what a CACHED card
     * without the update state shows instead of "Current" -- "Partially
     * cached N%" or "Cached · not verified" ([completenessOverlay]); null
     * when the card shows its own kind (the green check only at 100 %). A
     * DISPLAY overlay like [updateState]: [kind] stays CACHED. */
    val completeness: CompletenessOverlay? = null,
    /** WP LIB-LIST-1: every client the game is installed on ("Demon, Frame",
     * [installedOnNames]) -- the list row's installed-on column truncates,
     * so its spoken label names them all. Null when none. */
    val installedNames: String? = null,
    /** WP DELETE-BG-1b: the game is being deleted from the cache -- the card
     * says so ([deletingWord]) before anything else and offers no action. A
     * DISPLAY overlay like [updateState]. */
    val deleteMark: DeleteMark? = null,
)

/**
 * WP WEB-FIX-9 (twin of web `pillClassName`): whether the capsule pill draws
 * its dark ground. The ground exists to carry the size over the cover art;
 * around a lone status icon it was a small grey lozenge with nothing in it
 * (user feedback on rc9: "a grey ring where the status word should be").
 * Only a cached game prints a number (web `pillNumberText`); every other
 * kind is an icon-only pill and draws no ground; the status word stays in the line under
 * the cover, so nothing on the card is said twice.
 */
fun capsulePillHasGround(model: GameCardModel): Boolean =
    model.kind == StatusKind.CACHED && model.sizeLabel != null

/** WP UPD-6 (twin of web `showsUpdateState`). */
fun showsUpdateState(game: GameSummary, kind: StatusKind): Boolean =
    kind == StatusKind.CACHED && game.update_available

/** WP UPD-6 (twin of web `cardIconKind`): the kind the card's status icon
 * draws -- [StatusKind.STALE] (orange refresh glyph) for the update state,
 * otherwise the card's own [GameCardModel.kind]. */
fun cardIconKind(model: GameCardModel): StatusKind =
    model.deleteMark?.let { deletingIconKind(it) }
        ?: if (model.updateState) StatusKind.STALE else model.completeness?.icon ?: model.kind

/** WP DELETE-BG-1b (twin of web `cardDisplay`): the working glyph while the
 * request is out, the waiting one before that. */
private fun deletingIconKind(mark: DeleteMark): StatusKind =
    if (mark == DeleteMark.QUEUED) StatusKind.PAUSED else StatusKind.VERIFY

/** [cardIconKind] for a raw row and its kind -- the detail sheet's header,
 * which has no [GameCardModel]. WP CACHE-COMPLETE-1c: [isGroup] = the row
 * heads content packages (its completeness is the group's). */
fun cardIconKind(game: GameSummary, kind: StatusKind, isGroup: Boolean = false): StatusKind =
    game.deleteMark?.let { deletingIconKind(it) }
        ?: if (showsUpdateState(game, kind)) StatusKind.STALE else completenessOverlay(game, kind, isGroup)?.icon ?: kind

/** WP LIB-LIST-1 (twin of web `installedOnNames`): EVERY client the game
 * is installed on, comma-separated ("Demon, Frame, Laptop"), null when
 * none -- the un-truncated counterpart of the "first +N" badge text. */
fun installedOnNames(installedOn: List<InstalledOnEntry>): String? =
    installedOn.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.client_id }

/** WP UPD-2/UPD-6 (twin of web `showsUpdateBadge`): whether the card needs
 * the separate "Update available" badge/line -- the flag is set and the
 * status word does not already say it (a failed or running app that still
 * carries the flag), so nothing on the card is said twice. */
fun showsUpdateBadge(model: GameCardModel): Boolean =
    model.updateAvailable && !model.updateState

/**
 * @param selecting `true` while multi-select is active -- see
 *   [statusAction]'s `selecting` param.
 * @param packages WP TOOL-APPS-2d: the content packages grouped under this
 *   card ([GroupedLibrary.packagesOf]); empty for a plain card.
 * @param liveJobsByAppid the whole live-job index (a package's failed state
 *   reads its own job).
 * @param ownedPlaytimeForever the owned list's playtime for this app, null
 *   when unknown ([ownedPlaytimeByAppid]).
 */
fun buildGameCardModel(
    game: GameSummary,
    liveJob: JobSummary?,
    selected: Boolean,
    selecting: Boolean,
    packages: List<GameSummary> = emptyList(),
    liveJobsByAppid: Map<Int, JobSummary> = emptyMap(),
    ownedPlaytimeForever: Int? = null,
): GameCardModel {
    val kind = dispKind(game, liveJob)
    val isGroup = packages.isNotEmpty()
    return GameCardModel(
        appid = game.appid,
        name = gameDisplayName(game),
        kind = kind,
        sizeLabel = formatBytesGB(displaySizeBytes(game, packages.size)),
        coverUrl = coverArtUrl(game.appid, game.cover_url),
        cachedCoverUrl = vaultCoverUrl(game.appid, game.cover_cached_url),
        fallbackHues = fallbackHues(game.appid),
        fallbackPattern = fallbackPattern(game.appid),
        action = statusAction(game, liveJob, selecting),
        selected = selected,
        isKnownToVault = isKnownToVault(game),
        installedBadge = installedBadgeFor(game),
        toolApp = isToolApp(game),
        notOwned = isNotOwned(game),
        updateAvailable = game.update_available,
        updateState = showsUpdateState(game, kind),
        packageCount = packages.size,
        failedPackageCount = failedPackages(packages, liveJobsByAppid).size,
        // WP CACHE-COMPLETE-1c: not on a partially cached card -- its
        // description says "Fully cached", which a known figure below 100
        // contradicts. An unknown figure keeps the pill (web
        // `showsNeverPlayed`).
        neverPlayed = showsNeverPlayed(game, kind, ownedPlaytimeForever) &&
            completenessState(game, isGroup) != CompletenessState.PARTIAL,
        completeness = completenessOverlay(game, kind, isGroup),
        installedNames = installedOnNames(game.installed_on),
        deleteMark = game.deleteMark,
    )
}
