package dev.steamvault.app.demo

import dev.steamvault.app.net.error.VaultApiError
import dev.steamvault.app.net.model.AboutOut
import dev.steamvault.app.net.model.OwnedGame
import dev.steamvault.app.net.model.OwnedGamesRelayOut
import dev.steamvault.app.net.model.PlayerSummariesRelayOut
import dev.steamvault.app.net.model.PlayerSummaryEntry
import dev.steamvault.app.net.model.BlockingJobOut
import dev.steamvault.app.net.model.CacheDeletionOut
import dev.steamvault.app.net.model.CacheSummaryOut
import dev.steamvault.app.net.model.StorageBalanceOut
import dev.steamvault.app.net.model.TopConsumerOut
import dev.steamvault.app.net.model.UnmappedDepotsOut
import dev.steamvault.app.net.model.ClientLoadOut
import dev.steamvault.app.net.model.ClientOut
import dev.steamvault.app.net.model.ClientPriorityOut
import dev.steamvault.app.net.model.DeleteMemberOut
import dev.steamvault.app.net.model.DeletePlanOut
import dev.steamvault.app.net.model.DeletedDepotOut
import dev.steamvault.app.net.model.KeptChildOut
import dev.steamvault.app.net.model.PlanMemberOut
import dev.steamvault.app.net.model.PlannedDepotOut
import dev.steamvault.app.net.model.GameDetail
import dev.steamvault.app.net.model.GameSummary
import dev.steamvault.app.net.model.GcJobRef
import dev.steamvault.app.net.model.HistoryDeleteOut
import dev.steamvault.app.net.model.JobControlOut
import dev.steamvault.app.net.model.JobDetail
import dev.steamvault.app.net.model.JobMoveOut
import dev.steamvault.app.net.model.JobSummary
import dev.steamvault.app.net.model.MappingEntry
import dev.steamvault.app.net.model.PrefillJobRef
import dev.steamvault.app.net.model.RepairDepotOut
import dev.steamvault.app.net.model.RepairOut
import dev.steamvault.app.net.model.ScheduleOut
import dev.steamvault.app.net.model.SettingInfoOut
import dev.steamvault.app.net.model.SettingsOut
import dev.steamvault.app.net.model.SkippedSharedDepotOut
import dev.steamvault.app.net.model.settingAsBooleanOrNull
import dev.steamvault.app.net.model.settingAsIntOrNull
import dev.steamvault.app.net.model.settingAsStringOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

/**
 * Demo mode's in-memory fixture data (WP APP-DEMO brief). The whole point of
 * this class -- mirroring `web/js/demo-data.js`'s module-level mutable state
 * exactly (see that file's own header) -- is that it is the ONLY place demo
 * data lives: no persistence, no network, reset to a fresh copy every time
 * [DemoState.fresh] is called (once per "enter demo mode" action in
 * [dev.steamvault.app.MainActivity], never reused across sessions -- WP
 * brief constraint 4: "re-entering must not carry stale state").
 *
 * **Shapes match the real API 1:1 by construction, not by convention.**
 * Every method below returns the SAME `@Serializable` data classes
 * [dev.steamvault.app.net.VaultApiClient]'s real endpoints return
 * (the `net/model` package) -- there is no separate "demo DTO" shape to drift from
 * the real one; adding a field to (say) [GameSummary] would fail to compile
 * here until this file's constructor call sites are updated too. This is a
 * stronger guarantee than a hand-checked "matches the docs" claim.
 *
 * **WP APP-FEAT-1 update:** the Library's owned games now come from the
 * vault's stored `steam_library_steamid` plus the relay for that id, both
 * vault-api-mediated, so this class now has a relay fixture
 * ([ownedGames]/[playerSummaries], [seedOwnedGames]) and the setting. The
 * paragraph below still holds for the device's own OpenID identity.
 *
 * **No Steam identity fixture on purpose (WP brief constraint 5:
 * "do not touch the credential store or the OpenID flow").** Demo mode
 * never builds a [dev.steamvault.app.net.VaultApiClient], so
 * [dev.steamvault.app.repo.SteamIdentityRepositoryImpl.ownedGames] already
 * fails closed on its own (`VaultRelayLibraryFetcher.requireClient` throws
 * `IllegalStateException` when there is no client) -- exactly the same
 * "vault-only view stays fully functional" path a real, never-connected
 * install takes today. Reusing that existing fail-closed behaviour, rather
 * than inventing a parallel Steam-relay fixture the way `web/js/demo-data.js`
 * has to (its identity model is entirely vault-api-mediated; this app's
 * OpenID sign-in is not), is what keeps this WP from ever touching identity
 * code at all. One consequence: the ADR-0010 "the two playtime fields are
 * absent by default" rule has no [dev.steamvault.app.net.model.OwnedGame]
 * surface in THIS fixture to violate -- there is no owned-games fixture,
 * full stop.
 *
 * Every job/game mutation is call-count driven ([tick]), never wall-clock --
 * same reasoning `web/js/demo-data.js`'s header gives ("demo mode needs no
 * timers of its own"). [tick] runs at the top of every jobs read
 * ([listJobSummaries]/[jobDetail]) so progress advances whether the caller
 * is polling `GET /v1/jobs` (Library/Downloads) or `GET /v1/jobs/{id}`
 * (the GC flow's own poll loop, `ui/detail/DetailController.kt`).
 */
class DemoState private constructor(
    private val games: MutableList<DemoGame>,
    private val jobs: MutableList<DemoJob>,
    private var clients: List<ClientOut>,
    /** WP AG-3: `GET /v1/schedule`'s `last_sweep_at` fixture, computed once
     * at [fresh] time (not on every [scheduleOut] call) so it reads as a
     * stable "42 minutes ago" for the lifetime of one demo session, the
     * same freshness posture [seedGames]/[seedJobs]/[seedClients] already
     * take for their own timestamps. */
    private val lastSweepAt: String,
    private val about: AboutOut,
    private val ownedGamesFixture: List<OwnedGame>,
) {
    private var nextJobId = (jobs.maxOfOrNull { it.id } ?: 900_099) + 1

    /** WP CAP-503-FIX-1b: job polls the client-priority hold still lasts
     * (0 = not holding); counted by [tick] like a job's ticksLeft. */
    private var holdPollsLeft = 0
    private var holdEndedAt: Instant? = null

    private fun holding(): Boolean = holdPollsLeft > 0

    /**
     * WP CAP-503-FIX-1b (web demo twin, on in the app's demo mode): add the
     * client-priority hold scenario ([seedHoldJobs]) -- a device loads
     * through the cache for [DEMO_HOLD_POLLS] job polls; the running seed
     * job was resumed during it by choice. While it holds no new job
     * starts; when it ends, the job paused for the device resumes and the
     * queue drains. [fresh] alone (tests) has no hold.
     */
    @Synchronized
    fun withClientHold(): DemoState {
        jobs.addAll(seedHoldJobs())
        jobs.find { it.id == 900_101 }?.clientOverride = true
        nextJobId = maxOf(nextJobId, (jobs.maxOfOrNull { it.id } ?: 900_099) + 1)
        holdPollsLeft = DEMO_HOLD_POLLS
        holdEndedAt = null
        return this
    }
    private val settingsOverrides = mutableMapOf<String, String>()

    // ---- games ------------------------------------------------------------

    @Synchronized
    fun listGameSummaries(): List<GameSummary> =
        games.map { game ->
            val own = ownFigure(game)
            game.toSummary().copy(
                group_size_bytes = groupSizeBytes(game),
                // WP CACHE-COMPLETE-1c (CACHE-COMPLETE-1a/1b fields).
                cache_complete_pct = own?.pct,
                cache_expected_bytes = own?.expectedBytes,
                cache_present_bytes = own?.presentBytes,
                cache_complete_checked_at = own?.checkedAt,
                cache_missing_chunks = own?.missingChunks,
            ).withGroupFields(groupFields(game))
        }

    @Synchronized
    fun gameDetail(appid: Int): GameDetail {
        val game = games.find { it.appid == appid }
            ?: throw VaultApiError.NotFound("no such app in the demo library", 404, "appid $appid not found")
        val own = ownFigure(game)
        return game.toDetail().copy(
            group_size_bytes = groupSizeBytes(game),
            cache_complete_pct = own?.pct,
            cache_expected_bytes = own?.expectedBytes,
            cache_present_bytes = own?.presentBytes,
            cache_complete_checked_at = own?.checkedAt,
            cache_missing_chunks = own?.missingChunks,
        ).let { detail ->
            val g = groupFields(game)
            detail.copy(
                group_cache_complete_pct = g.pct,
                group_cache_unmeasured_depots = g.unmeasuredDepots,
                group_cache_unmeasured_bytes = g.unmeasuredBytes,
            )
        }
    }

    private fun GameSummary.withGroupFields(g: DemoGroupFields): GameSummary = copy(
        group_cache_complete_pct = g.pct,
        group_cache_unmeasured_depots = g.unmeasuredDepots,
        group_cache_unmeasured_bytes = g.unmeasuredBytes,
    )

    /** WP CACHE-COMPLETE-1c: one row's `cache_complete_*` figure. */
    private data class DemoFigure(
        val pct: Int,
        val expectedBytes: Long,
        val presentBytes: Long,
        val missingChunks: Int,
        val checkedAt: String,
    )

    /** The seeded update check's time, three hours before the session
     * started (web demo `_demoCompletenessCheckedAt`). */
    private val seededCheckAt: String = Instant.now().minusSeconds(3 * 3_600L).toString()

    /** The row's own figure (api/README.md "Cache completeness"): null when
     * nothing is on disk or the figure is not known; `pct` floored. */
    private fun ownFigure(game: DemoGame): DemoFigure? {
        val size = game.depots.sumOf { it.sizeBytes }
        if (size <= 0L || game.completenessUnknown) return null
        val c = game.completeness
        val expected = c?.expectedBytes ?: size
        val present = c?.presentBytes ?: size
        return DemoFigure(
            pct = ((100L * present) / expected).toInt(),
            expectedBytes = expected,
            presentBytes = present,
            missingChunks = c?.missingChunks ?: 0,
            checkedAt = game.completenessCheckedAt ?: seededCheckAt,
        )
    }

    /** The group figure and its unmeasured part (WP GROUP-VERIFIED-1). */
    private data class DemoGroupFields(val pct: Int?, val unmeasuredDepots: Int, val unmeasuredBytes: Long)

    /**
     * `group_cache_complete_pct` (D9) and `group_cache_unmeasured_*` (WP
     * GROUP-VERIFIED-1), twin of the web demo's `demoGroupFields` (WP
     * ANDROID-DL-2): over the members with bytes on disk; the game itself is
     * strict (unknown -> group unknown), a package with no figure is left
     * out and reported as unmeasured (its depots and bytes); null on a
     * grouped row and with nothing on disk. Demo approximation (as on the
     * web): a depot shared inside the group is counted per member.
     */
    private fun groupFields(game: DemoGame): DemoGroupFields {
        val none = DemoGroupFields(null, 0, 0L)
        if (game.parentAppid != null) return none
        val members = (listOf(game) + games.filter { it.parentAppid == game.appid })
            .filter { m -> m.depots.sumOf { it.sizeBytes } > 0L }
        if (members.isEmpty()) return none
        var expected = 0L
        var present = 0L
        var measured = 0
        var unmeasuredDepots = 0
        var unmeasuredBytes = 0L
        for (m in members) {
            val f = ownFigure(m)
            if (f == null) {
                if (m === game) return none
                unmeasuredDepots += m.depots.size
                unmeasuredBytes += m.depots.sumOf { it.sizeBytes }
                continue
            }
            measured += 1
            expected += f.expectedBytes
            present += f.presentBytes
        }
        if (measured == 0) return none
        val pct = if (expected == 0L) 100 else ((100L * present) / expected).toInt()
        return DemoGroupFields(pct, unmeasuredDepots, unmeasuredBytes)
    }

    /** WP TOOL-APPS-2d: the server's `group_size_bytes` rule
     * (api/README.md "Content packages"): a top-level game's own depots plus
     * those of every game whose parent it is, each depot once; null for a
     * grouped game and when nothing is on disk. */
    private fun groupSizeBytes(game: DemoGame): Long? {
        if (game.parentAppid != null) return null
        val members = listOf(game) + games.filter { it.parentAppid == game.appid }
        val depots = members.flatMap { it.depots }.associateBy { it.depotid }
        return if (depots.isEmpty()) null else depots.values.sumOf { it.sizeBytes }
    }

    /**
     * WP ANDROID-RC21-1-TWINS: `GET /v1/cache/summary` (demo), read only by
     * the Expert panel's storage balance card. Every depot on disk once;
     * the balance is a port of the web demo's `demoStorageBalance`: a game
     * with an own figure counts as measured (its depots and its
     * expected/present bytes), every other depot on disk is unmeasured, the
     * demo has no unmapped depots, the residual is 0 by construction. Same
     * warning rule as the API (15 % or 50 GiB). No golden shows the card
     * (the Expert panel is in no screenshot).
     */
    @Synchronized
    fun cacheSummary(): CacheSummaryOut {
        val allDepots = LinkedHashMap<Int, Long>()
        for (g in games) for (d in g.depots) allDepots.putIfAbsent(d.depotid, d.sizeBytes)
        val onDisk = allDepots.values.sum()
        val measured = HashSet<Int>()
        var planned = 0L
        var present = 0L
        for (g in games) {
            val f = ownFigure(g) ?: continue
            val fresh = g.depots.filter { it.depotid !in measured }
            if (f.presentBytes >= f.expectedBytes) {
                val bytes = fresh.sumOf { it.sizeBytes }
                planned += bytes
                present += bytes
            } else if (fresh.size == g.depots.size) {
                planned += f.expectedBytes
                present += f.presentBytes
            }
            for (d in g.depots) measured.add(d.depotid)
        }
        var measuredDisk = 0L
        var unmeasured = 0L
        var unmeasuredDepots = 0L
        for ((depotid, bytes) in allDepots) {
            if (depotid in measured) {
                measuredDisk += bytes
            } else if (bytes > 0) {
                unmeasured += bytes
                unmeasuredDepots += 1
            }
        }
        val oldBuilds = maxOf(0L, measuredDisk - present)
        val unexplained = onDisk - present - oldBuilds - unmeasured
        val concern = oldBuilds + kotlin.math.abs(unexplained)
        val gib = 1_073_741_824.0
        val warning = onDisk > 0 && (concern > 0.15 * onDisk || concern > 50 * gib)
        // One decimal without a locale (demo code may not import java.util).
        fun oneDecimal(v: Double): String {
            val tenths = kotlin.math.round(v * 10).toLong()
            return "${tenths / 10}.${tenths % 10}"
        }
        val reason = if (warning) {
            "Old builds take ${oneDecimal(concern / gib)} GB " +
                "(${kotlin.math.round(100.0 * concern / onDisk).toLong()} % of ${oneDecimal(onDisk / gib)} GB on disk), " +
                "above the 15 % / 50.0 GB threshold. Garbage collection reclaims old builds; Auto-GC only cleans a game after its own prefill."
        } else {
            null
        }
        val consumers = games
            .map { g -> TopConsumerOut(appid = g.appid, name = g.name, size_bytes = g.depots.sumOf { it.sizeBytes }) }
            .filter { it.size_bytes > 0 }
            .sortedByDescending { it.size_bytes }
            .take(5)
        return CacheSummaryOut(
            total_bytes = onDisk,
            top_consumers = consumers,
            unmapped_depots = UnmappedDepotsOut(count = 0, size_bytes = 0),
            free_disk_bytes = 500_000_000_000,
            storage_balance = StorageBalanceOut(
                on_disk_bytes = onDisk,
                planned_bytes = planned,
                present_bytes = present,
                measured_depots = measured.count { it in allDepots }.toLong(),
                old_builds_bytes = oldBuilds,
                unmeasured_bytes = unmeasured,
                unmeasured_depots = unmeasuredDepots,
                unmapped_bytes = 0,
                unmapped_depots = 0,
                unexplained_bytes = unexplained,
                warning = warning,
                warning_reason = reason,
            ),
        )
    }

    @Synchronized
    fun mapping(): List<MappingEntry> =
        games.flatMap { game -> game.depots.map { MappingEntry(depotid = it.depotid, appid = game.appid) } }

    // ---- jobs ---------------------------------------------------------------

    @Synchronized
    fun listJobSummaries(limit: Int): List<JobSummary> {
        tick()
        return jobs.sortedByDescending { it.id }.take(limit).map { it.toSummary(queuePosition(it)) }
    }

    @Synchronized
    fun jobDetail(id: Int): JobDetail {
        tick()
        val job = jobs.find { it.id == id }
            ?: throw VaultApiError.NotFound("no such job in the demo library", 404, "job $id not found")
        return job.toDetail(queuePosition(job))
    }

    /**
     * Queued jobs in run order (D20, twin of web demo `_demoOrder`): jobs the
     * user moved first by their order stamp, the rest behind them by id.
     */
    private fun queuedInOrder(): List<DemoJob> =
        jobs.filter { it.status == STATUS_QUEUED }
            .sortedWith(compareBy<DemoJob> { it.queueOrder ?: Int.MAX_VALUE }.thenBy { it.id })

    /** 0-based place in the queue; `null` unless the job is queued. */
    private fun queuePosition(job: DemoJob): Int? =
        if (job.status != STATUS_QUEUED) null else queuedInOrder().indexOf(job).takeIf { it >= 0 }

    /** `POST /v1/jobs/{id}/move` in demo mode (same errors as the real API). */
    @Synchronized
    fun moveJob(id: Int, position: Int): JobMoveOut {
        val job = jobs.find { it.id == id }
            ?: throw VaultApiError.NotFound("no such job in the demo library", 404, "job $id not found")
        if (position < 0) {
            throw VaultApiError.Validation("invalid position", 422, "position must be an integer >= 0")
        }
        if (job.status != STATUS_QUEUED) {
            throw VaultApiError.Validation("job is not queued", 409, "Job $id is ${job.status}, only a queued job can be moved")
        }
        val ids = queuedInOrder().map { it.id }.toMutableList()
        ids.remove(id)
        ids.add(position.coerceIn(0, ids.size), id)
        ids.forEachIndexed { i, jid -> jobs.find { it.id == jid }?.queueOrder = i }
        return JobMoveOut(job_id = id, status = STATUS_QUEUED, outcome = "immediate", detail = "Moved.", queue_position = ids.indexOf(id))
    }

    @Synchronized
    fun enqueuePrefill(appids: List<Int>): List<PrefillJobRef> = appids.map { appid -> enqueueOnePrefill(appid) }

    /** `POST /v1/prefill/cached` (WP 4c-app's real contract) — only games
     * already `done` (on the cache) get requeued for a check, mirroring
     * `web/js/demo-data.js`'s `enqueuePrefillForAppid` reuse for this route. */
    @Synchronized
    fun enqueuePrefillCached(): List<PrefillJobRef> =
        games.filter { it.status == STATUS_DONE }.map { enqueueOnePrefill(it.appid) }

    /**
     * WP CACHE-COMPLETE-1c: `POST /v1/prefill/verify` ("Verify", "Complete
     * now", "Verify all"; api/README.md "Verify and complete"): flag
     * `needs_force` first, then the one enqueue with `POST /v1/prefill`'s
     * dedupe. The demo job re-measures on success ([finishPrefillJob]).
     */
    @Synchronized
    fun enqueueVerify(appids: List<Int>): List<PrefillJobRef> {
        if (appids.isEmpty()) {
            throw VaultApiError.Validation("appids must be a non-empty list", 422, "appids must be a non-empty list")
        }
        for (appid in appids) games.find { it.appid == appid }?.needsForce = true
        return appids.map { enqueueOnePrefill(it) }
    }

    private fun enqueueOnePrefill(appid: Int): PrefillJobRef {
        val existing = jobs.find { it.appid == appid && it.status in ACTIVE_JOB_STATUSES }
        if (existing != null) {
            return PrefillJobRef(appid = appid, job_id = existing.id, status = existing.status, deduplicated = true)
        }
        var game = games.find { it.appid == appid }
        if (game == null) {
            // WP APP-FIX-2 ("demo must mirror the API", docs/LEARNINGS.md WP
            // WEB-FIX-4): the real POST /v1/prefill inserts the apps row with
            // name = NULL (`INSERT OR IGNORE INTO apps (appid, status)`,
            // api/vault_api/jobs.py); only a depot mapping names it later.
            // Copying the owned title here would hide an "App <id>" bug the
            // real server shows. A never-filled row is needs_force = true.
            game = DemoGame(
                appid = appid,
                name = null,
                status = STATUS_IDLE,
                needsForce = true,
                depots = mutableListOf(),
                lastPrefillAt = null,
                lastManifestCheck = null,
                gcReclaimableBytes = 0L,
                gcHeldBackBytes = 0L,
            )
            games.add(game)
        }
        // WP CAP-503-FIX-1b: during the client-priority hold a new job waits
        // in the queue; the hold's end drains it ([tickHold]).
        val held = holding()
        val job = DemoJob(
            id = nextJobId++,
            appid = appid,
            type = "prefill",
            status = if (held) STATUS_QUEUED else STATUS_RUNNING,
            createdAt = nowIso(),
            startedAt = if (held) null else nowIso(),
            ticksLeft = PREFILL_TICKS,
        )
        jobs.add(job)
        if (!held) game.status = STATUS_RUNNING
        return PrefillJobRef(appid = appid, job_id = job.id, status = job.status, deduplicated = false)
    }

    /**
     * Nitpick fix (WP APP-DEMO review round 2): the real server refuses
     * pause/resume/cancel against a job that is not in the matching state
     * (a `409`, api/README.md "Job control") -- the original version of
     * this method accepted any action against any job, including a
     * terminal (`done`/`error`/already-`cancelled`) one, which is a shape
     * the real API cannot produce. Each branch below now guards on the
     * ONE prior status that action is valid from.
     */
    @Synchronized
    fun controlJob(id: Int, action: JobControlAction): JobControlOut {
        val job = jobs.find { it.id == id }
            ?: throw VaultApiError.NotFound("no such job in the demo library", 404, "job $id not found")
        return when (action) {
            JobControlAction.PAUSE -> {
                // WP CAP-503-FIX-1a: Pause on a job paused for a device turns
                // it into a manual pause (immediate), never a 409.
                if (job.status == STATUS_PAUSED && job.pauseReason == "client") {
                    job.pauseReason = "manual"
                    return JobControlOut(job_id = id, status = job.status, outcome = "immediate", detail = "now paused manually")
                }
                if (job.status != STATUS_RUNNING) {
                    throw VaultApiError.Validation("job is not running", 409, "job $id is '${job.status}', cannot pause")
                }
                job.status = STATUS_PAUSED
                job.pausedAt = nowIso()
                job.pauseReason = "manual" // WP CAP-503-FIX-1b: an operator's pause
                job.clientOverride = false // ends the override (CAP-503-FIX-1a)
                JobControlOut(job_id = id, status = job.status, outcome = "paused", detail = "paused on request")
            }
            JobControlAction.RESUME -> {
                if (job.status != STATUS_PAUSED) {
                    throw VaultApiError.Validation("job is not paused", 409, "job $id is '${job.status}', cannot resume")
                }
                job.status = STATUS_RUNNING
                job.pausedAt = null
                // WP CAP-503-FIX-1b: a Resume during the hold overrides it for
                // this job (operator Weg B).
                job.pauseReason = null
                job.clientOverride = holding()
                JobControlOut(job_id = id, status = job.status, outcome = "resumed", detail = "resumed on request")
            }
            JobControlAction.CANCEL -> {
                if (job.status !in ACTIVE_JOB_STATUSES) {
                    throw VaultApiError.Validation("job is not active", 409, "job $id is '${job.status}', cannot cancel")
                }
                job.status = STATUS_CANCELLED
                job.finishedAt = nowIso()
                games.find { it.appid == job.appid }?.let { if (it.status == STATUS_RUNNING) it.status = STATUS_IDLE }
                JobControlOut(job_id = id, status = job.status, outcome = "cancelled", detail = "cancelled on request")
            }
        }
    }

    /**
     * WP CAP-503-FIX-1b: `GET /v1/client-priority` in demo mode (web demo
     * twin). While the hold lasts: holding, a device -- the online demo
     * agent's address -- seen just now, resuming one idle gap (120 s) later,
     * named like the real route (as in "Loading now": the Clients page name,
     * else the agent's). After it: not holding, the last sighting one idle gap before the
     * end. Without [withClientHold]: never held.
     */
    @Synchronized
    fun clientPriority(): ClientPriorityOut {
        val now = Instant.ofEpochSecond(Instant.now().epochSecond) // whole seconds, like the API
        val held = holding()
        val lastSeen = if (held) now else holdEndedAt?.let { Instant.ofEpochSecond(it.epochSecond).minusSeconds(120L) }
        return ClientPriorityOut(
            enabled = true,
            holding = held,
            since = if (held) now.minusSeconds(90L).toString() else null,
            last_client_at = lastSeen?.toString(),
            resume_at = if (held) now.plusSeconds(120L).toString() else null,
            idle_gap_seconds = 120,
            clients = if (held) {
                listOf(ClientLoadOut(addr = DEMO_HOLD_ADDR, name = demoDeviceName(DEMO_HOLD_ADDR, clients, clientNames), miss_bytes_per_second = 9_400_000.0))
            } else {
                emptyList()
            },
            paused_job_ids = jobs.filter { it.status == STATUS_PAUSED && it.pauseReason == "client" }.map { it.id }.sorted(),
            override_job_ids = jobs.filter { it.clientOverride && (it.status == STATUS_QUEUED || it.status == STATUS_RUNNING) }.map { it.id }.sorted(),
        )
    }

    /** Advances every still-active job by one tick — see class kdoc. */
    private fun tick() {
        for (job in jobs) {
            if (job.status != STATUS_RUNNING || job.ticksLeft <= 0) continue
            job.ticksLeft -= 1
            if (job.ticksLeft > 0) continue
            when (job.type) {
                "prefill" -> finishPrefillJob(job)
                "gc" -> finishGcJob(job)
            }
        }
        tickHold() // WP CAP-503-FIX-1b
    }

    /** WP CAP-503-FIX-1b (web `tickDemoHold`): one job poll of the hold. When
     * it ends, the jobs paused for the device resume and the queue drains
     * (the demo runs jobs side by side). */
    private fun tickHold() {
        if (holdPollsLeft <= 0) return
        holdPollsLeft -= 1
        if (holdPollsLeft > 0) return
        holdEndedAt = Instant.now()
        for (job in jobs) {
            val resume = job.status == STATUS_PAUSED && job.pauseReason == "client"
            if (!resume && job.status != STATUS_QUEUED) continue
            if (resume) {
                job.pauseReason = null
                job.pausedAt = null
            }
            job.status = STATUS_RUNNING
            if (job.startedAt == null) job.startedAt = nowIso()
            if (job.type == "prefill") games.find { it.appid == job.appid }?.status = STATUS_RUNNING
        }
    }

    private fun finishPrefillJob(job: DemoJob) {
        job.status = STATUS_DONE
        job.finishedAt = nowIso()
        job.updated = 1
        job.upToDate = 0
        job.summaryParseOk = true
        job.logExcerpt = "[vault-api] worker claimed job ${job.id}\n" +
            "Downloading depot ${job.appid + 1} ...\n" +
            "Prefilled 1 app. Done."
        val game = games.find { it.appid == job.appid } ?: return
        game.status = STATUS_DONE
        game.needsForce = false
        game.lastPrefillAt = nowIso()
        game.updateAvailable = false // WP UPD-3: the newer build is now cached
        // WP CACHE-COMPLETE-1c: the worker re-measures after every successful
        // prefill. Missing chunks are fetched now; chunk files with the wrong
        // size stay (a forced run serves them as HITs, api/README.md
        // "Damaged chunks"), so a damaged-only figure does not change.
        if (game.completeness?.damagedOnly != true) game.completeness = null
        game.completenessUnknown = false
        game.completenessCheckedAt = nowIso()
        if (game.depots.isEmpty()) {
            game.depots.add(DemoDepot(depotid = game.appid + 1, shared = false, sizeBytes = 1_200_000_000L))
        }
    }

    private fun finishGcJob(job: DemoJob) {
        job.finishedAt = nowIso()
        job.status = STATUS_DONE
        val game = games.find { it.appid == job.appid }
        val wouldDeleteBytes = game?.gcReclaimableBytes ?: 0L
        val heldBackBytes = game?.gcHeldBackBytes ?: 0L
        job.logExcerpt = if (job.gcExecute == true) {
            job.summaryParseOk = true
            "GC totals (EXECUTED): chunks_removed=1 bytes_freed=$wouldDeleteBytes " +
                "held_back=1 (${heldBackBytes} bytes) total_bytes_freed=$wouldDeleteBytes"
        } else {
            job.summaryParseOk = true
            "GC totals (DRY RUN): would_delete=1 ($wouldDeleteBytes bytes) held_back=1 (${heldBackBytes} bytes)"
        }
        if (job.gcExecute == true) {
            game?.gcReclaimableBytes = 0L
        }
    }

    // ---- cache / gc -----------------------------------------------------------

    @Synchronized
    fun deleteCache(appid: Int): CacheDeletionOut {
        val game = games.find { it.appid == appid }
            ?: throw VaultApiError.NotFound("no such app in the demo library", 404, "appid $appid not found")

        val deleted = mutableListOf<DeletedDepotOut>()
        val skipped = mutableListOf<SkippedSharedDepotOut>()
        var freed = 0L
        // Deletion always clears THIS game's own cache membership for every
        // depot it lists (api/README.md "Per-game deletion": "deletion
        // clears cache content, not mapping rows") -- a depot only ends up
        // in `skipped` (informational: bytes were NOT double-freed because
        // another still-cached game holds the same physical chunk) rather
        // than `deleted`, never kept on THIS game's own list either way.
        // ADR-0003's protection is about the underlying chunk files, not
        // about whether the game that just deleted still "has" the depot.
        for (depot in game.depots) {
            val coOwners = games.filter { it.appid != appid && it.depots.any { d -> d.depotid == depot.depotid } }
            if (depot.shared && coOwners.isNotEmpty()) {
                skipped.add(SkippedSharedDepotOut(depotid = depot.depotid, shared_with = coOwners.map { it.appid }))
            } else {
                deleted.add(DeletedDepotOut(depotid = depot.depotid, size_bytes_freed = depot.sizeBytes))
                freed += depot.sizeBytes
            }
        }
        game.depots.clear()
        game.status = STATUS_IDLE
        game.needsForce = true
        return CacheDeletionOut(
            appid = appid,
            deleted_depots = deleted,
            skipped_shared = skipped,
            failed = emptyList(),
            total_bytes_freed = freed,
        )
    }

    // ---- grouped delete (WP TOOL-APPS-2d; api/README.md "Grouped delete") ----
    // Same contract as the real routes: the set is the game plus every child
    // whose OWN type is a package type; other children are kept and
    // reported; members never protect each other's depots, a depot another
    // game outside the set still lists is kept, as the plain delete above.

    private fun groupMembers(appid: Int): Pair<List<DemoGame>, List<KeptChildOut>> {
        val game = games.find { it.appid == appid }
            ?: throw VaultApiError.NotFound("no such app in the demo library", 404, "appid $appid not found")
        val children = games.filter { it.parentAppid == appid && it.appid != appid }
        val packages = children.filter { it.appType in DEMO_PACKAGE_TYPES }
        val kept = children.filter { it.appType !in DEMO_PACKAGE_TYPES }.map {
            KeptChildOut(
                appid = it.appid,
                name = it.name,
                app_type = it.appType,
                reason = if (it.appType == null) "type_unknown" else "not_a_package_type",
            )
        }
        return (listOf(game) + packages) to kept
    }

    @Synchronized
    fun deletePlan(appid: Int): DeletePlanOut {
        val (members, kept) = groupMembers(appid)
        val memberIds = members.map { it.appid }.toSet()
        val owners = LinkedHashMap<Int, MutableList<Int>>()
        val sizes = HashMap<Int, Long>()
        for (m in members) for (d in m.depots) {
            owners.getOrPut(d.depotid) { mutableListOf() }.add(m.appid)
            sizes[d.depotid] = d.sizeBytes
        }
        if (owners.isEmpty()) {
            throw VaultApiError.NotFound(
                "nothing to delete",
                404,
                "App $appid and its content packages have no depot mappings, so there is nothing to delete.",
            )
        }
        val deleteDepots = mutableListOf<PlannedDepotOut>()
        val skipped = mutableListOf<SkippedSharedDepotOut>()
        for ((depotid, depotOwners) in owners.entries.sortedBy { it.key }) {
            val outside = games.filter { it.appid !in memberIds && it.depots.any { d -> d.depotid == depotid } }
            if (outside.isNotEmpty()) {
                skipped.add(SkippedSharedDepotOut(depotid = depotid, shared_with = outside.map { it.appid }.sorted()))
            } else {
                deleteDepots.add(PlannedDepotOut(depotid = depotid, size_bytes = sizes[depotid], owners = depotOwners.sorted()))
            }
        }
        return DeletePlanOut(
            appid = appid,
            with_packages = true,
            members = members.mapIndexed { i, m ->
                PlanMemberOut(
                    appid = m.appid,
                    role = if (i == 0) "parent" else "package",
                    name = m.name,
                    app_type = m.appType,
                    depot_ids = m.depots.map { it.depotid }.sorted(),
                )
            },
            kept_children = kept,
            delete_depots = deleteDepots,
            skipped_shared = skipped,
            total_bytes = deleteDepots.sumOf { it.size_bytes ?: 0L },
            blocked_by = jobs.filter { it.appid in memberIds && it.status in ACTIVE_JOB_STATUSES }.map {
                BlockingJobOut(appid = it.appid, job_id = it.id, type = it.type, status = it.status)
            },
        )
    }

    @Synchronized
    fun deleteCacheWithPackages(appid: Int, confirmed: List<Int>): CacheDeletionOut {
        val plan = deletePlan(appid)
        val serverMembers = plan.members.map { it.appid }.sorted()
        if (confirmed.toSet() != serverMembers.toSet()) {
            throw VaultApiError.Validation(
                "DELETE /v1/cache/$appid failed: 409",
                409,
                "{\"message\":\"The apps this delete would remove differ from the confirmed list.\"," +
                    "\"server_members\":$serverMembers,\"confirmed_members\":${confirmed.toSet().sorted()}}",
            )
        }
        val blocked = plan.blocked_by.firstOrNull()
        if (blocked != null) {
            throw VaultApiError.Validation(
                "DELETE /v1/cache/$appid failed: 409",
                409,
                "Prefill job ${blocked.job_id} for app ${blocked.appid} is ${blocked.status}.",
            )
        }
        val deletedIds = plan.delete_depots.map { it.depotid }.toSet()
        for (member in plan.members) {
            val game = games.first { it.appid == member.appid }
            if (game.depots.isEmpty() && member.role == "package") continue
            game.depots.removeAll { it.depotid in deletedIds }
            if (member.role == "parent" || member.depot_ids.any { it in deletedIds }) {
                game.status = STATUS_IDLE
                game.lastPrefillAt = null
                game.needsForce = true
            }
        }
        return CacheDeletionOut(
            appid = appid,
            deleted_depots = plan.delete_depots.map { DeletedDepotOut(depotid = it.depotid, size_bytes_freed = it.size_bytes ?: 0L) },
            skipped_shared = plan.skipped_shared,
            failed = emptyList(),
            total_bytes_freed = plan.total_bytes,
            with_packages = true,
            members = plan.members.map {
                DeleteMemberOut(
                    appid = it.appid,
                    role = it.role,
                    name = it.name,
                    app_type = it.app_type,
                    deleted_depots = it.depot_ids.filter { d -> d in deletedIds },
                )
            },
            kept_children = plan.kept_children,
        )
    }

    @Synchronized
    fun gc(appid: Int, execute: Boolean): GcJobRef {
        if (games.none { it.appid == appid }) {
            throw VaultApiError.NotFound("no such app in the demo library", 404, "appid $appid not found")
        }
        // WP CAP-503-FIX-1b: a queued GC job waits during the hold too (Weg A).
        val held = holding()
        val job = DemoJob(
            id = nextJobId++,
            appid = appid,
            type = "gc",
            status = if (held) STATUS_QUEUED else STATUS_RUNNING,
            createdAt = nowIso(),
            startedAt = if (held) null else nowIso(),
            ticksLeft = GC_TICKS,
            gcExecute = execute,
        )
        jobs.add(job)
        return GcJobRef(
            appid = appid,
            job_id = job.id,
            status = job.status,
            type = "gc",
            mode = if (execute) "execute" else "dry_run",
            execute = execute,
            deduplicated = false,
        )
    }

    /**
     * WP ANDROID-DL-2: `POST /v1/cache/{appid}/repair` in demo mode (twin of
     * the web demo route, WP CACHE-REPAIR-UI-1). Demo approximation: the
     * damaged-only game's missing bytes stand for its wrong-size files, one
     * file per started MiB, all in its first depot. Execute "deletes" them
     * (present drops, missing grows), flags needs_force and queues the
     * forced run, which completes the figure like any run with missing
     * chunks ([finishPrefillJob]). Same 404 / 409 / 422 as the real route.
     */
    @Synchronized
    fun repair(appid: Int, execute: Boolean): RepairOut {
        val game = games.find { it.appid == appid }
            ?: throw VaultApiError.NotFound("no such app in the demo library", 404, "Unknown appid $appid -- vault-api tracks no such app.")
        if (game.depots.isEmpty()) {
            throw VaultApiError.NotFound("nothing to repair", 404, "App $appid has no depot mappings, so there is nothing to repair.")
        }
        val c = game.completeness
        val damagedBytes = if (c != null && c.damagedOnly) c.expectedBytes - c.presentBytes else 0L
        val damagedChunks = ((damagedBytes + REPAIR_CHUNK_BYTES - 1) / REPAIR_CHUNK_BYTES).toInt()
        val depotid = game.depots.first().depotid
        val out = RepairOut(
            appid = appid,
            mode = if (execute) "execute" else "dry-run",
            execute = execute,
            damaged_chunks = damagedChunks,
            damaged_bytes = damagedBytes,
            depots = if (damagedChunks > 0) {
                listOf(RepairDepotOut(depotid, "7340032000000000000", damagedChunks, damagedBytes))
            } else {
                emptyList()
            },
            unreadable_depots = emptyList(),
            exceeds_cap = damagedChunks > REPAIR_MAX_FILES,
            max_files = REPAIR_MAX_FILES,
        )
        if (damagedChunks == 0 || c == null) return out
        val active = jobs.find { it.appid == appid && it.status in ACTIVE_JOB_STATUSES }
        if (active != null) {
            // The real client's path for a 409 (VaultApiError.forHttpStatus).
            throw VaultApiError.forHttpStatus(
                409,
                "POST",
                "/v1/cache/$appid/repair",
                "Job ${active.id} for app $appid is ${active.status}; repairing chunk files under an active job would race it. " +
                    "Retry once it has finished (poll GET /v1/jobs/{id}).",
            )
        }
        if (!execute) return out
        if (out.exceeds_cap) {
            throw VaultApiError.Validation(
                "too many damaged files",
                422,
                "$damagedChunks damaged chunk files exceed the repair cap of $REPAIR_MAX_FILES; nothing was deleted.",
            )
        }
        // Re-measured like the real route: the deleted files are now missing,
        // so the forced run fetches them.
        game.completeness = DemoCompleteness(c.expectedBytes, maxOf(0L, c.presentBytes - damagedBytes), damagedChunks)
        game.needsForce = true
        val ref = enqueueOnePrefill(appid)
        return out.copy(
            removed_chunks = damagedChunks,
            removed_bytes = damagedBytes,
            job_id = ref.job_id,
            job_status = ref.status,
            job_deduplicated = ref.deduplicated,
        )
    }

    // ---- clients ------------------------------------------------------------

    @Synchronized
    fun clientsOut(): List<ClientOut> = clients

    /** Operator-set names by address (WP D15-NAMES; the server's
     * `client_names`), seeded from [DEMO_CLIENT_NAMES]. */
    private val clientNames: MutableMap<String, String> = DEMO_CLIENT_NAMES.toMutableMap()

    /**
     * `DELETE /v1/clients/{client_id}` (demo, WP ANDROID-GAPS-1; web
     * `demo-data.js::handleDeleteClient`): the PC is gone from the list, and
     * an id with nothing stored is the server's own 404. No agent runs in
     * demo mode, so a removed PC stays removed for this demo session.
     */
    @Synchronized
    fun removeClient(clientId: String) {
        val before = clients.size
        clients = clients.filter { it.client_id != clientId }
        if (clients.size == before) {
            throw VaultApiError.NotFound("no such client in the demo", 404, "Unknown client_id '$clientId'")
        }
    }

    /** `PUT /v1/client-names/ip/{addr}` (demo): trimmed, 1-40 characters;
     * the real server's full character rule is not repeated here. */
    @Synchronized
    fun setClientName(addr: String, name: String) {
        val value = name.trim()
        if (value.isEmpty() || value.codePointCount(0, value.length) > DEMO_MAX_NAME_LENGTH) {
            throw VaultApiError.Validation("invalid name", 422, "Name must be 1-$DEMO_MAX_NAME_LENGTH characters after trimming.")
        }
        clientNames[addr] = value
    }

    /** `DELETE /v1/client-names/ip/{addr}` (demo): the server's own 404 when none is stored. */
    @Synchronized
    fun clearClientName(addr: String) {
        if (clientNames.remove(addr) == null) {
            throw VaultApiError.NotFound("no name stored in the demo", 404, "No name stored for '$addr'")
        }
    }

    /**
     * `DELETE /v1/history?scope=` (demo, web `demo-data.js::handleDeleteHistory`):
     * finished jobs (done, error, cancelled) go, all of them or those
     * finished more than 30 days ago. The demo's traffic figures are
     * synthetic and not stored, so they do not change (0 rows).
     */
    @Synchronized
    fun deleteHistory(scope: String): HistoryDeleteOut {
        if (scope != "all" && scope != "older-than-30d") {
            throw VaultApiError.Validation("invalid scope", 422, "scope must be one of all, older-than-30d")
        }
        val now = Instant.now()
        val cutoff = if (scope == "all") null else now.minusSeconds(30 * 86_400L)
        val before = jobs.size
        jobs.removeAll { job ->
            if (job.status !in TERMINAL_JOB_STATUSES) return@removeAll false
            if (cutoff == null) return@removeAll true
            val at = job.finishedAt ?: job.startedAt ?: job.createdAt
            Instant.parse(at).isBefore(cutoff)
        }
        return HistoryDeleteOut(scope = scope, cutoff = cutoff?.toString(), jobs_deleted = before - jobs.size)
    }

    // ---- traffic (WP D15d) ----------------------------------------------------

    /**
     * What [DemoTrafficRepository] builds its synthetic statistics from: the
     * running jobs, the games (names, installed_on) and the agents. Unlike
     * [listJobSummaries] this does NOT tick the job simulation -- the
     * statistics poll must not make the demo's downloads finish faster.
     */
    @Synchronized
    fun trafficSnapshot(): DemoTrafficSnapshot = DemoTrafficSnapshot(
        runningJobs = jobs.filter { it.status == STATUS_RUNNING }.map { it.toSummary() },
        games = listGameSummaries(),
        agents = clients,
        names = clientNames.toMap(),
    )

    /** `GET /v1/jobs?range=` in demo mode: the newest [limit] jobs, without a
     * tick (see [trafficSnapshot]). The range itself is applied by the
     * screen, the same way it treats a server that ignores `range`. */
    @Synchronized
    fun jobHistory(limit: Int): List<JobSummary> =
        jobs.sortedByDescending { it.id }.take(limit).map { it.toSummary(queuePosition(it)) }

    // ---- about (WP APP-FEAT-2) ------------------------------------------------

    @Synchronized
    fun aboutOut(): AboutOut = about

    // ---- Steam relay for an explicit SteamID64 (WP APP-FEAT-1) ----------------

    /**
     * `GET /v1/steam/owned-games` -- mirrors the real route's input check
     * (`422` for a steamid that is not a valid SteamID64) and answers with
     * the fictional [seedOwnedGames] list for any valid id. The demo has no
     * relay-key concept (Android has no key UI), so it never answers `409`.
     */
    @Synchronized
    fun ownedGames(steamId64: String): OwnedGamesRelayOut {
        requireDemoSteamId(steamId64)
        return OwnedGamesRelayOut(configured = true, game_count = ownedGamesFixture.size, games = ownedGamesFixture)
    }

    @Synchronized
    fun playerSummaries(steamId64: String): PlayerSummariesRelayOut {
        requireDemoSteamId(steamId64)
        return PlayerSummariesRelayOut(
            configured = true,
            players = listOf(PlayerSummaryEntry(steamid = steamId64, personaname = "vaultkeeper_demo", personastate = 1)),
        )
    }

    private fun requireDemoSteamId(steamId64: String) {
        if (!isDemoValidSteamId64(steamId64)) {
            throw VaultApiError.Validation("invalid steamid", 422, "steamid must be a SteamID64 (17 digits)")
        }
    }

    // ---- settings (ADR-0009 db > env > default precedence) ------------------

    @Synchronized
    /** `server_version` as the web demo reports it (`demo-data.js`
     * `DEMO_SERVER_VERSION`), so the Clients page's agents tile reads
     * "all match the server" like the web demo (WP ANDROID-REDESIGN-1a). */
    fun settingsOut(): SettingsOut = SettingsOut(readonly = false, settings = describeSettings(), server_version = DEMO_SERVER_VERSION)

    @Synchronized
    fun patchSettings(updates: Map<String, JsonElement?>): SettingsOut {
        for ((key, value) in updates) {
            val spec = SETTINGS_SPECS[key]
                ?: throw VaultApiError.Validation("unknown setting", 422, "'$key': unknown setting key")
            if (spec.envOnly) {
                throw VaultApiError.Validation("environment-only setting", 422, "'$key': this key is environment-only")
            }
            if (value == null || value is JsonNull) {
                settingsOverrides.remove(key)
            } else {
                val raw = rawTextOf(value)
                // Mirrors config.parse_steam_library_steamid (WP API-FEAT-1):
                // trimmed, blank = explicitly not set, otherwise a SteamID64.
                if (key == STEAM_LIBRARY_STEAMID_KEY && raw.trim().isNotEmpty() && !isDemoValidSteamId64(raw.trim())) {
                    throw VaultApiError.Validation(
                        "invalid setting",
                        422,
                        "'$key': must be a SteamID64: exactly 17 ASCII digits in the individual-account range; " +
                            "blank (or null over the API) clears it",
                    )
                }
                settingsOverrides[key] = if (key == STEAM_LIBRARY_STEAMID_KEY) raw.trim() else raw
            }
        }
        return settingsOut()
    }

    private fun rawTextOf(value: JsonElement): String = when (value) {
        is kotlinx.serialization.json.JsonArray -> value.joinToString(",") { (it as? JsonPrimitive)?.content.orEmpty() }
        is JsonPrimitive -> value.content
        else -> ""
    }

    // ---- schedule (WP AG-3) ---------------------------------------------------

    /**
     * `GET /v1/schedule` fixture — mirrors `web/js/demo-data.js`'s
     * `handleGetSchedule()` decision, not merely its numbers: `last_sweep_*`/
     * `next_eligible_at` are a static, plausible fixture (this demo model
     * has no real scheduler tick to derive them from, same posture
     * [seedJobs]'s hand-authored history already takes), but
     * `sweep_include_cached`/`sweep_cached_gc_risk` are NOT static — both
     * are derived from [describeSettings]'s live result, so toggling
     * "Include cached games" or "Auto-GC" in the Settings screen and
     * re-fetching `/v1/schedule` (which [dev.steamvault.app.ui.settings.SettingsController.save]
     * does after every successful PATCH) reflects the change immediately.
     * `sweep_cached_gc_risk` is computed with the EXACT SAME formula as
     * `vault_api/scheduler.py::cached_sweep_gc_risk`
     * (`sweep_include_cached && auto_gc != "execute"`) — this is the ONE
     * place in this demo model allowed to restate that formula, mirroring
     * the real server's one place. `DemoScheduleContractTest` pins this
     * formula with the full six-combination truth table plus a named
     * mutation pin (both ported from `web/tests/demo-data-schedule.test.js`),
     * not merely trusted.
     *
     * **Round 2 correction (B4) — the defaults below MIRROR
     * `api/vault_api/config.py`'s real shipped values
     * ([CONFIG_DEFAULT_SWEEP_INCLUDE_CACHED] = `true`,
     * [CONFIG_DEFAULT_AUTO_GC] = `"execute"`, ADR-0014), which means a
     * FRESH demo session reports `sweep_cached_gc_risk = false` and shows
     * NO warning out of the box — exactly what a fresh real vault reports
     * today. The previous version of this kdoc claimed "the shipped
     * defaults already produce it," which was true only because this
     * fixture's `auto_gc` default was still the pre-ADR-0014 `"off"` — a
     * twin-fixture drift `DemoConfigDefaultsDriftTest` now guards against
     * (`docs/LEARNINGS.md`: "twin config files need twin pins"). The
     * risk-warning state is still screenshottable in the demo: flip
     * "Include cached games" to Include and Auto-GC to Off or Dry run in
     * the Settings screen, and re-fetching `/v1/schedule` reflects that
     * immediately — it is simply no longer the FIRST thing a fresh session
     * shows.** Everything downstream (`ui/settings/logic/
     * SchedulePresentation.kt`) only ever reads this already-computed
     * field, never recomputes it (docs/LEARNINGS.md: "two call sites
     * computing the same domain predicate WILL diverge").
     */
    @Synchronized
    fun scheduleOut(): ScheduleOut {
        val effective = describeSettings().associate { it.key to it.effective }
        val window = effective["schedule_window"]?.settingAsStringOrNull()
        val sweepIncludeCached = effective["sweep_include_cached"]?.settingAsBooleanOrNull() ?: false
        val autoGc = effective["auto_gc"]?.settingAsStringOrNull()
        return ScheduleOut(
            enabled = !window.isNullOrBlank(),
            window = window,
            overnight = false,
            interval_minutes = effective["schedule_interval_minutes"]?.settingAsIntOrNull() ?: 180,
            client_stale_days = effective["schedule_client_stale_days"]?.settingAsIntOrNull() ?: 7,
            server_timezone = "UTC+00:00",
            last_sweep_at = lastSweepAt,
            last_sweep_targets = DEMO_LAST_SWEEP_TARGETS,
            last_sweep_enqueued = DEMO_LAST_SWEEP_ENQUEUED,
            next_eligible_at = null,
            sweep_include_cached = sweepIncludeCached,
            sweep_cached_gc_risk = sweepIncludeCached && autoGc != "execute",
        )
    }

    private fun describeSettings(): List<SettingInfoOut> {
        val overridable = SETTINGS_SPECS.values.filter { !it.envOnly }.map { spec ->
            val override = settingsOverrides[spec.key]
            val (effective, source) = when {
                override != null -> spec.parse(override) to "db"
                spec.env != null -> spec.env to "env"
                else -> spec.default to "default"
            }
            SettingInfoOut(
                key = spec.key,
                effective = effective,
                source = source,
                fallback = spec.env ?: spec.default,
                applies = spec.applies,
                env_only = false,
            )
        }
        val envOnly = SETTINGS_SPECS.values.filter { it.envOnly }.map { spec ->
            SettingInfoOut(
                key = spec.key,
                effective = spec.default,
                source = "env",
                fallback = spec.default,
                applies = spec.applies,
                env_only = true,
            )
        }
        return overridable + envOnly
    }

    companion object {
        internal const val STATUS_DONE = "done"
        internal const val STATUS_IDLE = "idle"
        internal const val STATUS_QUEUED = "queued"
        internal const val STATUS_RUNNING = "running"
        internal const val STATUS_ERROR = "error"
        internal const val STATUS_PAUSED = "paused"
        internal const val STATUS_CANCELLED = "cancelled"

        /** WP CAP-503-FIX-1b: the demo's loading device (demo-livingroom-pc). */
        private const val DEMO_HOLD_ADDR = "10.0.0.42"

        /** WP CAP-503-FIX-1b (web `DEMO_HOLD_POLLS`): job polls the hold lasts. */
        internal const val DEMO_HOLD_POLLS = 6
        private val ACTIVE_JOB_STATUSES = setOf(STATUS_RUNNING, STATUS_PAUSED, STATUS_QUEUED)

        /** What "Delete history" removes (api/vault_api/history.py). */
        private val TERMINAL_JOB_STATUSES = setOf(STATUS_DONE, STATUS_ERROR, STATUS_CANCELLED)

        /** The server's `client_names.MAX_NAME_LENGTH`. */
        private const val DEMO_MAX_NAME_LENGTH = 40

        /** The server's package types (api/README.md "Grouped delete"). */
        private val DEMO_PACKAGE_TYPES = setOf("dlc", "config", "music", "video", "demo")
        private const val PREFILL_TICKS = 2

        /** WP ANDROID-DL-2: the demo's repair rules (web demo route): one
         * damaged file per started MiB, the server's cap of 2000 files. */
        private const val REPAIR_CHUNK_BYTES = 1_048_576L
        private const val REPAIR_MAX_FILES = 2000
        private const val GC_TICKS = 1

        /** WP AG-3 `GET /v1/schedule` fixture — a plausible, static
         * "last sweep" result (mirrors `web/js/demo-data.js`'s
         * `DEMO_LAST_SWEEP`; a non-zero, non-null pair so the demo exercises
         * `sweepTargetsMessage`'s "have real counts" branch, not the
         * never-ran/started-no-result ones). */
        private const val DEMO_LAST_SWEEP_TARGETS = 3
        private const val DEMO_LAST_SWEEP_ENQUEUED = 1
        private const val DEMO_LAST_SWEEP_AGO_SECONDS = 42L * 60L

        private fun nowIso(): String = Instant.now().toString()

        /** A brand-new, unmutated fixture set — call once per "enter demo
         * mode" action, never reused across sessions (WP brief constraint 4). */
        fun fresh(): DemoState = DemoState(
            (seedGames() + seedContentPackageGroup()).toMutableList(),
            seedJobs(),
            seedClients(),
            Instant.now().minusSeconds(DEMO_LAST_SWEEP_AGO_SECONDS).toString(),
            seedAbout(),
            seedOwnedGames(),
        )
    }
}

enum class JobControlAction { PAUSE, RESUME, CANCEL }

/** Env-only value pinned to demo mode's own SharedPreferences-free posture
 * (there is no real env for a demo session to read) — mirrors
 * `web/js/demo-data.js`'s `ENV_ONLY_DEMO`. */
private data class DemoSettingSpec(
    val key: String,
    val default: JsonElement,
    val env: JsonElement?,
    val applies: String,
    val envOnly: Boolean = false,
    val parse: (String) -> JsonElement = { JsonPrimitive(it) },
)

private val WEBHOOK_EVENTS_ALL = listOf(
    "job.done",
    "job.error",
    "job.cancelled",
    "client.bypass_suspected",
    "client.bypass_resolved",
)

/**
 * WP AG-3 round 2 fix (B4): the single source of truth this fixture's
 * `auto_gc`/`sweep_include_cached` defaults are built from, mirroring
 * `api/vault_api/config.py`'s real shipped `DEFAULT_AUTO_GC`/
 * `DEFAULT_SWEEP_INCLUDE_CACHED` (ADR-0014) — same exported-constant
 * pattern `web/js/demo-data.js`'s `CONFIG_DEFAULT_AUTO_GC`/
 * `CONFIG_DEFAULT_SWEEP_INCLUDE_CACHED` already establishes, kept
 * `internal` (not `private`) specifically so `DemoConfigDefaultsDriftTest`
 * can read config.py's real text and compare against these Kotlin values
 * directly, instead of two independently-typed literals that could drift
 * apart silently (`docs/LEARNINGS.md`: "twin config files need twin
 * pins").
 */
internal const val CONFIG_DEFAULT_AUTO_GC = "execute"

/** The web demo's server version (`web/js/demo-data.js` `DEMO_SERVER_VERSION`). */
internal const val DEMO_SERVER_VERSION = "0.1.0"

private const val STEAM_LIBRARY_STEAMID_KEY = "steam_library_steamid"

private const val STEAM_ID64_BASE = 76561197960265728L

/**
 * The demo's own SteamID64 check, the same rule as
 * `net/steam/SteamId64.validate` and the server's `valid_steamid64`: exactly
 * 17 ASCII digits in the individual-account range. Restated here because
 * demo code may not import `net.steam` (DemoModeImportAllowlistTest);
 * `DemoAppFeat2Test` (its TWIN PIN test) checks it against `SteamId64.validate` on the same
 * inputs so the two cannot drift (the twin-pin rule).
 */
internal fun isDemoValidSteamId64(value: String): Boolean {
    if (value.length != 17 || value.any { it !in '0'..'9' }) return false
    val parsed = value.toLongOrNull() ?: return false
    return parsed in STEAM_ID64_BASE..(STEAM_ID64_BASE + 0xFFFFFFFFL)
}
internal const val CONFIG_DEFAULT_SWEEP_INCLUDE_CACHED = true

private val SETTINGS_SPECS: Map<String, DemoSettingSpec> = listOf(
    DemoSettingSpec("vault_name", default = JsonPrimitive(""), env = JsonPrimitive("steamhangar-demo"), applies = "restart-required"),
    DemoSettingSpec("schedule_window", default = JsonNull, env = JsonPrimitive("22:00-06:00"), applies = "next_sweep"),
    DemoSettingSpec(
        "schedule_interval_minutes",
        default = JsonPrimitive(180),
        env = JsonPrimitive(180),
        applies = "next_sweep",
        parse = { it.toIntOrNull()?.let { n -> JsonPrimitive(n) } ?: JsonPrimitive(180) },
    ),
    DemoSettingSpec(
        "schedule_client_stale_days",
        default = JsonPrimitive(7),
        env = JsonPrimitive(7),
        applies = "next_sweep",
        parse = { it.toIntOrNull()?.let { n -> JsonPrimitive(n) } ?: JsonPrimitive(7) },
    ),
    // B4 fix: was JsonPrimitive("off") for both -- the pre-ADR-0014 value.
    // config.py's real DEFAULT_AUTO_GC is "execute" (ADR-0014); this
    // fixture must mirror it, not the value that predates the flip.
    DemoSettingSpec(
        "auto_gc",
        default = JsonPrimitive(CONFIG_DEFAULT_AUTO_GC),
        env = JsonPrimitive(CONFIG_DEFAULT_AUTO_GC),
        applies = "immediately",
    ),
    // ADR-0014 (WP SWEEP-1): config.py's real DEFAULT_SWEEP_INCLUDE_CACHED
    // is true. Combined with auto_gc's real "execute" default above,
    // scheduleOut()'s sweep_cached_gc_risk is FALSE on a fresh session --
    // matching a fresh real vault exactly (see DemoState.scheduleOut()'s
    // own kdoc for how to reach the risk-warning state in the demo
    // regardless). web/js/demo-data.js's own comment: default and env are
    // deliberately identical for this key in the demo fixture.
    DemoSettingSpec(
        "sweep_include_cached",
        default = JsonPrimitive(CONFIG_DEFAULT_SWEEP_INCLUDE_CACHED),
        env = JsonPrimitive(CONFIG_DEFAULT_SWEEP_INCLUDE_CACHED),
        applies = "next_sweep",
        parse = { raw -> JsonPrimitive(raw.trim().lowercase() in setOf("true", "yes", "on", "1")) },
    ),
    DemoSettingSpec("webhook_url", default = JsonPrimitive(""), env = JsonPrimitive(""), applies = "restart-required"),
    DemoSettingSpec(
        "webhook_events",
        default = kotlinx.serialization.json.JsonArray(WEBHOOK_EVENTS_ALL.map { JsonPrimitive(it) }),
        env = kotlinx.serialization.json.JsonArray(WEBHOOK_EVENTS_ALL.map { JsonPrimitive(it) }),
        applies = "restart-required",
        parse = { raw ->
            kotlinx.serialization.json.JsonArray(
                raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) },
            )
        },
    ),
    // WP APP-FEAT-1 (mirrors WP API-FEAT-1's `steam_library_steamid`): blank
    // by default, like a fresh real vault (VAULT_STEAM_LIBRARY_STEAMID unset
    // -> source "default"). Set it in the demo's Settings to see the
    // owned-games merge in the Library. A JSON string on the wire.
    DemoSettingSpec(STEAM_LIBRARY_STEAMID_KEY, default = JsonPrimitive(""), env = null, applies = "immediately"),
    DemoSettingSpec("db_path", default = JsonPrimitive("/data/vault.db"), env = null, applies = "restart-required", envOnly = true),
    DemoSettingSpec("cache_root", default = JsonPrimitive("/vault/cache"), env = null, applies = "restart-required", envOnly = true),
    DemoSettingSpec(
        "steamprefill_path",
        default = JsonPrimitive("/usr/local/bin/steamprefill"),
        env = null,
        applies = "restart-required",
        envOnly = true,
    ),
    DemoSettingSpec(
        "steamprefill_cache_dir",
        default = JsonPrimitive("/root/.local/share/SteamPrefill"),
        env = null,
        applies = "restart-required",
        envOnly = true,
    ),
    DemoSettingSpec(
        "manifest_archive_dir",
        default = JsonPrimitive("/vault/manifest-archive"),
        env = null,
        applies = "restart-required",
        envOnly = true,
    ),
    DemoSettingSpec("web_dir", default = JsonPrimitive("/app/web"), env = null, applies = "restart-required", envOnly = true),
    DemoSettingSpec("settings_readonly", default = JsonPrimitive(false), env = null, applies = "restart-required", envOnly = true),
    // ADR-0010: both default OFF, and (as this fixture has no owned-games
    // surface at all, see DemoState's class kdoc) there is nothing in this
    // WP's scope that could ever expose either field regardless.
    DemoSettingSpec("relay_expose_playtime", default = JsonPrimitive(false), env = null, applies = "restart-required", envOnly = true),
    DemoSettingSpec("relay_expose_last_played", default = JsonPrimitive(false), env = null, applies = "restart-required", envOnly = true),
).associateBy { it.key }
