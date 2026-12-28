/**
 * WP WEB-FIX-20.2: the Library never shows an unknown count as zero.
 * Operator report (rc20.1): right after the vault-api update the chip read
 * "Cached 0" until a later poll brought "Cached 22" back.
 *
 *   (a) while no `GET /v1/games` answer is in the chips show "…", the
 *       subtitle and the grid "Loading library…"; once a poll failed
 *       (vault-api restarting) they name the error instead of loading for
 *       good (WP STATE-TRUTH-1, E-4), also when the owned list is in;
 *   (b) the failed poll is retried on the short schedule (2.5 s);
 *   (c) the first answer re-renders chips, subtitle and grid;
 *   (d) with games on screen a failed refresh changes nothing; a real empty
 *       answer reads as empty (WP STATE-TRUTH-1);
 *   and every mount asks for fresh games/jobs/cache at once.
 *
 * Harness: fake-dom.js, Map-backed localStorage with a stored key, a
 * routing `fetch` fake; the REAL store-singleton (its real retry schedule)
 * is stopped in `after()`. Text and counts only (LEARNINGS WEB-FIX-1).
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test, after } from "node:test";
import assert from "node:assert/strict";
import { createFakeDom } from "./fake-dom.js";

const dom = createFakeDom();
globalThis.document = dom.document;
const storage = new Map([["steamvault.apiKey", "test-key"]]);
let pathname = "/library";
globalThis.window = {
  localStorage: {
    getItem: (k) => (storage.has(k) ? storage.get(k) : null),
    setItem: (k, v) => storage.set(k, String(v)),
  },
  location: {
    origin: "http://vault.test",
    get pathname() {
      return pathname;
    },
    reload() {},
  },
  history: {
    pushState(_s, _t, p) {
      pathname = p;
    },
  },
  addEventListener() {},
  removeEventListener() {},
};

const game = (appid, name) => ({
  appid, game_id: `steam:${appid}`, name, status: "done", last_prefill_at: "2026-09-01T00:00:00Z", last_manifest_check: null,
  depot_count: 1, size_bytes: 2_000_000_000, needs_force: false, installed_on: [],
});

const STEAMID_ROW = {
  key: "steam_library_steamid", effective: "76561198042117903", source: "db", fallback: "", applies: "immediately", env_only: false,
};
const OWNED = { configured: true, game_count: 1, games: [{ appid: 30, name: "Owned Thirty" }] };
const server = { gamesFail: true, holdGames: true, games: [game(10, "Ten"), game(20, "Twenty")], calls: new Map() };
const held = [];
const count = (p) => server.calls.get(p) || 0;
function respond(status, data) {
  const text = JSON.stringify(data);
  return { ok: status >= 200 && status < 300, status, json: async () => data, text: async () => text };
}
globalThis.fetch = async (url) => {
  const p = new URL(String(url)).pathname;
  server.calls.set(p, count(p) + 1);
  if (p === "/v1/games" && server.holdGames) await new Promise((r) => held.push(r));
  if (p === "/v1/games") return server.gamesFail ? respond(502, { detail: "Bad Gateway" }) : respond(200, server.games);
  if (p === "/v1/jobs" || p === "/v1/clients") return respond(200, []);
  if (p === "/v1/cache/summary") return respond(200, { total_bytes: 0, top_consumers: [] });
  if (p === "/v1/settings") return respond(200, { readonly: false, settings: [STEAMID_ROW] });
  if (p === "/v1/steam/owned-games") return respond(200, OWNED);
  return respond(404, { detail: "Not Found" });
};

const { renderLibrary, COUNT_LOADING_TEXT, LIBRARY_LOADING_TEXT } = await import("../js/views/library.js");
const { ownedLibrary } = await import("../js/owned-singleton.js");
const { store } = await import("../js/store-singleton.js");
const { navigateTo } = await import("../js/router.js");

after(() => {
  store.stop();
  navigateTo("downloads");
});

const tick = (ms = 15) => new Promise((r) => setTimeout(r, ms));
async function until(pred, label, timeoutMs = 2000) {
  const start = Date.now();
  while (!pred()) {
    if (Date.now() - start > timeoutMs) throw new Error(`timed out waiting for: ${label}`);
    await tick(5);
  }
}
const chips = (s) => s.querySelectorAll(".fchip").map((c) => c.textContent);
const sub = (s) => s.querySelector(".lib-sub").textContent;
const metaNote = (s) => s.querySelector('[data-role="no-meta"]').textContent;
let section = null;

test("(a) no games answer yet: chips say …, subtitle and grid say Loading library…, never 0", async () => {
  assert.equal(COUNT_LOADING_TEXT, "…");
  assert.equal(LIBRARY_LOADING_TEXT, "Loading library…");
  section = renderLibrary();
  await until(() => count("/v1/games") >= 1, "the first games poll");
  await until(() => ownedLibrary.current().games?.length === 1, "the owned list, before any games answer");
  await tick(30);
  const shown = chips(section);
  assert.ok(shown.length > 0, "chips are there");
  for (const c of shown) assert.match(c, / …$/, `"${c}" shows the loading count`);
  assert.ok(!shown.some((c) => / 0$/.test(c)), "no chip claims 0");
  assert.equal(sub(section), "Loading library…");
  assert.equal(section.querySelector('[data-role="library-loading"]').textContent, "Loading library…");
  assert.equal(section.querySelectorAll(".card").length, 0, "no owned card claims a cache state the vault has not told");
  assert.equal(metaNote(section), "Loading library…", "the Filters popover knows of no missing metadata yet");
});

test("(a) error without data: subtitle, grid and Filters popover name the error, chips still say …", async () => {
  server.holdGames = false;
  for (const r of held.splice(0)) r();
  await until(() => sub(section) === "Could not load the library.", "the error subtitle");
  assert.equal(section.querySelector('[data-role="library-loading"]'), null);
  assert.equal(section.querySelector('[data-role="library-error"]').textContent, "Could not load the library: Bad Gateway");
  assert.equal(metaNote(section), "Could not load the library: Bad Gateway");
  for (const c of chips(section)) assert.match(c, / …$/, `"${c}" shows no number`);
});

test("(b)+(c) the failed poll is retried after ~2.5 s and the first answer re-renders chips, subtitle and grid", async () => {
  server.gamesFail = false;
  await until(() => chips(section).includes("All 3"), "real counts", 4500);
  assert.notEqual(sub(section), "Loading library…");
  assert.equal(section.querySelector('[data-role="library-error"]'), null);
  assert.equal(section.querySelectorAll(".card").length, 3, "two vault games and the owned one");
});

test("(d) error with older data: a failed refresh keeps the cards and the counts", async () => {
  server.gamesFail = true;
  const before = { games: count("/v1/games"), sub: sub(section) };
  store.refresh("games");
  await until(() => count("/v1/games") > before.games, "the failing refresh");
  await tick(30);
  assert.equal(section.querySelectorAll(".card").length, 3);
  assert.equal(sub(section), before.sub);
  assert.ok(chips(section).includes("All 3"));
  server.gamesFail = false;
});

test("WP LP-5: a server without game ids is named although a list is loaded; the list stays, a good answer clears it", async () => {
  const { NO_GAME_ID_TEXT } = await import("../js/api.js");
  assert.match(NO_GAME_ID_TEXT, /Reload the page\. If this stays, try again in five minutes\.$/);
  const statLine = () => section.querySelector(".lib-stat");
  const shown = () => section.textContent.includes(NO_GAME_ID_TEXT);
  const poll = async (what) => {
    const before = count("/v1/games");
    store.refresh("games");
    await until(() => count("/v1/games") > before, what);
    await tick(30);
  };
  assert.equal(shown(), false, "the 502 above says nothing here");
  const good = server.games;
  server.games = good.map(({ game_id: _dropped, ...g }) => g);
  await poll("the answer without ids");
  assert.equal(shown(), true);
  assert.equal(statLine().hidden, false);
  assert.equal(statLine().classList.contains("warn"), true);
  assert.equal(section.querySelectorAll(".card").length, 3, "the list stays");
  navigateTo("downloads");
  navigateTo("library");
  section = renderLibrary();
  assert.equal(shown(), true, "still there after a view change");
  server.games = good;
  await poll("the good answer");
  assert.equal(shown(), false);
  assert.equal(section.querySelectorAll(".card").length, 3);
});

test("a remount asks for games, jobs and the cache summary at once", async () => {
  navigateTo("downloads");
  await tick(30);
  const before = { games: count("/v1/games"), jobs: count("/v1/jobs"), cache: count("/v1/cache/summary") };
  navigateTo("library");
  renderLibrary();
  await until(
    () => count("/v1/games") > before.games && count("/v1/jobs") > before.jobs && count("/v1/cache/summary") > before.cache,
    "fresh data on the remount, not on the store's next 15 s tick",
    1000,
  );
});

test("(d) a real, empty answer reads as empty, not as loading or an error", async () => {
  server.games = [];
  OWNED.games = [];
  OWNED.game_count = 0;
  await ownedLibrary.load();
  navigateTo("downloads");
  navigateTo("library");
  section = renderLibrary();
  await until(() => chips(section).includes("All 0"), "the empty answer");
  assert.equal(section.querySelector(".grid .empty").textContent, "Nothing here with this filter.");
});
