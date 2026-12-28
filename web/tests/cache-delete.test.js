/**
 * Background cache deletes (WP DELETE-BG-1a), web/js/lib/cache-delete.js:
 * what is marked as deleting and until when, the order of the requests, and
 * the texts of the Notifications entries. No DOM, no fetch: `send` and
 * `refreshed` are gated fakes. Also the pure readers of the `deleting` mark
 * (card word, quick action, group row, bulk bar, structural keys).
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  createCacheDeletes,
  deleteAnnouncement,
  deleteErrorText,
  createRunReport,
  deletingText,
  markDeleting,
  DELETING_WORD,
  DELETE_QUEUED_WORD,
} from "../js/lib/cache-delete.js";
import { ApiError, ERROR_KINDS } from "../js/errors.js";
import { cardDisplay } from "../js/lib/cache-completeness.js";
import { statusAction } from "../js/lib/game-status.js";
import { groupGames } from "../js/lib/content-groups.js";
import { buildBulkDownloadPlan, classifyBulkDeleteEligibility, classifyBulkSelection } from "../js/lib/bulk-plan.js";
import { buildDetailStructuralKey } from "../js/lib/detail-render-plan.js";
import { packagesStructuralKey } from "../js/components/package-list.js";
import { demoDelayMs, DEMO_DELETE_MS } from "../js/demo-data.js";

const GIB = 1_073_741_824;
const flush = () => new Promise((r) => setImmediate(r));
const sid = (appid) => `steam:${appid}`;
const item = (appid, name = `Game ${appid}`, members = null) => ({
  appid,
  game_id: sid(appid),
  name,
  members: members && members.map(sid),
});
const ok = (gib, failed = []) => ({ total_bytes_freed: gib * GIB, failed });
const conflict = (detail) => new ApiError(ERROR_KINDS.VALIDATION, "DELETE failed (409)", { status: 409, detail });
const changed = () => conflict({ message: "differ", server_members: [20, 21], confirmed_members: [20] });

const kept = () => ({ total_bytes_freed: 0, failed: [], deleted_depots: [], skipped_shared: [{ depotid: 7 }] });
/** Every report of one run: a list per settled request, the final one last. */
function reports(outcomes) {
  const report = createRunReport();
  return [...outcomes.map((o) => report.settled(o)), report.finish()];
}
const deleteEvents = (outcomes) => reports(outcomes).flat();

/** A runner whose requests and refreshes are answered by the test. */
function rig() {
  const sent = [];
  const refreshes = [];
  const log = [];
  const deletes = createCacheDeletes({
    send: (it) => new Promise((resolve, reject) => sent.push({ item: it, resolve, reject })),
    refreshed: (opts) => new Promise((resolve) => refreshes.push({ opts, resolve })),
  });
  deletes.subscribe("change", (c) => log.push(c));
  const results = [];
  deletes.subscribe("result", (e) => results.push(e));
  const unsent = [];
  deletes.subscribe("unsent", (n) => unsent.push(n));
  return { deletes, sent, refreshes, log, results, unsent };
}

test("single: marked synchronously, the entry comes with the answer, the mark goes only after fresh data", async () => {
  const { deletes, sent, refreshes, log, results } = rig();
  deletes.start([item(10, "Emberreach")]);
  assert.equal(deletes.isDeleting(sid(10)), true);
  assert.deepEqual(log, [{ gameIds: ["steam:10"], deleting: true }]);
  assert.equal(sent.length, 1);

  sent[0].resolve(ok(2));
  await flush();
  assert.deepEqual(results, [
    [{ key: "delete:steam:10", appid: 10, game_id: "steam:10", name: "Emberreach", type: "delete_finished", bytes: 2 * GIB, text: "Freed 2.0 GB." }],
  ]);
  assert.equal(deletes.isDeleting(sid(10)), true, "answered, but the games list is not fresh yet");
  assert.deepEqual(refreshes[0].opts, { orError: false });

  refreshes[0].resolve();
  await flush();
  assert.equal(deletes.isDeleting(sid(10)), false);
  assert.deepEqual(log[1], { gameIds: ["steam:10"], deleting: false });
});

test("grouped: every member is marked, one request carries the confirmed list", async () => {
  const { deletes, sent, refreshes } = rig();
  deletes.start([item(20, "Starfall", [20, 21, 22])]);
  assert.deepEqual([20, 21, 22, 23].map(sid).map(deletes.isDeleting), [true, true, true, false]);
  assert.deepEqual(sent.map((s) => s.item.members), [[20, 21, 22].map(sid)]);
  sent[0].resolve(ok(1));
  await flush();
  refreshes[0].resolve();
  await flush();
  assert.deepEqual([20, 21, 22].map(sid).map(deletes.isDeleting), [false, false, false]);
});

test("bulk: one request at a time in the confirmed order; a problem is reported at once, the successes at the end", async () => {
  const { deletes, sent, refreshes, results, log } = rig();
  const run = deletes.start([item(1), item(2), item(3)]);
  assert.deepEqual([1, 2, 3].map(sid).map(deletes.isDeleting), [true, true, true]);
  assert.deepEqual([1, 2, 3].map(sid).map(deletes.isQueued), [false, true, true]);
  assert.deepEqual(sent.map((s) => s.item.appid), [1]);

  sent[0].resolve(ok(1));
  await flush();
  assert.deepEqual(sent.map((s) => s.item.appid), [1, 2]);
  assert.deepEqual([2, 3].map(sid).map(deletes.isQueued), [false, true]);
  assert.deepEqual(log[1], { gameIds: ["steam:2"], deleting: true }, "queued to running is a change");
  assert.deepEqual(results, [], "a success waits for the summary");
  refreshes[0].resolve();
  await flush();
  assert.deepEqual([1, 2, 3].map(sid).map(deletes.isDeleting), [false, true, true]);

  sent[1].reject(conflict("Prefill job 7 for app 2 is running."));
  await flush();
  assert.deepEqual(results.map((r) => r.map((e) => [e.type, e.name, e.text])), [
    [["delete_failed", "Game 2", "Prefill job 7 for app 2 is running."]],
  ]);
  assert.deepEqual(refreshes[1].opts, { orError: true }, "after a failure a failed poll ends the mark too");
  sent[2].resolve(ok(2));
  await run;
  assert.equal(results.length, 2);
  assert.deepEqual(results[1].map((e) => [e.type, e.title, e.text]), [["delete_bulk_finished", "2 games", "Freed 3.0 GB."]]);
});

test("two separate deletes: the second waits as queued, a failure of the first does not block it; no app is sent twice", async () => {
  const { deletes, sent, refreshes, results } = rig();
  deletes.start([item(1)]);
  deletes.start([item(20, "Group", [20, 21])]);
  assert.deepEqual(sent.map((s) => s.item.appid), [1], "co-owners of a depot must not overlap");
  assert.deepEqual([1, 20, 21].map(sid).map(deletes.isQueued), [false, true, true]);
  await deletes.start([item(1), item(21)]);

  sent[0].reject(new Error("boom"));
  await flush();
  assert.deepEqual(sent.map((s) => s.item.appid), [1, 20], "running and waiting apps were not queued again");
  assert.deepEqual([20, 21].map(sid).map(deletes.isQueued), [false, false]);
  refreshes[0].resolve();
  await flush();
  assert.deepEqual([1, 20].map(sid).map(deletes.isDeleting), [false, true]);
  assert.equal(deletes.hasActive(), true);
  sent[1].resolve(ok(1));
  await flush();
  assert.equal(deletes.hasActive(), true, "until the games list is fresh");
  refreshes[1].resolve();
  await flush();
  assert.equal(deletes.hasActive(), false);
  assert.equal(results.length, 2);
  deletes.start([item(1)]);
  assert.equal(sent.length, 3, "deletable again afterwards, at once");
});

test("unsent: counts what waits, single deletes too, never the one on its way", async () => {
  const { deletes, sent, unsent } = rig();
  deletes.start([item(1)]);
  assert.deepEqual(unsent, [], "a lone delete is sent at once");
  deletes.start([item(2)]);
  deletes.start([item(3), item(4)]);
  assert.deepEqual(unsent, [1, 3]);
  for (let i = 0; i < 4; i++) {
    sent[i].resolve(ok(1));
    await flush();
  }
  assert.deepEqual(unsent, [1, 3, 2, 1, 0]);
});

test("a refresh while a delete runs keeps the mark: rows are marked from the server's list every time", () => {
  const { deletes } = rig();
  deletes.start([item(1)]);
  const first = [{ appid: 1, game_id: "steam:1", size_bytes: 5 }, { appid: 2, game_id: "steam:2", size_bytes: 5 }];
  const marked = markDeleting(first, deletes);
  assert.deepEqual(marked[0], { appid: 1, game_id: "steam:1", size_bytes: 5, deleting: true });
  assert.equal(marked[1], first[1]);
  assert.equal(first[0].deleting, undefined, "the store's row is untouched");
  assert.equal(markDeleting([{ appid: 1, game_id: "steam:1", size_bytes: 6 }], deletes)[0].deleting, true);
  deletes.start([item(2)]);
  assert.deepEqual(markDeleting(first, deletes)[1], { appid: 2, game_id: "steam:2", size_bytes: 5, deleting: true, deleteQueued: true });
});

test("texts: partial result, the 409 variants, no answer, any other error", () => {
  const text = (o) => deleteEvents([{ item: item(1), ...o }]).map((e) => [e.type, e.text]);
  assert.deepEqual(text({ result: ok(1, [{ depotid: 5 }]) }), [
    ["delete_partial", "Freed 1.0 GB. 1 depot could not be deleted completely."],
  ]);
  assert.deepEqual(text({ result: ok(0, [{ depotid: 5 }, { depotid: 6 }]) }), [
    ["delete_partial", "Freed 0 GB. 2 depots could not be deleted completely."],
  ]);
  assert.deepEqual(text({ error: changed() }), [
    [
      "delete_failed",
      "The list of content packages changed, so nothing was deleted. Open the game to check the list and confirm again.",
    ],
  ]);
  assert.equal(deleteErrorText(conflict("GC job 3 for app 1 is running.")), "GC job 3 for app 1 is running.");
  assert.equal(
    deleteErrorText(new ApiError(ERROR_KINDS.NETWORK, "Network request failed")),
    "No answer from the server. It may still finish the delete; the Library shows the result.",
  );
  assert.equal(deleteErrorText(new Error("odd")), "odd");
  // The proxy gave up: the server may still be deleting, its page is no text.
  for (const status of [502, 504]) {
    const err = new ApiError(ERROR_KINDS.SERVER, `DELETE failed (${status})`, { status, detail: "<html>Bad Gateway</html>" });
    assert.deepEqual(text({ error: err }), [
      ["delete_no_answer", "No answer from the server. It may still finish the delete; the Library shows the result."],
    ]);
  }
  assert.equal(text({ error: new ApiError(ERROR_KINDS.NETWORK, "Network request failed") })[0][0], "delete_no_answer");
  assert.equal(text({ error: new ApiError(ERROR_KINDS.SERVER, "x", { status: 500, detail: "Disk error" }) })[0][1], "Disk error");
  assert.deepEqual(text({ result: kept() }), [["delete_kept", "Nothing deleted, other games still use its files."]]);
  assert.deepEqual(text({ result: { ...kept(), skipped_shared: [] } }), [["delete_finished", "Freed 0 GB."]]);
  assert.equal(deletingText([item(1, "Emberreach")]), "Deleting Emberreach…");
  assert.equal(deletingText([item(1), item(2)]), "Deleting 2 games…");
  assert.equal(deletingText([item(1, "Emberreach")], true), "Delete queued: Emberreach");
});

test("30 games: one entry when all went well; the first five problems at once, the rest folded at the end", () => {
  const outcomes = (problems) =>
    Array.from({ length: 30 }, (_, i) => (i < problems ? { item: item(i), error: new Error("boom") } : { item: item(i), result: ok(1) }));
  const run = (problems) => deleteEvents(outcomes(problems));
  assert.deepEqual(run(0).map((e) => [e.type, e.title, e.text]), [["delete_bulk_finished", "30 games", "Freed 30.0 GB."]]);
  assert.equal(run(5).length, 6);
  assert.equal(run(6).at(-2).name, "Game 5", "a single one left over keeps its own entry");
  assert.deepEqual(reports(outcomes(7)).map((r) => r.length), [1, 1, 1, 1, 1, ...Array(25).fill(0), 2]);
  assert.deepEqual(run(7).slice(5).map((e) => [e.type, e.title, e.text]), [
    ["delete_bulk_problems", "2 more games", "Not deleted completely: Game 5, Game 6. First problem: boom"],
    ["delete_bulk_finished", "23 games", "Freed 23.0 GB."],
  ]);
  assert.equal(run(30).length, 6);
  assert.equal(run(30).at(-1).text, "Not deleted completely: Game 5, Game 6, Game 7 and 22 more. First problem: boom");
  assert.equal(run(29).at(-1).name, "Game 29", "one success names its game");
});

test("bulk with games that freed nothing: said in the summary", () => {
  const last = (...results) => deleteEvents(results.map((result, i) => ({ item: item(i), result }))).map((e) => [e.type, e.title, e.text]);
  assert.deepEqual(last(kept(), kept()), [["delete_bulk_kept", "2 games", "Nothing deleted, other games still use their files."]]);
  assert.deepEqual(last(ok(1), kept()), [
    ["delete_bulk_finished", "2 games", "Freed 1.0 GB. 1 game freed nothing, other games still use its files."],
  ]);
  assert.match(last(ok(1), kept(), kept())[0][2], / 2 games freed nothing, other games still use their files\.$/);
});

test("announcement: a problem is a warning toast, a success only a line for screen readers", () => {
  const say = (...o) => deleteAnnouncement(reports(o).at(-1));
  const good = (id) => ({ item: item(id), result: ok(1) });
  const bad = (id) => ({ item: item(id), error: new Error("boom") });
  assert.deepEqual(say(good(1)), { toast: null, announce: "Deleted Game 1. Freed 1.0 GB." });
  assert.deepEqual(say(good(1), good(2)), { toast: null, announce: "Deleted 2 games. Freed 2.0 GB." });
  assert.equal(say({ item: item(1), result: kept() }).announce, "Game 1: Nothing deleted, other games still use its files.");
  assert.deepEqual(deleteAnnouncement(reports([bad(2)])[0]), { toast: "Game 2: boom", announce: null });
  assert.deepEqual(say(good(9), ...[1, 2, 3, 4, 5, 6, 7].map(bad)), {
    toast: "2 more games not deleted completely. See Notifications.",
    announce: "Deleted Game 9. Freed 1.0 GB.",
  });
});

test("the mark in the UI's decisions: word, quick action, group card, bulk bar, structural keys", () => {
  const labels = { cached: "Current", none: "Not cached" };
  const row = { appid: 1, game_id: "steam:1", name: "A", status: "done", size_bytes: 5, cache_complete_pct: 100 };
  const del = { ...row, deleting: true };
  for (const kind of ["cached", "none", "error"]) {
    assert.deepEqual(cardDisplay(del, kind, labels), {
      icon: "verify", text: "verify", word: DELETING_WORD, compact: DELETING_WORD, key: "deleting",
    });
  }
  const queued = { ...del, deleteQueued: true };
  assert.deepEqual(cardDisplay(queued, "cached", labels), {
    icon: "paused", text: "paused", word: DELETE_QUEUED_WORD, compact: DELETE_QUEUED_WORD, key: "delete-queued",
  });
  assert.equal(DELETE_QUEUED_WORD, "Delete queued");
  assert.equal(cardDisplay({ ...del, update_available: true }, "cached", labels).word, "Deleting…");
  assert.equal(statusAction({ ...del, size_bytes: null }, undefined, false), null, "no download while deleting");
  assert.equal(statusAction({ ...row, size_bytes: null }, undefined, false).type, "download");

  const pkg = { appid: 2, game_id: "steam:2", parent_appid: 1, parent_game_id: "steam:1", status: "error", size_bytes: null };
  assert.equal(groupGames([row, { ...pkg, deleting: true }]).rows[0].deleting, true, "any member marks the card");
  const groupOf = (parent, child) => groupGames([parent, { ...child, appid: 2, game_id: "steam:2", parent_appid: 1, parent_game_id: "steam:1" }]).rows[0].deleteQueued;
  assert.equal(groupOf(queued, queued), true);
  assert.equal(groupOf(del, queued), undefined, "one member running: the card is running");
  assert.equal("deleting" in groupGames([row, pkg]).rows[0], false);

  assert.deepEqual(classifyBulkDeleteEligibility([row, { ...del, appid: 3, game_id: "steam:3" }], []).map((g) => g.appid), [1]);
  const c = classifyBulkSelection([del], []);
  assert.deepEqual([c.deleting.length, c.current.length, c.needsDownload.length], [1, 0, 0]);
  const plan = buildBulkDownloadPlan(c, 1);
  assert.deepEqual([plan.primaryEnabled, plan.secondaryTargets, plan.note], [false, [], "1 game being deleted."]);

  const key = { dispKind: "cached", trackedJobStatus: null, depotTags: [] };
  assert.equal(buildDetailStructuralKey({ ...key, deleting: false }), buildDetailStructuralKey(key));
  assert.notEqual(buildDetailStructuralKey({ ...key, deleting: true }), buildDetailStructuralKey(key));
  const lookups = { liveJobFor: () => undefined, trackedJobFor: () => undefined };
  assert.equal(packagesStructuralKey([pkg], lookups), "steam:2:error:1");
  assert.equal(packagesStructuralKey([{ ...pkg, deleting: true }], lookups), "steam:2:error:0:x", "no Retry while deleting");
});

test("demo mode: only the cache delete takes a visible while", () => {
  assert.ok(DEMO_DELETE_MS >= 1000);
  assert.equal(demoDelayMs("DELETE", "/v1/cache/10"), DEMO_DELETE_MS);
  assert.equal(demoDelayMs("GET", "/v1/cache/10/delete-plan"), 0);
  assert.equal(demoDelayMs("DELETE", "/v1/jobs/3"), 0);
});
