/**
 * The page's one set of running cache deletes (WP DELETE-BG-1a), wired to
 * the real api and polling store. Same posture as `store-singleton.js` and
 * `owned-singleton.js`: the Library, the detail sheet, Downloads and the
 * notification panel all read this instance, and none of them owns it. The
 * rules live in `lib/cache-delete.js`.
 */
import { api } from "./api.js";
import { store } from "./store-singleton.js";
import { createCacheDeletes } from "./lib/cache-delete.js";

export const cacheDeletes = createCacheDeletes({
  send: (item) =>
    item.members ? api.deleteCacheWithPackages(item.game_id, item.members) : api.deleteCache(item.game_id),
  refreshed: (opts) => {
    store.refresh("jobs", "cache");
    return store.refreshed("games", opts);
  },
});

/** The browser's "Leave page?" question. */
function warnBeforeLeaving(event) {
  event.preventDefault();
}

// Leaving the page drops the deletes not sent yet, so ask, but only while
// there are any: the one already sent is finished by the server.
let warning = false;
cacheDeletes.subscribe("unsent", (count) => {
  if (count > 0 === warning) return;
  warning = count > 0;
  if (warning) window.addEventListener("beforeunload", warnBeforeLeaving);
  else window.removeEventListener("beforeunload", warnBeforeLeaving);
});
