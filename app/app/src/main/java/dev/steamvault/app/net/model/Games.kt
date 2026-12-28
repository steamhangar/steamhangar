package dev.steamvault.app.net.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * `GET /v1/games` row — mirrors `vault_api/routers/games.py::GameSummary`
 * field for field (api/README.md "Endpoints"). Field names are kept
 * VERBATIM (snake_case, matching the wire JSON) rather than renamed to
 * Kotlin camelCase — the same no-renaming-layer decision web/js/api.js
 * documents for the web client, so a payload can be compared against the
 * README table / the Pydantic model source without a mental mapping step.
 *
 * `appid`/`status`/`depot_count` have no sane default (a response missing
 * one of these is a real contract break, not a forward-compat gap) and are
 * therefore required; every field the apps table's schema history added
 * later (`last_manifest_check` schema v4, `needs_force` schema v5) is
 * nullable/defaulted so an older vault-api — or a future field this
 * client stops reading — still decodes (see VaultJson's kdoc).
 */
@Serializable
data class GameSummary(
    val appid: Int,
    val name: String? = null,
    val status: String,
    val last_prefill_at: String? = null,
    val last_manifest_check: String? = null,
    val depot_count: Int,
    val size_bytes: Long? = null,
    val needs_force: Boolean = false,
    val installed_on: List<InstalledOnEntry> = emptyList(),
    /** WP API-FIX-4: a Steam tool package vault-api never prefills
     * (`api/vault_api/tool_apps.py`, 228980). Defaulted: older servers send
     * no flag. */
    val tool_app: Boolean = false,
    /** WP NOT-OWNED-2: the app's last prefill ended `not_owned` while it kept a
     * cached status (it holds cache bytes). Defaulted: older servers send none. */
    val not_owned: Boolean = false,
    /** WP API-FIX-4: the tool package's display name, null for every
     * ordinary app. */
    val tool_app_name: String? = null,
    /** WP API-FIX-5: the real portrait cover from Steam's store item lookup
     * (`api/vault_api/cover_art.py`), null while unknown. Defaulted: older
     * servers send none. Checked again by `serverCoverUrl` before use. */
    val cover_url: String? = null,
    /** WP D10 COVER-CACHE-1: the same cover as stored by vault-api, sent as
     * the relative path `/v1/covers/{appid}/{signature}` (the signature is
     * the credential, no X-Api-Key needed). [dev.steamvault.app.net.VaultApiClient]
     * turns a valid path into an absolute URL on the vault's base URL and
     * drops anything else, so after the client this is either that absolute
     * URL or null. Defaulted: older servers send none. */
    val cover_cached_url: String? = null,
    /** WP UPD-1: the manifest oracle says a newer build exists than the one
     * cached (only ever true for a game with cache bytes). Defaulted: a
     * server from before UPD-1 sends no flag, which reads as "no update
     * known", never as an error. */
    val update_available: Boolean = false,
    /** WP UPD-1: when the oracle last answered for this game, null while
     * never checked (or on a server from before UPD-1). */
    val update_checked_at: String? = null,
    /** WP TOOL-APPS-2a (ADR-0022): the TOP-LEVEL game this app is a content
     * package of, resolved by the server (one level). Null when ungrouped --
     * and on a server from before TOOL-APPS-2a, which sends no field: a
     * missing value means "ungrouped", so the flat list renders as before. */
    val parent_appid: Int? = null,
    /** WP TOOL-APPS-2a: "game", "dlc", "tool", "application", "config",
     * "music", "video", "demo" or null (unknown, or an older server).
     * Display data only. */
    val app_type: String? = null,
    /** WP TOOL-APPS-2 (ADR-0022 §2): on a top-level row, the bytes of the
     * whole group it heads (its own depots plus those of every row whose
     * [parent_appid] is this app, each depot counted once); equals
     * [size_bytes] for an ungrouped row, null on a grouped row and on an
     * older server. */
    val group_size_bytes: Long? = null,
    /** WP CACHE-COMPLETE-1a (api/README.md "Cache completeness"): how much
     * of the CURRENT build is on disk, 0-100 (floored; 100 only when every
     * byte is there), or null = not known (nothing on disk, never measured,
     * oracle off, target changed). Null never means "complete". Defaulted:
     * a server from before CACHE-COMPLETE-1a sends none, which reads as
     * "not known". */
    val cache_complete_pct: Int? = null,
    /** WP CACHE-COMPLETE-1a: bytes of the current build; null exactly when
     * [cache_complete_pct] is. */
    val cache_expected_bytes: Long? = null,
    /** WP CACHE-COMPLETE-1a: how many of them are on disk; null exactly
     * when [cache_complete_pct] is. */
    val cache_present_bytes: Long? = null,
    /** WP CACHE-COMPLETE-1a: when the figure was measured; null exactly
     * when [cache_complete_pct] is. */
    val cache_complete_checked_at: String? = null,
    /** WP CACHE-COMPLETE-1b: chunk files of the current build with no file
     * on disk; null exactly when [cache_complete_pct] is. `0` on an
     * incomplete row: short only of chunk files with the WRONG size, which
     * no current action repairs. */
    val cache_missing_chunks: Int? = null,
    /** WP CACHE-COMPLETE-1a (D9): on a top-level row, the figure over the
     * group's members with bytes on disk; null on a grouped row, when
     * unknown, and on an older server. */
    val group_cache_complete_pct: Int? = null,
    /** WP GROUP-VERIFIED-1: content-package depots of the group with no
     * usable measurement, left OUT of [group_cache_complete_pct] and never
     * counted as complete; 0 whenever the group figure is null, and from an
     * older server. */
    val group_cache_unmeasured_depots: Int = 0,
    /** WP GROUP-VERIFIED-1: the bytes on disk of those depots. */
    val group_cache_unmeasured_bytes: Long = 0,
    /** WP D23 LIBRARY-META-1b: stored library metadata, null = unknown (never
     * fetched; the nightly fill is off by default) and on a server from
     * before D23, which sends no field. */
    val meta: GameMeta? = null,
    /** WP DELETE-BG-1b: set by THIS app on a game it is deleting from the
     * cache (`markDeleting`); never read from or written to the wire. */
    @Transient
    val deleteMark: DeleteMark? = null,
)

/**
 * `vault_api/routers/games.py::GameMeta` (WP D23): present on a game only
 * once a fetch succeeded. A null field means that answer did not carry it;
 * [genres] are Steam's numeric genre ids (labels are the client's job,
 * `LibraryMeta.kt`), [review_percent] the overall positive share 0-100.
 */
@Serializable
data class GameMeta(
    val single_player: Boolean? = null,
    val multiplayer: Boolean? = null,
    val coop: Boolean? = null,
    val vr: Boolean? = null,
    val genres: List<Int> = emptyList(),
    val review_percent: Int? = null,
    val review_score: Int? = null,
    val release_year: Int? = null,
    val fetched_at: String? = null,
)

/** One entry of [GameDetail.depots] — `vault_api/routers/games.py::DepotEntry`. */
@Serializable
data class DepotEntry(
    val depotid: Int,
    val shared: Boolean,
    val size_bytes: Long? = null,
)

/** State of a background cache delete (WP DELETE-BG-1b): waiting for another
 * one, or its request is out. App-local, see [GameSummary.deleteMark]. */
enum class DeleteMark { QUEUED, RUNNING }

/**
 * One entry of [GameSummary.installed_on] / [GameDetail.installed_on] —
 * `vault_api/routers/games.py` (WP AG-1). ALREADY filtered server-side to
 * fresh agent reports only (the same staleness gate the scheduler itself
 * uses before trusting a report for sweep targeting, `api/README.md`
 * "Installed state per app"): an empty `installed_on` list means "no fresh
 * signal" — it covers BOTH "never installed anywhere" AND "installed, but
 * the reporting agent has gone quiet" indistinguishably. Never render `[]`
 * as "not installed anywhere".
 */
@Serializable
data class InstalledOnEntry(
    val client_id: String,
    val reported_at: String,
)

/** `GET /v1/games/{appid}` — `vault_api/routers/games.py::GameDetail`. */
@Serializable
data class GameDetail(
    val appid: Int,
    val name: String? = null,
    val status: String,
    val last_prefill_at: String? = null,
    val last_manifest_check: String? = null,
    val depots: List<DepotEntry> = emptyList(),
    val size_bytes: Long? = null,
    val needs_force: Boolean = false,
    val installed_on: List<InstalledOnEntry> = emptyList(),
    /** See [GameSummary.tool_app] (WP API-FIX-4). */
    val tool_app: Boolean = false,
    /** See [GameSummary.not_owned] (WP NOT-OWNED-2). */
    val not_owned: Boolean = false,
    /** See [GameSummary.tool_app_name] (WP API-FIX-4). */
    val tool_app_name: String? = null,
    /** See [GameSummary.cover_url] (WP API-FIX-5). */
    val cover_url: String? = null,
    /** See [GameSummary.cover_cached_url] (WP D10). */
    val cover_cached_url: String? = null,
    /** See [GameSummary.parent_appid] (WP TOOL-APPS-2a). */
    val parent_appid: Int? = null,
    /** See [GameSummary.app_type] (WP TOOL-APPS-2a). */
    val app_type: String? = null,
    /** See [GameSummary.group_size_bytes] (WP TOOL-APPS-2). */
    val group_size_bytes: Long? = null,
    /** See [GameSummary.cache_complete_pct] (WP CACHE-COMPLETE-1a). */
    val cache_complete_pct: Int? = null,
    val cache_expected_bytes: Long? = null,
    val cache_present_bytes: Long? = null,
    val cache_complete_checked_at: String? = null,
    val cache_missing_chunks: Int? = null,
    val group_cache_complete_pct: Int? = null,
    /** See [GameSummary.group_cache_unmeasured_depots] (WP GROUP-VERIFIED-1). */
    val group_cache_unmeasured_depots: Int = 0,
    val group_cache_unmeasured_bytes: Long = 0,
)
