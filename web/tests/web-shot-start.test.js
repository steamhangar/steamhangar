// WP CI-NITS-RC241 (WEB-SHOT-RETRY-1): tools/web-shot.mjs starts a browser
// that did not come up once more, and retries nothing else. The browser here
// is a fake: a Node script that behaves like Chromium's start (DevTools port
// file, /json/list, websocket) or fails at one of those steps.
import { test } from "node:test";
import assert from "node:assert/strict";
import { createServer } from "node:http";
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

import { DEFAULTS, run } from "../../tools/web-shot.mjs";

/** The fake browser. `plan[n]` is what start n does: "exit" (gone before the
 * port), "no-port", "no-target", "ws-refused", or "ok" (starts, then answers
 * the first DevTools command with an error, i.e. a failure AFTER the start). */
const fakeBrowser = (state, plan) => `#!${process.execPath}
const fs = require("node:fs"), http = require("node:http"), crypto = require("node:crypto");
const profile = process.argv.find((a) => a.startsWith("--user-data-dir=")).slice(16);
const starts = fs.existsSync(${JSON.stringify(state)}) ? JSON.parse(fs.readFileSync(${JSON.stringify(state)}, "utf8")) : [];
const last = starts.at(-1);
let lastAlive = false;
if (last) try { process.kill(last.pid, 0); lastAlive = true; } catch { /* gone */ }
starts.push({ pid: process.pid, profile, freshProfile: fs.readdirSync(profile).length === 0,
  lastAlive, lastProfileLeft: !!last && fs.existsSync(last.profile) });
fs.writeFileSync(${JSON.stringify(state)}, JSON.stringify(starts));
const step = ${JSON.stringify(plan)}[starts.length - 1];
setTimeout(() => process.exit(9), 30000); // never outlive a broken test
if (step === "exit") { console.error("fake: no display"); process.exit(3); }
const server = http.createServer((req, res) => {
  const page = { type: "page", webSocketDebuggerUrl: "ws://127.0.0.1:" + server.address().port + "/page" };
  res.end(JSON.stringify(step === "no-target" ? [{ type: "service_worker" }] : [page]));
});
server.on("upgrade", (req, socket) => {
  if (step === "ws-refused") { socket.destroy(); return; }
  const accept = crypto.createHash("sha1").update(req.headers["sec-websocket-key"] + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").digest("base64");
  socket.write("HTTP/1.1 101 Switching Protocols\\r\\nUpgrade: websocket\\r\\nConnection: Upgrade\\r\\nSec-WebSocket-Accept: " + accept + "\\r\\n\\r\\n");
  socket.on("error", () => {});
  socket.once("data", () => {
    const reply = Buffer.from(JSON.stringify({ id: 1, error: { code: -1, message: "fake page failure" } }));
    socket.write(Buffer.concat([Buffer.from([0x81, reply.length]), reply]));
  });
});
if (step !== "no-port") server.listen(0, "127.0.0.1", () => fs.writeFileSync(profile + "/DevToolsActivePort", server.address().port + "\\n/x"));
`;

/** One page at one width against the fake; returns what happened. */
async function shoot(t, plan, { mode = 0o755 } = {}) {
  const dir = mkdtempSync(join(tmpdir(), "web-shot-test-"));
  const site = createServer((req, res) => res.end("ok"));
  await new Promise((r) => site.listen(0, "127.0.0.1", r));
  t.after(() => { site.closeAllConnections(); site.close(); rmSync(dir, { recursive: true, force: true }); });
  const state = join(dir, "starts.json");
  const chrome = join(dir, "chrome");
  writeFileSync(chrome, fakeBrowser(state, plan));
  chmodSync(chrome, mode);
  const lines = [];
  const add = (line) => lines.push(line);
  const result = await run({
    ...DEFAULTS, base: `http://127.0.0.1:${site.address().port}`, out: join(dir, "out"), chrome,
    pages: ["library"], widths: [400], cases: [],
    // "no-port" and "no-target" wait these out in full; the others never do.
    startTimeoutMs: plan.includes("no-port") ? 1500 : 20000, targetTimeoutMs: plan.includes("no-target") ? 1000 : 20000,
  }, { log: add, warn: add, error: add });
  const starts = existsSync(state) ? JSON.parse(readFileSync(state, "utf8")) : [];
  for (const s of starts) {
    assert.throws(() => process.kill(s.pid, 0), { code: "ESRCH" }, "no browser is left running");
    assert.equal(existsSync(s.profile), false, "no profile directory is left behind");
  }
  return { ...result, starts, retries: lines.filter((l) => l.includes("trying once more with a fresh profile")) };
}

for (const [step, reason] of [
  ["exit", "chrome exited early (3)"],
  ["no-target", "chrome opened no page target"],
  ["ws-refused", "CDP websocket failed"],
]) {
  test(`a browser start that fails (${step}) is retried once: old process gone, fresh profile, logged`, async (t) => {
    const { starts, retries, failures } = await shoot(t, [step, "ok"]);
    assert.equal(starts.length, 2);
    assert.equal(starts[1].lastAlive, false, "the first browser is gone before the second starts");
    assert.equal(starts[1].lastProfileLeft, false, "and so is its profile");
    assert.notEqual(starts[1].profile, starts[0].profile);
    assert.ok(starts[1].freshProfile, "the second start gets an empty profile");
    assert.equal(retries.length, 1);
    assert.ok(retries[0].includes("width 400") && retries[0].includes(reason), retries[0]);
    // The second browser was used: the only failure is the fake's page one.
    assert.deepEqual(failures, ["width 400: fake page failure (-1)"]);
  });
}

test("a second failed start is fatal, with the browser's own output", async (t) => {
  const { starts, retries, failures, written } = await shoot(t, ["no-port", "exit", "ok"]);
  assert.equal(starts.length, 2, "no third start");
  assert.equal(retries.length, 1);
  assert.ok(retries[0].includes("chrome did not open its DevTools port"), retries[0]);
  assert.deepEqual(written, []);
  assert.equal(failures.length, 1);
  assert.match(failures[0], /^width 400: browser start failed twice: chrome exited early \(3\):\nfake: no display/);
});

test("a failure after the browser has started is not retried", async (t) => {
  const { starts, retries, failures } = await shoot(t, ["ok", "ok"]);
  assert.equal(starts.length, 1);
  assert.deepEqual(retries, []);
  assert.deepEqual(failures, ["width 400: fake page failure (-1)"]);
});

test("a binary that cannot be run is reported, not retried", async (t) => {
  const { starts, retries, failures } = await shoot(t, [], { mode: 0o644 });
  assert.deepEqual(starts, []);
  assert.deepEqual(retries, []);
  assert.match(failures[0], /^width 400: .*EACCES/);
});
