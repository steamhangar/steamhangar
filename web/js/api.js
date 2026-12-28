/**
 * vault-api HTTP client (WP 4a.2).
 *
 * Every route in api/README.md's "Endpoints" table requires `X-Api-Key`
 * except `GET /v1/health` (see api/README.md "Auth") — this module injects
 * that header from local storage on every request, classifies failures
 * into a small typed taxonomy so callers can branch on *kind* instead of
 * re-parsing status codes everywhere, and transparently serves in-memory
 * demo fixtures (demo-data.js) when demo mode is on, so the app works with
 * no vault present (NOTES open question 5).
 *
 * CSP note (WP 4a.1's headers, api/vault_api/webui.py): no inline scripts
 * here (this is a module file, loaded via <script type="module" src=...>),
 * and demo mode makes zero network requests — it is pure local data, not a
 * mock server.
 *
 * **No `serverUrl` setting (WP 4a.6 decision, recorded from the WP 4a.2
 * nit).** Earlier drafts of this module stored a `serverUrl` alongside the
 * API key, mirroring the mockup's Android-app "connection profile" concept
 * (System VPN / public domain / a typed server URL). That never applied
 * here: this page is served BY vault-api itself (WP 4a.1, `webui.py`), and
 * the CSP that ships with it is same-origin-only (`connect-src 'self'`) —
 * pointing `fetch()` at a different origin would be blocked by the browser
 * regardless of what a settings screen let someone type. `getServerUrl`/
 * `setServerUrl` and the `steamvault.serverUrl` storage key are deleted
 * outright rather than left as dead code; every request below resolves
 * against `window.location.origin`. Demo mode remains the one supported
 * "no real server" path (NOTES open question 5), unrelated to this.
 */

import { demoDelayMs, demoRequest } from "./demo-data.js";
import { ApiError, ERROR_KINDS, classifyHttpStatus } from "./errors.js";

export { ApiError, ERROR_KINDS, classifyHttpStatus };

const STORAGE_KEYS = Object.freeze({
  apiKey: "steamvault.apiKey",
  demoMode: "steamvault.demoMode",
});

function readLocalStorage(key, fallback) {
  try {
    const value = window.localStorage.getItem(key);
    return value === null ? fallback : value;
  } catch {
    // Private-browsing storage lockouts, disabled storage, etc. — the app
    // must still run (in particular, demo mode must still be reachable).
    return fallback;
  }
}

function writeLocalStorage(key, value) {
  try {
    window.localStorage.setItem(key, value);
  } catch {
    // Same reasoning as readLocalStorage — never let a storage failure
    // throw out of a settings toggle.
  }
}

export function getStoredApiKey() {
  return readLocalStorage(STORAGE_KEYS.apiKey, "");
}

export function setStoredApiKey(key) {
  writeLocalStorage(STORAGE_KEYS.apiKey, key);
}

export function isDemoMode() {
  return readLocalStorage(STORAGE_KEYS.demoMode, "0") === "1";
}

export function setDemoMode(on) {
  writeLocalStorage(STORAGE_KEYS.demoMode, on ? "1" : "0");
}

function buildUrl(path, params) {
  const url = new URL(path, window.location.origin);
  if (params) {
    for (const [key, value] of Object.entries(params)) {
      if (value !== undefined && value !== null) url.searchParams.set(key, String(value));
    }
  }
  return url;
}

/**
 * Client-side request timeouts (NITS-WEB-1, from NITS-AUDIT-1). Before this,
 * no request had a deadline: a request the server or the network never
 * answered kept its caller (and a poll loop waiting on it) stuck forever.
 *
 * - `REQUEST_TIMEOUT_MS` (20 s) is the default for every call.
 * - `LONG_REQUEST_TIMEOUT_MS` (5 min) is for reads that may wait for the
 *   server's depot size walk (`SizeCache.get()` blocks on the first walk
 *   after a start or an invalidation, and a cold walk during a download can
 *   take minutes, UI-COLD-CACHED-1). The walk is single-flight, so a retry
 *   after a timeout joins the same walk.
 * - `NO_TIMEOUT` keeps the old behaviour for writes whose server work runs
 *   to the end even when the client gives up (cache delete, repair, "check
 *   all cached"): a timeout there would report a failure for work that
 *   still happens.
 *
 * A timeout is a `network` kind {@link ApiError}, like any other request
 * that got no answer, so every caller's existing network handling applies.
 */
export const REQUEST_TIMEOUT_MS = 20_000;
export const LONG_REQUEST_TIMEOUT_MS = 300_000;
export const NO_TIMEOUT = 0;

/**
 * `fetch` with a deadline. Resolves the response, rejects with the fetch
 * error, rejects with a `TimeoutError`-named Error when `timeoutMs` passed
 * first, and rethrows the caller's own `AbortError` unchanged.
 * @param {string|URL} url
 * @param {RequestInit} init
 * @param {number} timeoutMs `NO_TIMEOUT` (0) for none.
 */
function fetchWithTimeout(url, init, timeoutMs) {
  if (!(timeoutMs > 0)) return fetch(url, init);
  const controller = new AbortController();
  const outer = init.signal;
  let timedOut = false;
  const onOuterAbort = () => controller.abort(outer.reason);
  if (outer) {
    if (outer.aborted) controller.abort(outer.reason);
    else outer.addEventListener("abort", onOuterAbort, { once: true });
  }
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, timeoutMs);
  const cleanup = () => {
    clearTimeout(timer);
    if (outer) outer.removeEventListener("abort", onOuterAbort);
  };
  return fetch(url, { ...init, signal: controller.signal }).then(
    (response) => {
      cleanup();
      return response;
    },
    (err) => {
      cleanup();
      if (timedOut) {
        const timeout = new Error(`timed out after ${Math.round(timeoutMs / 1000)} s`, { cause: err });
        timeout.name = "TimeoutError";
        throw timeout;
      }
      throw err;
    },
  );
}

/**
 * Low-level request. Returns the parsed JSON body (or `null` for a `204`),
 * or throws {@link ApiError}. Demo mode short-circuits before any network
 * call is made.
 *
 * @param {string} method
 * @param {string} path Must start with `/v1/...`.
 * @param {{body?: unknown, params?: Record<string, unknown>, signal?: AbortSignal, timeoutMs?: number}} [opts]
 *   `timeoutMs` defaults to {@link REQUEST_TIMEOUT_MS}; see the timeout block above.
 */
export async function request(method, path, { body, params, signal, timeoutMs = REQUEST_TIMEOUT_MS } = {}) {
  if (isDemoMode()) {
    // WP DELETE-BG-1a: a real delete takes a while; show the running state.
    const delay = demoDelayMs(method, path);
    if (delay) await new Promise((resolve) => setTimeout(resolve, delay));
    return demoRequest(method, path, { body, params });
  }

  let response;
  try {
    response = await fetchWithTimeout(
      buildUrl(path, params),
      {
        method,
        headers: {
          "X-Api-Key": getStoredApiKey(),
          ...(body !== undefined ? { "Content-Type": "application/json" } : {}),
        },
        body: body !== undefined ? JSON.stringify(body) : undefined,
        signal,
      },
      timeoutMs,
    );
  } catch (err) {
    if (err && err.name === "AbortError") throw err; // caller-initiated cancellation, not a taxonomy error
    if (err && err.name === "TimeoutError") {
      throw new ApiError(ERROR_KINDS.NETWORK, `Network request ${err.message}: ${method} ${path}`, { cause: err });
    }
    throw new ApiError(ERROR_KINDS.NETWORK, `Network request failed: ${method} ${path}`, {
      cause: err,
    });
  }

  if (response.status === 204) return null;

  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null; // non-JSON body; fall through, `detail` below uses raw text
    }
  }

  if (!response.ok) {
    const kind = classifyHttpStatus(response.status);
    const detail = data && typeof data === "object" && "detail" in data ? data.detail : text || null;
    throw new ApiError(kind, `${method} ${path} failed (${response.status})`, {
      status: response.status,
      detail,
    });
  }

  return data;
}

/** {@link request} without a client deadline (`NO_TIMEOUT`), for the writes
 * named in the timeout block above. A separate name keeps those call lines
 * byte-identical to before (the Android twin pins the repair line). */
const untimed = {
  request: (method, path, opts = {}) => request(method, path, { ...opts, timeoutMs: NO_TIMEOUT }),
};

/** WP LP-5: shown when the server's games have no `game_id`. Five minutes: a
 * reload may still reuse files the browser cached (`max-age=300`). */
export const NO_GAME_ID_TEXT =
  "The server runs another version than this page. Reload the page. If this stays, try again in five minutes.";

/**
 * Every row must have the `game_id` it is keyed by (ADR-0034). The server
 * ships this web, so one without it means a tab left open across a rollback
 * to 0.1.x. Failing the poll keeps the last good list, the selection and the
 * stored ids; keying rows by `undefined` would merge them into one.
 */
function requireGameIds(rows) {
  if (Array.isArray(rows) && rows.some((g) => typeof g?.game_id !== "string")) {
    throw new ApiError(ERROR_KINDS.UNKNOWN, NO_GAME_ID_TEXT);
  }
  return rows;
}

/**
 * Typed convenience wrappers over the endpoints the polling store and the
 * views built on top of it (4a.3/4a.5) need. Field names are passed
 * through verbatim from api/README.md's "Endpoints" table / the router
 * response models — no renaming layer, so a payload can be handed straight
 * to diff-utils.js / notifications.js keyed the same way the server keys it.
 *
 * Deliberately NOT wrapped here (no web consumer needs them): `GET` and
 * `DELETE /v1/oracle/{appid}`, `POST /v1/oracle/{appid}/refresh`,
 * `GET /v1/stats`, `PUT /v1/mapping/{depotid}`,
 * `DELETE /v1/mapping/{depotid}/{appid}`, `GET /v1/client-names` (the
 * clients rows carry the names) and the server-selected "incomplete"
 * prefill route in routers/jobs.py (the web sends `POST /v1/prefill/verify`
 * with the listed rows instead, lib/cache-completeness.js header; its path
 * stays out of this file, game-detail-sheet-completeness.test.js guards
 * that). Add one with the package that first needs it rather than guessing
 * its call shape now. Not wrapped for other reasons:
 * `POST /v1/agent/installed` is agent-facing,
 * `GET /v1/covers/{appid}/{signature}` is loaded as an image URL
 * (lib/cover-art.js), and `GET /v1/health` is called without a key by
 * `checkVaultApiKey` below.
 *
 * `gc` (WP 4a.4) mirrors the Android sibling's `CacheRepository.gc`
 * semantics exactly: `execute` defaults to `false` (dry run) on both sides,
 * matching the server's "dry run in three independent places" rule
 * (api/README.md "Garbage collection") — a caller must pass `execute: true`
 * explicitly to ever queue a deleting run.
 *
 * `mapping` (WP 4a.3) IS wrapped here: the Library view's bulk-delete
 * confirm dialog needs the full depot->app table to compute the set-aware
 * multiPlan preview (web/js/lib/multiplan.js) — `GET /v1/games/{appid}`'s
 * per-depot `shared: true/false` boolean names no owner ids, so it alone
 * cannot answer "which OTHER apps map this depot". Called on demand (only
 * when a bulk-delete confirm is opened), never on a poll loop.
 *
 * `prefillCached` (WP 4c-web) calls `POST /v1/prefill/cached` — the
 * library-header "Check & update all cached games" trigger
 * (`views/library.js`). **No body is ever sent** (`request()` above only
 * adds a body/`Content-Type` when `body !== undefined`, and this call never
 * passes one) — api/README.md is explicit that the route ignores any body
 * anyway, so sending `{appids: [...]}` here by mistake would silently queue
 * every cached app instead of the ids in that list; not passing one at all
 * is the only way to avoid inviting that mistake later. Timeout: none
 * (`NO_TIMEOUT`, NITS-WEB-1): the route walks the depot tree to select the
 * cached games and queues their jobs whether or not the client still waits,
 * so a client deadline would report a failure for jobs that get queued.
 *
 * `getSettings`/`patchSettings` and the `steam*` methods (WP 4a.6) back the
 * Settings view and the onboarding flow — see api/README.md's "Persisted
 * settings" and "Steam Web API relay" sections for the exact response
 * shapes. `patchSettings` takes the body `web/js/lib/settings-diff.js`
 * builds (only the keys that actually changed) and returns straight through
 * to `PATCH /v1/settings`, which answers with the same shape `GET` does.
 *
 * `schedule` (WP 4d-web) wraps `GET /v1/schedule`, a route the WP 4a.2
 * header first deferred until a consumer needed it. The Settings view is
 * the first real consumer: it reads `last_sweep_targets`/`last_sweep_at`/
 * `last_sweep_enqueued` (the "did the schedule actually do anything"
 * signal) and `sweep_cached_gc_risk` (the already-computed warning
 * condition — see `api/vault_api/routers/schedule.py`'s own docstring on
 * that field: "a UI can render this as a banner without re-deriving the
 * two settings' interaction itself"). No caller re-derives that boolean
 * from `sweep_include_cached`/`auto_gc` client-side; see
 * `web/js/lib/schedule-presentation.js`'s header for why.
 */
export const api = {
  games: () => request("GET", "/v1/games", { timeoutMs: LONG_REQUEST_TIMEOUT_MS }).then(requireGameIds),
  game: (gameId) => request("GET", `/v1/games/${encodeURIComponent(gameId)}`, { timeoutMs: LONG_REQUEST_TIMEOUT_MS }),
  mapping: () => request("GET", "/v1/mapping"),
  /** WP D19-1b: expected depots of a never-cached game (state "off" unless the
   * oracle and the depot-preview switches are both on). */
  depotPreview: (appid) => request("GET", `/v1/oracle/${encodeURIComponent(appid)}/preview`),
  /** WP D19-1c: store details of a card (state "off" unless VAULT_STORE_DETAILS). */
  storeDetails: (appid) => request("GET", `/v1/store/${encodeURIComponent(appid)}/details`),
  // WP D15c: `range` (24h|7d|30d|all) or `since` filters finished jobs by
  // age (WP D15b); omitted, the call is unchanged (the store's poll).
  jobs: (limit = 20, { range, since } = {}) => request("GET", "/v1/jobs", { params: { limit, range, since } }),
  job: (id) => request("GET", `/v1/jobs/${id}`),
  prefill: (gameIds) => request("POST", "/v1/prefill", { body: { game_ids: gameIds } }),
  prefillCached: () => untimed.request("POST", "/v1/prefill/cached"),
  // WP CACHE-COMPLETE-1c (api/README.md "Verify and complete"): "Verify",
  // "Complete now" and "Verify all" queue a forced prefill per game id.
  prefillVerify: (gameIds) => request("POST", "/v1/prefill/verify", { body: { game_ids: gameIds } }),
  cancelJob: (id) => request("DELETE", `/v1/jobs/${id}`),
  pauseJob: (id) => request("POST", `/v1/jobs/${id}/pause`),
  resumeJob: (id) => request("POST", `/v1/jobs/${id}/resume`),
  // WP D20 (api/README.md "Queue order"): `position` is 0-based among the
  // QUEUED jobs, 0 = runs next. 409 when the job is no longer queued.
  moveJob: (id, position) => request("POST", `/v1/jobs/${id}/move`, { body: { position } }),
  deleteCache: (gameId) => untimed.request("DELETE", `/v1/cache/${encodeURIComponent(gameId)}`),
  // WP TOOL-APPS-2c (api/README.md "Grouped delete"): the preview of a
  // delete together with the game's content packages, and the delete
  // itself with the confirmed member list (409 when the server's set
  // changed since the preview).
  deletePlan: (gameId) =>
    request("GET", `/v1/cache/${encodeURIComponent(gameId)}/delete-plan`, { params: { with_packages: "true" }, timeoutMs: LONG_REQUEST_TIMEOUT_MS }),
  deleteCacheWithPackages: (gameId, members) =>
    untimed.request("DELETE", `/v1/cache/${encodeURIComponent(gameId)}`, { params: { with_packages: "true", members: members.join(",") } }),
  gc: (gameId, execute = false) => request("POST", `/v1/cache/${encodeURIComponent(gameId)}/gc`, { body: { execute } }),
  // WP CACHE-REPAIR-UI-1 (api/README.md, WP CACHE-REPAIR-1): no body is the
  // server's dry run; only an explicit `execute: true` sends the literal
  // boolean that deletes.
  // Kept for twin pin (CacheRepairWebTwinTest) until LP-6 re-pins the path:
  // request("POST", `/v1/cache/${appid}/repair`, execute === true ? { body: { execute: true } } : {}),
  repairCache: (gameId, execute = false) =>
    untimed.request("POST", `/v1/cache/${encodeURIComponent(gameId)}/repair`, execute === true ? { body: { execute: true } } : {}),
  cacheSummary: () => request("GET", "/v1/cache/summary", { timeoutMs: LONG_REQUEST_TIMEOUT_MS }),
  clients: () => request("GET", "/v1/clients"),
  // WP D15c: the Clients page and the Downloads header (WP D15b endpoints).
  // `range` is 24h|7d|30d|all. A 404 is an error like any other
  // (OLD-SERVER-FALLBACK-1: the routes ship with this web, ADR-0022).
  clientsOverview: (range) => request("GET", "/v1/clients/overview", { params: { range } }),
  throughput: (range) => request("GET", "/v1/throughput", { params: { range } }),
  throughputLive: () => request("GET", "/v1/throughput/live"),
  throughputSeries: (range) => request("GET", "/v1/throughput/series", { params: { range } }),
  // WP WEB-FEAT-4: Remove in the PCs sheet. `client_id` is operator-chosen
  // free text, so it is percent-encoded as ONE path segment. Resolves
  // `null` (204); 404 rejects with kind `not_found` and the caller decides
  // what that means (the PCs sheet reads it as "already gone").
  deleteClient: (clientId) => request("DELETE", `/v1/clients/${encodeURIComponent(clientId)}`),
  // WP D15-NAMES: a client name is stored per address (`name_addr` of a
  // clients row). Clearing is DELETE; its 404 "No name stored ..." means
  // already cleared. `scope` of deleteHistory: "all" | "older-than-30d".
  setClientName: (addr, name) =>
    request("PUT", `/v1/client-names/ip/${encodeURIComponent(addr)}`, { body: { name } }),
  clearClientName: (addr) => request("DELETE", `/v1/client-names/ip/${encodeURIComponent(addr)}`),
  deleteHistory: (scope) => request("DELETE", "/v1/history", { params: { scope } }),
  // WP WEB-FEAT-3: Settings → About. Fetched when the Settings view opens
  // and on its Refresh button, never polled (the server caches 60 s).
  about: () => request("GET", "/v1/about"),
  // WP DIST-1b: the release files this vault serves (GET /v1/dist, DIST-1a),
  // read by the "Add a device" sheet for the app and agent downloads.
  dist: () => request("GET", "/v1/dist"),
  getSettings: () => request("GET", "/v1/settings"),
  // D16b: a batch that sets or clears a risky key needs ?confirm_risky=true
  // (else 428 naming the keys). Only sent after the user confirmed.
  patchSettings: (body, { confirmRisky = false } = {}) =>
    request("PATCH", "/v1/settings", { body, params: confirmRisky ? { confirm_risky: "true" } : undefined }),
  schedule: () => request("GET", "/v1/schedule"),
  // WP CAP-503-FIX-1b: whether the prefill runner is held for a loading
  // device (CAP-503-FIX-1a). Polled by the Downloads view while a job is
  // active; read-only.
  clientPriority: () => request("GET", "/v1/client-priority"),
  // WP UPD-2: the always-on update check (WP UPD-1). No body; never starts a
  // download.
  checkUpdates: () => request("POST", "/v1/updates/check"),
  updatesStatus: () => request("GET", "/v1/updates/status"),
  getSteamKey: () => request("GET", "/v1/steam/key"),
  putSteamKey: (key) => request("PUT", "/v1/steam/key", { body: { key } }),
  deleteSteamKey: () => request("DELETE", "/v1/steam/key"),
  steamOwnedGames: (steamid) => request("GET", "/v1/steam/owned-games", { params: { steamid } }),
  steamPlayerSummaries: (steamid) =>
    request("GET", "/v1/steam/player-summaries", { params: { steamid } }),
};

/**
 * Test a CANDIDATE vault API key before it is stored anywhere (onboarding
 * step 1, and the Settings "reconnect" flow) — deliberately bypasses
 * `getStoredApiKey()`/demo mode, the only place in this module that does.
 *
 * `GET /v1/health` is the one endpoint that answers with no auth at all
 * (api/README.md "Auth"), so hitting it only proves the server is up, not
 * that `key` is correct — a settings screen that called this "test
 * connection" and stopped there would show a false-positive "200 OK" for a
 * wrong key. This checks BOTH: reachability via `/v1/health`, then the key
 * itself via one authenticated call (`GET /v1/settings`, chosen because
 * both onboarding and the Settings view need its response anyway — no
 * wasted request). A `401` from the second call is reported distinctly
 * (`"That API key was rejected."`) rather than folded into the generic
 * validation-kind message.
 *
 * @param {string} key
 * @returns {Promise<{health: unknown, settings: unknown}>}
 */
export async function checkVaultApiKey(key) {
  let healthResponse;
  try {
    healthResponse = await fetchWithTimeout(new URL("/v1/health", window.location.origin), {}, REQUEST_TIMEOUT_MS);
  } catch (err) {
    throw new ApiError(ERROR_KINDS.NETWORK, "Could not reach the server.", { cause: err });
  }
  if (!healthResponse.ok) {
    throw new ApiError(
      classifyHttpStatus(healthResponse.status),
      `The server answered ${healthResponse.status} on /v1/health.`,
      { status: healthResponse.status },
    );
  }
  const health = await healthResponse.json().catch(() => ({}));

  let settingsResponse;
  try {
    settingsResponse = await fetchWithTimeout(
      new URL("/v1/settings", window.location.origin),
      { headers: { "X-Api-Key": key } },
      REQUEST_TIMEOUT_MS,
    );
  } catch (err) {
    throw new ApiError(ERROR_KINDS.NETWORK, "Could not reach the server.", { cause: err });
  }
  if (!settingsResponse.ok) {
    const kind = classifyHttpStatus(settingsResponse.status);
    const message =
      kind === ERROR_KINDS.AUTH
        ? "That API key was rejected."
        : `The server answered ${settingsResponse.status}.`;
    throw new ApiError(kind, message, { status: settingsResponse.status });
  }
  const settings = await settingsResponse.json();
  return { health, settings };
}
