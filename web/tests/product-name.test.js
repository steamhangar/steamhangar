/**
 * WP RUNNER-NAME-1: the labels that name the server's own prefill downloads
 * read the product's name from ONE constant (`lib/product.js`). The
 * behaviour pins (the rows, mini line, tile details and the Clients card
 * title read "GameHangar") live in now-loading, runner-split,
 * downloads-components, traffic-view, clients-page and clients-view-wiring;
 * this file pins the constant and that no labelled source spells the name
 * or the old "prefill runner" label itself.
 *
 * WP RN2-3 (ADR-0033) adds what the rename must not touch: the localStorage
 * keys keep the prefix of the first product name.
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { PRODUCT_NAME } from "../js/lib/product.js";

const LABEL_SOURCES = ["components/downloads-hero.js", "lib/traffic-view.js", "lib/clients-page.js"];

/** Source without block and line comments (doc comments name the old label on purpose). */
function code(path) {
  const src = readFileSync(new URL(`../js/${path}`, import.meta.url), "utf8");
  return src.replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "");
}

test("MUTATION TARGET: the product's name is one exported literal (Android twin: Product.kt)", () => {
  assert.equal(PRODUCT_NAME, "GameHangar");
  const src = readFileSync(new URL("../js/lib/product.js", import.meta.url), "utf8");
  assert.ok(src.includes('export const PRODUCT_NAME = "GameHangar";'));
});

test("MUTATION TARGET: the runner labels read PRODUCT_NAME, never a literal name or the old label", () => {
  for (const path of LABEL_SOURCES) {
    const js = code(path);
    assert.match(js, /import \{ PRODUCT_NAME \} from "\.\.?\/(lib\/)?product\.js";/, `${path} imports PRODUCT_NAME`);
    assert.doesNotMatch(js, /SteamHangar|GameHangar/, `${path} spells the product's name itself`);
    assert.doesNotMatch(js, /prefill runner/i, `${path} still shows the old "prefill runner" label`);
  }
});

/** Every .js file below web/js. */
function allSources(dir = new URL("../js/", import.meta.url)) {
  return readdirSync(dir, { withFileTypes: true }).flatMap((e) =>
    e.isDirectory() ? allSources(new URL(`${e.name}/`, dir)) : e.name.endsWith(".js") ? [new URL(e.name, dir)] : [],
  );
}

/** The localStorage keys in use. A renamed key signs a browser out or drops
 * a saved choice, so the product rename keeps all of them (ADR-0033, group C). */
const STORAGE_KEYS = [
  "steamvault.agentServerUrl",
  "steamvault.apiKey",
  "steamvault.demoClientHold",
  "steamvault.demoLibrarySize",
  "steamvault.demoMode",
  "steamvault.demoRelayPlaytime",
  "steamvault.desktopSiteHintDismissed",
  "steamvault.downloadsRange",
  "steamvault.libraryLayout",
  "steamvault.libraryMetaFilter",
  "steamvault.librarySort",
  "steamvault.pairedNotice",
  "steamvault.settingsExpert",
  "steamvault.updateCheckDueSeen",
];

test("MUTATION TARGET: every localStorage key keeps its steamvault.* name", () => {
  const files = allSources();
  assert.ok(files.length > 100, `only ${files.length} sources found`);
  const code = files.map((f) => readFileSync(f, "utf8").replace(/\/\*[\s\S]*?\*\//g, "").replace(/^\s*\/\/.*$/gm, "")).join("\n");
  const used = [...code.matchAll(/["'`](steamvault\.[A-Za-z]+)["'`]/g)].map((m) => m[1]);
  assert.deepEqual([...new Set(used)].sort(), STORAGE_KEYS);
  assert.doesNotMatch(code, /["'`][a-z]+hangar\.[A-Za-z]+["'`]/, "a storage key under a newer product name");
});

test("MUTATION TARGET: the web emits only the new pairing scheme", () => {
  for (const f of allSources()) {
    assert.doesNotMatch(readFileSync(f, "utf8"), /(?<!game)hangar:\/\//, `${f.pathname} names the old pairing scheme`);
  }
});
