/**
 * DOM-wiring pins for content-package groups in `web/js/views/library.js`
 * (WP TOOL-APPS-2c, ADR-0022): one card per group against the real
 * api.js -> fetch path, the exact group size from the depot lists, an older
 * vault-api response rendering flat, a package's tick rebuilding its group
 * card, and bulk download of a picked group card sending exactly the
 * targets the same rows would get ungrouped.
 *
 * Harness as in library-update-check-wiring.test.js.
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test, after } from "node:test";
import assert from "node:assert/strict";
import { createFakeDom } from "./fake-dom.js";

const dom = createFakeDom();
globalThis.document = dom.document;
const toastEl = dom.document.createElement("div");
const toastText = dom.document.createElement("span");
const realGetById = dom.document.getElementById.bind(dom.document);
dom.document.getElementById = (id) => (id === "toast" ? toastEl : id === "toast-text" ? toastText : realGetById(id));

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

const GIB = 1_073_741_824;
function vaultGame(appid, name, overrides = {}) {
  return {
    appid, game_id: `steam:${appid}`,
    name,
    status: "done",
    last_prefill_at: "2026-09-01T00:00:00Z",
    last_manifest_check: null,
    depot_count: 1,
    size_bytes: 2 * GIB,
    needs_force: false,
    installed_on: [],
    update_available: false,
    update_checked_at: null,
    parent_appid: null, parent_game_id: null,
    app_type: null,
    ...overrides,
  };
}

function freshGames() {
  return [
    vaultGame(10, "Aurora Cascade"),
    // WP TOOL-APPS-2: the server's depot union (2.5 GiB; the list sizes
    // 2 + 1 would sum to 3).
    vaultGame(20, "Starfall Legion", { app_type: "game", group_size_bytes: 2.5 * GIB }),
    vaultGame(21, "Starfall Legion - Voice Pack", { parent_appid: 20, parent_game_id: "steam:20", app_type: "dlc", size_bytes: 1 * GIB, depot_count: 2 }),
    vaultGame(22, "Starfall Legion - Cosmetics", {
      parent_appid: 20, parent_game_id: "steam:20",
      app_type: "dlc",
      status: "error",
      size_bytes: null,
      depot_count: 0,
    }),
  ];
}
// Parent 1.5 + 0.5 shared, package 0.5 + the same 0.5 shared: union 2.5 GiB,
// while the two list sizes (2 + 1) sum to 3.
const DEPOTS = {
  20: [{ depotid: 201, shared: false, size_bytes: 1.5 * GIB }, { depotid: 299, shared: true, size_bytes: 0.5 * GIB }],
  21: [
    { depotid: 211, shared: false, size_bytes: 0.5 * GIB },
    { depotid: 299, shared: true, size_bytes: 0.5 * GIB },
  ],
};

const server = {
  mode: "new",
  games: freshGames(),
  prefillBodies: [],
  calls: new Map(),
  // grouped delete: the server's current delete set, and the DELETE queries
  planMembers: [20, 21, 22],
  deletes: [],
  planBlocked: false,
};
function groupPlan() {
  return {
    appid: 20, game_id: "steam:20",
    with_packages: true,
    members: server.planMembers.map((appid) => ({
      appid, game_id: `steam:${appid}`,
      role: appid === 20 ? "parent" : "package",
      name: appid === 23 ? "Starfall Legion - Late Pack" : null,
      app_type: appid === 20 ? "game" : "dlc",
      depot_ids: [],
    })),
    kept_children: [],
    delete_depots: [{ depotid: 201, size_bytes: 2 * GIB, owners: [20], shared_with_uncached: [] }],
    skipped_shared: [{ depotid: 299, shared_with: [10] }],
    unusable: [],
    total_bytes: 2 * GIB,
    blocked_by: server.planBlocked ? [{ appid: 22, game_id: "steam:22", job_id: 77, type: "prefill", status: "running" }] : [],
  };
}
const count = (key) => server.calls.get(key) || 0;
function respond(status, data) {
  const text = data === undefined ? "" : JSON.stringify(data);
  return { ok: status >= 200 && status < 300, status, json: async () => data, text: async () => text };
}
// "flat": every row ungrouped (parent_appid null), as the server sends a
// list without content packages (no "older vault-api" mode since
// OLD-SERVER-FALLBACK-1).
const strip = (g) => ({ ...g, parent_appid: null, parent_game_id: null, app_type: null, group_size_bytes: g.size_bytes ?? null });
globalThis.fetch = async (url, init = {}) => {
  const u = new URL(String(url));
  const p = u.pathname;
  const method = init.method || "GET";
  server.calls.set(`${method} ${p}`, count(`${method} ${p}`) + 1);
  if (p === "/v1/games") return respond(200, server.mode === "new" ? server.games : server.games.map(strip));
  const m = p.match(/^\/v1\/games\/steam%3A(\d+)$/);
  if (m) {
    const g = server.games.find((x) => x.appid === Number(m[1]));
    return g ? respond(200, { ...g, depots: DEPOTS[g.appid] || [] }) : respond(404, { detail: "nope" });
  }
  if (p === "/v1/jobs") return respond(200, []);
  if (p === "/v1/mapping") return respond(200, []);
  if (p === "/v1/cache/steam%3A10" && method === "DELETE") {
    server.deletes.push(`10${u.search}`);
    return respond(200, { appid: 10, game_id: "steam:10", deleted_depots: [], skipped_shared: [], failed: [], total_bytes_freed: 1 * GIB });
  }
  if (p === "/v1/cache/steam%3A20/delete-plan" && method === "GET") {
    if (u.searchParams.get("with_packages") !== "true") return respond(422, { detail: "rig: expected with_packages=true" });
    return respond(200, groupPlan());
  }
  if (p === "/v1/cache/steam%3A20" && method === "DELETE") {
    server.deletes.push(u.search);
    const confirmed = (u.searchParams.get("members") || "").split(",").map((id) => Number(id.replace("steam:", ""))).sort((a, b) => a - b);
    const current = server.planMembers.slice().sort((a, b) => a - b);
    if (u.searchParams.get("with_packages") !== "true" || JSON.stringify(confirmed) !== JSON.stringify(current)) {
      return respond(409, { detail: { message: "differ", server_members: current, confirmed_members: confirmed } });
    }
    return respond(200, { appid: 20, game_id: "steam:20", deleted_depots: [], skipped_shared: [], failed: [], total_bytes_freed: 2 * GIB, with_packages: true });
  }
  if (p === "/v1/prefill" && method === "POST") {
    const body = JSON.parse(init.body);
    server.prefillBodies.push(body);
    return respond(202, body.game_ids.map((id) => Number(id.slice(6))).map((appid, i) => ({ appid, game_id: `steam:${appid}`, job_id: 500 + i, status: "queued", deduplicated: false })));
  }
  if (p === "/v1/settings") {
    return respond(200, {
      readonly: false,
      settings: [{ key: "steam_library_steamid", effective: "", source: "db", fallback: "", applies: "immediately", env_only: false }],
    });
  }
  return respond(404, { detail: "Not Found" });
};

const { renderLibrary } = await import("../js/views/library.js");
const { store } = await import("../js/store-singleton.js");
const { cacheDeletes } = await import("../js/delete-singleton.js");
const { navigateTo } = await import("../js/router.js");
const { initToast } = await import("../js/components/toast.js");
initToast();

after(() => store.stop());

const tick = (ms = 15) => new Promise((r) => setTimeout(r, ms));
async function until(pred, label, timeoutMs = 3000) {
  const start = Date.now();
  while (!pred()) {
    if (Date.now() - start > timeoutMs) throw new Error(`timed out waiting for: ${label}`);
    await tick(5);
  }
}
const cards = (s) => s.querySelectorAll(".card").map((c) => Number(c.dataset.gameId.replace(/^steam:/, "")));
const card = (s, appid) => s.querySelector(`.card[data-game-id="steam:${appid}"]`);

async function openLibrary(expectCards) {
  pathname = "/library";
  navigateTo("library");
  store.refreshNow();
  const section = renderLibrary();
  await until(() => cards(section).length === expectCards, `${expectCards} cards on screen`);
  return section;
}

test("one card per group: packages hidden from the grid, the line and the failed warning on the parent's card", async () => {
  server.mode = "new";
  server.games = freshGames();
  const s = await openLibrary(2);
  assert.deepEqual(cards(s), [10, 20]);
  const g = card(s, 20);
  assert.equal(g.querySelector(".pkgline .pkgn").textContent, "+2 content packages");
  assert.equal(g.querySelector(".pkgline .pkgfail .pkgfailtext").textContent, "1 failed");
  assert.equal(g.dataset.dk, "cached");
  const failedChip = s.querySelector('.fchip[data-f="failed"] .n');
  assert.equal(failedChip.textContent, "1", "the Failed chip counts the group once");
  assert.equal(s.querySelector('.fchip[data-f="all"] .n').textContent, "2");
});

test("MUTATION PIN -- the group card shows the server's group_size_bytes (2.5 GiB, not the 3 GiB sum) without any per-member request", async () => {
  server.mode = "new";
  server.games = freshGames();
  const s = await openLibrary(2);
  assert.equal(card(s, 20).querySelector(".meta .size").textContent, "2.5 GB");
  await tick(30);
  for (const id of [20, 21, 22]) assert.equal(count(`GET /v1/games/steam%3A${id}`), 0, `no detail read for ${id}`);
});

test("a server with grouping but without group_size_bytes shows the parent's own size, still with no extra request", async () => {
  server.mode = "new";
  server.games = freshGames().map(({ group_size_bytes, ...rest }) => rest);
  const s = await openLibrary(2);
  await until(() => card(s, 20).querySelector(".meta .size").textContent === "2.0 GB", "parent's own size after the re-read");
  await tick(30);
  assert.equal(count("GET /v1/games/steam%3A20") + count("GET /v1/games/steam%3A21"), 0);
  server.games = freshGames();
});

test("a package's games tick rebuilds its group card (the failed warning goes away)", async () => {
  server.mode = "new";
  server.games = freshGames();
  const s = await openLibrary(2);
  assert.equal(card(s, 20).dataset.gk, "2:1");
  server.games = server.games.map((g) => (g.appid === 22 ? { ...g, status: "done", size_bytes: 1 * GIB, depot_count: 1 } : g));
  store.refreshNow();
  await until(() => card(s, 20)?.dataset.gk === "2:0", "group card rebuilt");
  assert.equal(card(s, 20).querySelector(".pkgfail"), null);
  assert.equal(card(s, 22), null, "the package never gets a card of its own");
});

test("MUTATION PIN -- rows with parent_appid null render the flat list unchanged", async () => {
  server.mode = "flat";
  server.games = freshGames();
  const s = await openLibrary(4);
  // WP LIB-SORT: the default order is Name A-Z now ("Cosmetics" before "Voice Pack").
  assert.deepEqual(cards(s), [10, 20, 22, 21]);
  assert.equal(s.querySelector(".pkgline"), null);
  server.mode = "new";
});

test("MUTATION PIN (ADR-0022 §4) -- bulk download of a picked group card targets exactly what the same rows get ungrouped", async () => {
  server.mode = "new";
  server.games = freshGames();
  const s = await openLibrary(2);
  card(s, 20).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  await until(() => s.querySelector(".bulk").classList.contains("up"), "select mode");
  const primary = s.querySelector(".bulkbtns .btn.pri");
  // Ungrouped, the three rows classify as: 20 cached, 21 cached, 22 failed -> retry.
  assert.equal(primary.disabled, false);
  assert.equal(primary.textContent, "Download 1 of 3");
  primary.dispatchEvent({ type: "click" });
  await until(() => server.prefillBodies.length === 1, "POST /v1/prefill sent");
  assert.deepEqual(server.prefillBodies[0], { game_ids: ["steam:22"] });
});

test("MUTATION PIN (ADR-0022 §4) -- deleting a group card: the server's plan lists every package, DELETE closes the dialog and sends exactly those members; after a 409 a new confirm lists the new set", async () => {
  server.mode = "new";
  server.games = freshGames();
  server.planMembers = [20, 21, 22];
  server.deletes = [];
  const s = await openLibrary(2);
  card(s, 20).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  await until(() => s.querySelector(".bulk").classList.contains("up"), "select mode");
  const del = s.querySelector(".bulkbtns .btn.danger");
  assert.equal(del.textContent, "Delete 1 game");
  del.dispatchEvent({ type: "click" });
  const dialog = () => dom.document.body.querySelectorAll(".dialog-backdrop").find((b) => b.classList.contains("on"));
  const members = () => dialog().querySelector('[data-role="members"]')?.querySelectorAll("li").map((li) => Number(li.dataset.gameId.replace(/^steam:/, ""))) || [];
  await until(() => dialog() && members().length === 3, "plan listed");
  const text = dialog().querySelector(".dialog p").textContent;
  assert.equal(text, "Deleting Starfall Legion and its 2 content packages frees about 2.0 GB.");
  assert.equal(dialog().querySelector('[data-role="kept-depots"] .why').textContent, "Aurora Cascade still uses it");
  const yes = dialog().querySelector("button.btn.danger");
  assert.equal(yes.disabled, false);

  // A package was classified between preview and click: the server says 409.
  server.planMembers = [20, 21, 22, 23];
  const results = [];
  const off = cacheDeletes.subscribe("result", (events) => results.push(events));
  yes.dispatchEvent({ type: "click" });
  assert.equal(dialog(), undefined, "the dialog is closed at once");
  await until(() => server.deletes.length === 1 && results.length === 1, "first DELETE answered");
  assert.equal(server.deletes[0], "?with_packages=true&members=steam%3A20%2Csteam%3A21%2Csteam%3A22");
  assert.deepEqual(results[0].map((e) => [e.type, e.appid]), [["delete_failed", 20]]);
  assert.match(results[0][0].text, /nothing was deleted\. Open the game/);
  assert.equal(count("GET /v1/cache/steam%3A20/delete-plan"), 1, "no dialog comes back on its own");

  // Confirming again fetches the plan anew and sends the new list.
  await until(() => !cacheDeletes.isDeleting("steam:20"), "mark gone");
  card(s, 20).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  s.querySelector(".bulkbtns .btn.danger").dispatchEvent({ type: "click" });
  await until(() => dialog() && members().length === 4, "new plan listed");
  assert.equal(dialog().querySelector('[data-role="members"]').parentNode.querySelector(".cflabel").textContent, "Will be deleted (4)");
  dialog().querySelector("button.btn.danger").dispatchEvent({ type: "click" });
  await until(() => results.length === 2, "second DELETE answered");
  assert.equal(server.deletes[1], "?with_packages=true&members=steam%3A20%2Csteam%3A21%2Csteam%3A22%2Csteam%3A23");
  assert.deepEqual(results[1].map((e) => [e.type, e.text]), [["delete_finished", "Freed 2.0 GB."]]);
  await until(() => !cacheDeletes.isDeleting("steam:20"), "mark gone again");
  off();
});

test("MUTATION PIN -- a group plan with a member job in flight (blocked_by) leaves Delete disabled and says why", async () => {
  server.mode = "new";
  server.games = freshGames();
  server.planMembers = [20, 21, 22];
  server.planBlocked = true;
  try {
    const s = await openLibrary(2);
    card(s, 20).dispatchEvent({ type: "contextmenu", preventDefault() {} });
    await until(() => s.querySelector(".bulk").classList.contains("up"), "select mode");
    s.querySelector(".bulkbtns .btn.danger").dispatchEvent({ type: "click" });
    const dialog = () => dom.document.body.querySelectorAll(".dialog-backdrop").find((b) => b.classList.contains("on"));
    await until(() => dialog()?.querySelector('[data-role="blocked"]'), "blocked line shown");
    assert.equal(dialog().querySelector("button.btn.danger").disabled, true);
    assert.match(dialog().querySelector('[data-role="blocked"]').textContent, /Download running/);
    dialog().querySelector("button.btn.ghost").dispatchEvent({ type: "click" });
    s.querySelector(".bulkhead .btn").dispatchEvent({ type: "click" });
  } finally {
    server.planBlocked = false;
  }
});

test("mixed bulk delete: the plain games get a heading naming them; the selection ends at once and both games are sent", async () => {
  server.mode = "new";
  server.games = freshGames();
  server.planMembers = [20, 21, 22];
  server.deletes = [];
  const s = await openLibrary(2);
  card(s, 10).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  await until(() => s.querySelector(".bulk").classList.contains("up"), "select mode");
  card(s, 20).dispatchEvent({ type: "click" });
  await until(() => s.querySelector(".bulkhead .count b").textContent === "2", "two picked");
  s.querySelector(".bulkbtns .btn.danger").dispatchEvent({ type: "click" });
  const dialog = () => dom.document.body.querySelectorAll(".dialog-backdrop").find((b) => b.classList.contains("on"));
  await until(() => dialog()?.querySelector('[data-role="members"]'), "plans shown");
  assert.equal(dialog().querySelector('[data-role="plain-heading"]').textContent, "Aurora Cascade");
  dialog().querySelector("button.btn.danger").dispatchEvent({ type: "click" });
  assert.equal(dialog(), undefined);
  assert.equal(s.querySelector(".bulk").classList.contains("up"), false, "select mode is over");
  assert.equal(toastText.textContent, "Deleting 2 games…");
  await until(() => !cacheDeletes.isDeleting("steam:10") && !cacheDeletes.isDeleting("steam:20"), "both done");
  assert.deepEqual(server.deletes, ["10", "?with_packages=true&members=steam%3A20%2Csteam%3A21%2Csteam%3A22"]);
});

test("a late plan of a plain game does not reach the dialog of a group (WP DELETE-BG-1a)", async () => {
  server.mode = "new";
  server.games = freshGames();
  server.planMembers = [20, 21, 22];
  const s = await openLibrary(2);
  const dialog = () => dom.document.body.querySelectorAll(".dialog-backdrop").find((b) => b.classList.contains("on"));
  const ask = (id) => {
    card(s, id).dispatchEvent({ type: "contextmenu", preventDefault() {} });
    s.querySelector(".bulkbtns .btn.danger").dispatchEvent({ type: "click" });
  };
  const realFetch = globalThis.fetch;
  let release;
  const held = new Promise((r) => (release = r));
  globalThis.fetch = async (url, init) => {
    const answer = realFetch(url, init);
    if (new URL(String(url)).pathname === "/v1/games/steam%3A10") await held;
    return answer;
  };
  try {
    ask(10);
    dialog().querySelector("button.btn.ghost").dispatchEvent({ type: "click" });
    s.querySelector(".bulkhead .btn").dispatchEvent({ type: "click" });
    ask(20);
    await until(() => dialog().querySelector('[data-role="members"]'), "the group's plan");
    const before = dialog().textContent;
    release();
    await new Promise((r) => setTimeout(r, 40));
    assert.equal(dialog().textContent, before);
    dialog().querySelector("button.btn.ghost").dispatchEvent({ type: "click" });
    s.querySelector(".bulkhead .btn").dispatchEvent({ type: "click" });
  } finally {
    release();
    globalThis.fetch = realFetch;
  }
});
