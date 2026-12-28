package dev.steamvault.app.net

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.AboutOut
import dev.steamvault.app.net.model.CacheDeletionOut
import dev.steamvault.app.net.model.CacheSummaryOut
import dev.steamvault.app.net.model.ClientOut
import dev.steamvault.app.net.model.ClientPriorityOut
import dev.steamvault.app.net.model.ClientsOverviewOut
import dev.steamvault.app.net.model.DeletePlanOut
import dev.steamvault.app.net.model.DepotPreviewOut
import dev.steamvault.app.net.model.GameDetail
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.GcJobRef
import dev.steamvault.app.net.model.GcRequest
import dev.steamvault.app.net.model.HealthOut
import dev.steamvault.app.net.model.HistoryDeleteOut
import dev.steamvault.app.net.model.JobControlOut
import dev.steamvault.app.net.model.JobDetail
import dev.steamvault.app.net.model.JobMoveOut
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.LiveOut
import dev.steamvault.app.net.model.MappingEntry
import dev.steamvault.app.net.model.MoveJobRequest
import dev.steamvault.app.net.model.OwnedGamesRelayOut
import dev.steamvault.app.net.model.PlayerSummariesRelayOut
import dev.steamvault.app.net.model.PrefillJobRef
import dev.steamvault.app.net.model.PrefillRequest
import dev.steamvault.app.net.model.RepairOut
import dev.steamvault.app.net.model.RepairRequest
import dev.steamvault.app.net.model.ScheduleOut
import dev.steamvault.app.net.model.SeriesOut
import dev.steamvault.app.net.model.SettingsOut
import dev.steamvault.app.net.model.StoreDetailsOut
import dev.steamvault.app.net.model.ThroughputOut
import dev.steamvault.app.net.model.UpdateCheckOut
import dev.steamvault.app.net.model.UpdateStatusOut
import dev.steamvault.app.net.model.buildSettingsPatch
import dev.steamvault.app.net.profile.CleartextPolicyInterceptor
import dev.steamvault.app.net.profile.ConnectivityProfile
import dev.steamvault.app.ui.library.logic.cachedCoverPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** How long a cache delete may take before the app stops waiting. */
private const val DELETE_TIMEOUT_MINUTES = 10L

private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

private fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .callTimeout(45, TimeUnit.SECONDS)
    // BLOCKER B1 fix (WP 4b.2 Opus review): OkHttp follows an https<->http
    // redirect by default, forwarding X-Api-Key (not an Authorization-class
    // header OkHttp strips on host change) to wherever the Location header
    // points -- silently leaking the key on a downgrade. Refusing to
    // auto-follow a scheme-changing redirect at all is the primary fix.
    .followSslRedirects(false)
    // S2 fix (WP 4b.2 delta review): followSslRedirects(false) ALONE only
    // covers a SCHEME change (https<->http) -- an https-to-https redirect
    // to a DIFFERENT HOST still forwards X-Api-Key by default, since
    // OkHttp only strips Authorization-class headers on a host change, not
    // a caller-supplied header like X-Api-Key. No redirect is ever
    // legitimate for this client (every call targets an exact, known
    // `/v1/...` path), so redirects are refused outright, same-scheme or not.
    .followRedirects(false)
    // VaultApiClient's own wrapping OkHttpClient re-applies BOTH settings
    // unconditionally (see its kdoc), so they hold even for an injected
    // OkHttpClient that forgot them.
    .build()

/**
 * Thin, typed OkHttp client for the vault-api `/v1` surface the app needs
 * (WP 4b.2 brief's explicit list): games incl. detail, jobs + control,
 * prefill, cache summary/delete, gc, clients, settings GET/PATCH, health.
 *
 * `/v1/mapping` is wrapped ([mapping]) as of WP 4b.4 — the bulk-delete
 * confirm dialog needs the full depot->app table to compute
 * [dev.steamvault.app.ui.library.logic.MultiPlan]'s set-aware arithmetic,
 * the same "add it with the WP that needs it" rule web/js/api.js documents
 * (that WP's own multiplan.js port needed the identical fetch).
 *
 * **`/v1/steam/...` (the Steam Web API relay) IS wrapped, as of WP 4h.4 —
 * superseding the WP 4b.2-era exclusion note this kdoc used to carry.**
 * ADR-0004's second addendum removed the app's own device-local Steam Web
 * API key entirely: [steamOwnedGames]/[steamPlayerSummaries] are now the
 * ONLY path this app has to library/persona data, authenticated exactly
 * like every other route here (`X-Api-Key`), never Valve's Web API host
 * directly. See `net/steam/VaultRelayLibraryFetcher.kt`'s kdoc and
 * `app/README.md`'s "Steam library via the vault relay" section for the
 * full story, including the `409`/`422` states callers must branch on.
 *
 * `X-Api-Key` is attached to EVERY request, including `/v1/health` —
 * mirroring web/js/api.js's `request()`, which sends it unconditionally
 * rather than special-casing the one route api/README.md documents as
 * unauthenticated ("Auth"). [apiKeyProvider] is called for every request; it
 * must only ever return a key of [profile]'s own server. For the stored
 * connection use [buildVaultApiClient], which binds the two together.
 */
class VaultApiClient(
    private val profile: ConnectivityProfile,
    private val apiKeyProvider: () -> String,
    okHttpClient: OkHttpClient = defaultOkHttpClient(),
) {
    private val baseUrl: HttpUrl = profile.baseUrl.toHttpUrl()

    /** The server this client asks, see [serverAddressOf] (NOTIFY-SWITCH-1). */
    val serverAddress: String = serverAddressOf(profile.baseUrl)

    // BLOCKER B1 + S2 fix (WP 4b.2 Opus review, both rounds): re-applied
    // HERE, unconditionally on top of whatever OkHttpClient was passed in
    // (the production default above, or a test's/future caller's own
    // client), so none of this can be silently lost by construction:
    //  - followSslRedirects(false): stops OkHttp's RetryAndFollowUpInterceptor
    //    from ever building a follow-up request for an https<->http redirect
    //    in the first place -- the redirect target's socket is never opened.
    //  - followRedirects(false): same, but for ANY redirect, including an
    //    https-to-https one to a DIFFERENT HOST (which followSslRedirects
    //    alone does not cover -- see defaultOkHttpClient()'s S2 comment).
    //    No redirect is ever a legitimate outcome for this client.
    //  - addInterceptor: the pre-socket gate for the ORIGINAL request (see
    //    CleartextPolicyInterceptor's kdoc for exactly what this layer does
    //    and does NOT cover -- it runs once, wrapping the whole call). Note
    //    this is ADDITIVE: an injected OkHttpClient that already carries its
    //    own interceptors (or, in principle, its own CleartextPolicyInterceptor)
    //    keeps them -- `newBuilder()` copies the existing interceptor list
    //    and this call appends to it, it does not replace anything. Running
    //    the same check twice on such a client is harmless (idempotent).
    //  - addNetworkInterceptor: the per-HOP gate, including any OkHttp-
    //    internal follow-up (redirect, auth-challenge retry, ...) that skips
    //    application interceptors entirely -- this is what actually sees and
    //    can reject an individual http:// request before its own socket opens.
    // Every layer above is pinned STANDALONE as well as end-to-end in
    // VaultApiClientTest (WP 4b.2 delta review, should-fix S1): the
    // network-interceptor-alone test builds a client with BOTH redirect
    // flags left at OkHttp's insecure default (true) and proves the
    // interceptor still blocks the downgrade; the config-assertion test
    // below inspects `debugHttpClientForTesting` to prove the flag layer
    // itself lands correctly (which also finally exercises
    // defaultOkHttpClient()'s copy of these flags, previously untested).
    private val client: OkHttpClient = okHttpClient.newBuilder()
        .followSslRedirects(false)
        .followRedirects(false)
        .addInterceptor(CleartextPolicyInterceptor(profile))
        .addNetworkInterceptor(CleartextPolicyInterceptor(profile))
        .build()

    /**
     * [client] for the two cache deletes only (WP DELETE-BG-1b): the server
     * answers when the files are gone, minutes for a large game, and the
     * general 45 s would report "No answer" for a delete that is working.
     * Still bounded, so a dead connection does not hold the queue forever.
     */
    private val deleteClient: OkHttpClient = client.newBuilder()
        .readTimeout(DELETE_TIMEOUT_MINUTES, TimeUnit.MINUTES)
        .callTimeout(DELETE_TIMEOUT_MINUTES, TimeUnit.MINUTES)
        .build()

    /**
     * Test-only escape hatch (WP 4b.2 delta review, should-fix S1b): lets
     * `VaultApiClientTest` assert directly that the built [client] carries
     * `followRedirects == false && followSslRedirects == false`, rather
     * than only ever observing those flags indirectly through an
     * end-to-end redirect scenario (which — per the same review round —
     * cannot tell "the flag layer is present" apart from "the interceptor
     * layer alone happened to cover for its absence"). `internal`, not
     * `public`: this is a white-box test seam, not part of the client's
     * API surface.
     */
    internal val debugHttpClientForTesting: OkHttpClient
        get() = client

    internal val debugDeleteClientForTesting: OkHttpClient
        get() = deleteClient

    // ---- games --------------------------------------------------------

    suspend fun health(): HealthOut = get("/v1/health")

    suspend fun games(): List<GameSummary> =
        get<List<GameSummary>>("/v1/games").map { it.copy(cover_cached_url = vaultCoverUrl(it.appid, it.cover_cached_url)) }

    suspend fun game(appid: Int): GameDetail =
        get<GameDetail>("/v1/games/$appid").let { it.copy(cover_cached_url = vaultCoverUrl(it.appid, it.cover_cached_url)) }

    /**
     * WP D10: a server-sent `cover_cached_url` as an absolute URL on this
     * client's base URL (same scheme, host and port the API calls use, so the
     * profile's cleartext rule already vetted it), or null unless it is
     * exactly `/v1/covers/{appid}/{32 hex}` for [appid].
     */
    internal fun vaultCoverUrl(appid: Int, value: String?): String? =
        cachedCoverPath(appid, value)?.let { resolve(it, emptyMap()).toString() }

    // ---- jobs -----------------------------------------------------------

    suspend fun jobs(limit: Int = 20): List<JobSummary> =
        get("/v1/jobs", params = mapOf("limit" to limit.toString()))

    suspend fun job(id: Int): JobDetail = get("/v1/jobs/$id")

    suspend fun prefill(appids: List<Int>): List<PrefillJobRef> =
        post("/v1/prefill", PrefillRequest(appids))

    /**
     * `POST /v1/prefill/cached` (Phase 4c, WP 4c-api/4c-app): selects every
     * app that currently has cache content and queues a prefill for each,
     * server-side. **No request body ever** — api/README.md documents that
     * ANY body this route receives (including an `{"appids": [...]}` shape
     * that would look plausible for this client's own [prefill] method) is
     * silently accepted and ignored, so sending one here would be worse
     * than a no-op: it would look like a scoped call while the server
     * queues EVERY cached app regardless. [postEmpty] is the same "no body"
     * plumbing [pauseJob]/[resumeJob] already use. Always `202`, including
     * an empty selection (`[]`) — never an error on its own account.
     */
    suspend fun prefillCached(): List<PrefillJobRef> = postEmpty("/v1/prefill/cached")

    /**
     * `POST /v1/prefill/verify` (WP CACHE-COMPLETE-1b/1c, api/README.md
     * "Verify and complete"): a FORCED prefill per listed app -- the
     * server flags `needs_force` first, then enqueues exactly like
     * [prefill] (same dedupe, same 422 for a Steam tool app, same
     * response). "Verify" in the detail sheet and "Complete now" /
     * "Verify all" in Downloads all send exactly the ids they list.
     */
    suspend fun prefillVerify(appids: List<Int>): List<PrefillJobRef> =
        post("/v1/prefill/verify", PrefillRequest(appids))

    suspend fun cancelJob(id: Int): JobControlOut = delete("/v1/jobs/$id")

    suspend fun pauseJob(id: Int): JobControlOut = postEmpty("/v1/jobs/$id/pause")

    suspend fun resumeJob(id: Int): JobControlOut = postEmpty("/v1/jobs/$id/resume")

    /** WP CAP-503-FIX-1b: `GET /v1/client-priority` (CAP-503-FIX-1a) --
     * whether the prefill runner is held for a loading device, for whom and
     * until when. Read-only. `404` from a server before schema v34. */
    suspend fun clientPriority(): ClientPriorityOut = get("/v1/client-priority")

    /** WP D20: `POST /v1/jobs/{id}/move` -- reorder a queued job; [position]
     * counts queued jobs only (0 = runs next). `404`/`409`/`422` per api/README.md. */
    suspend fun moveJob(id: Int, position: Int): JobMoveOut =
        post("/v1/jobs/$id/move", MoveJobRequest(position))

    // ---- cache ----------------------------------------------------------

    suspend fun deleteCache(appid: Int): CacheDeletionOut =
        execute("DELETE", "/v1/cache/$appid", emptyMap(), deleteClient) { it.delete() }

    /** WP TOOL-APPS-2b: the grouped-delete preview
     * (`GET /v1/cache/{appid}/delete-plan?with_packages=true`). */
    suspend fun deletePlan(appid: Int): DeletePlanOut =
        get("/v1/cache/$appid/delete-plan", params = mapOf("with_packages" to "true"))

    /** WP TOOL-APPS-2b: delete a game with its content packages; [members]
     * must be exactly the plan's `members[].appid` (409 otherwise). */
    suspend fun deleteCacheWithPackages(appid: Int, members: List<Int>): CacheDeletionOut =
        execute<CacheDeletionOut>(
            "DELETE",
            "/v1/cache/$appid",
            mapOf("with_packages" to "true", "members" to members.joinToString(",")),
            deleteClient,
        ) { it.delete() }

    suspend fun cacheSummary(): CacheSummaryOut = get("/v1/cache/summary")

    suspend fun gc(appid: Int, execute: Boolean = false): GcJobRef =
        post("/v1/cache/$appid/gc", GcRequest(execute))

    /** WP ANDROID-DL-2: `POST /v1/cache/{appid}/repair` (WP CACHE-REPAIR-1).
     * The dry run sends NO body (the server's default); only [execute] =
     * true sends `{"execute": true}` -- the web's `api.repairCache` shape. */
    suspend fun repairCache(appid: Int, execute: Boolean = false): RepairOut =
        if (execute) post("/v1/cache/$appid/repair", RepairRequest(true)) else postEmpty("/v1/cache/$appid/repair")

    // ---- mapping ------------------------------------------------------

    /** Full depot->app mapping table (WP 4b.4: bulk-delete plan input). */
    suspend fun mapping(): List<MappingEntry> = get("/v1/mapping")

    // ---- clients ----------------------------------------------------------

    suspend fun clients(): List<ClientOut> = get("/v1/clients")

    // ---- client management (WP ANDROID-GAPS-1; web api.js twins) ----------

    /**
     * `DELETE /v1/clients/{client_id}` (WP AG-1): `204`, or `404 "Unknown
     * client_id ..."` when nothing is stored for that id. The id goes in as
     * ONE encoded path segment (web `encodeURIComponent`); an id with "/"
     * cannot be addressed by the server's route at all, so the UI never
     * offers Remove for it (`ui/clients/logic/ClientRemove.kt`). OkHttp
     * resolves a bare "." or ".." segment like a browser does: such an id
     * reaches a different route and fails honestly, never as "removed".
     */
    suspend fun deleteClient(clientId: String) {
        sendForText("DELETE", "/v1/clients/{client_id}", segmentUrl("/v1/clients", clientId), null)
    }

    /** `PUT /v1/client-names/ip/{addr}` (WP D15-NAMES), body `{"name": ...}`. */
    suspend fun setClientName(addr: String, name: String) {
        val body = VaultJson.encodeToString(JsonObject.serializer(), JsonObject(mapOf("name" to JsonPrimitive(name))))
        sendForText("PUT", "/v1/client-names/ip/{addr}", segmentUrl("/v1/client-names/ip", addr), body.toRequestBody(JSON_MEDIA_TYPE))
    }

    /** `DELETE /v1/client-names/ip/{addr}`: `204`, or `404 "No name stored ..."`. */
    suspend fun clearClientName(addr: String) {
        sendForText("DELETE", "/v1/client-names/ip/{addr}", segmentUrl("/v1/client-names/ip", addr), null)
    }

    /** `DELETE /v1/history?scope=all|older-than-30d` (WP D15-NAMES). */
    suspend fun deleteHistory(scope: String): HistoryDeleteOut {
        val text = sendForText("DELETE", "/v1/history", resolve("/v1/history", mapOf("scope" to scope)), null)
        return try {
            VaultJson.decodeFromString<HistoryDeleteOut>(text)
        } catch (e: SerializationException) {
            throw VaultApiError.Unknown("DELETE /v1/history returned unparsable JSON", null, cause = e)
        }
    }

    // ---- traffic (WP D15b API, WP D15d app) ------------------------------
    // A server older than D15b answers 404 on all three; callers treat that
    // as "no statistics on this server" (`ui/traffic/TrafficPoll.kt`).

    /** `GET /v1/throughput?range=` -- the Downloads header's figures. */
    suspend fun throughput(range: String): ThroughputOut =
        get("/v1/throughput", params = mapOf("range" to range))

    /** `GET /v1/throughput/live` -- the stitched live series (WP GRAPH-LIVE);
     * polling it is what makes the server tail the cache's event log. */
    suspend fun throughputLive(): LiveOut = get("/v1/throughput/live")

    /** `GET /v1/throughput/series?range=` -- the Downloads graph. */
    suspend fun throughputSeries(range: String): SeriesOut =
        get("/v1/throughput/series", params = mapOf("range" to range))

    /** `GET /v1/clients/overview?range=` -- the Clients page. */
    suspend fun clientsOverview(range: String): ClientsOverviewOut =
        get("/v1/clients/overview", params = mapOf("range" to range))

    /** `GET /v1/jobs?range=&limit=` -- the Downloads history filter. A
     * server older than D15b ignores `range` and returns the newest
     * [limit] jobs; the app filters by the same rule client-side. */
    suspend fun jobsInRange(range: String, limit: Int): List<JobSummary> =
        get("/v1/jobs", params = mapOf("limit" to limit.toString(), "range" to range))

    // ---- settings ---------------------------------------------------------

    suspend fun settings(): SettingsOut = get("/v1/settings")

    /** @param updates key -> new value ([dev.steamvault.app.net.model.settingPatchValue]), or `null` to clear the override. */
    suspend fun patchSettings(updates: Map<String, JsonElement?>): SettingsOut =
        patch("/v1/settings", buildSettingsPatch(updates))

    /**
     * D16: the same PATCH with `?confirm_risky=true` -- sent only after the
     * user confirmed the risky-change dialog for a `428` answer
     * (`detail.risky_keys`). Never sent speculatively.
     */
    suspend fun patchSettingsConfirmed(updates: Map<String, JsonElement?>): SettingsOut =
        patch("/v1/settings", buildSettingsPatch(updates), mapOf("confirm_risky" to "true"))

    // ---- schedule (WP AG-3) -----------------------------------------------

    /** `GET /v1/schedule` — scheduler config + last-sweep bookkeeping,
     * incl. the `sweep_include_cached`/`sweep_cached_gc_risk` fields WP 4d
     * added. Read-only endpoint; the writable half of this config lives at
     * [settings]/[patchSettings] (`sweep_include_cached` is one of its keys). */
    suspend fun schedule(): ScheduleOut = get("/v1/schedule")

    // ---- update check (WP UPD-1 API, WP UPD-3 app) -------------------------

    /** `POST /v1/updates/check` -- starts an update check of every cached
     * game in the background and answers at once (`202` started /
     * already_running, `200` disabled). **No request body**, and it never
     * starts a download. Asynchronous on purpose: a run takes minutes, far
     * past this client's 45 s call timeout. A server from before UPD-1
     * answers `404` ([dev.steamvault.app.net.error.VaultApiError.NotFound]). */
    suspend fun checkUpdates(): UpdateCheckOut = postEmpty("/v1/updates/check")

    /** `GET /v1/updates/status` -- poll until `running` is false. No network
     * on the server side. `404` on a server from before UPD-1. */
    suspend fun updatesStatus(): UpdateStatusOut = get("/v1/updates/status")

    // ---- card enrichment (WP D19) -------------------------------------------

    /** `GET /v1/oracle/{appid}/preview` -- the EXPECTED depots and size of a
     * never-downloaded game; may start one background oracle query on the
     * server. `state` says whether it is `off`, `pending`, `ready`, ... and a
     * flaky oracle is never an error. A server from before D19-1a answers
     * `404` ([dev.steamvault.app.net.error.VaultApiError.NotFound]). */
    suspend fun depotPreview(appid: Int): DepotPreviewOut = get("/v1/oracle/$appid/preview")

    /** `GET /v1/store/{appid}/details` -- store description, modes, genres,
     * developer, release date and overall rating (plain text); `state` is
     * `off` unless the server enables it. `404` on a server from before D19-1c. */
    suspend fun storeDetails(appid: Int): StoreDetailsOut = get("/v1/store/$appid/details")

    // ---- about (WP VER-2) ----------------------------------------------------

    /** `GET /v1/about` -- version and status of every component. A server
     * from before WP VER-2 has no such route and answers `404`
     * ([dev.steamvault.app.net.error.VaultApiError.NotFound]); the Settings
     * About section reads that as "server too old", not as an error. */
    suspend fun about(): AboutOut = get("/v1/about")

    // ---- steam relay (WP 4h.4; ADR-0004 second addendum) -----------------
    // The device-local Steam Web API key and its direct-to-Valve calls are
    // gone -- library/persona data now flows exclusively through this
    // client, same as everything else it wraps. `net/steam/
    // VaultRelayLibraryFetcher.kt` is the one production caller.

    /**
     * `GET /v1/steam/owned-games` (`vault_api/routers/steam.py::get_owned_games`).
     * `409` (no key configured server-side) and `422` (rejected `steamid`)
     * both surface as [dev.steamvault.app.net.error.VaultApiError.Validation]
     * (distinguished by `.status`) via [execute]'s normal error mapping —
     * no special handling needed here.
     */
    suspend fun steamOwnedGames(steamId64: String): OwnedGamesRelayOut =
        get("/v1/steam/owned-games", params = mapOf("steamid" to steamId64))

    /** `GET /v1/steam/player-summaries` (`vault_api/routers/steam.py::get_player_summaries`). */
    suspend fun steamPlayerSummaries(steamId64: String): PlayerSummariesRelayOut =
        get("/v1/steam/player-summaries", params = mapOf("steamid" to steamId64))

    // ---- plumbing -----------------------------------------------------

    private fun resolve(path: String, params: Map<String, String>): HttpUrl {
        val builder = baseUrl.newBuilder().encodedPath(path)
        for ((key, value) in params) builder.addQueryParameter(key, value)
        return builder.build()
    }

    /** [path] plus [segment] as one percent-encoded path segment. */
    private fun segmentUrl(path: String, segment: String): HttpUrl =
        baseUrl.newBuilder().encodedPath(path).addPathSegment(segment).build()

    /**
     * One request whose answer may be an empty `204` (the client-management
     * routes above): same header and the same error mapping as [execute],
     * but the body comes back as text instead of decoded, so "no content"
     * is a success here. [label] is the route template used in messages.
     */
    private suspend fun sendForText(method: String, label: String, url: HttpUrl, body: RequestBody?): String {
        val request = Request.Builder()
            .url(url)
            .header("X-Api-Key", apiKeyProvider())
            .method(method, body)
            .build()
        val answer = send(client, request, method, label)
        if (!answer.successful) throw VaultApiError.forHttpStatus(answer.code, method, label, extractDetail(answer.text))
        return answer.text
    }

    private class Answer(val code: Int, val successful: Boolean, val text: String)

    /**
     * Sends [request] and reads the whole answer, both off the caller's
     * thread: OkHttp returns once the headers are there, and on Android a
     * body read that still has to wait for the network throws
     * `NetworkOnMainThreadException` on the main thread. A connection lost
     * while the body arrives is a [VaultApiError.Network] like any other.
     */
    private suspend fun send(http: OkHttpClient, request: Request, method: String, label: String): Answer = try {
        withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { Answer(it.code, it.isSuccessful, it.body?.string().orEmpty()) }
        }
    } catch (e: IOException) {
        throw VaultApiError.network(method, label, e)
    }

    private suspend inline fun <reified T> get(
        path: String,
        params: Map<String, String> = emptyMap(),
    ): T = execute("GET", path, params) { it.get() }

    private suspend inline fun <reified T> delete(path: String): T =
        execute("DELETE", path, emptyMap()) { it.delete() }

    private suspend inline fun <reified T, reified B> post(path: String, body: B): T {
        val encoded = VaultJson.encodeToString(body)
        return execute("POST", path, emptyMap()) { it.post(encoded.toRequestBody(JSON_MEDIA_TYPE)) }
    }

    private suspend inline fun <reified T> postEmpty(path: String): T =
        execute("POST", path, emptyMap()) { it.post(ByteArray(0).toRequestBody(null)) }

    private suspend inline fun <reified T> patch(
        path: String,
        body: JsonObject,
        params: Map<String, String> = emptyMap(),
    ): T {
        val encoded = VaultJson.encodeToString(JsonObject.serializer(), body)
        return execute("PATCH", path, params) { it.patch(encoded.toRequestBody(JSON_MEDIA_TYPE)) }
    }

    private suspend inline fun <reified T> execute(
        method: String,
        path: String,
        params: Map<String, String>,
        http: OkHttpClient = client,
        applyMethod: (Request.Builder) -> Request.Builder,
    ): T {
        val requestBuilder = Request.Builder()
            .url(resolve(path, params))
            .header("X-Api-Key", apiKeyProvider())
        val request = applyMethod(requestBuilder).build()

        val answer = send(http, request, method, path)
        if (!answer.successful) {
            throw VaultApiError.forHttpStatus(answer.code, method, path, extractDetail(answer.text))
        }
        if (answer.text.isBlank()) {
            // No route in this client's surface returns an empty 204
            // body today; fail with a clear error rather than let
            // decodeFromString throw a confusing SerializationException
            // if one ever does.
            throw VaultApiError.Unknown("$method $path returned an empty body", answer.code)
        }
        return try {
            VaultJson.decodeFromString(answer.text)
        } catch (e: SerializationException) {
            throw VaultApiError.Unknown(
                "$method $path returned unparsable JSON", answer.code, cause = e,
            )
        }
    }

    /**
     * Best-effort: vault-api's error bodies are `{"detail": "..."}`
     * (FastAPI's `HTTPException`) — extract that string if present, else
     * fall back to the raw body text. Never throws: a malformed error body
     * must not hide the ORIGINAL error behind a parsing exception.
     */
    private fun extractDetail(text: String): String? {
        if (text.isBlank()) return null
        return try {
            val obj = VaultJson.parseToJsonElement(text).jsonObject
            when (val d = obj["detail"]) {
                null -> text
                is JsonPrimitive -> d.contentOrNull ?: d.toString()
                else -> d.toString()
            }
        } catch (_: Exception) {
            text
        }
    }
}
