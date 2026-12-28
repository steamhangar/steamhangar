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
  deleteEvents,
  deletingText,
  markDeleting,
  DELETING_WORD,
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
const item = (appid, name = `Game ${appid}`, members = null) => ({ appid, name, members });
const ok = (gib, failed = []) => ({ total_bytes_freed: gib * GIB, failed });
const conflict = (detail) => new ApiError(ERROR_KINDS.VALIDATION, "DELETE failed (409)", { status: 409, detail });
const changed = () => conflict({ message: "differ", server_members: [20, 21], confirmed_members: [20] });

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
  return { deletes, sent, refreshes, log, results };
}

test("single: marked synchronously, the entry comes with the answer, the mark goes only after fresh data", async () => {
  const { deletes, sent, refreshes, log, results } = rig();
  deletes.start([item(10, "Emberreach")]);
  assert.equal(deletes.isDeleting(10), true);
  assert.deepEqual(log, [{ appids: [10], deleting: true }]);
  assert.equal(sent.length, 1);

  sent[0].resolve(ok(2));
  await flush();
  assert.deepEqual(results, [
    [{ key: "delete:10", appid: 10, name: "Emberreach", type: "delete_finished", bytes: 2 * GIB, text: "Freed 2.0 GB." }],
  ]);
  assert.equal(deletes.isDeleting(10), true, "answered, but the games list is not fresh yet");
  assert.deepEqual(refreshes[0].opts, { orError: false });

  refreshes[0].resolve();
  await flush();
  assert.equal(deletes.isDeleting(10), false);
  assert.deepEqual(log[1], { appids: [10], deleting: false });
});

test("grouped: every member is marked, one request carries the confirmed list", async () => {
  const { deletes, sent, refreshes } = rig();
  deletes.start([item(20, "Starfall", [20, 21, 22])]);
  assert.deepEqual([20, 21, 22, 23].map(deletes.isDeleting), [true, true, true, false]);
  assert.deepEqual(sent.map((s) => s.item.members), [[20, 21, 22]]);
  sent[0].resolve(ok(1));
  await flush();
  refreshes[0].resolve();
  await flush();
  assert.deepEqual([20, 21, 22].map(deletes.isDeleting), [false, false, false]);
});

test("bulk: one request at a time in the confirmed order, all marked from the start, each released on its own, one result", async () => {
  const { deletes, sent, refreshes, results } = rig();
  const run = deletes.start([item(1), item(2), item(3)]);
  assert.deepEqual([1, 2, 3].map(deletes.isDeleting), [true, true, true]);
  assert.deepEqual(sent.map((s) => s.item.appid), [1]);

  sent[0].resolve(ok(1));
  await flush();
  assert.deepEqual(sent.map((s) => s.item.appid), [1, 2]);
  refreshes[0].resolve();
  await flush();
  assert.deepEqual([1, 2, 3].map(deletes.isDeleting), [false, true, true]);

  sent[1].reject(conflict("Prefill job 7 for app 2 is running."));
  await flush();
  assert.equal(results.length, 0, "the result waits for the whole run");
  assert.deepEqual(refreshes[1].opts, { orError: true }, "after a failure a failed poll ends the mark too");
  sent[2].resolve(ok(2));
  await run;
  assert.equal(results.length, 1);
  assert.deepEqual(results[0].map((e) => [e.type, e.name ?? e.title, e.text]), [
    ["delete_failed", "Game 2", "Prefill job 7 for app 2 is running."],
    ["delete_bulk_finished", "2 games", "Freed 3.0 GB."],
  ]);
});

test("two deletes run in parallel and end independently; a game already being deleted is not sent twice", async () => {
  const { deletes, sent, refreshes, results } = rig();
  deletes.start([item(1)]);
  deletes.start([item(20, "Group", [20, 21])]);
  assert.deepEqual(sent.map((s) => s.item.appid), [1, 20], "the second does not wait for the first");
  await deletes.start([item(1), item(21)]);
  assert.equal(sent.length, 2, "running apps and group members are skipped");

  sent[1].resolve(ok(1));
  await flush();
  refreshes[0].resolve();
  await flush();
  assert.deepEqual([1, 20].map(deletes.isDeleting), [true, false]);
  sent[0].resolve(ok(1));
  await flush();
  refreshes[1].resolve();
  await flush();
  assert.equal(deletes.isDeleting(1), false);
  assert.equal(results.length, 2);
  deletes.start([item(1)]);
  assert.equal(sent.length, 3, "deletable again afterwards");
});

test("a refresh while a delete runs keeps the mark: rows are marked from the server's list every time", () => {
  const { deletes } = rig();
  deletes.start([item(1)]);
  const first = [{ appid: 1, size_bytes: 5 }, { appid: 2, size_bytes: 5 }];
  const marked = markDeleting(first, deletes.isDeleting);
  assert.deepEqual(marked[0], { appid: 1, size_bytes: 5, deleting: true });
  assert.equal(marked[1], first[1]);
  assert.equal(first[0].deleting, undefined, "the store's row is untouched");
  assert.equal(markDeleting([{ appid: 1, size_bytes: 6 }], deletes.isDeleting)[0].deleting, true);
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
  assert.equal(deletingText([item(1, "Emberreach")]), "Deleting Emberreach…");
  assert.equal(deletingText([item(1), item(2)]), "Deleting 2 games…");
});

test("30 games: one entry when all went well, at most six with problems, the rest folded", () => {
  const run = (problems) =>
    deleteEvents(
      Array.from({ length: 30 }, (_, i) => (i < problems ? { item: item(i), error: new Error("boom") } : { item: item(i), result: ok(1) })),
    );
  assert.deepEqual(run(0).map((e) => [e.type, e.title, e.text]), [["delete_bulk_finished", "30 games", "Freed 30.0 GB."]]);
  assert.equal(run(5).length, 6);
  const folded = run(6);
  assert.deepEqual(folded.map((e) => [e.type, e.title, e.text]), [
    ["delete_bulk_problems", "6 games", "Not deleted completely: Game 0, Game 1, Game 2 and 3 more. First problem: boom"],
    ["delete_bulk_finished", "24 games", "Freed 24.0 GB."],
  ]);
  assert.equal(run(30).length, 1);
  assert.deepEqual(run(29).map((e) => e.type), ["delete_bulk_problems", "delete_finished"], "one success names its game");
});

test("announcement: a problem is a warning toast, a success only a line for screen readers", () => {
  const events = (...o) => deleteEvents(o);
  const good = (id) => ({ item: item(id), result: ok(1) });
  const bad = (id) => ({ item: item(id), error: new Error("boom") });
  assert.deepEqual(deleteAnnouncement(events(good(1))), { toast: null, announce: "Deleted Game 1. Freed 1.0 GB." });
  assert.deepEqual(deleteAnnouncement(events(good(1), good(2))), { toast: null, announce: "Deleted 2 games. Freed 2.0 GB." });
  assert.deepEqual(deleteAnnouncement(events(good(1), bad(2))), { toast: "Game 2: boom", announce: null });
  assert.equal(deleteAnnouncement(events(bad(1), bad(2))).toast, "2 games not deleted completely. See Notifications.");
  assert.equal(
    deleteAnnouncement(events(...[1, 2, 3, 4, 5, 6].map(bad))).toast,
    "6 games not deleted completely. See Notifications.",
  );
});

test("the mark in the UI's decisions: word, quick action, group card, bulk bar, structural keys", () => {
  const labels = { cached: "Current", none: "Not cached" };
  const row = { appid: 1, name: "A", status: "done", size_bytes: 5, cache_complete_pct: 100 };
  const del = { ...row, deleting: true };
  for (const kind of ["cached", "none", "error"]) {
    assert.deepEqual(cardDisplay(del, kind, labels), {
      icon: "verify", text: "verify", word: DELETING_WORD, compact: DELETING_WORD, key: "deleting",
    });
  }
  assert.equal(cardDisplay({ ...del, update_available: true }, "cached", labels).word, "Deleting…");
  assert.equal(statusAction({ ...del, size_bytes: null }, undefined, false), null, "no download while deleting");
  assert.equal(statusAction({ ...row, size_bytes: null }, undefined, false).type, "download");

  const pkg = { appid: 2, parent_appid: 1, status: "error", size_bytes: null };
  assert.equal(groupGames([row, { ...pkg, deleting: true }]).rows[0].deleting, true, "any member marks the card");
  assert.equal("deleting" in groupGames([row, pkg]).rows[0], false);

  assert.deepEqual(classifyBulkDeleteEligibility([row, { ...del, appid: 3 }], []).map((g) => g.appid), [1]);
  const c = classifyBulkSelection([del], []);
  assert.deepEqual([c.deleting.length, c.current.length, c.needsDownload.length], [1, 0, 0]);
  const plan = buildBulkDownloadPlan(c, 1);
  assert.deepEqual([plan.primaryEnabled, plan.secondaryTargets, plan.note], [false, [], "1 game being deleted."]);

  const key = { dispKind: "cached", trackedJobStatus: null, depotTags: [] };
  assert.equal(buildDetailStructuralKey({ ...key, deleting: false }), buildDetailStructuralKey(key));
  assert.notEqual(buildDetailStructuralKey({ ...key, deleting: true }), buildDetailStructuralKey(key));
  const lookups = { liveJobFor: () => undefined, trackedJobFor: () => undefined };
  assert.equal(packagesStructuralKey([pkg], lookups), "2:error:1");
  assert.equal(packagesStructuralKey([{ ...pkg, deleting: true }], lookups), "2:error:0:x", "no Retry while deleting");
});

test("demo mode: only the cache delete takes a visible while", () => {
  assert.ok(DEMO_DELETE_MS >= 1000);
  assert.equal(demoDelayMs("DELETE", "/v1/cache/10"), DEMO_DELETE_MS);
  assert.equal(demoDelayMs("GET", "/v1/cache/10/delete-plan"), 0);
  assert.equal(demoDelayMs("DELETE", "/v1/jobs/3"), 0);
});
