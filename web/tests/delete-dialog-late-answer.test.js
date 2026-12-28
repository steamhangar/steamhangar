/**
 * A late answer never fills, enables, closes or reopens a delete dialog that
 * belongs to another game (WP DELETE-DIALOG-1): the Library's bulk delete
 * (views/library.js) and the detail sheet's (game-detail-sheet.js), each
 * with one request held back while a second dialog is opened.
 *
 * Harness: fake-dom.js, the real api.js / store-singleton and a routing
 * `fetch` fake whose answers can be held.
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { createFakeDom, fakeKeyEvent } from "./fake-dom.js";

const dom = createFakeDom();
globalThis.document = dom.document;
const storage = new Map([["steamvault.apiKey", "test-key"]]);
globalThis.window = dom.window;
dom.window.localStorage = {
  getItem: (k) => (storage.has(k) ? storage.get(k) : null),
  setItem: (k, v) => storage.set(k, String(v)),
};
Object.defineProperty(dom.window.location, "origin", { value: "http://vault.test" });
// The fake getElementById knows only #app.
const toastEl = dom.document.createElement("div");
const toastTextEl = dom.document.createElement("span");
const realGetById = dom.document.getElementById.bind(dom.document);
dom.document.getElementById = (id) => (id === "toast" ? toastEl : id === "toast-text" ? toastTextEl : realGetById(id));
const toastText = () => toastTextEl.textContent;

const GIB = 1_073_741_824;
const game = (appid, name, over = {}) => ({
  appid,
  name,
  status: "done",
  last_prefill_at: "2026-09-01T00:00:00Z",
  last_manifest_check: null,
  depot_count: 1,
  size_bytes: 2 * GIB,
  needs_force: false,
  installed_on: [],
  update_available: false,
  parent_appid: null,
  app_type: null,
  ...over,
});
const GAMES = [
  game(10, "Aurora Cascade"),
  game(20, "Starfall Legion", { app_type: "game" }),
  game(21, "Starfall Legion - Voice Pack", { parent_appid: 20, app_type: "dlc" }),
  game(30, "Copper Tides"),
];
const groupPlan = {
  appid: 20,
  with_packages: true,
  members: [
    { appid: 20, role: "parent", name: null, app_type: "game", depot_ids: [] },
    { appid: 21, role: "package", name: null, app_type: "dlc", depot_ids: [] },
  ],
  kept_children: [],
  delete_depots: [{ depotid: 201, size_bytes: 2 * GIB, owners: [20], shared_with_uncached: [] }],
  skipped_shared: [],
  unusable: [],
  total_bytes: 2 * GIB,
  blocked_by: [],
};
const MISMATCH = { status: 409, data: { detail: { message: "differ", server_members: [20], confirmed_members: [20, 21] } } };

/** "METHOD /path" of every request, and the held ones: key -> release(answer?). */
let calls = [];
const holds = new Map();
function hold(key) {
  let release;
  const answer = new Promise((r) => (release = r));
  holds.set(key, answer);
  return (override) => {
    holds.delete(key);
    release(override);
  };
}

function route(method, p) {
  if (p === "/v1/games") return { status: 200, data: GAMES };
  if (p === "/v1/jobs" || p === "/v1/mapping" || p === "/v1/clients") return { status: 200, data: [] };
  if (p === "/v1/settings") {
    // No SteamID: the owned list is not loaded (and not retried).
    const row = { key: "steam_library_steamid", effective: "", source: "db", fallback: "", applies: "immediately", env_only: false };
    return { status: 200, data: { readonly: false, settings: [row] } };
  }
  if (p === "/v1/cache/summary") return { status: 200, data: {} };
  if (p === "/v1/cache/20/delete-plan") return { status: 200, data: groupPlan };
  const g = p.match(/^\/v1\/games\/(\d+)$/);
  if (g) {
    const row = GAMES.find((x) => x.appid === Number(g[1]));
    return { status: 200, data: { ...row, depots: [{ depotid: row.appid * 10 + 1, shared: false, size_bytes: 2 * GIB }] } };
  }
  const c = p.match(/^\/v1\/cache\/(\d+)$/);
  if (c && method === "DELETE") {
    return {
      status: 200,
      data: { appid: Number(c[1]), deleted_depots: [], skipped_shared: [], failed: [], total_bytes_freed: Number(c[1]) * GIB },
    };
  }
  return { status: 404, data: { detail: "Not Found" } };
}
globalThis.fetch = async (url, init = {}) => {
  const p = new URL(String(url)).pathname;
  const method = (init.method || "GET").toUpperCase();
  const key = `${method} ${p}`;
  calls.push(key);
  const override = holds.has(key) ? await holds.get(key) : undefined;
  const { status, data } = override || route(method, p);
  const text = JSON.stringify(data);
  return { ok: status >= 200 && status < 300, status, json: async () => data, text: async () => text };
};

const { renderLibrary } = await import("../js/views/library.js");
const { openDetail } = await import("../js/components/game-detail-sheet.js");
const { store } = await import("../js/store-singleton.js");
const { navigateTo } = await import("../js/router.js");
const { initToast } = await import("../js/components/toast.js");
initToast();

after(() => {
  store.stop();
  navigateTo("downloads"); // stops the Library's update-check poll
});
beforeEach(() => {
  calls = [];
  holds.clear();
  toastTextEl.textContent = "";
});

const tick = (ms = 30) => new Promise((r) => setTimeout(r, ms));
async function until(pred, label, timeoutMs = 3000) {
  const start = Date.now();
  while (!pred()) {
    if (Date.now() - start > timeoutMs) throw new Error(`timed out waiting for: ${label}`);
    await tick(5);
  }
}
const click = (node) => node.dispatchEvent({ type: "click" });
const escape = () => dom.document.dispatchEvent(fakeKeyEvent("Escape"));
const deletes = () => calls.filter((c) => c.startsWith("DELETE "));
const sent = (key) => until(() => calls.includes(key), key);

/** The open delete dialog, or undefined. */
const dialog = () => dom.document.body.querySelectorAll(".dialog-backdrop").find((b) => b.classList.contains("on"));
const intro = () => dialog().querySelector(".dialog p").textContent;
const yes = () => dialog().querySelector("button.btn.danger");
const keep = () => dialog().querySelector("button.btn.ghost");
const CALCULATING = "Calculating what this would free…";

let section;
async function openLibrary() {
  navigateTo("downloads"); // leaves select mode and closes any dialog
  navigateTo("library");
  store.refreshNow();
  section = renderLibrary();
  dom.appRoot.replaceChildren(section);
  await until(() => section.querySelectorAll(".card").length === 3, "three cards");
}
const card = (appid) => section.querySelector(`.card[data-appid="${appid}"]`);
const picked = () => section.querySelector(".bulkhead .count b").textContent;
function pickAndOpen(appid) {
  card(appid).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  assert.equal(picked(), "1", `only ${appid} is picked`);
  click(section.querySelector(".bulkbtns .btn.danger"));
  assert.ok(dialog(), "the delete dialog is open");
}
const unpick = (appid) => click(card(appid));

for (const [what, answer] of [
  ["plan", undefined],
  ["error", { status: 500, data: { detail: "disk gone" } }],
]) {
  test(`library: a late ${what} for game A leaves the dialog of game B alone`, async () => {
    await openLibrary();
    const releaseA = hold("GET /v1/games/10");
    pickAndOpen(10);
    await sent("GET /v1/games/10");
    click(keep());
    unpick(10);

    const releaseB = hold("GET /v1/games/30");
    pickAndOpen(30);
    await sent("GET /v1/games/30");
    releaseA(answer);
    await tick();
    assert.equal(intro(), CALCULATING, "A's answer is dropped");
    assert.equal(yes().disabled, true, "Delete waits for B's own plan");

    releaseB();
    await until(() => !yes().disabled, "B's plan");
    assert.match(intro(), /^Deleting Copper Tides frees about/);
    click(yes());
    await until(() => !dialog(), "dialog closed after the delete");
    assert.deepEqual(deletes(), ["DELETE /v1/cache/30"]);
  });
}

test("library: a late plain error does not disable or overwrite a finished dialog", async () => {
  await openLibrary();
  const releaseA = hold("GET /v1/games/10");
  pickAndOpen(10);
  await sent("GET /v1/games/10");
  click(keep());
  unpick(10);
  pickAndOpen(30);
  await until(() => !yes().disabled, "B's plan");
  releaseA({ status: 500, data: { detail: "disk gone" } });
  await tick();
  assert.match(intro(), /^Deleting Copper Tides frees about/);
  assert.equal(yes().disabled, false);
  click(keep());
});

test("library: a late plain plan does not enable Delete in a group dialog before the group's plan is there", async () => {
  await openLibrary();
  const releaseA = hold("GET /v1/games/10");
  pickAndOpen(10);
  await sent("GET /v1/games/10");
  click(keep());
  unpick(10);

  const releaseGroup = hold("GET /v1/cache/20/delete-plan");
  pickAndOpen(20);
  await sent("GET /v1/cache/20/delete-plan");
  releaseA();
  await tick();
  assert.equal(intro(), CALCULATING);
  assert.equal(yes().disabled, true, "no plain delete of the parent possible");
  releaseGroup();
  await until(() => !yes().disabled, "the group's plan");
  assert.match(intro(), /^Deleting Starfall Legion and its 1 content package/);
  click(keep());
});

test("library: a delete that ends after Escape neither closes nor enables the next dialog, and keeps its selection", async () => {
  await openLibrary();
  const releaseDelete = hold("DELETE /v1/cache/10");
  pickAndOpen(10);
  await until(() => !yes().disabled, "A's plan");
  click(yes());
  await sent("DELETE /v1/cache/10");
  escape();
  assert.equal(dialog(), undefined, "Escape closes a busy dialog");
  unpick(10);

  const releaseGroup = hold("GET /v1/cache/20/delete-plan");
  pickAndOpen(20);
  await sent("GET /v1/cache/20/delete-plan");
  assert.equal(keep().disabled, false, "Keep is not left busy by A's delete");
  releaseDelete();
  await until(() => toastText() === "Freed 10.0 GB", "A's result is reported");
  assert.ok(dialog(), "the group's dialog stays open");
  assert.equal(yes().disabled, true, "Delete still waits for the group's plan");
  assert.equal(picked(), "1", "the new selection survives");
  releaseGroup();
  await until(() => !yes().disabled, "the group's plan");
  click(keep());
});

async function openSheetDialog(appid, name) {
  openDetail(appid, name);
  const deleteButton = () =>
    dom.document.body.querySelectorAll("button").find((b) => b.textContent === "Delete from cache" && b.classList.contains("danger"));
  const tab = () => dom.document.body.querySelector('[data-role="tab-maintenance"]');
  await until(tab, `the sheet of ${name}`);
  click(tab());
  await until(deleteButton, "the delete button");
  click(deleteButton());
  await until(() => dialog() && !yes().disabled, `the delete plan of ${name}`);
}

for (const [what, answer] of [
  ["success", undefined],
  ["error", { status: 500, data: { detail: "disk gone" } }],
]) {
  test(`detail sheet: a late delete ${what} for game A leaves sheet and dialog of game B open`, async () => {
    await openLibrary();
    const releaseDelete = hold("DELETE /v1/cache/10");
    await openSheetDialog(10, "Aurora Cascade");
    click(yes());
    await sent("DELETE /v1/cache/10");
    escape(); // the dialog
    escape(); // the sheet

    await openSheetDialog(30, "Copper Tides");
    assert.equal(keep().disabled, false, "Keep is not left busy by A's delete");
    releaseDelete(answer);
    await until(() => toastText() !== "", "A's result is reported");
    await tick();
    assert.ok(dialog(), "B's dialog stays open");
    assert.match(intro(), /^Deleting Copper Tides frees about/);
    click(yes());
    await until(() => !dialog(), "B's dialog closes after its own delete");
    assert.deepEqual(deletes(), ["DELETE /v1/cache/10", "DELETE /v1/cache/30"]);
  });
}

test("detail sheet: a late 409 'members differ' for group A does not ask again in the sheet of game B", async () => {
  await openLibrary();
  const releaseDelete = hold("DELETE /v1/cache/20");
  await openSheetDialog(20, "Starfall Legion");
  click(yes());
  await sent("DELETE /v1/cache/20");
  escape();
  escape();

  await openSheetDialog(30, "Copper Tides");
  releaseDelete(MISMATCH);
  await until(() => toastText() !== "", "A's result is reported");
  await tick();
  assert.match(intro(), /^Deleting Copper Tides frees about/, "B's dialog is untouched");
  assert.equal(calls.includes("GET /v1/cache/30/delete-plan"), false, "no group plan is fetched for B");
  click(keep());
});
