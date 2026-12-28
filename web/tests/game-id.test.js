/**
 * WP LP-5 (ADR-0034 section 9): the web keys everything by `game_id`.
 * What the server is sent, what happens without a `game_id`, the stored ids
 * of older versions, the demo's edge, and a source guard against the silent
 * mistake of this change: a bare app id as a key next to `steam:<id>`.
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import path from "node:path";
import { createFakeDom } from "./fake-dom.js";

const SEEN_KEY = "steamvault.updateCheckDueSeen";
const dom = createFakeDom();
globalThis.document = dom.document;
globalThis.window = dom.window;
// App ids, as every version before LP-5 stored them.
const storage = new Map([["steamvault.apiKey", "test-key"], [SEEN_KEY, "[7,8]"]]);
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

const overdue = (appid) => ({
  appid,
  game_id: `steam:${appid}`,
  name: `Game ${appid}`,
  status: "done",
  size_bytes: 5,
  last_prefill_at: "2026-01-01T00:00:00Z",
  last_manifest_check: "2026-01-01T00:00:00Z",
  parent_appid: null,
  parent_game_id: null,
});
const server = { games: [overdue(7)], sent: [], gamePolls: 0 };
globalThis.fetch = async (url, init = {}) => {
  const u = new URL(String(url));
  const method = init.method || "GET";
  let data = [];
  if (u.pathname === "/v1/games") {
    server.gamePolls++;
    data = server.games;
  }
  if (!["/v1/games", "/v1/jobs", "/v1/clients"].includes(u.pathname)) {
    server.sent.push([method, u.pathname + u.search, init.body === undefined ? undefined : JSON.parse(init.body)]);
  }
  return { ok: true, status: 200, text: async () => JSON.stringify(data) };
};

const { api, NO_GAME_ID_TEXT } = await import("../js/api.js");
const { store } = await import("../js/store-singleton.js");
await import("../js/components/notifications.js");
const { storedSeenGameIds, syncUpdateCheckDue } = await import("../js/lib/notification-log.js");
const { steamGameId } = await import("../js/lib/game-id.js");
const { parentGameIdOf, groupGames } = await import("../js/lib/content-groups.js");
const { mergeOwnedLibrary, ownedNamesByGameId } = await import("../js/lib/owned-library.js");
const { demoRequest, resetDemoData } = await import("../js/demo-data.js");
after(() => store.stop());
beforeEach(() => {
  server.sent = [];
});

async function until(pred, label) {
  const end = Date.now() + 3000;
  while (!pred()) {
    if (Date.now() > end) assert.fail(`timed out waiting for ${label}`);
    await new Promise((r) => setTimeout(r, 5));
  }
}
const storedSeen = () => JSON.parse(storage.get(SEEN_KEY));

test("MUTATION PIN: app ids stored by an older version stay acknowledged and are stored again as game ids", async () => {
  store.refreshNow();
  await until(() => storage.get(SEEN_KEY) !== "[7,8]", "the pruned list");
  assert.deepEqual(storedSeen(), ["steam:7"], "7 is still overdue, 8 left the list");
  assert.equal(byId.get("npip").classList.contains("on"), false, "the user saw this game before the update: no unread badge");
});

test("MUTATION PIN: games without a game_id fail the poll; the last list and the stored ids stay", async () => {
  const good = store.snapshot("games");
  assert.deepEqual(good.map((g) => g.game_id), ["steam:7"]);
  const { game_id: _dropped, ...bare } = overdue(7);
  server.games = [bare, { ...bare, appid: 9 }];
  await assert.rejects(api.games(), (e) => e.message === NO_GAME_ID_TEXT);
  const polls = server.gamePolls;
  store.refreshNow();
  await until(() => server.gamePolls > polls, "the poll");
  await new Promise((r) => setTimeout(r, 20));
  assert.deepEqual(store.snapshot("games").map((g) => g.game_id), ["steam:7"]);
  assert.deepEqual(storedSeen(), ["steam:7"]);
  server.games = [overdue(7)];
  assert.equal((await api.games()).length, 1, "a good answer works again");
});

test("storedSeenGameIds: app ids are converted, game ids kept, anything else dropped", () => {
  assert.deepEqual(storedSeenGameIds([20, 7, "steam:7", "steam:3", null, 1.5, "", {}]), ["steam:20", "steam:3", "steam:7"]);
  for (const broken of [null, undefined, "7", { 0: 7 }]) assert.deepEqual(storedSeenGameIds(broken), []);
  const items = [{ game_id: "steam:7", days: 20 }];
  const raise = (seen) => syncUpdateCheckDue([], items, { at: "now", startId: 1, seen }).log[0].read;
  assert.equal(raise(storedSeenGameIds([7])), true);
  assert.equal(raise([7]), false, "a bare app id never matches: it has to be converted");
});

test("MUTATION PIN: requests carry game ids: encoded in the path, `game_ids` in the body, exactly the confirmed members", async () => {
  const id = "steam:620";
  await api.game(id);
  await api.deletePlan(id);
  await api.deleteCache(id);
  await api.deleteCacheWithPackages(id, ["steam:620", "steam:621"]);
  await api.prefill([id, "steam:7"]);
  await api.prefillVerify([id]);
  await api.repairCache(id, true);
  await api.gc(id);
  const [game, plan, del, group, prefill, verify, repair, gc] = server.sent;
  assert.deepEqual(game, ["GET", "/v1/games/steam%3A620", undefined]);
  assert.equal(plan[1], "/v1/cache/steam%3A620/delete-plan?with_packages=true");
  assert.deepEqual(del.slice(0, 2), ["DELETE", "/v1/cache/steam%3A620"]);
  assert.equal(group[1], "/v1/cache/steam%3A620?with_packages=true&members=steam%3A620%2Csteam%3A621");
  assert.deepEqual(prefill, ["POST", "/v1/prefill", { game_ids: ["steam:620", "steam:7"] }]);
  assert.deepEqual(verify, ["POST", "/v1/prefill/verify", { game_ids: ["steam:620"] }]);
  assert.deepEqual(repair, ["POST", "/v1/cache/steam%3A620/repair", { execute: true }]);
  assert.deepEqual(gc, ["POST", "/v1/cache/steam%3A620/gc", { execute: false }]);
});

test("the Steam functions keep the plain number", async () => {
  await api.depotPreview(620);
  await api.storeDetails(620);
  assert.deepEqual(server.sent.map((s) => s[1]), ["/v1/oracle/620/preview", "/v1/store/620/details"]);
});

test("groups come from parent_game_id, never from parent_appid", () => {
  const parent = { ...overdue(20), app_type: "game" };
  const pkg = { ...overdue(21), app_type: "dlc", parent_appid: 20, parent_game_id: "steam:20" };
  assert.equal(parentGameIdOf(pkg), "steam:20");
  assert.equal(parentGameIdOf({ ...pkg, parent_game_id: undefined }), null);
  assert.equal(parentGameIdOf({ ...pkg, parent_game_id: 20 }), null);
  assert.deepEqual(groupGames([parent, pkg]).rows.map((r) => r.game_id), ["steam:20"]);
});

test("owned games (bare app ids) meet the vault's rows by game id", () => {
  const merged = mergeOwnedLibrary([overdue(7)], [{ appid: 7, name: "Seven" }, { appid: 8, name: "Eight" }]);
  assert.deepEqual(merged.map((g) => [g.game_id, g.appid]), [["steam:7", 7], ["steam:8", 8]]);
  assert.equal(ownedNamesByGameId([{ appid: 8, name: "Eight" }]).get(steamGameId(8)), "Eight");
});

test("demo: answers name every game by game_id, the Steam functions by number only", async () => {
  resetDemoData();
  const check = (value, where) => {
    if (Array.isArray(value)) value.forEach((v, i) => check(v, `${where}[${i}]`));
    else if (value && typeof value === "object") {
      if ("appid" in value) assert.equal(value.game_id, `steam:${value.appid}`, where);
      if ("parent_appid" in value) {
        assert.equal(value.parent_game_id, value.parent_appid === null ? null : `steam:${value.parent_appid}`, where);
      }
      for (const [k, v] of Object.entries(value)) check(v, `${where}.${k}`);
    }
  };
  for (const p of ["/v1/games", "/v1/games/steam%3A2010080", "/v1/jobs", "/v1/throughput", "/v1/clients/overview"]) {
    check(await demoRequest("GET", p), p);
  }
  check(await demoRequest("GET", "/v1/cache/steam%3A2010080/delete-plan", { params: { with_packages: "true" } }), "delete-plan");
  assert.ok((await demoRequest("GET", "/v1/mapping")).every((r) => !("game_id" in r)));
});

test("demo: both request forms work, a mix of them is refused like the server's 422", async () => {
  resetDemoData();
  const wanted = (await demoRequest("GET", "/v1/games/2010080")).name;
  assert.equal((await demoRequest("GET", "/v1/games/steam%3A2010080")).name, wanted);
  const refs = await demoRequest("POST", "/v1/prefill", { body: { game_ids: ["steam:2010040"] } });
  assert.deepEqual(refs.map((r) => [r.appid, r.game_id]), [[2010040, "steam:2010040"]]);
  assert.equal((await demoRequest("POST", "/v1/prefill", { body: { appids: [2010040] } }))[0].appid, 2010040);
  const refused = (p, opts) => assert.rejects(demoRequest("POST", p, opts), (e) => e.status === 422 || e.kind === "validation");
  await refused("/v1/prefill", { body: { game_ids: ["steam:2010040"], appids: [2010040] } });
  await refused("/v1/prefill", { body: { game_ids: ["gog:5"] } });
  await refused("/v1/prefill", { body: { game_ids: [2010040] } });
  const plan = await demoRequest("GET", "/v1/cache/steam%3A2010080/delete-plan", { params: { with_packages: "true" } });
  const members = plan.members.map((m) => m.game_id);
  const del = (list) =>
    demoRequest("DELETE", "/v1/cache/steam%3A2010080", { params: { with_packages: "true", members: list.join(",") } });
  await assert.rejects(del(members.slice(1)), (e) => e.status === 409, "a shorter list is not what the server would delete");
  assert.equal((await del(members)).game_id, "steam:2010080");
});

// ---------------------------------------------------------------------
// Source guard
// ---------------------------------------------------------------------

const jsDir = path.join(path.dirname(fileURLToPath(import.meta.url)), "..", "js");
/** The demo is the server's stand-in: numbers inside, see its game id block. */
const NUMBERS_INSIDE = new Set(["demo-data.js", "demo-traffic.js"]);
/** Lines that use an app id where the guard would expect a game id. */
const APPID_ON_PURPOSE = new Set([
  "return `steam:${appid}`;", // steamGameId itself
  "if (generation !== myGeneration || state.appid !== myAppid) return;", // oracle and store answers of the open sheet
  "const myAppid = appid;", // the same
  "if (match === null || match[1] !== String(appid)) return null;", // cover file name
  // countOwned counts distinct Steam entries; nothing is looked up by them.
  "return new Set(validOwnedEntries(ownedGames).map((g) => g.appid)).size;",
]);

const AS_KEY = [
  /\.(get|has|set|add|delete|includes|indexOf|push)\([^()]*\bappids?\b/i, // lookups and id lists
  /\bappids\.\w+\(/,
  /[!=]==?\s*(\w+\??\.)*appid\b|\bappid\s*[!=]==?/, // comparisons
  /\[\s*(\w+\.)*appid\s*[,\]]/, // entries, computed names
  /=>\s*(\w+\.)*appid\s*([),;]|$)/, // id lists by map()
  /\bconst (\w*[iI]d|key) = (\w+\??\.)*appid\b|\bconst appids? of\b/,
  /:\$\{[^}]*\bappid\b/, // `delete:${item.appid}`
  /dataset\.\w*appid|data-[\w-]*appid/i,
  /ByAppid\b|\.parent_appid\b/,
  /\bapi\.(?!depotPreview\b|storeDetails\b)\w+\([^()]*\bappids?\b/, // the two Steam functions take the number
  /\bstartRepair\(\{[^}]*\bappid\b/,
  /\b(Number|parseInt)\([^()]*game_?ids?\b/i, // a game id made a number
  /(^|[\s=(,:[])\+[\w.?]*game_?ids?\b/i,
];
/** Whether a line of code uses the bare app id as a key, or a game id as a number. */
function usesAppidAsKey(raw) {
  const line = raw
    .replace(/(^|\s)\/\/.*$/, "")
    .trim()
    .replace(/steamGameId\([^()]*\)/g, ""); // converted
  return AS_KEY.some((re) => re.test(line));
}

test("the guard catches every known form of a bare app id as a key, and only that", () => {
  const caught = [
    "map.get(g.appid)",
    "games.find((g) => g.appid === id)",
    "if (job?.appid === game?.appid)",
    "g.appid == id",
    "new Map(games.map((g) => [g.appid, g]))",
    "byId[g.appid] = g;",
    "const m = { [g.appid]: g };",
    "list.map((j) => j.appid),",
    "rows.map((g) => g.appid);",
    "rows.map(({ appid }) => appid)",
    "out.push(g.appid);",
    "appids.includes(x)",
    "row.appids.some((a) => a === g.game_id)",
    "for (const appid of m.keys())",
    "const id = game.appid;",
    "const key = `delete:${item.appid}`;",
    "`game:${curr.appid}:stale`",
    "row.dataset.updateAppid = String(g.appid);",
    "btn.dataset.retryAppid",
    "querySelector('[data-update-appid]')",
    "api.game(state.appid)",
    "api.deleteCache(item.appid)",
    "api.prefill([game.appid])",
    "api.gc(appid, true)",
    "startRepair({ appid: g.appid })",
    "const id = +card.dataset.gameId;",
    "+card.dataset.gameId",
    "Number(btn.dataset.updateGameId)",
  ];
  const fine = [
    "map.get(g.game_id)",
    "owners.push(steamGameId(row.appid));",
    "const text = `App ${pkg.appid}`;",
    "api.depotPreview(myAppid)",
    "api.storeDetails(state.appid)",
    "a.g.appid - b.g.appid",
    "coverCandidates(game.appid, game.cover_url)",
    "`job #${job.id} · appid ${job.appid}`",
    "openDetail({ game_id: id, appid: g.appid }, g.name)",
    'label + gameIds.join(", ")',
    "map.get(g.game_id); // never by g.appid",
  ];
  assert.deepEqual(caught.filter((l) => !usesAppidAsKey(l)), [], "missed");
  assert.deepEqual(fine.filter(usesAppidAsKey), [], "false hits");
});

test("MUTATION PIN: no list, map, comparison, request or data attribute in web/js uses the bare app id as a key", () => {
  const files = readdirSync(jsDir, { recursive: true }).filter((f) => f.endsWith(".js") && !NUMBERS_INSIDE.has(f));
  assert.ok(files.length > 50, "the reader finds the modules");
  const found = [];
  for (const f of files) {
    const code = readFileSync(path.join(jsDir, f), "utf8").replace(/\/\*[\s\S]*?\*\//g, (c) => c.replace(/[^\n]/g, ""));
    code.split("\n").forEach((raw, i) => {
      const line = raw.replace(/(^|\s)\/\/.*$/, "").trim();
      if (usesAppidAsKey(raw) && !APPID_ON_PURPOSE.has(line)) found.push(`${f}:${i + 1}: ${line}`);
    });
  }
  assert.deepEqual(found, []);
});
