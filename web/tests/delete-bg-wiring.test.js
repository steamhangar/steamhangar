/**
 * DOM wiring of the background delete (WP DELETE-BG-1a): the real detail
 * sheet, Library, notification panel, api.js and store against a fake
 * `fetch` whose DELETE answers are held by the test. The rules and texts are
 * pinned in cache-delete.test.js.
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test, after } from "node:test";
import assert from "node:assert/strict";
import { createFakeDom } from "./fake-dom.js";

const dom = createFakeDom();
globalThis.document = dom.document;
globalThis.window = dom.window;
const storage = new Map([["steamvault.apiKey", "test-key"]]);
dom.window.localStorage = {
  getItem: (k) => (storage.has(k) ? storage.get(k) : null),
  setItem: (k, v) => storage.set(k, String(v)),
};
Object.defineProperty(dom.window.location, "origin", { value: "http://vault.test" });
const byId = new Map();
for (const [id, tag] of [["toast", "div"], ["toast-text", "span"], ["btn-notifs", "button"], ["npip", "span"]]) {
  const node = dom.document.createElement(tag);
  node.id = id;
  byId.set(id, node);
}
const realGetById = dom.document.getElementById.bind(dom.document);
dom.document.getElementById = (id) => byId.get(id) || realGetById(id);

const GIB = 1_073_741_824;
const game = (appid, name) => ({
  appid, game_id: `steam:${appid}`, name, status: "done", last_prefill_at: "2026-10-01T00:00:00Z", last_manifest_check: new Date().toISOString(),
  size_bytes: 2 * GIB, needs_force: false, installed_on: [], update_available: true, cache_complete_pct: 90,
  cache_expected_bytes: 3 * GIB, cache_present_bytes: 2 * GIB, cache_missing_chunks: 4, parent_appid: null, parent_game_id: null,
});
const server = { games: [game(10, "Aurora"), game(11, "Borealis"), game(12, "Cirrus")], deletes: [], gamePolls: 0 };
const plans = new Map(); // appid -> gate of GET /v1/games/{appid}
const respond = (status, data) => ({ ok: status < 300, status, text: async () => JSON.stringify(data) });
globalThis.fetch = async (url, init = {}) => {
  const p = new URL(String(url)).pathname;
  const method = init.method || "GET";
  if (p === "/v1/games") {
    server.gamePolls++;
    return respond(200, server.games);
  }
  if (["/v1/jobs", "/v1/clients", "/v1/mapping"].includes(p)) return respond(200, []);
  let m = p.match(/^\/v1\/games\/steam%3A(\d+)$/);
  if (m) {
    const g = server.games.find((x) => x.appid === Number(m[1]));
    if (plans.has(g.appid) && (await plans.get(g.appid).promise) === "fail") return respond(500, { detail: "Disk error" });
    return respond(200, { ...g, depots: [{ depotid: g.appid * 10, shared: false, size_bytes: g.size_bytes }] });
  }
  m = p.match(/^\/v1\/cache\/steam%3A(\d+)$/);
  if (m && method === "DELETE") {
    const appid = Number(m[1]);
    return new Promise((resolve) =>
      server.deletes.push({
        appid, game_id: `steam:${appid}`,
        done(gib) {
          server.games = server.games.map((g) =>
            g.appid === appid
              ? { ...g, size_bytes: null, status: "idle", last_prefill_at: null, update_available: false, cache_complete_pct: null }
              : g,
          );
          resolve(respond(200, { appid, game_id: `steam:${appid}`, failed: [], total_bytes_freed: gib * GIB }));
        },
        fail: (status, detail) => resolve(respond(status, { detail })),
      }),
    );
  }
  return respond(404, { detail: "Not Found" });
};

const { initToast } = await import("../js/components/toast.js");
initToast();
const { renderLibrary } = await import("../js/views/library.js");
const { store } = await import("../js/store-singleton.js");
const { cacheDeletes } = await import("../js/delete-singleton.js");
await import("../js/components/notifications.js");
after(() => store.stop());

const tick = (ms = 5) => new Promise((r) => setTimeout(r, ms));
async function until(pred, label, timeoutMs = 3000) {
  const start = Date.now();
  while (!pred()) {
    if (Date.now() - start > timeoutMs) throw new Error(`timed out waiting for: ${label}`);
    await tick();
  }
}
const click = (el) => el.dispatchEvent({ type: "click" });
const body = dom.document.body;
const openDialog = () => body.querySelectorAll(".dialog-backdrop").find((b) => b.classList.contains("on"));
const sheet = () => body.querySelector(".game-detail");
const role = (r) => sheet().querySelector(`[data-role="${r}"]`);
const toastText = () => byId.get("toast-text").textContent;
const announced = () => body.querySelector('[data-role="delete-announcer"]').textContent;
const panelRows = () =>
  body.querySelectorAll(".notif").map((n) => [".nw", ".nx"].map((c) => n.querySelector(c).textContent).join(" / "));

const checkAll = () => section.querySelector('[data-action="check-and-update"]');
const hint = () => openDialog().querySelector('[data-role="delete-hint"]');
/** Listeners for the "Leave page?" question; each must prevent the default. */
const leaving = [];
const addWin = dom.window.addEventListener.bind(dom.window);
dom.window.addEventListener = (type, fn) => (type === "beforeunload" ? leaving.push(fn) : addWin(type, fn));
const removeWin = dom.window.removeEventListener.bind(dom.window);
dom.window.removeEventListener = (type, fn) => (type === "beforeunload" ? leaving.splice(leaving.indexOf(fn), 1) : removeWin(type, fn));
const leaveWarnings = () => {
  let prevented = 0;
  for (const fn of leaving) fn({ preventDefault: () => prevented++ });
  return prevented;
};

const section = renderLibrary();
body.appendChild(section);
const card = (id) => section.querySelector(`.card[data-game-id="steam:${id}"]`);
const word = (id) => card(id).querySelector(".state").textContent;

test("single delete from the sheet: dialog gone at once, no second action, no flicker on a poll, entry and announcement at the end", async () => {
  await until(() => card(10), "cards");
  click(card(10));
  await until(() => role("delete"), "the loaded sheet");
  assert.ok(role("head-verify"), "Verify offered before");
  click(role("delete"));
  await until(() => openDialog(), "dialog");
  click(openDialog().querySelector("button.btn.danger"));

  assert.equal(openDialog(), undefined, "closed before the server answered");
  assert.equal(word(10), "Deleting…");
  assert.equal(word(11) === "Deleting…", false);
  assert.match(sheet().querySelector(".pill").textContent, /Deleting…/);
  for (const r of ["delete", "verify", "head-verify", "repair", "update-now"]) assert.equal(role(r), null, `${r} is gone`);
  assert.equal(sheet().querySelectorAll("button").some((b) => /orphaned|Execute/.test(b.textContent)), false, "no GC");
  assert.equal(dom.document.activeElement?.dataset?.role, "deleting-note", "focus lands on the note, not <body>");
  assert.match(role("deleting-note").textContent, /result appears under Notifications/);

  assert.equal(leaveWarnings(), 0, "already sent: the server finishes it");

  // A poll with the unchanged row (still cached on the server).
  const polls = server.gamePolls;
  store.refreshNow();
  await until(() => server.gamePolls > polls, "a poll while deleting");
  await tick(20);
  assert.equal(word(10), "Deleting…");
  assert.ok(role("deleting-note"));

  server.deletes[0].done(2);
  await until(() => !cacheDeletes.isDeleting("steam:10"), "the delete ended");
  assert.equal(word(10), "Not cached");
  assert.equal(role("deleting-note"), null);
  assert.equal(dom.document.activeElement?.id, "detail-tab-overview", "focus moves to the selected tab");
  assert.equal(announced(), "Deleted Aurora. Freed 2.0 GB.");
  assert.equal(byId.get("npip").textContent, "1");
  click(byId.get("btn-notifs"));
  assert.deepEqual(panelRows(), ["Deleted / Freed 2.0 GB."]);
  click(body.querySelector(".notif"));
  await until(() => sheet().querySelector("h2")?.textContent === "Aurora", "tapping the entry opens the game");
});

test("bulk delete: selection and dialog end at once, requests go one by one, a failure is a warning entry and a toast", async () => {
  dom.document.dispatchEvent({ type: "keydown", key: "Escape", preventDefault() {} });
  server.deletes.length = 0;
  card(11).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  click(card(12));
  click(section.querySelector(".bulkbtns .btn.danger"));
  await until(() => openDialog() && !openDialog().querySelector("button.btn.danger").disabled, "plan");
  assert.equal(hint().textContent, "Games are deleted one after another. Keep this page open until all are done.");
  click(openDialog().querySelector("button.btn.danger"));
  assert.equal(openDialog(), undefined);
  assert.equal(checkAll().disabled, true, "no 'Check & update all' meanwhile");
  assert.equal(section.querySelector(".bulk").classList.contains("up"), false);
  assert.equal(toastText(), "Deleting 2 games…");
  assert.equal(dom.document.activeElement, section.querySelector(".lib-select"), "focus on Select, the bulk bar is gone");
  assert.deepEqual([word(11), word(12)], ["Deleting…", "Delete queued"]);
  assert.equal(leaveWarnings(), 1, "asked before leaving while one waits");
  await until(() => server.deletes.length === 1, "first request");
  await tick(20);
  assert.deepEqual(server.deletes.map((d) => d.appid), [11], "the second waits for the first");

  // Picked while it is being deleted: no delete, no download.
  card(12).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  assert.equal(section.querySelector(".bulkbtns .btn.danger").style.display, "none");
  assert.match(section.querySelector(".bulk").textContent, /1 game being deleted\./);
  click(section.querySelector(".bulkhead .btn"));

  server.deletes[0].done(1);
  await until(() => server.deletes.length === 2, "second request");
  assert.equal(word(12), "Deleting…");
  assert.equal(leaveWarnings(), 0, "nothing would be lost any more");
  server.deletes[1].fail(409, "Prefill job 7 for app 12 is running.");
  await until(() => !cacheDeletes.isDeleting("steam:11") && !cacheDeletes.isDeleting("steam:12"), "both ended");
  assert.equal(checkAll().disabled, false);
  assert.equal(toastText(), "Cirrus: Prefill job 7 for app 12 is running.");
  assert.equal(word(12), "Update available", "nothing was deleted: the game is back to its state");
  click(byId.get("btn-notifs"));
  assert.deepEqual(panelRows().slice(0, 2), ["Deleted / Freed 1.0 GB.", "Delete failed / Prefill job 7 for app 12 is running."]);
});

/** Open the Library's delete dialog for one game through the bulk bar. */
function askDelete(id) {
  card(id).dispatchEvent({ type: "contextmenu", preventDefault() {} });
  click(section.querySelector(".bulkbtns .btn.danger"));
}
function gatePlan(id) {
  let release;
  const promise = new Promise((r) => (release = r));
  plans.set(id, { promise });
  return (how) => {
    plans.delete(id);
    release(how);
  };
}

for (const [label, fail] of [["answer", false], ["error", true]]) {
  test(`a late plan ${label} of a closed dialog does not reach the next one`, async () => {
    server.games = [game(10, "Aurora"), game(11, "Borealis"), game(12, "Cirrus")];
    store.refreshNow();
    await until(() => word(10) !== "Not cached", "cached again");
    const releaseA = gatePlan(10);
    const releaseB = gatePlan(11);
    askDelete(10);
    assert.equal(hint().hidden, true, "one game: no line");
    click(openDialog().querySelector("button.btn.ghost")); // Keep
    click(section.querySelector(".bulkhead .btn"));
    askDelete(11);
    const before = openDialog().textContent;
    releaseA(fail ? "fail" : "ok");
    await tick(40);
    assert.equal(openDialog().textContent, before, "still calculating for Borealis");
    assert.equal(openDialog().querySelector("button.btn.danger").disabled, true);
    releaseB();
    await until(() => !openDialog().querySelector("button.btn.danger").disabled, "its own plan");
    assert.match(openDialog().textContent, /Borealis/);
    click(openDialog().querySelector("button.btn.ghost"));
    click(section.querySelector(".bulkhead .btn"));
  });
}

test("a second single delete waits: card and toast say queued, the page asks before leaving", async () => {
  server.games = [game(10, "Aurora"), game(11, "Borealis"), game(12, "Cirrus")];
  store.refreshNow();
  await until(() => card(10), "cards");
  await tick(30);
  server.deletes.length = 0;
  for (const id of [10, 11]) {
    askDelete(id);
    await until(() => !openDialog().querySelector("button.btn.danger").disabled, "plan");
    click(openDialog().querySelector("button.btn.danger"));
  }
  assert.equal(toastText(), "Delete queued: Borealis");
  assert.deepEqual([word(10), word(11)], ["Deleting…", "Delete queued"]);
  assert.equal(leaveWarnings(), 1);
  click(card(11));
  await until(() => role("deleting-note"), "sheet");
  assert.match(role("deleting-note").textContent, /^Delete queued\. .*keep this page open/);
  assert.match(sheet().querySelector(".pill").textContent, /Delete queued/);
  assert.equal(server.deletes.length, 1);

  server.deletes[0].fail(504, "<html>Gateway Time-out</html>");
  await until(() => server.deletes.length === 2, "the queue goes on");
  assert.match(role("deleting-note").textContent, /^Deleting…/);
  assert.equal(leaveWarnings(), 0);
  assert.match(toastText(), /^Aurora: No answer from the server\./);
  server.deletes[1].done(1);
  await until(() => !cacheDeletes.hasActive(), "all ended");
});
