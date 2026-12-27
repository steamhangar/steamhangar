// FINISH-SWITCH-UI-1: "Finish interrupted downloads" in Settings and in the
// demo data. The mounted field (PATCH strings, env pin) is covered in
// settings-sections-wiring.test.js.
import { test, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

import { CONFIG_DEFAULT_FINISH_INTERRUPTED_DOWNLOADS, demoRequest, resetDemoData } from "../js/demo-data.js";
import { fieldMeta, placeEntries } from "../js/lib/settings-layout.js";

const KEY = "finish_interrupted_downloads";
const __dirname = path.dirname(fileURLToPath(import.meta.url));
const configPy = readFileSync(path.join(__dirname, "..", "..", "api", "vault_api", "config.py"), "utf8");

beforeEach(() => {
  resetDemoData();
});

test("the switch is an Off/On seg with the text shared with the app", () => {
  const meta = fieldMeta({ key: KEY });
  assert.equal(meta.label, "Finish interrupted downloads");
  assert.equal(meta.kind, "segs");
  assert.deepEqual(meta.options, [["false", "Off"], ["true", "On"]]);
  assert.equal(
    meta.help,
    "Finishes a Steam download that a PC left unfinished when it was switched off, and retries failed automatic prefills. The retries also need the cache-miss trigger.",
  );
});

test("it sits in the Download window section directly after auto_complete_cached", async () => {
  const { settings } = await demoRequest("GET", "/v1/settings");
  const placed = placeEntries(settings.filter((e) => !e.env_only));
  assert.deepEqual(placed.sections.window.map((e) => e.key), ["schedule_window", "auto_complete_cached", KEY]);
});

test("CONFIG_DEFAULT_FINISH_INTERRUPTED_DOWNLOADS matches config.py", () => {
  const m = configPy.match(/^DEFAULT_FINISH_INTERRUPTED_DOWNLOADS\s*(?::\s*\w+\s*)?=\s*(True|False)\b/m);
  assert.ok(m, "GRAMMAR DRIFT: no 'DEFAULT_FINISH_INTERRUPTED_DOWNLOADS = True|False' in config.py — widen this regex");
  assert.equal(
    CONFIG_DEFAULT_FINISH_INTERRUPTED_DOWNLOADS,
    m[1] === "True",
    "VALUE DRIFT: update CONFIG_DEFAULT_FINISH_INTERRUPTED_DOWNLOADS in demo-data.js",
  );
});

test("demo: on by default, editable, null clears the stored value, a bad value is refused", async () => {
  const entry = (out) => out.settings.find((e) => e.key === KEY);
  const first = entry(await demoRequest("GET", "/v1/settings"));
  assert.equal(first.effective, true);
  assert.equal(first.editable, true);

  const off = entry(await demoRequest("PATCH", "/v1/settings", { body: { [KEY]: "false" } }));
  assert.equal(off.effective, false);
  assert.equal(off.source, "db");
  const cleared = entry(await demoRequest("PATCH", "/v1/settings", { body: { [KEY]: null } }));
  assert.equal(cleared.effective, true);
  assert.notEqual(cleared.source, "db");
  await assert.rejects(demoRequest("PATCH", "/v1/settings", { body: { [KEY]: "maybe" } }), (e) => e.status === 422);
});
