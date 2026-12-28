/**
 * WP DOWNLOADS-2: the three Downloads components on their own —
 * components/downloads-hero.js (pure `heroModel`/`graphModel`/`splitFigure`/
 * `devicesLoading`, plus the built card), components/job-row.js (job card,
 * attention and queue rows; no progress bar without progress data) and
 * components/history-list.js (row + hanging panel in every excerpt state).
 *
 * Harness: fake-dom.js only, no store, no fetch. Text and attributes are
 * asserted, never node identity (docs/LEARNINGS.md, WEB-FIX-1).
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import { createFakeDom } from "./fake-dom.js";

const dom = createFakeDom();
globalThis.document = dom.document;

const {
  heroModel, heroStatus, graphModel, splitGeometry, splitFigure, devicesLoading, createDownloadsHero, GRAPH_GRID, NO_TRAFFIC_TEXT,
  HERO_LABEL, LEGEND_SERVED, LEGEND_INTERNET,
} = await import("../js/components/downloads-hero.js");
const { jobProgress, createJobCard, createAttentionRow, createQueueRow, verifyAllAriaLabel } = await import("../js/components/job-row.js");
const { createHistoryItem, setHistoryItemExpanded, paintHistoryPanel, TRUNCATED_NOTE } = await import("../js/components/history-list.js");
const { selectExcerptDisplay } = await import("../js/lib/log-excerpt.js");

const MIB = 1024 ** 2;
const GIB = 1024 ** 3;
const iso = (msAgo) => new Date(Date.now() - msAgo).toISOString().replace(/\.\d{3}Z$/, "Z");

function throughput({ state = "ok", current = 40 * MIB, runnerNow = 0, clients = 2, runner = null } = {}) {
  return {
    event_feed: { enabled: state !== "disabled", state, last_sweep_at: iso(60_000), sweep_interval_minutes: 5 },
    range: "6h",
    tier: "5m",
    bucket_seconds: 300,
    active_window_minutes: 15,
    current: current === null ? null : { bytes_per_second: current, runner_bytes_per_second: runnerNow, window_seconds: 480 },
    active_clients_now: clients,
    summary:
      state === "disabled"
        ? null
        : {
            bytes_served: 60 * GIB,
            hit_bytes: 50 * GIB,
            miss_bytes: 10 * GIB,
            internet_bytes: 10 * GIB + (runner && runner.miss_bytes ? runner.miss_bytes : 0),
            byte_hit_rate: 50 / 60,
            average_bytes_per_second: 50 * MIB,
            peak_bytes_per_second: 100 * MIB,
            active_clients: 3,
            prefill_runner: runner,
          },
    jobs: [],
  };
}

// ---------------------------------------------------------------------
// downloads-hero.js
// ---------------------------------------------------------------------

test("splitFigure: number + unit, percent, '< 1 MB', the dash", () => {
  assert.deepEqual(splitFigure("60.0 GB"), { value: "60.0", unit: "GB" });
  assert.deepEqual(splitFigure("38.2 MB/s"), { value: "38.2", unit: "MB/s" });
  assert.deepEqual(splitFigure("83%"), { value: "83", unit: "%" });
  assert.deepEqual(splitFigure("< 1 MB"), { value: "< 1", unit: "MB" });
  assert.deepEqual(splitFigure("—"), { value: "—", unit: "" });
  assert.deepEqual(splitFigure(null), { value: "—", unit: "" });
});

test("MUTATION PIN: devicesLoading only with a fresh feed; zero reads 'no device loading', unknown shows nothing", () => {
  assert.equal(devicesLoading(throughput({ clients: 1 })).text, "1 device loading");
  assert.equal(devicesLoading(throughput({ clients: 3 })).text, "3 devices loading");
  assert.equal(devicesLoading(throughput({ clients: 0 })).text, "no device loading");
  assert.equal(devicesLoading(throughput({ clients: null })), null);
  assert.equal(devicesLoading(throughput({ state: "stale", clients: 2 })), null);
  assert.equal(devicesLoading(null), null);
});

test("MUTATION PIN: heroModel maps the figures onto the kit anatomy (big, pill, caption, mini, four tiles)", () => {
  const m = heroModel({ throughput: throughput({ runner: { bytes_served: 20 * GIB, hit_bytes: 5 * GIB, miss_bytes: 15 * GIB } }), rateCap: "Limit 8 MB/s, all day" });
  assert.equal(m.note, null);
  const f = m.figures;
  assert.deepEqual([f.big.value, f.big.unit], ["40.0", "MB/s"]);
  // WP WEB-FIX-20.2: client traffic only (no runner part) is serving.
  assert.deepEqual(f.status, { kind: "cached", text: "Serving", tone: "ok" });
  assert.deepEqual(f.caption, ["Limit ", { b: "8 MB/s" }, ", all day", " · ", "2 devices loading"]);
  assert.deepEqual(f.mini.map((i) => i.key), ["average", "peak", "runner"]);
  assert.deepEqual(f.mini[2].parts, ["GameHangar ", { b: "20.0 GB" }, " of it, ", { b: "5.0 GB" }, " from the cache"]);
  assert.deepEqual(
    f.tiles.map((t) => `${t.label}=${t.value}${t.unit}`),
    ["Served=60.0GB", "From internet=25.0GB", "Saved by cache=50.0GB", "Hit rate=83%"],
  );
  assert.equal(Math.round(f.tiles[3].meter * 100), 83);
  assert.equal(f.tiles[0].meter, null);
});

test("heroModel: an idle cache says Idle; an unknown current speed shows a dash and no pill", () => {
  assert.deepEqual(heroModel({ throughput: throughput({ current: 0 }) }).figures.status, { kind: "notinuse", text: "Idle", tone: null });
  const stale = heroModel({ throughput: throughput({ state: "stale", current: null }) });
  assert.equal(stale.figures.status, null);
  assert.equal(stale.figures.big.value, "—");
  assert.match(stale.note, /out of date/);
});

test("MUTATION PIN (WP WEB-FIX-20.2): heroStatus — runner traffic is Downloading, other traffic Serving, none Idle", () => {
  assert.deepEqual(heroStatus({ bytes_per_second: 40 * MIB, runner_bytes_per_second: 0 }), { kind: "cached", text: "Serving", tone: "ok" });
  assert.deepEqual(heroStatus({ bytes_per_second: 40 * MIB, runner_bytes_per_second: 6 * MIB }), { kind: "running", text: "Downloading", tone: "run" });
  assert.deepEqual(heroStatus({ bytes_per_second: 6 * MIB, runner_bytes_per_second: 6 * MIB }), { kind: "running", text: "Downloading", tone: "run" });
  assert.deepEqual(heroStatus({ bytes_per_second: 0, runner_bytes_per_second: 0 }), { kind: "notinuse", text: "Idle", tone: null });
  // No runner part in the figure: traffic is Serving.
  assert.deepEqual(heroStatus({ bytes_per_second: 1 }), { kind: "cached", text: "Serving", tone: "ok" });
  assert.equal(heroStatus(null), null);
  assert.equal(heroStatus({ bytes_per_second: null }), null);
  assert.equal(HERO_LABEL, "Throughput");
});

test("MUTATION PIN (WP WEB-FIX-20.2): splitGeometry stacks served-from-cache under from-the-internet, scaled to the total", () => {
  // Totals 0, 10, 5 MB/s; hit shares 0, 1/2, 1 -> served 0, 5, 5.
  const pts = [
    { bytes_per_second: 0, bytes_served: 0, hit_bytes: 0 },
    { bytes_per_second: 10 * MIB, bytes_served: 1000, hit_bytes: 500 },
    { bytes_per_second: 5 * MIB, bytes_served: 400, hit_bytes: 400 },
  ];
  const g = splitGeometry(pts, { width: 600, height: 96 });
  assert.equal(g.maxBytesPerSecond, 10 * MIB, "the scale is the total's");
  assert.equal(g.internet.line, "M0 96 L300 0 L600 48", "the top line is the total");
  assert.equal(g.served.line, "M0 96 L300 48 L600 48");
  assert.equal(g.served.area, "M0 96 L300 48 L600 48 L600 96 L0 96 Z");
  assert.equal(g.internet.area, "M0 96 L300 0 L600 48 L600 48 L300 48 L0 96 Z", "the band between total and served");
  // A hit count above the served bytes never draws above the total.
  assert.equal(splitGeometry([{ bytes_per_second: 2, bytes_served: 1, hit_bytes: 9 }], { width: 600, height: 96 }).served.line, "M0 0 L600 0");
  // Fallback: any point without the split -> null.
  assert.equal(splitGeometry([{ bytes_per_second: 1, bytes_served: 1, hit_bytes: 1 }, { bytes_per_second: 1 }], { width: 600, height: 96 }), null);
  assert.equal(splitGeometry([], { width: 600, height: 96 }), null);
});

test("WP WEB-FIX-20.2: graphModel carries the split when the points have it, null (single line) when not; the axis keeps 'highest' of the total", () => {
  const base = { event_feed: { state: "ok" }, range: "6h", bucket_seconds: 300, range_start: null };
  const split = graphModel({ ...base, points: [{ t: iso(600_000), bytes_per_second: 10 * MIB, bytes_served: 10, hit_bytes: 4 }, { t: iso(300_000), bytes_per_second: 20 * MIB, bytes_served: 10, hit_bytes: 10 }] }, "6h");
  assert.ok(split.split, "split present");
  assert.equal(split.split.internet.line, split.line, "the top line equals the total line");
  assert.equal(split.axis[1], "highest 20.0 MB/s (5 min avg)");
  const old = graphModel({ ...base, points: [{ t: iso(600_000), bytes_per_second: 10 * MIB }, { t: iso(300_000), bytes_per_second: 20 * MIB }] }, "6h");
  assert.equal(old.split, null, "an older tier without hit/miss: no split");
  assert.equal(old.axis[1], "highest 20.0 MB/s (5 min avg)");
});

test("WP APP-DL-STATS-1: graphModel names the highest point's period, explains it next to the limit (tooltip + accessible name)", async () => {
  const { HIGHEST_NOTE, liveSeries } = await import("../js/lib/traffic-view.js");
  const live = liveSeries({
    event_feed: { state: "ok" },
    range_start: null,
    points: [
      { t: iso(120_000), bucket_seconds: 60, bytes_per_second: 2 * MIB, bytes_served: 1, hit_bytes: 0 },
      { t: iso(30_000), bucket_seconds: 5, bytes_per_second: 19 * MIB, bytes_served: 1, hit_bytes: 0 },
    ],
  });
  const g = graphModel(live, "live");
  assert.equal(g.axis[1], "highest 19.0 MB/s (5 s avg)");
  assert.equal(g.axisTitle, HIGHEST_NOTE);
  assert.ok(g.label.endsWith(` The highest point is an average over 5 seconds. ${HIGHEST_NOTE}`), "the svg's name carries the period and the note (the captions are aria-hidden)");
  assert.ok(g.label.startsWith("Average speed per 5 seconds in the last hour. Highest: 19.0 MB/s."), "the pinned label stays first");
  const hero = createDownloadsHero({ range: "live", onRangeChange() {} });
  hero.paint({ throughput: { ...throughput(), range: "live" }, series: live, range: "live", rateCap: null, error: null, noFigures: false });
  const axis = hero.el.querySelector('[data-role="stats-graph"]').querySelector(".ax");
  assert.equal(axis.title, HIGHEST_NOTE);
  assert.equal(axis.children[1].textContent, "highest 19.0 MB/s (5 s avg)");
});

test("WP WEB-FIX-20.2: createDownloadsHero draws two series and a legend, or the single accent line without one", () => {
  const hero = createDownloadsHero({ range: "6h", onRangeChange() {} });
  const q = (role) => hero.el.querySelector(`[data-role="${role}"]`);
  assert.equal(hero.el.querySelector(".sec").textContent, "Throughput");
  const base = { event_feed: { state: "ok" }, range: "6h", bucket_seconds: 300, range_start: null };
  const points = [{ t: iso(600_000), bytes_per_second: 10 * MIB, bytes_served: 10, hit_bytes: 4 }, { t: iso(300_000), bytes_per_second: 20 * MIB, bytes_served: 10, hit_bytes: 10 }];
  const state = { throughput: throughput(), series: { ...base, points }, range: "6h", rateCap: null, error: null, noFigures: false };
  hero.paint(state);
  const classes = q("stats-graph").querySelectorAll("path").map((p) => p.getAttribute("class"));
  assert.deepEqual(classes, ["area net", "area srv", "line net", "line srv"], "served under internet, lines over fills");
  const legend = q("graph-legend");
  assert.equal(legend.textContent, `${LEGEND_SERVED}${LEGEND_INTERNET}`);
  assert.equal(LEGEND_SERVED, "Served from cache");
  assert.equal(LEGEND_INTERNET, "From the internet");
  assert.deepEqual(legend.children.map((c) => c.className), ["srv", "net"]);
  hero.paint({ ...state, series: { ...base, points: points.map(({ t, bytes_per_second }) => ({ t, bytes_per_second })) } });
  assert.deepEqual(q("stats-graph").querySelectorAll("path").map((p) => p.getAttribute("class")), ["area", "line"], "fallback: the single total line");
  assert.equal(q("graph-legend"), null, "no legend without a split");
});

test("heroModel: no figures before an answer or with the feed off; no 'old server' state (OLD-SERVER-FALLBACK-1)", () => {
  assert.deepEqual(heroModel({}), { note: "Loading statistics…", figures: null });
  assert.equal(heroModel({ throughput: throughput({ state: "disabled" }) }).figures, null);
  assert.match(heroModel({ throughput: throughput({ state: "disabled" }) }).note, /^Traffic statistics are off/);
  assert.equal(heroModel({ unsupported: true }).note, "Loading statistics…", "the old flag is ignored");
  assert.equal(heroModel({ error: "Not Found" }).note, "Could not load the statistics: Not Found");
});

test("MUTATION PIN: graphModel — 600x96 geometry, highest caption (Android twin wording), null for another range, idle baseline for an all-zero series", () => {
  const series = {
    event_feed: { state: "ok" },
    range: "6h",
    bucket_seconds: 300,
    range_start: iso(900_000),
    points: [0, 10, 5].map((v, i) => ({ t: iso((3 - i) * 300_000), bytes_per_second: v * MIB })),
  };
  series.range_start = series.points[0].t;
  const g = graphModel(series, "6h");
  assert.equal(g.line, "M0 96 L300 0 L600 48");
  assert.deepEqual(g.axis, ["6 h ago", "highest 10.0 MB/s (5 min avg)", "now"]);
  assert.equal(graphModel(series, "24h"), null, "an answer for another range is not drawn");
  // WP DOWNLOADS-3: no traffic is a flat baseline at 0 with a note, not nothing.
  const flat = graphModel({ ...series, points: series.points.map((p) => ({ ...p, bytes_per_second: 0 })) }, "6h");
  assert.equal(flat.idle, true);
  assert.equal(flat.line, "M0 96 L600 96", "baseline on the floor (0), full width");
  assert.equal(flat.area, null);
  assert.equal(flat.note, NO_TRAFFIC_TEXT);
  assert.equal(NO_TRAFFIC_TEXT, "No traffic in this range");
  assert.equal(flat.label, "No traffic in this range.");
  assert.deepEqual(flat.axis, ["6 h ago", "now"]);
  const live = graphModel({ event_feed: { state: "ok" }, range: "live", bucket_seconds: 10, range_start: null, points: [] }, "live");
  assert.equal(live.idle, true, "an empty live window is idle too");
  assert.deepEqual(live.axis, ["1 h ago", "now"]);
  assert.equal(graphModel({ ...series, event_feed: { state: "disabled" }, points: [] }, "6h"), null, "feed off: no graph");
  assert.deepEqual(GRAPH_GRID, [24, 48, 72]);
});

test("createDownloadsHero: an idle series paints the grid, a baseline, the axis and the centred note", () => {
  const hero = createDownloadsHero({ range: "live", onRangeChange() {} });
  const q = (role) => hero.el.querySelector(`[data-role="${role}"]`);
  const series = { event_feed: { state: "ok" }, range: "live", bucket_seconds: 10, range_start: null, points: [] };
  hero.paint({ throughput: { ...throughput({ current: 0, clients: 0 }), range: "live" }, series, range: "live", rateCap: null, error: null, noFigures: false });
  const graph = q("stats-graph");
  assert.equal(graph.hidden, false);
  assert.ok(graph.classList.contains("idle"));
  assert.equal(q("graph-svg").getAttribute("aria-label"), "No traffic in this range.");
  assert.equal(graph.querySelectorAll("line").length, GRAPH_GRID.length, "grid lines stay");
  const paths = graph.querySelectorAll("path");
  assert.equal(paths.length, 1, "no area under a flat line");
  assert.equal(paths[0].getAttribute("class"), "line base");
  assert.equal(q("graph-note").textContent, "No traffic in this range");
  assert.equal(q("graph-note").getAttribute("aria-hidden"), "true");
  assert.equal(graph.querySelector(".ax").textContent, "1 h agonow");
});

test("createDownloadsHero: paint fills the card; the pill is rebuilt only when its kind changes", () => {
  const hero = createDownloadsHero({ range: "6h", onRangeChange() {} });
  const q = (role) => hero.el.querySelector(`[data-role="${role}"]`);
  // WP MOBILE-1b: the kit seg also carries the overflow cue (scue + its state).
  assert.equal(hero.rangeEl.className.replace(/ scue( fits| at-start| at-end)*$/, ""), "seg rangesegs");
  assert.ok(hero.rangeEl.classList.contains("scue"), "overflow cue wired");
  const state = { throughput: throughput(), series: null, range: "6h", rateCap: null, error: null, noFigures: false };
  hero.paint(state);
  assert.equal(q("stats-current").textContent, "40.0MB/s");
  assert.equal(q("stats-pill").textContent, "Serving");
  assert.equal(q("stats-pill").children[0].className, "pill ok", "Serving takes the green pill");
  const pill = q("stats-pill").children[0];
  pill.setAttribute("data-marker", "kept");
  hero.paint(state);
  assert.equal(q("stats-pill").children[0].getAttribute("data-marker"), "kept", "same kind: the animated pill stays");
  hero.paint({ ...state, throughput: throughput({ runnerNow: 6 * MIB }) });
  assert.equal(q("stats-pill").textContent, "Downloading");
  assert.equal(q("stats-pill").children[0].className, "pill run");
  hero.paint({ ...state, throughput: throughput({ current: 0 }) });
  assert.equal(q("stats-pill").textContent, "Idle");
  assert.equal(q("stats-grid").querySelectorAll(".tile").length, 4);
  assert.equal(q("stats-graph").hidden, true, "no series, no graph");
  hero.paint({ ...state, throughput: null, noFigures: true });
  assert.equal(q("stats-live").hidden, true);
  assert.equal(hero.rangeEl.hidden, true);
});

// ---------------------------------------------------------------------
// job-row.js
// ---------------------------------------------------------------------

test("MUTATION PIN: no fake progress — the bar exists only with a real 0..1 progress value", () => {
  assert.equal(jobProgress({}), null);
  assert.equal(jobProgress({ progress: 1.2 }), null);
  assert.equal(jobProgress({ progress: "0.5" }), null);
  assert.equal(jobProgress({ progress: 0.62 }), 0.62);
  const job = { id: 7, appid: 70, game_id: "steam:70", status: "running" };
  const plain = createJobCard({ job, title: "Seven", kind: "running", word: "Downloading" });
  assert.equal(plain.querySelector('[data-role="job-progress"]'), null);
  const real = createJobCard({ job: { ...job, progress: 0.62 }, title: "Seven", kind: "running", word: "Downloading" });
  const bar = real.querySelector('[data-role="job-progress"]');
  assert.equal(bar.getAttribute("aria-valuenow"), "62");
  assert.equal(bar.children[0].style.getPropertyValue("width"), "62%");
});

test("createJobCard: name, meta, pill, speed line for a running job; hold note instead for a paused one", () => {
  const job = { id: 7, appid: 70, game_id: "steam:70", status: "running" };
  const card = createJobCard({ job, title: "Seven", kind: "updating", word: "Updating" });
  assert.equal(card.className, "job");
  assert.equal(card.getAttribute("data-dk"), "updating");
  assert.equal(card.querySelector(".nm").getAttribute("data-game-id"), "steam:70");
  assert.equal(card.querySelector(".meta").textContent, "job #7 · appid 70");
  assert.equal(card.querySelector('[data-role="job-pill"]').className, "pill run");
  assert.equal(card.querySelector('[data-role="job-speed"]').hidden, true);
  const held = createJobCard({ job: { ...job, status: "paused" }, title: "Seven", kind: "paused", word: "Paused", held: true, holdNote: "held" });
  assert.equal(held.className, "job held");
  assert.equal(held.querySelector('[data-role="job-speed"]'), null);
  assert.equal(held.querySelector('[data-role="hold-note"]').textContent, "held");
});

test("createAttentionRow / createQueueRow: the kit .jr anatomy; a row without a button shows its note", () => {
  const btn = dom.document.createElement("button");
  btn.textContent = "Update";
  const row = createAttentionRow({ gameId: "steam:10", title: "Aurora", meta: "3.0 GB", button: btn, dataKey: "updateGameId" });
  assert.equal(row.className, "jr urow");
  assert.equal(row.getAttribute("data-update-game-id"), "steam:10");
  assert.deepEqual(row.children.map((c) => c.textContent), ["Aurora3.0 GB", "", "Update"]);
  const damaged = createAttentionRow({ gameId: "steam:11", title: "Broken", meta: "99% on disk", button: null, note: "Damaged", dataKey: "incompleteGameId" });
  assert.equal(damaged.querySelector('[data-role="damaged-note"]').textContent, "Damaged");
  assert.equal(damaged.children.length, 3, "the 72px column stays (empty)");
  const grip = dom.document.createElement("span");
  const remove = dom.document.createElement("button");
  remove.textContent = "Remove";
  const q = createQueueRow({ jobId: 5, gameId: "steam:12", title: "Queued", size: "1.0 GB", grip, removeButton: remove });
  assert.equal(q.className, "jr qrow");
  assert.equal(q.getAttribute("data-jid"), "5");
  assert.equal(q.querySelector(".sz").textContent, "1.0 GB");
  assert.equal(q.querySelector(".sz").getAttribute("data-size-game-id"), "steam:12");
  assert.equal(verifyAllAriaLabel(1), "Verify all 1 game");
  assert.equal(verifyAllAriaLabel(2), "Verify all 2 games");
});

// ---------------------------------------------------------------------
// history-list.js
// ---------------------------------------------------------------------

function item(job = { id: 9, appid: 90, game_id: "steam:90", status: "error", type: "prefill" }, expanded = false) {
  let toggled = 0;
  const el = createHistoryItem({ job, title: "Nine", kind: "error", meta: "job #9 · Failed · now", expanded, onToggle: () => (toggled += 1) });
  return { el, toggled: () => toggled };
}

test("createHistoryItem: a row button with aria-expanded/-controls and a hidden hanging panel", () => {
  const { el, toggled } = item();
  assert.equal(el.className, "hitem");
  const row = el.querySelector(".hrow");
  assert.equal(row.tagName, "BUTTON");
  assert.equal(row.getAttribute("aria-expanded"), "false");
  assert.equal(row.getAttribute("aria-controls"), "hpanel-9");
  assert.equal(el.querySelector(".hpanel").hidden, true);
  assert.equal(el.querySelector(".hrow .meta").textContent, "job #9 · Failed · now");
  row.dispatchEvent({ type: "click" });
  assert.equal(toggled(), 1);
  setHistoryItemExpanded(el, true);
  assert.equal(el.classList.contains("open"), true);
  assert.equal(row.getAttribute("aria-expanded"), "true");
});

test("MUTATION PIN: paintHistoryPanel — a known failure: titled hint, bordered command, Retry, output folded in a closed <details>", () => {
  const { el } = item(undefined, true);
  const panel = el.querySelector(".hpanel");
  let raw = null;
  paintHistoryPanel(panel, {
    display: selectExcerptDisplay({ expanded: true, excerpt: "[...truncated...]\nline one\nline two" }),
    hint: "not_logged_in",
    failed: true,
    retry: { offer: "retry", make: () => Object.assign(dom.document.createElement("button"), { textContent: "Retry" }) },
    rawOpen: false,
    onRawToggle: (open) => (raw = open),
  });
  assert.equal(panel.hidden, false);
  assert.equal(panel.children[0].className, "failhint");
  assert.equal(panel.querySelector(".failhint-title").textContent, "Steam login missing");
  assert.equal(panel.querySelector("code.cmd") !== null, true);
  assert.deepEqual(panel.querySelectorAll("button").map((b) => b.textContent), ["Retry"]);
  const details = panel.querySelector("details.rawlog");
  assert.equal(details.open, false);
  assert.equal(details.querySelector(".truncnote").textContent, TRUNCATED_NOTE);
  assert.equal(details.querySelector("pre.logbox").textContent, "line one\nline two", "the boxed log inside the details");
  details.open = true;
  details.dispatchEvent({ type: "toggle" });
  assert.equal(raw, true);
});

test("paintHistoryPanel: generic failure keeps the log unfolded; a done job shows the boxed excerpt; collapsed empties it", () => {
  const { el } = item(undefined, true);
  const panel = el.querySelector(".hpanel");
  paintHistoryPanel(panel, {
    display: selectExcerptDisplay({ expanded: true, excerpt: "disk full" }),
    failed: true,
    retry: { offer: "newer", make: null },
  });
  assert.equal(panel.querySelector(".failhint").dataset.hint, "generic");
  assert.equal(panel.querySelector("details"), null);
  assert.equal(panel.querySelector("pre.logbox").textContent, "disk full");
  assert.match(panel.textContent, /A newer job for this game exists/);

  paintHistoryPanel(panel, { display: selectExcerptDisplay({ expanded: true, excerpt: "ok\ndone" }) });
  assert.equal(panel.children.length, 1);
  assert.equal(panel.children[0].className, "logbox");

  paintHistoryPanel(panel, { display: selectExcerptDisplay({ expanded: true, loading: true }) });
  assert.equal(panel.textContent, "Loading log…");
  paintHistoryPanel(panel, { display: selectExcerptDisplay({ expanded: false }) });
  assert.equal(panel.hidden, true);
  assert.equal(panel.children.length, 0);
});

test("WP APP-DL-STATS-1 (review): the middle axis caption centres when it wraps (kit.css; Android GraphAxisCaptions)", async () => {
  const { readFileSync } = await import("node:fs");
  const css = readFileSync(new URL("../css/kit.css", import.meta.url), "utf8").replace(/\/\*[\s\S]*?\*\//g, "");
  assert.match(css, /\.kit \.graph \.ax span:nth-child\(2\):not\(:last-child\)\{\s*text-align:\s*center;\s*\}/);
  // The edge captions never wrap or shrink (Android: maxLines 1, softWrap false, no weight).
  assert.match(css, /\.kit \.graph \.ax span:first-child, \.kit \.graph \.ax span:last-child\{\s*white-space:\s*nowrap;\s*flex:\s*none;\s*\}/);
});
