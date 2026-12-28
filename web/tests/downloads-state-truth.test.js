/**
 * WP STATE-TRUTH-1 (design check E-3): Downloads says "nothing there" only
 * when an answer said so. Before the first answer it says "Loading ...",
 * after a failed one "Could not load ...", and once data is in, a failed
 * refresh keeps it on screen.
 *
 * Tests run in order and share one page (the store, the view's state).
 *
 * Harness: fake-dom.js, Map-backed localStorage with a stored key, a
 * routing `fetch` fake whose `/v1/jobs` answers can be held; the REAL
 * store-singleton polls it with its real retry schedule and is stopped in
 * `after()`. Text only (LEARNINGS WEB-FIX-1).
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test, after } from "node:test";
import assert from "node:assert/strict";
import { createFakeDom } from "./fake-dom.js";
import { throughputFixture } from "./throughput-fixture.js";

const dom = createFakeDom();
globalThis.document = dom.document;
const storage = new Map([["steamvault.apiKey", "test-key"]]);
globalThis.window = {
  localStorage: {
    getItem: (k) => (storage.has(k) ? storage.get(k) : null),
    setItem: (k, v) => storage.set(k, String(v)),
  },
  location: { origin: "http://vault.test", pathname: "/downloads", reload() {} },
  history: { pushState() {} },
  addEventListener() {},
  removeEventListener() {},
};

const T = "2026-10-01T10:00:00Z";
const job = (id, appid) => ({
  id, appid, game_id: `steam:${appid}`, type: "prefill", status: "done", stop_request: null, created_at: T, started_at: T, finished_at: T,
});

// `poll` is the store's `/v1/jobs`, `range` the History's `?range=` fetch:
// "hold" | "500" | "offline" | "ok".
const server = { poll: "hold", range: "hold", jobs: [], deepJobs: [], calls: { poll: 0, range: 0 } };
const held = [];
// Moves the page's clock forward (the History retry gap) without waiting.
let skew = 0;
const realPerfNow = performance.now.bind(performance);
performance.now = () => realPerfNow() + skew;
function respond(status, data) {
  const text = JSON.stringify(data);
  return { ok: status >= 200 && status < 300, status, json: async () => data, text: async () => text };
}
async function jobsAnswer(kind) {
  server.calls[kind] += 1;
  if (server[kind] === "hold") await new Promise((r) => held.push(r));
  if (server[kind] === "offline") throw new TypeError("fetch failed");
  if (server[kind] === "500") return respond(500, { detail: "Internal Server Error" });
  return respond(200, kind === "range" ? server.deepJobs : server.jobs);
}
globalThis.fetch = async (url) => {
  const u = new URL(String(url));
  const p = u.pathname;
  if (p === "/v1/jobs") return jobsAnswer(u.searchParams.has("range") ? "range" : "poll");
  if (p === "/v1/games") return respond(200, [{ appid: 10, game_id: "steam:10", name: "Ten", status: "done" }, { appid: 20, game_id: "steam:20", name: "Twenty", status: "done" }]);
  if (p === "/v1/clients") return respond(200, []);
  if (p === "/v1/cache/summary") return respond(200, {});
  if (p === "/v1/settings") return respond(200, { readonly: false, settings: [] });
  const stats = throughputFixture(u);
  if (stats) return respond(200, stats);
  return respond(404, { detail: "Not Found" });
};
function release(mode) {
  server.poll = mode;
  server.range = mode;
  for (const r of held.splice(0)) r();
}

const { store } = await import("../js/store-singleton.js");
const { renderDownloads, HISTORY_RETRY_MS } = await import("../js/views/downloads.js");
const { navigateTo } = await import("../js/router.js");

after(() => {
  delete performance.now; // the prototype's own again
  release("ok");
  store.stop();
  navigateTo("library");
});

const tick = (ms = 15) => new Promise((r) => setTimeout(r, ms));
async function until(pred, label, timeoutMs = 2000) {
  const start = Date.now();
  while (!pred()) {
    if (Date.now() - start > timeoutMs) throw new Error(`timed out waiting for: ${label}`);
    await tick(5);
  }
}
const boxes = (s) =>
  Object.fromEntries([".dl-active", ".dl-queue", ".dl-history"].map((q) => [q.slice(4), s.querySelector(`${q} .empty`)?.textContent ?? null]));
const sub = (s) => s.querySelector('[data-role="dl-sub"]').textContent;
const names = (s) => s.querySelectorAll(".hrow .nm").map((n) => n.textContent);
const partial = (s) => s.querySelector('[data-role="history-partial"]')?.textContent ?? null;
let section = null;
function chooseRange(label) {
  const btn = section.querySelectorAll('[data-role="history-range"] button').find((b) => b.textContent === label);
  assert.ok(btn, `the ${label} range button`);
  btn.dispatchEvent({ type: "click" });
}
async function jobsPoll() {
  const before = store.snapshot("jobs");
  store.refresh("jobs");
  await until(() => store.snapshot("jobs") !== before, "a jobs answer");
  await tick(20);
}

test("loading: no answer yet reads Loading, never empty or idle", async () => {
  section = renderDownloads();
  await until(() => server.calls.poll >= 1 && server.calls.range >= 1, "both fetches out");
  assert.deepEqual(boxes(section), {
    active: "Loading downloads…",
    queue: "Loading the queue…",
    history: "Loading history…",
  });
  assert.equal(sub(section), "Loading downloads…");
});

test("error without data: HTTP 500 is named in every box, no count in the subline", async () => {
  release("500");
  await until(() => sub(section) === "Could not load downloads.", "the error subline");
  await until(() => /^Could not/.test(boxes(section).history), "the History error");
  assert.deepEqual(boxes(section), {
    active: "Could not load downloads: Internal Server Error",
    queue: "Could not load the queue: Internal Server Error",
    history: "Could not load history: Internal Server Error",
  });
});

test("error without data: offline names the failed request", async () => {
  server.poll = "offline";
  await until(() => /^Could not load downloads: Network request failed/.test(boxes(section).active), "the retry's error", 4500);
  assert.match(boxes(section).queue, /^Could not load the queue: Network request failed/);
});

test("jobs answer, History still fails: only History shows the error, no '0 in history'", async () => {
  server.poll = "ok";
  store.refresh("jobs");
  await until(() => sub(section) === "Idle", "the idle subline without a count");
  assert.deepEqual(boxes(section), {
    active: "No download running. Start one from the Library.",
    queue: "Nothing waiting.",
    history: "Could not load history: Internal Server Error",
  });
});

test("reopening Downloads while History has an error and no data keeps the error and asks again at once", async () => {
  server.range = "hold";
  const before = server.calls.range;
  navigateTo("library");
  navigateTo("downloads");
  section = renderDownloads();
  await until(() => server.calls.range === before + 1, "one fetch on the mount, inside the retry gap");
  assert.equal(boxes(section).history, "Could not load history: Internal Server Error");
  assert.equal(sub(section), "Idle");
  release("500");
  server.poll = "ok";
  await tick(30);
  assert.equal(boxes(section).history, "Could not load history: Internal Server Error");
});

test("empty: with real, empty answers the empty texts and the count are back; a failed History fetch is retried by itself", async () => {
  server.range = "ok";
  skew += HISTORY_RETRY_MS;
  store.refresh("jobs");
  await until(() => sub(section) === "Idle · 0 in history", "the retried History answer");
  assert.deepEqual(boxes(section), {
    active: "No download running. Start one from the Library.",
    queue: "Nothing waiting.",
    history: "Nothing finished yet.",
  });
});

test("error with older data: a failed refresh keeps the rows and the count", async () => {
  server.jobs = [job(2, 10)];
  server.deepJobs = [job(2, 10), job(1, 20)]; // job 1 is only in the History fetch
  navigateTo("library");
  navigateTo("downloads");
  section = renderDownloads();
  await until(() => sub(section) === "Idle · 2 in history", "both rows");
  assert.deepEqual(names(section), ["Ten", "Twenty"]);

  for (const mode of ["500", "offline"]) {
    release(mode);
    const before = { ...server.calls };
    navigateTo("library");
    navigateTo("downloads");
    section = renderDownloads();
    await until(() => server.calls.range > before.range && server.calls.poll > before.poll, `${mode}: both refreshes`);
    await tick(30);
    assert.deepEqual(names(section), ["Ten", "Twenty"], mode);
    assert.equal(sub(section), "Idle · 2 in history", mode);
    assert.equal(boxes(section).active, "No download running. Start one from the Library.", mode);
    // The store backs off after a failure; start the next round fresh.
    release("ok");
    store.refresh("jobs");
    await tick(30);
  }
});

test("another History range that fails shows the error only when the store's jobs give it no rows", async () => {
  server.range = "500";
  chooseRange("24 h");
  assert.equal(boxes(section).history, "Loading history…", "the 2026-10-01 jobs are older than 24 h");
  await until(() => boxes(section).history === "Could not load history: Internal Server Error", "the range's error");
  assert.equal(sub(section), "Idle");
});

test("store rows with a failing History fetch: one line says the list is not complete; retries keep their gap and never overlap; recovery removes the line", async () => {
  const PARTIAL = "Could not load the full history: Internal Server Error";
  server.deepJobs = server.jobs; // recovery brings the very same row
  chooseRange("All");
  await until(() => partial(section) === PARTIAL, "the line above the store's row");
  assert.deepEqual(names(section), ["Ten"]);
  assert.equal(sub(section), "Idle");

  let calls = server.calls.range;
  await jobsPoll();
  await jobsPoll();
  assert.equal(server.calls.range, calls, "no retry within the gap");

  // STATE-TRUTH-NITS-1: the gap does not follow the wall clock, so a clock
  // set back by a day does not pause the retries.
  server.range = "hold";
  skew += HISTORY_RETRY_MS;
  const realNow = Date.now;
  Date.now = () => realNow() - 86_400_000;
  try {
    await jobsPoll();
  } finally {
    Date.now = realNow;
  }
  assert.equal(server.calls.range, calls + 1, "one retry after the gap");
  skew += HISTORY_RETRY_MS;
  await jobsPoll();
  assert.equal(server.calls.range, calls + 1, "none while one is out, however long");
  assert.equal(partial(section), PARTIAL, "the line stays while the retry is out");

  release("ok");
  await until(() => partial(section) === null, "the line is gone although the rows are the same");
  assert.deepEqual(names(section), ["Ten"]);
  assert.equal(sub(section), "Idle · 1 in history");
});

test("a late answer for a range the user has left is dropped", async () => {
  server.range = "hold";
  chooseRange("24 h");
  await until(() => held.length === 1, "the 24 h fetch out");
  const late = held.pop();
  chooseRange("All");
  await until(() => held.length === 1, "the All fetch out");
  server.range = "500";
  late();
  await tick(30);
  assert.equal(partial(section), null, "the 24 h error is not All's");
  server.range = "ok";
  for (const r of held.splice(0)) r();
  await until(() => sub(section) === "Idle · 1 in history", "All's own answer");
  assert.equal(partial(section), null);
});
