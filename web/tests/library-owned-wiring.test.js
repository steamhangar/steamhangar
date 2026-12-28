/**
 * DOM-wiring pins for the owned Steam library in `web/js/views/library.js`
 * (WP WEB-FEAT-1). The pure merge/header/error logic is pinned in
 * `owned-library.test.js`; this file proves the view actually USES it
 * (LEARNINGS 2026-08-22: pinning the model layer proves nothing about the
 * pixels).
 *
 * Harness: `fake-dom.js`, a Map-backed `localStorage` with a stored API key
 * (so the real store-singleton starts its poll loops against the fake
 * server), and a routing `fetch` fake that counts every request by path.
 * The real `api.js` -> fetch path is exercised end to end. The store is
 * stopped in `after()` so a broken gate cannot hang the suite
 * (LEARNINGS WEB-FIX-1).
 *
 * Assertions compare text and counts, never nodes (a failed node assertion
 * dumps the fake-DOM graph and OOM-killed node once, LEARNINGS WEB-FIX-1).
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

const STEAMID = "76561198042117903";

function vaultGame(appid, name, overrides = {}) {
  return {
    appid, game_id: `steam:${appid}`,
    name,
    status: "done",
    last_prefill_at: "2026-09-01T00:00:00Z",
    last_manifest_check: null,
    depot_count: 1,
    size_bytes: 2_000_000_000,
    needs_force: false,
    installed_on: [],
    ...overrides,
  };
}

const server = {
  steamid: "",
  vaultGames: [
    vaultGame(10, "Vault Ten"),
    vaultGame(30, "Vault Thirty"),
    vaultGame(20, "Vault Twenty", { status: "idle", size_bytes: null, last_prefill_at: null }),
  ],
  owned: { status: 200, data: { configured: true, game_count: 3, games: [{ appid: 10, name: "Ten" }, { appid: 40, name: "Owned Forty" }, { appid: 50, name: "Owned Fifty" }] } },
  calls: new Map(),
  prefillBodies: [],
};
function count(path) {
  return server.calls.get(path) || 0;
}
function respond(status, data) {
  const text = data === undefined ? "" : JSON.stringify(data);
  return { ok: status >= 200 && status < 300, status, json: async () => data, text: async () => text };
}
globalThis.fetch = async (url, init = {}) => {
  const u = new URL(String(url));
  const p = u.pathname;
  server.calls.set(p, count(p) + 1);
  const method = init.method || "GET";
  if (p === "/v1/games") return respond(200, server.vaultGames);
  if (p === "/v1/jobs") return respond(200, []);
  if (p === "/v1/clients") return respond(200, []);
  if (p === "/v1/cache/summary") return respond(200, { total_bytes: 0, top_consumers: [] });
  if (p === "/v1/mapping") return respond(200, []);
  if (p === "/v1/settings") {
    return respond(200, {
      readonly: false,
      settings: [{ key: "steam_library_steamid", effective: server.steamid, source: "db", fallback: "", applies: "immediately", env_only: false }],
    });
  }
  if (p === "/v1/steam/owned-games") {
    assert.equal(u.searchParams.get("steamid"), server.steamid, "the relay is asked for the STORED steamid");
    if (server.ownedGate) await server.ownedGate;
    return respond(server.owned.status, server.owned.data);
  }
  if (p === "/v1/prefill" && method === "POST") {
    const body = JSON.parse(init.body);
    server.prefillBodies.push(body);
    return respond(200, body.game_ids.map((id) => Number(id.slice(6))).map((appid) => ({ appid, game_id: `steam:${appid}`, job_id: 1, status: "queued", deduplicated: false })));
  }
  if (/^\/v1\/games\/\d+$/.test(p)) {
    const appid = Number(decodeURIComponent(p.split("/").pop()).replace("steam:", ""));
    const g = server.vaultGames.find((x) => x.appid === appid);
    return g ? respond(200, { ...g, depots: [] }) : respond(404, { detail: "Unknown appid" });
  }
  return respond(404, { detail: "Not Found" });
};

// library.js first: it imports store-singleton.js itself, so its games/jobs
// subscriptions exist before the first poll resolves (same order as app.js).
const { renderLibrary } = await import("../js/views/library.js");
const { store } = await import("../js/store-singleton.js");

after(() => store.stop());

const tick = (ms = 15) => new Promise((r) => setTimeout(r, ms));
async function until(pred, label, timeoutMs = 2000) {
  const start = Date.now();
  while (!pred()) {
    if (Date.now() - start > timeoutMs) throw new Error(`timed out waiting for: ${label}`);
    await tick(5);
  }
}

const subText = (s) => s.querySelector(".lib-sub").textContent;
// WP LIBRARY-2: the notice shares ONE status line (`.lib-stat`) with the
// update-check text; the line hides only when every part of it is empty.
const noticeText = (s) => {
  const line = s.querySelector(".lib-stat");
  const span = line && line.querySelector(".lib-owned-text");
  // Pinned on every read: the live-region span is never hidden itself.
  assert.equal(span.hidden === true, false, "the live-region span must never be hidden; hide the whole line only");
  return line && !line.hidden ? span.textContent : "";
};
const cardGameIds = (s) => s.querySelectorAll(".card").map((c) => Number(c.dataset.gameId.replace(/^steam:/, "")));
const card = (s, appid) => s.querySelector(`.card[data-game-id="steam:${appid}"]`);

/** A click as the browser delivers it to the disclosure: the node's own
 * handler first, then the document's, with the path fixed at dispatch
 * (fake-dom's `dispatchEvent` does not bubble). */
function clickThrough(node) {
  const path = [];
  for (let n = node; n; n = n.parentNode) path.push(n);
  node.dispatchEvent({ type: "click", target: node });
  dom.document.dispatchEvent({ type: "click", target: node, composedPath: () => path });
}

async function openLibrary() {
  const section = renderLibrary();
  await until(() => cardGameIds(section).length >= server.vaultGames.length, "vault cards on screen");
  return section;
}

test("no SteamID set: header counts the vault's games (never 'owned'), a hint points at Settings, the relay is never called", async () => {
  server.steamid = "";
  const before = count("/v1/steam/owned-games");
  const s = await openLibrary();
  await until(() => /Settings/.test(noticeText(s)), "settings hint");
  assert.equal(subText(s), "3 games on the vault · 2 on the cache");
  assert.match(noticeText(s), /Set your SteamID64 in Settings/);
  const settingsBtn = s.querySelector('button.linkbtn[data-action="settings"]');
  assert.equal(settingsBtn.hidden, false, "an 'Open Settings' button");
  assert.equal(settingsBtn.textContent, "Open Settings");
  assert.equal(s.querySelector('button.linkbtn[data-action="reload"]').hidden, true, "nothing to reload without a SteamID");
  assert.equal(count("/v1/steam/owned-games"), before, "no SteamID -> no relay call");
  assert.deepEqual(cardGameIds(s).sort(), [10, 20, 30]);
});

test("MUTATION PIN (old header): with the SteamID set the header reads 'N owned · M on the cache' and owned-only games join the grid", async () => {
  server.steamid = STEAMID;
  const s = await openLibrary();
  await until(() => cardGameIds(s).length === 5, "merged grid");
  // 3 owned (10, 40, 50); 2 cached (10 and 30 — 30 is on the cache, not owned).
  // The pre-WP code printed `${games.length} owned` = "5 owned".
  assert.equal(subText(s), "3 owned · 2 on the cache");
  assert.deepEqual(cardGameIds(s).sort((a, b) => a - b), [10, 20, 30, 40, 50], "deduped by appid: 10 appears once");
});

test("an owned-only card shows 'Not cached' and has NO quick-action button; a vault 'not cached' card keeps its download pill", async () => {
  server.steamid = STEAMID;
  const s = await openLibrary();
  await until(() => card(s, 40) !== null, "owned-only card");
  const forty = card(s, 40);
  assert.equal(forty.querySelector(".state").textContent, "Not cached");
  assert.equal(forty.querySelector(".name").textContent, "Owned Forty");
  assert.equal(forty.querySelectorAll("button.icnact").length, 0, "no card quick action for an owned-only game");
  assert.equal(forty.querySelectorAll("button.icnact").length, 0);
  assert.equal(card(s, 20).querySelectorAll("button.icnact").length, 1, "vault-known not-cached card unchanged");
});

test("MUTATION PIN (no relay polling): poll ticks never re-fetch the owned list; only view open and Reload do", async () => {
  server.steamid = STEAMID;
  const s = await openLibrary();
  await until(() => cardGameIds(s).length === 5, "merged grid");
  // NITS-WEB-1: the grid can be complete from the previous test's owned list
  // before this open's relay call went out; let the open's load finish first.
  for (let n = -1; n !== count("/v1/steam/owned-games"); ) {
    n = count("/v1/steam/owned-games");
    await tick(50);
  }
  const afterOpen = count("/v1/steam/owned-games");
  const gamesBefore = count("/v1/games");
  for (let i = 0; i < 4; i++) {
    store.refreshNow();
    await tick(20);
  }
  await until(() => count("/v1/games") >= gamesBefore + 2, "games poll really ticked");
  assert.equal(count("/v1/steam/owned-games"), afterOpen, "a games/jobs tick must not call the relay");
  assert.equal(cardGameIds(s).length, 5, "owned-only cards survive a games tick (re-merged, not dropped)");

  const reload = s.querySelector('button.linkbtn[data-action="reload"]');
  assert.ok(reload, "a Reload Steam library button");
  assert.equal(reload.textContent, "Reload Steam library");
  reload.dispatchEvent({ type: "click" });
  await until(() => count("/v1/steam/owned-games") === afterOpen + 1, "reload fetch");
});

test("relay 409: vault games still show, the notice carries the existing no-key text, the header falls back to vault counts", async () => {
  server.steamid = STEAMID;
  server.owned = { status: 409, data: { detail: "The Steam Web API relay is not configured." } };
  try {
    const s = await openLibrary();
    await until(() => /Showing vault games only/.test(noticeText(s)), "error notice");
    assert.deepEqual(cardGameIds(s).sort(), [10, 20, 30], "the failure must not empty the library");
    assert.equal(noticeText(s), "No Steam Web API key is set. The server needs one to list the games you own. Showing vault games only.");
    assert.equal(subText(s), "3 games on the vault · 2 on the cache");
  } finally {
    server.owned = { status: 200, data: { configured: true, game_count: 3, games: [{ appid: 10, name: "Ten" }, { appid: 40, name: "Owned Forty" }, { appid: 50, name: "Owned Fifty" }] } };
  }
});

test("MUTATION PIN: relay 0 games -> the private-profile hint, and the header falls back to vault wording (never '0 owned')", async () => {
  server.steamid = STEAMID;
  server.owned = { status: 200, data: { configured: true, game_count: 0, games: [] } };
  try {
    const s = await openLibrary();
    await until(() => /probably private/.test(noticeText(s)), "private hint");
    assert.equal(subText(s), "3 games on the vault · 2 on the cache");
    assert.deepEqual(cardGameIds(s).sort(), [10, 20, 30]);
  } finally {
    server.owned = { status: 200, data: { configured: true, game_count: 3, games: [{ appid: 10, name: "Ten" }, { appid: 40, name: "Owned Forty" }, { appid: 50, name: "Owned Fifty" }] } };
  }
});

test("detail-only download: opening an owned-only card offers 'Download to cache', which queues exactly that appid", async () => {
  server.steamid = STEAMID;
  const s = await openLibrary();
  await until(() => card(s, 40) !== null, "owned-only card");
  card(s, 40).dispatchEvent({ type: "click" });
  const sheetButton = () =>
    dom.document.body.querySelectorAll("button").find((b) => b.textContent === "Download to cache") || null;
  await until(() => sheetButton() !== null, "detail sheet's download button");
  assert.equal(count("/v1/games/steam%3A40") >= 1, true, "the sheet asked the vault about the game (404 -> not tracked)");
  const before = server.prefillBodies.length;
  sheetButton().dispatchEvent({ type: "click" });
  await until(() => server.prefillBodies.length === before + 1, "prefill POST");
  assert.deepEqual(server.prefillBodies.at(-1), { game_ids: ["steam:40"] });
});

test("layout: the notice lives in the ONE status line under the toolbar row (WP LIBRARY-2)", async () => {
  const s = await openLibrary();
  assert.deepEqual(
    s.children.map((c) => c.className),
    ["page-head lib-head", "lib-bar", "lib-stat", "grid", "bulk"],
  );
  const row = s.querySelector(".lib-stat");
  assert.equal(row.querySelectorAll(".lib-owned-text").length, 1);
  assert.equal(row.querySelectorAll(".lib-upd").length, 1, "the update-check text shares the line");
});

test("css: the status line wraps anywhere and sets no width (WP WEB-FIX-3 phone rules)", async () => {
  const { readFileSync } = await import("node:fs");
  const css = readFileSync(new URL("../css/kit.css", import.meta.url), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
  const m = /(^|\})\s*\.kit \.lib-stat\s*\{([^}]*)\}/.exec(css);
  assert.ok(m, ".kit .lib-stat rule missing");
  assert.match(m[2], /overflow-wrap:\s*anywhere/);
  assert.match(m[2], /min-width:\s*0/);
  assert.doesNotMatch(m[2], /(^|[;\s])width:/);
});

test("the role=status notice is not rebuilt by an unrelated full render (a search keystroke) — no repeated announcements", async () => {
  server.steamid = "";
  const s = await openLibrary();
  await until(() => /Settings/.test(noticeText(s)), "settings hint");
  const note = s.querySelector(".lib-stat");
  const textSpan = note.querySelector(".lib-owned-text");
  textSpan.firstChild.__marker = "kept";
  const search = s.querySelectorAll("input").find((i) => i.id === "lib-q");
  search.value = "vault";
  search.dispatchEvent({ type: "input", target: search });
  assert.equal(s.querySelectorAll(".card").length, 3, "the search really re-rendered the grid");
  assert.equal(textSpan.firstChild.__marker === "kept", true, "the live-region text was not rewritten by the re-render");
  search.value = "";
  search.dispatchEvent({ type: "input", target: search });
});

test("MUTATION PIN (focus): the SAME Reload button node survives its own reload cycle, keeps focus, and is aria-disabled while loading", async () => {
  server.steamid = STEAMID;
  const s = await openLibrary();
  await until(() => cardGameIds(s).length === 5, "merged grid");
  const btn = s.querySelector('button.linkbtn[data-action="reload"]');
  assert.equal(btn.hidden, false);
  assert.equal(btn.getAttribute("aria-disabled"), "false");
  btn.__marker = "same-node";
  btn.focus();
  let release;
  server.ownedGate = new Promise((r) => (release = r));
  const before = count("/v1/steam/owned-games");
  try {
    btn.dispatchEvent({ type: "click" });
    await until(() => count("/v1/steam/owned-games") === before + 1, "reload request in flight");
    const during = s.querySelector('button.linkbtn[data-action="reload"]');
    assert.equal(during.__marker === "same-node", true, "the button was not rebuilt when loading started");
    assert.equal(during.getAttribute("aria-disabled"), "true", "busy while loading");
    assert.equal(during.disabled === true, false, "never `disabled` — that would drop focus");
    assert.equal(dom.document.activeElement === btn, true, "focus stays on the button");
    during.dispatchEvent({ type: "click" });
    await tick(20);
    assert.equal(count("/v1/steam/owned-games"), before + 1, "a click while loading starts no second request");
  } finally {
    server.ownedGate = null;
    release();
  }
  await until(() => btn.getAttribute("aria-disabled") === "false", "reload finished");
  assert.equal(s.querySelector(".lib-owned-text").hidden === true, false, "span visible (empty) when there is no text");
  const afterward = s.querySelector('button.linkbtn[data-action="reload"]');
  assert.equal(afterward.__marker === "same-node", true, "still the same node after the reload landed");
  assert.equal(dom.document.activeElement === btn, true);
  const status = s.querySelectorAll('[role="status"]').map((n) => n.className);
  assert.deepEqual(status, ["lib-owned-text"], "the live region is the text span only, never the buttons");
});

test("DESIGN-FIX-1b: the Filters popover's controls survive a filter change and a poll, so focus and typing do too", async () => {
  server.steamid = "";
  const plain = server.vaultGames;
  const withMeta = () =>
    plain.map((g) => ({ ...g, meta: { single_player: true, multiplayer: g.appid === 10, genres: [1], release_year: 2015, review_percent: 85 } }));
  server.vaultGames = withMeta();
  try {
    const s = await openLibrary();
    const panel = s.querySelector(".lib-meta");
    const active = () => dom.document.activeElement;
    s.querySelector(".lib-filters-btn").dispatchEvent({ type: "click" });
    assert.equal(panel.hidden, false);
    store.refreshNow();
    await until(() => panel.querySelector('[data-cat="multi"]') !== null, "the filter controls");

    const chip = panel.querySelector('[data-cat="multi"]');
    chip.focus();
    clickThrough(chip);
    assert.deepEqual(cardGameIds(s), [10], "the filter really applied");
    assert.equal(panel.querySelector('[data-cat="multi"]') === chip, true, "same chip node");
    assert.equal(chip.getAttribute("aria-pressed"), "true");
    assert.equal(active() === chip, true);
    assert.equal(panel.hidden, false, "still open");
    // Positive control: the same helper does reach the outside-click close.
    clickThrough(s.querySelector(".lib-sub"));
    assert.equal(panel.hidden, true, "a click outside closes");
    s.querySelector(".lib-filters-btn").dispatchEvent({ type: "click" });

    // Enter in a year field fires `change` while it keeps the focus.
    const year = panel.querySelector('[data-role="yearFrom"]');
    year.focus();
    year.value = "2016";
    year.dispatchEvent({ type: "change" });
    assert.equal(cardGameIds(s).length, 0, "nothing from 2016 on");
    assert.equal(panel.querySelector('[data-role="yearFrom"]') === year && active() === year, true, "same field, still focused");
    year.value = "1";
    year.dispatchEvent({ type: "change" });
    assert.equal(year.value, "2016", "a year outside the range is dropped, and the field says what is kept");

    // A poll that re-renders must not eat a half-typed year.
    year.value = "20";
    server.vaultGames = withMeta().filter((g) => g.appid !== 20);
    store.refreshNow();
    await until(() => /^2 games on the vault/.test(subText(s)), "a poll that re-renders");
    assert.equal(year.value, "20");
    assert.equal(active() === year, true);
    year.value = "";

    const clear = panel.querySelector('[data-role="clear-meta"]');
    assert.equal(clear.hidden, false);
    clear.focus();
    clear.dispatchEvent({ type: "click" });
    assert.equal(chip.getAttribute("aria-pressed"), "false");
    assert.equal(clear.hidden, true, "nothing left to clear");
    assert.equal(active() === s.querySelector(".lib-filters-btn"), true, "focus moves on, not to <body>");
    assert.deepEqual(cardGameIds(s).sort(), [10, 30]);
  } finally {
    server.vaultGames = plain;
  }
});

// ---------------------------------------------------------------------
// WP META-PANEL-STALE-1: metadata that arrives with a poll while the view
// is open. Cards carry a marker, so "the grid was not repainted" is checked
// without comparing nodes.
// ---------------------------------------------------------------------

const META = { single_player: true, multiplayer: false, genres: [1], release_year: 2015, review_percent: 85 };
const markCards = (s) => s.querySelectorAll(".card").forEach((c) => (c.__marker = "kept"));
const markedCards = (s) => s.querySelectorAll(".card").filter((c) => c.__marker === "kept").length;
const genreLabels = (panel) => panel.querySelector('[data-role="genre"]').children.map((o) => o.textContent);
const chipCount = (s, key) => s.querySelector(`.fchip[data-f="${key}"] .n`).textContent;
const metaNote = (panel) => {
  const n = panel.querySelector('.lib-meta-note[role="status"]');
  return n.hidden ? "" : n.textContent;
};

/** Open the library on three vault games without metadata; `poll(metas, added)`
 * serves `{appid: meta}` (plus the `added` rows) from then on and waits until
 * a poll applied it. */
async function withMetaPolls(run) {
  const plain = server.vaultGames;
  server.steamid = "";
  const poll = async (metas, added = []) => {
    server.vaultGames = [...plain, ...added].map((g) => ({ ...g, meta: metas[g.appid] ?? null }));
    const want = JSON.stringify(server.vaultGames);
    store.refreshNow();
    await until(() => JSON.stringify(store.snapshot("games")) === want, "the poll's games");
  };
  try {
    await poll({});
    const s = await openLibrary();
    // The open's owned load renders everything once when it lands. Wait for
    // it, or that render would paint the panel instead of the poll.
    await until(() => s.querySelector('button.linkbtn[data-action="reload"]').getAttribute("aria-disabled") === "false", "owned load landed");
    assert.equal(cardGameIds(s).length, 3);
    const panel = s.querySelector(".lib-meta");
    assert.match(panel.textContent, /carries store metadata yet/);
    markCards(s);
    await run({ s, panel, poll, filtersBtn: s.querySelector(".lib-filters-btn") });
    // Leave no filter behind for the next test.
    panel.querySelector('[data-role="clear-meta"]')?.dispatchEvent({ type: "click" });
  } finally {
    server.vaultGames = plain;
  }
}

test("META-PANEL-STALE-1: metadata arriving with the popover closed is there on the next open; the grid is not repainted", async () => {
  await withMetaPolls(async ({ s, panel, poll, filtersBtn }) => {
    const sortKeys = () => s.querySelector(".lib-sort-sel").children.map((o) => o.value);
    assert.equal(sortKeys().includes("rating"), false);
    await poll({ 10: META });
    assert.equal(panel.hidden, true, "a poll opens nothing");
    filtersBtn.dispatchEvent({ type: "click" });
    assert.equal(panel.querySelector('[data-role="no-meta"]') === null, true, "the note is gone");
    assert.deepEqual(genreLabels(panel), ["Any genre", "Action"]);
    assert.equal(sortKeys().includes("rating"), true, "the metadata sorts are offered too");
    assert.equal(markedCards(s), 3, "same cards");
  });
});

test("META-PANEL-STALE-1: an open popover swaps the note for the controls, then follows the genre list around a half-typed year", async () => {
  await withMetaPolls(async ({ s, panel, poll, filtersBtn }) => {
    filtersBtn.dispatchEvent({ type: "click" });
    await poll({ 10: META });
    assert.equal(panel.hidden, false, "still open");
    assert.deepEqual(genreLabels(panel), ["Any genre", "Action"]);

    const genre = panel.querySelector('[data-role="genre"]');
    genre.value = "1";
    genre.dispatchEvent({ type: "change" });
    assert.deepEqual(cardGameIds(s), [10]);
    markCards(s);
    const year = panel.querySelector('[data-role="yearFrom"]');
    year.focus();
    year.value = "20";
    await poll({ 10: { ...META, genres: [1, 3] }, 30: { ...META, genres: [2] } });
    assert.deepEqual(genreLabels(panel), ["Any genre", "Action", "RPG", "Strategy"]);
    assert.equal(genre.value, "1", "the chosen genre stays chosen");
    assert.equal(year.value, "20", "the half-typed year stays");
    assert.equal(panel.querySelector('[data-role="yearFrom"]') === year && dom.document.activeElement === year, true, "same field, still focused");
    assert.equal(panel.hidden, false);
    assert.equal(metaNote(panel), "1 game hidden: metadata unknown", "game 30 is known now, 20 is not");
    assert.equal(markedCards(s), 1, "the filter still yields the same card: not repainted");
    year.value = "";

    // A genre can leave the list again.
    await poll({ 10: META });
    assert.deepEqual(genreLabels(panel), ["Any genre", "Action"]);
  });
});

test("META-PANEL-STALE-1: an active filter follows new metadata in grid, chip counts and note, also for games the chip hides", async () => {
  await withMetaPolls(async ({ s, panel, poll }) => {
    const multi = { ...META, multiplayer: true };
    await poll({ 10: multi });
    panel.querySelector('[data-cat="multi"]').dispatchEvent({ type: "click" });
    assert.deepEqual(cardGameIds(s), [10]);
    assert.equal(chipCount(s, "all"), "1");
    assert.equal(metaNote(panel), "2 games hidden: metadata unknown");

    await poll({ 10: multi, 30: multi });
    assert.deepEqual(cardGameIds(s), [10, 30]);
    assert.equal(chipCount(s, "all"), "2");
    assert.equal(metaNote(panel), "1 game hidden: metadata unknown");

    // The "Cached" chip hides game 20: only the counts move, not the grid.
    const chips = s.querySelector(".fchip[data-f]").parentNode;
    const pick = (key) => chips.dispatchEvent({ type: "click", target: { closest: () => s.querySelector(`.fchip[data-f="${key}"]`) } });
    pick("cached");
    try {
      markCards(s);
      await poll({ 10: multi, 20: multi, 30: multi });
      assert.equal(chipCount(s, "all"), "3");
      assert.equal(metaNote(panel), "");
      assert.equal(markedCards(s), 2, "the visible cards are not repainted");
    } finally {
      pick("all");
    }
    await poll({ 10: META, 20: multi, 30: multi });
    assert.deepEqual(cardGameIds(s).sort(), [20, 30], "a game that stops matching leaves");
  });
});

test("META-PANEL-STALE-1: a rating sort is redone only when new metadata changes the order", async () => {
  await withMetaPolls(async ({ s, poll }) => {
    const rated = (n) => ({ ...META, review_percent: n });
    await poll({ 10: rated(90), 20: rated(80), 30: rated(70) });
    const sort = s.querySelector(".lib-sort-sel");
    const setSort = (key) => {
      sort.value = key;
      sort.dispatchEvent({ type: "change" });
    };
    setSort("rating");
    try {
      assert.deepEqual(cardGameIds(s), [10, 20, 30]);
      markCards(s);
      await poll({ 10: rated(91), 20: rated(80), 30: rated(70) });
      assert.equal(markedCards(s), 3, "same order: not repainted");
      await poll({ 10: rated(91), 20: rated(80), 30: rated(95) });
      assert.deepEqual(cardGameIds(s), [30, 10, 20]);
    } finally {
      setSort("name");
    }
  });
});

test("META-PANEL-STALE-1: metadata that goes away brings the note back, and the focus moves to the Filters button", async () => {
  await withMetaPolls(async ({ s, panel, poll, filtersBtn }) => {
    await poll({ 10: META });
    filtersBtn.dispatchEvent({ type: "click" });
    panel.querySelector('[data-role="yearTo"]').focus();
    await poll({});
    assert.match(panel.textContent, /carries store metadata yet/);
    assert.equal(panel.hidden, false);
    assert.equal(dom.document.activeElement === filtersBtn, true, "not dropped to <body>");
    assert.equal(markedCards(s), 3);
  });
});

const storedFilter = () => JSON.parse(storage.get("steamvault.libraryMetaFilter"));

test("META-PANEL-STALE-1: a chosen genre that no game carries any more stays selected, so \"Any genre\" can end the filter", async () => {
  await withMetaPolls(async ({ s, panel, poll }) => {
    await poll({ 10: { ...META, genres: [3] }, 30: META });
    const genre = panel.querySelector('[data-role="genre"]');
    genre.value = "3";
    genre.dispatchEvent({ type: "change" });
    assert.deepEqual(cardGameIds(s), [10]);
    await poll({ 10: META, 30: META });
    assert.equal(cardGameIds(s).length, 0, "the filter is still in force");
    assert.equal(genre.value, "3", "and the select says so");
    assert.deepEqual(genreLabels(panel), ["Any genre", "Action", "RPG"]);
    genre.value = "";
    genre.dispatchEvent({ type: "change" });
    assert.equal(cardGameIds(s).length, 3);
    assert.deepEqual(genreLabels(panel), ["Any genre", "Action"], "gone once it is no longer chosen");
  });
});

test("META-PANEL-STALE-1: metadata going away while a year is being typed keeps the stored year", async () => {
  await withMetaPolls(async ({ panel, poll, filtersBtn }) => {
    await poll({ 10: META });
    filtersBtn.dispatchEvent({ type: "click" });
    const year = panel.querySelector('[data-role="yearFrom"]');
    year.focus();
    year.value = "2015";
    year.dispatchEvent({ type: "change" });
    // A valid but uncommitted year: only the "controls are gone" guard stops it.
    year.value = "1999";
    // A browser fires the field's `change` when the focus moves away.
    const focus = filtersBtn.focus;
    let blurred = 0;
    filtersBtn.focus = function () {
      blurred += 1;
      year.dispatchEvent({ type: "change" });
      focus.call(this);
    };
    try {
      await poll({});
    } finally {
      filtersBtn.focus = focus;
    }
    assert.equal(blurred, 1);
    assert.equal(storedFilter().yearFrom, 2015);
    await poll({ 10: META });
    assert.equal(panel.querySelector('[data-role="yearFrom"]').value, "2015", "back with the metadata");
  });
});

test("DESIGN-NITS-3: a partial or bad year never replaces the stored one; an emptied field clears it", async () => {
  await withMetaPolls(async ({ panel, poll }) => {
    await poll({ 10: META });
    const year = panel.querySelector('[data-role="yearTo"]');
    const commit = (value, validity) => {
      year.value = value;
      year.validity = validity;
      year.dispatchEvent({ type: "change" });
    };
    commit("2015");
    for (const [value, badInput] of [["20", false], ["201", false], ["", true]]) {
      commit(value, { badInput });
      assert.equal(storedFilter().yearTo, 2015, `typed ${JSON.stringify(value)}`);
      assert.equal(year.value, "2015", "the field shows the year in force");
    }
    commit("", { badInput: false });
    assert.equal(storedFilter().yearTo, null);
    assert.equal(year.value, "");
  });
});

test("DESIGN-NITS-3: a stray \"-\" is cleared when an empty year field is left (no change event fires)", async () => {
  await withMetaPolls(async ({ panel, poll }) => {
    await poll({ 10: META });
    const year = panel.querySelector('[data-role="yearFrom"]');
    year.focus();
    year.value = "-"; // stands in for the browser's visible bad input
    year.dispatchEvent({ type: "blur" });
    assert.equal(year.value, "");
    year.value = "2015";
    year.dispatchEvent({ type: "change" });
    year.dispatchEvent({ type: "blur" });
    assert.equal(year.value, "2015", "a kept year stays");
  });
});

test("DESIGN-NITS-3: Clear filters pressed right after emptying the last year keeps the focus off <body>", async () => {
  await withMetaPolls(async ({ panel, poll, filtersBtn }) => {
    await poll({ 10: META });
    const year = panel.querySelector('[data-role="yearFrom"]');
    const clear = panel.querySelector('[data-role="clear-meta"]');
    year.focus();
    year.value = "2015";
    year.dispatchEvent({ type: "change" });
    year.value = "";
    let prevented = false;
    clear.dispatchEvent({ type: "mousedown", preventDefault: () => (prevented = true) });
    assert.equal(prevented, true, "the press does not take the focus, so the field does not commit under the pointer");
    assert.equal(clear.hidden, false, "the click still finds the button");
    // A browser commits the field when the click handler moves the focus.
    const focus = filtersBtn.focus;
    filtersBtn.focus = function () {
      year.dispatchEvent({ type: "change" });
      focus.call(this);
    };
    try {
      clear.dispatchEvent({ type: "click" });
    } finally {
      filtersBtn.focus = focus;
    }
    assert.equal(dom.document.activeElement === filtersBtn, true);
    assert.equal(storedFilter().yearFrom, null);
    assert.equal(clear.hidden, true);
  });
});

test("META-PANEL-STALE-1: metadata changing together with an added game in one poll updates grid, counts and panel", async () => {
  await withMetaPolls(async ({ s, panel, poll }) => {
    const multi = { ...META, multiplayer: true };
    await poll({ 10: multi });
    panel.querySelector('[data-cat="multi"]').dispatchEvent({ type: "click" });
    const year = panel.querySelector('[data-role="yearFrom"]');
    year.focus();
    year.value = "20";
    await poll({ 10: multi, 30: multi, 60: { ...multi, genres: [2] } }, [vaultGame(60, "Vault Sixty")]);
    assert.deepEqual(cardGameIds(s).sort(), [10, 30, 60]);
    assert.equal(chipCount(s, "all"), "3");
    assert.equal(metaNote(panel), "1 game hidden: metadata unknown");
    assert.deepEqual(genreLabels(panel), ["Any genre", "Action", "Strategy"]);
    assert.equal(year.value, "20");
    assert.equal(dom.document.activeElement === year, true);
    year.value = "";
  });
});
