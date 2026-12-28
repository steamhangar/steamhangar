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
    item.members ? api.deleteCacheWithPackages(item.appid, item.members) : api.deleteCache(item.appid),
  refreshed: (opts) => {
    store.refresh("jobs", "cache");
    return store.refreshed("games", opts);
  },
});
