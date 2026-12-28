"""App factory for vault-api.

Run natively (Windows dev, no Docker until WP 1.9):

    uvicorn vault_api.main:create_app --factory --host 0.0.0.0 --port 8000

The factory pattern keeps env-var validation (Settings.from_env) and DB
initialization out of module-import time, which makes the app trivially
testable with an in-memory/temp-file Settings instance (see api/tests/).
"""

from __future__ import annotations

import logging
from contextlib import asynccontextmanager, closing
from typing import AsyncIterator

from fastapi import FastAPI

from vault_api import BuildInfo, build_info
from vault_api.about import AboutService
from vault_api.body_guard import PreAuthBodyGuard
from vault_api.config import Settings
from vault_api.cover_art import CoverArtRefresher
from vault_api.cover_cache import CoverFileFetcher
from vault_api.depot_preview import DepotPreviewService
from vault_api.store_details import StoreDetailsService
from vault_api.db import get_connection, init_db
from vault_api.client_versions import client_versions, server_component_version
from vault_api.dist import DistCatalog
from vault_api.jobs import recover_stale_jobs
from vault_api.map_attrib import cleanup_foreign_mappings
from vault_api.manifest_ingest import (
    log_cache_dir_canary,
    remove_orphan_depot_manifests,
    repair_recorded_manifests,
)
from vault_api.oracle_names import OracleNameLookup
from vault_api.routers import (
    about,
    agent,
    app_return,
    cache,
    client_names as client_names_router,
    clients,
    covers,
    dist as dist_router,
    games,
    health,
    history as history_router,
    jobs,
    mapping,
    oracle,
    schedule,
    settings as settings_router,
    stats,
    steam,
    store_details as store_details_router,
    traffic as traffic_router,
    updates,
)
from vault_api import config, live_tier, settings_store
from vault_api.scheduler import PrefillScheduler
from vault_api.update_check import UpdateCheckRunner
from vault_api.sizes import SizeCache
from vault_api.steam_relay import RelayCache
from vault_api.validation_errors import install_validation_error_handler
from vault_api.webhooks import WebhookNotifier, redact_url
from vault_api.webui import install_security_headers, mount_web_ui
from vault_api.client_priority import ClientPriority
from vault_api.worker import PrefillWorker

logger = logging.getLogger(__name__)


@asynccontextmanager
async def _lifespan(app: FastAPI) -> AsyncIterator[None]:
    """Start/stop the background threads: the prefill job worker (WP 1.4) and,
    when a window is configured, the scheduler (WP 3.5).

    Startup order matters: stale-claim recovery runs BEFORE the worker starts,
    so a job left 'running' by a process that died mid-job is failed while
    nothing can be concurrently claiming it (see ``jobs.recover_stale_jobs``
    for the rule and its single-process caveat).

    The worker is started even when ``VAULT_STEAMPREFILL_PATH`` is unset: the
    missing path is reported per job, not by refusing to boot, so the rest of
    the API stays available on a partially configured host.
    """
    settings: Settings = app.state.settings

    conn = get_connection(settings.db_path)
    try:
        # WP S-1 (ADR-0012): in queue mode, a 'running' prefill job already
        # handed off to a separate prefill_runner process is left untouched
        # here — this vault-api process restarting says nothing about
        # whether that OTHER process died too. PrefillWorker._run's own
        # reattach check (jobs.find_active_run) picks it back up on its
        # first tick. See recover_stale_jobs's docstring for the full rule.
        recovered = recover_stale_jobs(conn, queue_mode=settings.prefill_mode_queue)
    finally:
        conn.close()
    if recovered:
        logger.warning(
            "Recovered %d job(s) left in 'running' by a previous process; "
            "marked them as 'error'.",
            recovered,
        )

    # WP 3.2 coupling canary (research doc risk 6): warn once at startup if
    # SteamPrefill's temp-cache directory holds files that don't match the
    # filename contract manifest ingestion depends on. Never fails startup —
    # see manifest_ingest.log_cache_dir_canary's docstring.
    log_cache_dir_canary(settings.steamprefill_cache_dir)

    # WP UPD-FIX-1: once per database, correct depot_manifests rows recorded
    # by the old last-file-wins ingestion. Before the worker starts, so no
    # ingestion runs concurrently. Never fails startup.
    try:
        with closing(get_connection(settings.db_path)) as repair_conn:
            repair = repair_recorded_manifests(repair_conn, settings)
        if repair.repaired:
            logger.warning(
                "Manifest repair corrected %d recorded manifest(s) (WP UPD-FIX-1).",
                len(repair.repaired),
            )
    except Exception:  # noqa: BLE001 - a repair must never stop the API
        logger.exception("Manifest repair failed; it is retried on the next start.")

    # WP MAP-ATTRIB-1: once per database, remove mapping rows a prefill gave
    # to the wrong app (depots another PC loaded during its run). Before the
    # worker starts and before the orphan cleanup. Never fails startup.
    try:
        with closing(get_connection(settings.db_path)) as attrib_conn:
            attrib = cleanup_foreign_mappings(attrib_conn, settings)
        if attrib.removed or attrib.restored or attrib.skipped_no_oracle:
            # WARNING when rows changed; INFO when pairs were only left for the
            # operator (each change is also logged per pair by the step).
            level = logging.WARNING if attrib.removed or attrib.restored else logging.INFO
            logger.log(
                level,
                "Mapping cleanup: removed %d wrongly attributed (depot, app) pair(s) %s, "
                "restored %d %s, left %d without oracle data for the operator "
                "(WP MAP-ATTRIB-1).",
                len(attrib.removed), sorted(attrib.removed),
                len(attrib.restored), sorted(attrib.restored),
                len(attrib.skipped_no_oracle),
            )
    except Exception:  # noqa: BLE001 - a cleanup must never stop the API
        logger.exception("Mapping cleanup failed; it is retried on the next start.")

    # WP MAP-DRIFT-1: drop depot_manifests rows no app maps and no bytes back.
    # Every start (idempotent, no stamp); one summary line; never fails startup.
    try:
        with closing(get_connection(settings.db_path)) as orphan_conn:
            orphans = remove_orphan_depot_manifests(orphan_conn, settings)
        if orphans.found or orphans.cache_unavailable:
            logger.info(
                "Orphan depot cleanup: found=%d removed=%d skipped=%d%s (WP MAP-DRIFT-1).",
                orphans.found, orphans.removed, orphans.skipped,
                " (depot cache unavailable)" if orphans.cache_unavailable else "",
            )
    except Exception:  # noqa: BLE001 - a cleanup must never stop the API
        logger.exception("Orphan depot cleanup failed; it is retried on the next start.")

    # WP 3.13: started before the worker so the worker's very first job
    # finalization already has somewhere to enqueue a webhook. A no-op thread
    # (start() itself checks settings.webhook_enabled) when VAULT_WEBHOOK_URL
    # is unset — the default.
    webhook_notifier: WebhookNotifier = app.state.webhook_notifier
    webhook_notifier.start()

    # WP CAP-503-FIX-1a: client priority over the prefill runner. Started
    # before the worker (whose claim gate it is); its first tick waits one
    # interval. Inert while the event log is off (vault_api/client_priority.py).
    client_priority: ClientPriority = app.state.client_priority
    client_priority.start()

    worker = PrefillWorker(
        settings,
        size_cache=app.state.size_cache,
        webhook_notifier=webhook_notifier,
        hold=lambda: app.state.client_priority.holding(),
    )
    app.state.worker = worker
    worker.start()

    # WP 3.5: the second background thread. Started AFTER the worker (a sweep
    # is only useful if something is there to drain the queue) and stopped
    # BEFORE it (stop producing jobs before stopping the consumer).
    #
    # Settings-API work package (ADR-0009) fix, reviewer blocker B1: started
    # UNCONDITIONALLY now, never gated on `scheduler.thread_needed` (the BOOT
    # snapshot of "is a window or the event log configured"). Gating on that
    # snapshot was correct before PATCH /v1/settings existed, but is now a
    # bug: a stock deployment boots with no window and no event log, so the
    # thread would never be created, and a later PATCH enabling
    # schedule_window (`applies: "next_sweep"`, per api/README.md) would have
    # nothing to tick it — GET /v1/schedule would report a real
    # `next_eligible_at` that can never arrive. `_tick`'s own body already
    # no-ops cheaply when both sweeps are disabled (`maybe_sweep`/
    # `event_sweep.maybe_sweep` each gate internally on the settings they are
    # actually handed), so the accepted cost is one extra daemon thread
    # waking once a minute to do nothing — the same shape the job worker
    # thread already has on an idle queue.
    scheduler: PrefillScheduler = app.state.scheduler
    scheduler.start()
    # D16b review S6: the boot lines report the EFFECTIVE values (env >
    # Settings > default), not the env snapshot.
    boot: Settings = getattr(app.state, "boot_settings", settings)
    if boot.schedule_window is not None:
        window = boot.schedule_window
        logger.info(
            "Scheduler enabled: window %s (server-local time%s), sweeping "
            "every %d minute(s); clients silent for more than %d day(s) are "
            "excluded from the target set.",
            window.raw,
            ", overnight" if window.overnight else "",
            boot.schedule_interval_minutes,
            boot.schedule_client_stale_days,
        )
    else:
        logger.info(
            "Scheduler window is off (VAULT_SCHEDULE_WINDOW=off or 'off' in "
            "Settings; blank or unset would mean the default %s). Prefills "
            "only run when something asks for them (POST /v1/prefill).",
            config.DEFAULT_SCHEDULE_WINDOW,
        )

    # WP 3.11 (ADR-0008). Independent of the window above: the cache-event
    # sweep rides the same thread but on its own interval and with no window
    # gate at all (it owns the event log's rotation and feeds bypass
    # detection, both of which break if the log goes unread for hours).
    if settings.event_sweep_enabled:
        logger.info(
            "Cache-event sweep enabled: reading %s every %d minute(s). "
            "Miss-triggered prefill is %s (cooldown %d min, at most %d "
            "enqueue(s) per sweep). Bypass detection stays silent until the "
            "feed is %d day(s) old.",
            settings.event_log_path,
            settings.event_sweep_interval_minutes,
            "ON" if settings.miss_trigger_enabled else "OFF",
            settings.miss_trigger_cooldown_minutes,
            settings.miss_trigger_max_per_sweep,
            settings.bypass_window_days,
        )
    else:
        logger.info(
            "Cache-event sweep disabled (VAULT_EVENT_LOG_PATH is unset). No "
            "per-client hit statistics, no bypass detection and no "
            "miss-triggered prefill. Point it at vault-core's structured "
            "event log (VAULT_EVENT_LOG on that side) to switch it on."
        )

    # WP API-FIX-5: real cover art. Started unconditionally (no setting,
    # user decision 2026-10-10 "Weg B"); its first lookup waits
    # cover_art.INITIAL_DELAY_SECONDS, and an offline vault logs one WARNING
    # per failure streak, then backs off quietly (vault_api/cover_art.py).
    cover_refresher: CoverArtRefresher = app.state.cover_art_refresher
    cover_refresher.start()
    # WP D10 COVER-CACHE-1: stores the resolved covers in <data dir>/covers
    # and serves them over the LAN; same unconditional start, its first
    # download waits cover_cache.INITIAL_DELAY_SECONDS (vault_api/cover_cache.py).
    cover_fetcher: CoverFileFetcher = app.state.cover_file_fetcher
    cover_fetcher.start()

    # WP 3.13.
    if boot.webhook_enabled:
        logger.info(
            "Webhook notifications enabled: %s, events=%s, timeout=%.1fs.",
            redact_url(boot.webhook_url),
            sorted(boot.webhook_events),
            boot.webhook_timeout_seconds,
        )
    else:
        logger.info(
            "Webhook notifications disabled (VAULT_WEBHOOK_URL is unset)."
        )

    try:
        yield
    finally:
        cover_fetcher.stop()
        cover_refresher.stop()
        scheduler.stop()  # also stops the shared update-check runner
        client_priority.stop()
        worker.stop()
        # WP 3.13: stopped LAST — a job or sweep finalized microseconds before
        # shutdown may have just enqueued an event, and this gives the
        # delivery thread a last chance to send it rather than dropping it
        # unsent.
        webhook_notifier.stop()


def resolve_log_level(name: str) -> int:
    """``VAULT_LOG_LEVEL`` -> a numeric level, validated against the names
    ``logging`` itself knows (WP API-FIX-2, N3).

    The previous ``getattr(logging, name.upper(), logging.INFO)`` had two
    quiet failure modes: an unknown level (``VAULT_LOG_LEVEL=verbose``)
    silently became INFO with no hint, and a name that IS a ``logging``
    attribute but not a level (``disable``, ``config``, ``root``) reached
    ``basicConfig(level=<function>)`` and crashed startup with a
    ``TypeError`` from deep inside the logging module. Unknown names now log
    one WARNING (at INFO, so it is visible) and fall back to INFO.
    """
    known = logging.getLevelNamesMapping()
    level = known.get(name.strip().upper())
    if level is None:
        logging.getLogger(__name__).warning(
            "VAULT_LOG_LEVEL=%r is not a logging level (expected one of %s); "
            "using INFO.",
            name,
            ", ".join(sorted(known)),
        )
        return logging.INFO
    return level


def log_build_info(build: BuildInfo) -> None:
    """WP VER-1: name the running build once at startup, and warn about a
    baked build env that was present but unusable (the value then falls
    back, see ``vault_api.build_info``)."""
    log = logging.getLogger(__name__)
    log.info("vault-api version %s (commit %s)", build.version, build.commit)
    for key in build.rejected:
        log.warning(
            "%s is set but is not a usable value; reporting the fallback "
            "instead (version %s, commit %s).",
            key,
            build.version,
            build.commit,
        )


def log_api_key_strength(api_key: str) -> None:
    """SEC-HARDEN-1 (audit S-4): one WARNING at startup for a short
    ``VAULT_API_KEY`` (below ``config.MIN_RECOMMENDED_API_KEY_LENGTH``).
    Never refuses to boot and never logs the key or its length."""
    if config.api_key_is_short(api_key):
        logging.getLogger(__name__).warning(
            "VAULT_API_KEY is shorter than %d characters. It also signs every "
            "cover URL, and a leaked cover URL allows offline guessing of a "
            "short key. Generate a long random key, e.g. `openssl rand "
            "-base64 36`, and update every client (threat model section 7).",
            config.MIN_RECOMMENDED_API_KEY_LENGTH,
        )


def log_schema_version(db_path: str) -> None:
    """VERSION-HEALTH-1: name the database schema version once at startup,
    next to the build line, so a rollout check can read both from
    ``docker logs`` without the API key. ``/v1/health`` stays a fixed body
    (a version there is free fingerprinting, see its tests). Reads the
    STORED version after ``init_db`` ran (not the code constant), so it is
    what the file really holds. Fail-soft: it never blocks boot."""
    log = logging.getLogger(__name__)
    try:
        conn = get_connection(db_path)
        try:
            (stored,) = conn.execute("SELECT version FROM schema_version").fetchone()
        finally:
            conn.close()
    except Exception:
        log.warning("Could not read the database schema version at startup.", exc_info=True)
        return
    log.info("vault-api database schema version %s", stored)


def startup_settings(settings: Settings) -> Settings:
    """D16b boot step: startup warnings, the core settings file, and the
    effective snapshot for the boot-time readers. Fail-soft: a DB problem
    here logs and falls back to the env/default snapshot."""
    try:
        conn = get_connection(settings.db_path)
        try:
            settings_store.warn_at_startup(conn, settings)
            effective = settings_store.effective_settings(conn, settings)
            settings_store.write_core_file(conn, settings)
        finally:
            conn.close()
    except Exception:
        logging.getLogger(__name__).exception(
            "Could not resolve stored settings at startup; using the env/default "
            "configuration for the boot-time readers."
        )
        return settings
    if effective.log_level != settings.log_level:
        logging.getLogger().setLevel(resolve_log_level(effective.log_level))
    return effective


def create_app(settings: Settings | None = None) -> FastAPI:
    """Build the FastAPI app. Pass `settings` explicitly in tests; omit it to read from env."""
    settings = settings or Settings.from_env()

    logging.basicConfig(level=resolve_log_level(settings.log_level))

    build = build_info()
    log_build_info(build)
    log_api_key_strength(settings.vault_api_key)

    init_db(settings.db_path)
    log_schema_version(settings.db_path)

    # D16b (ADR-0009 addendum): the Settings values that are read once at
    # boot (log level, the webhook notifier's events and timeout) come from
    # the effective resolution, env > Settings > default; warn once per
    # stored value an env pin shadows, and write the core settings file
    # (only when VAULT_CORE_SETTINGS_FILE is set). app.state.settings stays
    # the pure env/default snapshot every per-call resolution starts from.
    boot_settings = startup_settings(settings)

    # openapi_url=None also disables the derived /docs and /redoc routes.
    # Plan §9 ("no unauthenticated endpoints") only carves out /v1/health;
    # Swagger/ReDoc would otherwise expose the full route/schema map without
    # a key, and Swagger UI loads its assets from a CDN anyway (won't work
    # offline on an isolated homelab install).
    # version=build.version (WP 4e.7, WP VER-1): the same resolved value
    # GET /v1/settings reports as server_version (app.state.build_info
    # below), never a second literal.
    app = FastAPI(
        title="vault-api",
        version=build.version,
        openapi_url=None,
        lifespan=_lifespan,
    )
    # API-422-ECHO-1: a refused body with NaN or a lone surrogate is a 422 too.
    install_validation_error_handler(app)
    # WP SEC-FIX-4 (S-3): auth and the body cap run before routing, so no
    # body is read or parsed for a request without a valid key. Added BEFORE
    # the security-headers middleware so that one stays outermost and its
    # headers are on this guard's 401/413 answers too.
    app.add_middleware(
        PreAuthBodyGuard, expected_key=lambda: app.state.settings.vault_api_key
    )
    # WP 4a.1. Installed before any route exists: the middleware wraps
    # every response regardless of registration order, but doing it first
    # keeps this file's read order matching request-handling order.
    install_security_headers(app)
    app.state.settings = settings
    # WP VER-1: resolved once per app, read by GET /v1/settings.
    app.state.build_info = build
    # WP VER-2: GET /v1/about's lookups and their 60 s cache. Constructed
    # here for the same reason as size_cache below (no thread, no I/O until
    # the first request), so a plain TestClient() has it too.
    app.state.about = AboutService(settings)
    # Created here (not inside the lifespan) so it exists for a plain
    # TestClient() too, the same reasoning as app.state.settings above —
    # size-reporting endpoints don't need the worker running to be testable.
    app.state.size_cache = SizeCache(ttl_seconds=settings.size_cache_ttl_seconds)
    # WP D19-1a: the on-open oracle query service (no thread until a card is
    # opened with VAULT_DEPOT_PREVIEW and the oracle both on).
    app.state.depot_preview = DepotPreviewService()
    # WP D19-1c: same pattern for the store-details lookup (own switch).
    app.state.store_details = StoreDetailsService()
    # WP 4a.6r: same reasoning as size_cache above -- constructed
    # unconditionally (cheap, no thread, no I/O) so it exists for a plain
    # TestClient() too, and populated lazily on the first relay call.
    app.state.steam_relay_cache = RelayCache()
    # WP 3.13: same reasoning as size_cache — constructed unconditionally so
    # it exists for a plain TestClient() too, but start() (called from the
    # lifespan below) is itself a no-op unless VAULT_WEBHOOK_URL is set.
    app.state.webhook_notifier = WebhookNotifier(boot_settings)
    app.state.boot_settings = boot_settings
    # WP GRAPH-LIVE: the in-memory live traffic tier. No thread: it tails the
    # event log inside GET /v1/throughput/live, only while somebody polls.
    app.state.live_tier = live_tier.LiveTier()
    # WP CAP-503-FIX-1a: created here (not in the lifespan) so
    # GET /v1/client-priority answers without one; it reads whatever
    # app.state.live_tier is at tick time (tests swap it, CLOCK-SEAM-1).
    app.state.client_priority = ClientPriority(settings, lambda: app.state.live_tier)
    # WP 3.5: created here rather than in the lifespan (same reasoning as
    # size_cache above) for two reasons: GET /v1/schedule needs it to answer
    # even when the scheduler is disabled or the lifespan never ran (a plain
    # TestClient()), and a test that wants a deterministic clock can replace
    # app.state.scheduler before entering the lifespan, which then starts the
    # replacement. Constructing it starts no thread.
    # WP UPD-1: ONE update-check runner, shared by the scheduler tick and
    # POST /v1/updates/check so the two triggers can never overlap.
    # Constructing it starts no thread; each run starts its own.
    app.state.update_checker = UpdateCheckRunner(settings.db_path, size_cache=app.state.size_cache)
    app.state.scheduler = PrefillScheduler(
        settings,
        webhook_notifier=app.state.webhook_notifier,
        update_checker=app.state.update_checker,
    )
    # WP API-FIX-5: same reasoning -- constructing it starts no thread; the
    # lifespan starts it, and a test can replace it before that.
    # WP TOOL-APPS-2a: the same thread fills app classification from the
    # oracle's stored answers, only while the oracle is on.
    # WP TOOL-NAMES-1: and asks the oracle for the name of apps no source
    # names, a small batch per tick; it checks the oracle switch itself.
    app.state.cover_art_refresher = CoverArtRefresher(
        settings.db_path,
        oracle_enabled=settings.manifest_oracle_enabled,
        name_lookup=OracleNameLookup(settings),
    )
    # WP D10 COVER-CACHE-1: same reasoning; GET /v1/covers reads its cache_dir.
    app.state.cover_file_fetcher = CoverFileFetcher(settings.db_path)
    app.include_router(health.router)
    app.include_router(games.router)
    app.include_router(mapping.router)
    app.include_router(jobs.router)
    app.include_router(cache.router)
    app.include_router(agent.router)
    app.include_router(clients.router)
    app.include_router(schedule.router)
    # Settings-API work package (ADR-0009). Always mounted: GET/PATCH answer
    # against whatever the environment configured even on a fresh install
    # with no overrides yet, same reasoning as schedule.router above.
    app.include_router(settings_router.router)
    # WP VER-2: component versions and status, behind the key like settings.
    app.include_router(about.router)
    app.include_router(stats.router)
    # WP D15b: clients overview + server-side throughput from the traffic
    # tiers. Always mounted; with the event feed off the fields are null and
    # event_feed.state says "disabled".
    app.include_router(traffic_router.router)
    # WP D15-NAMES: operator-set client names and "Delete history".
    app.include_router(client_names_router.router)
    app.include_router(history_router.router)
    # WP 3.9. Always mounted, even with VAULT_MANIFEST_ORACLE=off: the routes
    # answer "enabled: false" rather than 404 in that case, so a client can
    # tell "this vault-api is too old to have an oracle" from "this operator
    # chose not to enable it" — which are different things to show a user.
    app.include_router(oracle.router)
    # WP D19-1c: store details for the card (own switch, off by default).
    app.include_router(store_details_router.router)
    # WP UPD-1: bulk update check (oracle refresh for cached games, no download).
    app.include_router(updates.router)
    # WP 4a.6r. Always mounted, even with no key configured: the relay routes
    # answer 409 in that state rather than 404, so a web UI can tell "this
    # vault-api is too old to have the relay" from "this operator hasn't set
    # a key yet" -- same reasoning as the oracle router above.
    app.include_router(steam.router)
    # WP D10 COVER-CACHE-1: stored covers. NOT behind require_api_key: the
    # path carries an HMAC of the API key instead (routers/covers.py).
    app.include_router(covers.router)
    # WP D11 (APP-FIX-LOGIN), WP RN2-2: the two Steam OpenID return pages for
    # the Android app. Public on purpose and OUTSIDE /v1 (the browser that lands
    # there has no key); a fixed-target static hand-off to the app's deep link,
    # see routers/app_return.py. Mounted unconditionally, unlike the web UI:
    # the app needs it on a headless vault-api too.
    app.include_router(app_return.router)
    # WP DIST-1a: the release files baked into the image. The files are
    # public and OUTSIDE /v1 (an unpaired phone or PC downloads them, see
    # routers/dist.py); the index GET /v1/dist is behind the key. Mounted
    # unconditionally: with nothing baked in, the index points at the
    # GitHub Release and every /dist/ name is a 404.
    # WP RELEASE-SPLIT-1b: the bundled clients' versions (baked env), for
    # the file names and the `clients` object of /v1/dist and /v1/settings.
    app.state.client_versions = client_versions()
    # WP RELEASE-SPLIT-1c: the server component's version (GET /v1/about).
    app.state.server_component_version = server_component_version()
    app.state.dist_catalog = DistCatalog(settings.dist_dir, build, app.state.client_versions)
    app.include_router(dist_router.files_router)
    app.include_router(dist_router.index_router)
    # WP 4a.1. Registered last, by convention (webui.mount_web_ui's own
    # docstring): every route it adds is an exact path or a narrow real
    # asset-subtree prefix (/, /index.html, the SPA view paths, /css, /js,
    # /img — see the WP 4a.1 review fix in webui.py for why this is no longer a
    # catch-all Mount("/")), so it cannot shadow a /v1/* route regardless of
    # order; kept last anyway as a guard against a future collision, and
    # tests/test_webui.py pins the order explicitly. A missing web/
    # directory (the shipped Docker image today, see
    # config._default_web_dir) is not an error: the API works standalone.
    mount_web_ui(app, settings.web_dir)
    return app
