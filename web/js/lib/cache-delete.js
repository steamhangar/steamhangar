/**
 * Background "Delete from cache" (WP DELETE-BG-1a, operator decision Weg A):
 * the dialog closes on Delete, the game shows "Deleting…" and the result is
 * an entry under Notifications. This module owns the running deletes; the
 * page's one instance is `delete-singleton.js`, so neither the detail sheet
 * nor the Library view holds any of it and leaving them loses nothing.
 *
 * Pure: no DOM, no fetch, no store. The request (`send`) and the wait for
 * fresh data (`refreshed`) are injected. Pinned in
 * web/tests/cache-delete.test.js.
 *
 * **One request at a time.** One `start()` call is one run. All runs share
 * one queue: whatever was confirmed first is sent first, and the next DELETE
 * goes out only when the one before has settled. The server decides per
 * request whether another game still holds a shared depot, and a game counts
 * as holding it until its own delete has finished, so two overlapping
 * deletes of co-owners can each keep the depot for the other. In sequence
 * the last co-owner frees it, as the confirm dialog's plan says.
 *
 * **States.** Every app of a run is marked from the start: "Deleting…" while
 * its request is out, "Delete queued" while it waits for another one. A
 * game's mark goes when its request has settled AND a games list requested
 * after that has arrived, so an older answer still on its way cannot show
 * the game as cached again. After a failed delete a failed poll ends the
 * mark as well: there is nothing left to wait for.
 *
 * **Closing the page** loses the queued deletes, never the one already sent
 * (the server finishes it). `"unsent"` reports how many wait, so the page
 * warns exactly as long as something would be lost (`delete-singleton.js`).
 *
 * **Entries.** A problem is reported as soon as its request has settled, one
 * entry per game so a tap leads to it; from the {@link PROBLEM_ENTRIES_MAX}
 * + 1st of a run on they are folded into one at the end. What succeeded is
 * ONE entry at the end of the run ("28 games", freed total). A bulk delete
 * of 30 games adds between one and seven entries.
 */

import { formatBytesGB } from "./format.js";
import { isMembersMismatch } from "./group-delete.js";
import { ERROR_KINDS } from "../errors.js";

/** The state word of a game being deleted (card, sheet, package row). */
export const DELETING_WORD = "Deleting…";
/** The same while the game waits for another delete to finish. */
export const DELETE_QUEUED_WORD = "Delete queued";
/** The line in the sheet's "Delete from cache" box meanwhile. */
export const DELETING_NOTE = "Deleting… This runs in the background. The result appears under Notifications.";
export const DELETE_QUEUED_NOTE =
  "Delete queued. It starts when the delete before it is done; keep this page open until then. The result appears under Notifications.";
/** The bulk confirm dialog's line when more than one game is picked. */
export const KEEP_OPEN_TEXT = "Games are deleted one after another. Keep this page open until all are done.";
/** Why a download cannot be started meanwhile. */
export const BEING_DELETED_TEXT = "This game is being deleted from the cache. Try again when that is done.";

export const DELETE_EVENT = Object.freeze({
  FINISHED: "delete_finished",
  PARTIAL: "delete_partial",
  FAILED: "delete_failed",
  NO_ANSWER: "delete_no_answer",
  KEPT: "delete_kept",
  BULK_FINISHED: "delete_bulk_finished",
  BULK_KEPT: "delete_bulk_kept",
  BULK_PROBLEMS: "delete_bulk_problems",
});

/** This many problem games of one run get an entry of their own. */
export const PROBLEM_ENTRIES_MAX = 5;
/** Names listed in the folded problem entry. */
const PROBLEM_NAMES_MAX = 3;

export const MEMBERS_CHANGED_TEXT =
  "The list of content packages changed, so nothing was deleted. Open the game to check the list and confirm again.";
export const NO_ANSWER_TEXT = "No answer from the server. It may still finish the delete; the Library shows the result.";

const games = (n) => `${n} ${n === 1 ? "game" : "games"}`;
const freed = (bytes) => `Freed ${formatBytesGB(bytes) || "0 GB"}.`;

/** The start toast: "Deleting Emberreach…" / "Deleting 12 games…", or
 * "Delete queued: …" when another delete has to finish first. */
export function deletingText(items, queued = false) {
  const what = items.length === 1 ? items[0].name : games(items.length);
  return queued ? `${DELETE_QUEUED_WORD}: ${what}` : `Deleting ${what}…`;
}

/** The word of a row carrying the {@link markDeleting} mark. */
export function deletingWord(row) {
  return row.deleteQueued === true ? DELETE_QUEUED_WORD : DELETING_WORD;
}

/** No answer to the DELETE: the network failed, or the proxy in front of
 * vault-api gave up (502/504). The server may still be deleting. */
function isNoAnswer(err) {
  return err?.kind === ERROR_KINDS.NETWORK || err?.status === 502 || err?.status === 504;
}

/** Why a delete failed, as shown to the user. */
export function deleteErrorText(err) {
  if (isMembersMismatch(err)) return MEMBERS_CHANGED_TEXT;
  if (isNoAnswer(err)) return NO_ANSWER_TEXT;
  if (typeof err?.detail === "string" && err.detail) return err.detail;
  return err?.message || "Request failed";
}

/**
 * Rows with `deleting: true` on every app being deleted, plus
 * `deleteQueued: true` while its request waits; the same row objects
 * otherwise. Always derive from the server's rows, never from an already
 * marked list, or a finished delete would stay marked.
 * @param {object[]} rows
 * @param {{isDeleting: (gameId: string) => boolean, isQueued: (gameId: string) => boolean}} deletes
 */
export function markDeleting(rows, deletes) {
  return rows.map((g) => {
    if (!deletes.isDeleting(g.game_id)) return g;
    return { ...g, deleting: true, ...(deletes.isQueued(g.game_id) ? { deleteQueued: true } : {}) };
  });
}

/** Nothing was freed because every depot is shared with a cached game. */
function keptEverything(result) {
  return (
    !result?.total_bytes_freed &&
    !(Array.isArray(result?.deleted_depots) && result.deleted_depots.length) &&
    Array.isArray(result?.skipped_shared) &&
    result.skipped_shared.length > 0
  );
}

const SUCCESS = [DELETE_EVENT.FINISHED, DELETE_EVENT.KEPT, DELETE_EVENT.BULK_FINISHED, DELETE_EVENT.BULK_KEPT];
const isSuccess = (event) => SUCCESS.includes(event.type);

/** One settled delete as a log event. */
function outcomeEvent({ item, result, error }) {
  const base = { key: `delete:${item.game_id}`, game_id: item.game_id, appid: item.appid, name: item.name };
  if (error !== undefined) {
    const type = isNoAnswer(error) ? DELETE_EVENT.NO_ANSWER : DELETE_EVENT.FAILED;
    return { ...base, type, text: deleteErrorText(error) };
  }
  const failedDepots = Array.isArray(result?.failed) ? result.failed.length : 0;
  const bytes = result?.total_bytes_freed || 0;
  if (failedDepots) {
    const what = failedDepots === 1 ? "1 depot" : `${failedDepots} depots`;
    return {
      ...base,
      type: DELETE_EVENT.PARTIAL,
      bytes,
      text: `${freed(bytes)} ${what} could not be deleted completely.`,
    };
  }
  if (keptEverything(result)) {
    return { ...base, type: DELETE_EVENT.KEPT, bytes, text: "Nothing deleted, other games still use its files." };
  }
  return { ...base, type: DELETE_EVENT.FINISHED, bytes, text: freed(bytes) };
}

/** The successes of a run as one event (none, or the game's own, as is). */
function successEvents(done) {
  if (done.length < 2) return done;
  const kept = done.filter((e) => e.type === DELETE_EVENT.KEPT).length;
  const base = { key: "delete:bulk", title: games(done.length) };
  if (kept === done.length) {
    return [{ ...base, type: DELETE_EVENT.BULK_KEPT, text: "Nothing deleted, other games still use their files." }];
  }
  const total = freed(done.reduce((sum, e) => sum + e.bytes, 0));
  const keptText = kept
    ? ` ${games(kept)} freed nothing, other games still use ${kept === 1 ? "its" : "their"} files.`
    : "";
  return [{ ...base, type: DELETE_EVENT.BULK_FINISHED, text: total + keptText }];
}

/** The problems beyond the entries of their own, as one event. */
function foldedProblems(rest) {
  if (rest.length < 2) return rest;
  const names = rest.slice(0, PROBLEM_NAMES_MAX).map((e) => e.name).join(", ");
  const more = rest.length - PROBLEM_NAMES_MAX;
  return [
    {
      type: DELETE_EVENT.BULK_PROBLEMS,
      key: "delete:bulk-problems",
      title: `${rest.length} more games`,
      text: `Not deleted completely: ${names}${more > 0 ? ` and ${more} more` : ""}. First problem: ${rest[0].text}`,
    },
  ];
}

/**
 * The log events of one run (module header, "Entries").
 * `settled(outcome)`: the events to report right now, `[]` or one problem.
 * `finish()`: what is left once the last request has settled.
 */
export function createRunReport() {
  const done = [];
  const rest = [];
  let shown = 0;
  return {
    settled(outcome) {
      const event = outcomeEvent(outcome);
      if (isSuccess(event)) done.push(event);
      else if (shown >= PROBLEM_ENTRIES_MAX) rest.push(event);
      else {
        shown += 1;
        return [event];
      }
      return [];
    },
    finish: () => [...foldedProblems(rest), ...successEvents(done)],
  };
}

/**
 * What a `"result"` says at once, besides its entries: a warning toast for a
 * problem (an error must not sit only in a closed panel), a line for screen
 * readers alone for a success.
 * @param {object[]} events
 * @returns {{toast: string | null, announce: string | null}}
 */
export function deleteAnnouncement(events) {
  const [problem] = events.filter((e) => !isSuccess(e)); // at most one per report
  const spoken = events.filter(isSuccess).map((e) => {
    const who = e.name ?? e.title;
    const nothing = e.type === DELETE_EVENT.KEPT || e.type === DELETE_EVENT.BULK_KEPT;
    return nothing ? `${who}: ${e.text}` : `Deleted ${who}. ${e.text}`;
  });
  return {
    toast: problem
      ? problem.name
        ? `${problem.name}: ${problem.text}`
        : `${problem.title} not deleted completely. See Notifications.`
      : null,
    announce: spoken.join(" ") || null,
  };
}

/**
 * @typedef {{game_id: string, appid: number, name: string, members?: string[] | null}} DeleteItem
 *   `members`: the confirmed member ids of a grouped delete (parent
 *   included); null or missing for a plain delete.
 *
 * @param {{
 *   send: (item: DeleteItem) => Promise<object>,
 *   refreshed: (opts: {orError: boolean}) => Promise<unknown>,
 * }} deps `send`: the DELETE request. `refreshed`: asks for fresh data now
 *   and resolves (never rejects) once a games list requested after the call
 *   has arrived; with `orError` a failed poll resolves it too.
 */
export function createCacheDeletes({ send, refreshed }) {
  /** @type {Map<string, boolean>} game_id -> its request still waits */
  const active = new Map();
  /** Accepted and not yet sent, in the order confirmed. */
  const queue = [];
  let sending = false;
  let unsent = 0; // the last count reported
  const listeners = { change: new Set(), result: new Set(), unsent: new Set() };
  const emit = (kind, payload) => {
    for (const fn of listeners[kind]) {
      try {
        fn(payload);
      } catch (err) {
        // Reported, but a listener never stops the queue.
        queueMicrotask(() => {
          throw err;
        });
      }
    }
  };
  const gameIdsOf = (item) => [...new Set([item.game_id, ...(item.members || [])])];
  const mark = (item, queued) => {
    for (const id of gameIdsOf(item)) active.set(id, queued);
  };
  function reportUnsent() {
    if (queue.length === unsent) return;
    unsent = queue.length;
    emit("unsent", unsent);
  }

  async function release(item, orError) {
    await refreshed({ orError });
    const gameIds = gameIdsOf(item);
    for (const id of gameIds) active.delete(id);
    emit("change", { gameIds, deleting: false });
  }

  /** Send what waits, one request at a time, until nothing is left. */
  async function drain() {
    if (sending) return;
    sending = true;
    while (queue.length) {
      const { item, run } = queue.shift();
      const wasQueued = active.get(item.game_id);
      mark(item, false);
      reportUnsent();
      if (wasQueued) emit("change", { gameIds: gameIdsOf(item), deleting: true });
      const outcome = { item };
      try {
        outcome.result = await send(item);
      } catch (err) {
        outcome.error = err ?? new Error("Request failed");
      }
      release(item, outcome.error !== undefined);
      run.left -= 1;
      const now = run.report.settled(outcome);
      if (now.length) emit("result", now);
      if (run.left) continue;
      const last = run.report.finish();
      if (last.length) emit("result", last);
      run.settle();
    }
    sending = false;
  }

  return {
    isDeleting: (gameId) => active.has(gameId),
    /** Marked, but its request waits for another delete. */
    isQueued: (gameId) => active.get(gameId) === true,
    /** Any delete running, waiting, or not yet seen in fresh data. */
    hasActive: () => active.size > 0,

    /**
     * Mark the games and queue their deletes. Synchronous up to the first
     * request; never rejects.
     * @param {DeleteItem[]} items an item with an app already being deleted is dropped
     * @returns {Promise<void>} settles when every request of the run has settled
     */
    start(items) {
      const accepted = [];
      for (const item of items) {
        if (gameIdsOf(item).some((id) => active.has(id))) continue;
        mark(item, true);
        accepted.push(item);
      }
      if (!accepted.length) return Promise.resolve();
      return new Promise((settle) => {
        const run = { left: accepted.length, report: createRunReport(), settle };
        queue.push(...accepted.map((item) => ({ item, run })));
        if (!sending) mark(accepted[0], false); // goes out right below
        emit("change", { gameIds: accepted.flatMap(gameIdsOf), deleting: true });
        drain();
        reportUnsent();
      });
    },

    /**
     * `"change"`: `{gameIds, deleting}` when marks are set, change from queued
     *   to running, or are removed.
     * `"result"`: events of {@link createRunReport}, a problem at once, the
     *   rest at the end of the run.
     * `"unsent"`: how many accepted deletes wait, on every change.
     * @returns {() => void} unsubscribe
     */
    subscribe(kind, fn) {
      if (!listeners[kind]) throw new RangeError(`Unknown subscription kind: ${kind}`);
      listeners[kind].add(fn);
      return () => listeners[kind].delete(fn);
    },
  };
}
