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
 * **One `start()` call is one run.** Its deletes are sent ONE AFTER THE
 * OTHER, in the order confirmed; two runs do not wait for each other.
 * Before this package a bulk delete sent every request at once. The server
 * decides per request whether another game still holds a shared depot, and a
 * game counts as holding it until its own delete has finished, so two
 * overlapping deletes of co-owners can each keep the depot for the other.
 * In sequence the last co-owner frees it, as the confirm dialog's plan says,
 * and the browser's few connections stay free for the polls.
 *
 * **When "Deleting…" ends.** Every app of a run is marked from the start
 * (queued ones too). A game's mark goes when its request has settled AND a
 * games list requested after that has arrived, so an older answer still on
 * its way cannot show the game as cached again. After a failed delete a
 * failed poll ends the mark as well: there is nothing left to wait for.
 *
 * **Entries.** One game: one entry. Several games: ONE entry for all that
 * succeeded ("28 games", freed total) and one per game that needs a look, so
 * a tap leads to it; above {@link PROBLEM_ENTRIES_MAX} those become one
 * entry too. A bulk delete of 30 games adds between one and six entries.
 */

import { formatBytesGB } from "./format.js";
import { isMembersMismatch } from "./group-delete.js";
import { ERROR_KINDS } from "../errors.js";

/** The state word of a game being deleted (card, sheet, package row). */
export const DELETING_WORD = "Deleting…";
/** The line in the sheet's "Delete from cache" box meanwhile. */
export const DELETING_NOTE = "Deleting… This runs in the background. The result appears under Notifications.";

export const DELETE_EVENT = Object.freeze({
  FINISHED: "delete_finished",
  PARTIAL: "delete_partial",
  FAILED: "delete_failed",
  BULK_FINISHED: "delete_bulk_finished",
  BULK_PROBLEMS: "delete_bulk_problems",
});

/** Up to this many problem games of one run get an entry each. */
export const PROBLEM_ENTRIES_MAX = 5;
/** Names listed in the folded problem entry. */
const PROBLEM_NAMES_MAX = 3;

export const MEMBERS_CHANGED_TEXT =
  "The list of content packages changed, so nothing was deleted. Open the game to check the list and confirm again.";
export const NO_ANSWER_TEXT = "No answer from the server. It may still finish the delete; the Library shows the result.";

const games = (n) => `${n} ${n === 1 ? "game" : "games"}`;
const freed = (bytes) => `Freed ${formatBytesGB(bytes) || "0 GB"}.`;

/** "Deleting Emberreach…" / "Deleting 12 games…": the start toast. */
export function deletingText(items) {
  return `Deleting ${items.length === 1 ? items[0].name : games(items.length)}…`;
}

/** Why a delete failed, as shown to the user. */
export function deleteErrorText(err) {
  if (isMembersMismatch(err)) return MEMBERS_CHANGED_TEXT;
  if (err?.kind === ERROR_KINDS.NETWORK) return NO_ANSWER_TEXT;
  if (typeof err?.detail === "string" && err.detail) return err.detail;
  return err?.message || "Request failed";
}

/**
 * Rows with `deleting: true` on every app being deleted; the same row
 * objects otherwise. Always derive from the server's rows, never from an
 * already marked list, or a finished delete would stay marked.
 * @param {object[]} rows
 * @param {(appid: number) => boolean} isDeleting
 */
export function markDeleting(rows, isDeleting) {
  return rows.map((g) => (isDeleting(g.appid) ? { ...g, deleting: true } : g));
}

/** One settled delete as a log event. */
function outcomeEvent({ item, result, error }) {
  const base = { key: `delete:${item.appid}`, appid: item.appid, name: item.name };
  if (error !== undefined) return { ...base, type: DELETE_EVENT.FAILED, text: deleteErrorText(error) };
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
  return { ...base, type: DELETE_EVENT.FINISHED, bytes, text: freed(bytes) };
}

/**
 * The log events of one finished run, newest-first: problems on top (module
 * header, "Entries").
 * @param {{item: object, result?: object, error?: unknown}[]} outcomes
 * @returns {{type: string, key: string, text: string, appid?: number, name?: string, title?: string}[]}
 */
export function deleteEvents(outcomes) {
  const events = outcomes.map(outcomeEvent);
  const done = events.filter((e) => e.type === DELETE_EVENT.FINISHED);
  const problems = events.filter((e) => e.type !== DELETE_EVENT.FINISHED);

  const out = [];
  if (problems.length > PROBLEM_ENTRIES_MAX) {
    const names = problems.slice(0, PROBLEM_NAMES_MAX).map((e) => e.name).join(", ");
    out.push({
      type: DELETE_EVENT.BULK_PROBLEMS,
      key: "delete:bulk-problems",
      title: games(problems.length),
      text: `Not deleted completely: ${names} and ${problems.length - PROBLEM_NAMES_MAX} more. First problem: ${problems[0].text}`,
    });
  } else {
    out.push(...problems);
  }
  if (done.length > 1) {
    out.push({
      type: DELETE_EVENT.BULK_FINISHED,
      key: "delete:bulk",
      title: games(done.length),
      text: freed(done.reduce((sum, e) => sum + e.bytes, 0)),
    });
  } else {
    out.push(...done);
  }
  return out;
}

/**
 * What a finished run says at once, besides its entries: a warning toast
 * when something needs a look (an error must not sit only in a closed
 * panel), else a line for screen readers alone.
 * @param {object[]} events from {@link deleteEvents}
 * @returns {{toast: string | null, announce: string | null}}
 */
export function deleteAnnouncement(events) {
  const done = [DELETE_EVENT.FINISHED, DELETE_EVENT.BULK_FINISHED];
  const problems = events.filter((e) => !done.includes(e.type));
  if (problems.length > 1) return { toast: `${games(problems.length)} not deleted completely. See Notifications.`, announce: null };
  if (problems.length === 1) {
    const [p] = problems;
    return { toast: p.name ? `${p.name}: ${p.text}` : `${p.title} not deleted completely. See Notifications.`, announce: null };
  }
  return { toast: null, announce: events.map((e) => `Deleted ${e.name ?? e.title}. ${e.text}`).join(" ") || null };
}

/**
 * @typedef {{appid: number, name: string, members?: number[] | null}} DeleteItem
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
  const active = new Set();
  const listeners = { change: new Set(), result: new Set() };
  const emit = (kind, payload) => {
    for (const fn of listeners[kind]) fn(payload);
  };
  const appidsOf = (item) => [...new Set([item.appid, ...(item.members || [])])];

  async function release(item, orError) {
    await refreshed({ orError });
    const appids = appidsOf(item);
    for (const id of appids) active.delete(id);
    emit("change", { appids, deleting: false });
  }

  return {
    isDeleting: (appid) => active.has(appid),

    /**
     * Mark the games as deleting and start the run. Synchronous up to the
     * first request; never rejects.
     * @param {DeleteItem[]} items an item with an app already being deleted is dropped
     * @returns {Promise<void>} settles when every request has settled
     */
    async start(items) {
      const accepted = [];
      for (const item of items) {
        const ids = appidsOf(item);
        if (ids.some((id) => active.has(id))) continue;
        for (const id of ids) active.add(id);
        accepted.push(item);
      }
      if (!accepted.length) return;
      emit("change", { appids: accepted.flatMap(appidsOf), deleting: true });

      const outcomes = [];
      for (const item of accepted) {
        const outcome = { item };
        try {
          outcome.result = await send(item);
        } catch (err) {
          outcome.error = err ?? new Error("Request failed");
        }
        outcomes.push(outcome);
        release(item, outcome.error !== undefined);
      }
      emit("result", deleteEvents(outcomes));
    },

    /**
     * `"change"`: `{appids, deleting}` when marks are set or removed.
     * `"result"`: the {@link deleteEvents} of a finished run.
     * @returns {() => void} unsubscribe
     */
    subscribe(kind, fn) {
      if (!listeners[kind]) throw new RangeError(`Unknown subscription kind: ${kind}`);
      listeners[kind].add(fn);
      return () => listeners[kind].delete(fn);
    },
  };
}
