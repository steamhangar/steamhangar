/**
 * WP STATE-TRUTH-1: the PCs (agents) sheet says "No clients have reported
 * yet." only after an answer said so, not while loading or after an error.
 * Harness as in clients-remove-wiring.test.js. Text and booleans only.
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test, after } from "node:test";
import assert from "node:assert/strict";
import { createFakeDom } from "./fake-dom.js";

const dom = createFakeDom();
globalThis.document = dom.document;
const storage = new Map([["steamvault.apiKey", "test-key"]]);
globalThis.window = {
  localStorage: {
    getItem: (k) => (storage.has(k) ? storage.get(k) : null),
    setItem: (k, v) => storage.set(k, String(v)),
  },
  location: { origin: "http://vault.test", pathname: "/clients", reload() {} },
  history: { pushState() {} },
  addEventListener() {},
  removeEventListener() {},
};

const server = { status: 200, gate: null, gets: 0 };
let release;
server.gate = new Promise((r) => (release = r));
globalThis.fetch = async (url) => {
  let status = 200;
  let data = [];
  if (new URL(String(url)).pathname === "/v1/clients") {
    server.gets += 1;
    await server.gate;
    status = server.status;
    if (status !== 200) data = { detail: "Internal Server Error" };
  }
  const text = JSON.stringify(data);
  return { ok: status === 200, status, json: async () => data, text: async () => text };
};

const { store } = await import("../js/store-singleton.js");
const { openClientsSheet } = await import("../js/components/clients-sheet.js");
after(() => store.stop());

const tick = (ms = 10) => new Promise((r) => setTimeout(r, ms));
async function until(pred, label, timeoutMs = 10_000) {
  const start = Date.now();
  while (!pred()) {
    if (Date.now() - start > timeoutMs) throw new Error(`timed out waiting for: ${label}`);
    await tick(5);
  }
}
const claimsNone = () => {
  const p = dom.document.body.querySelectorAll("p").find((n) => n.textContent === "No clients have reported yet.");
  assert.ok(p, "the sentence is built with the sheet");
  return !p.hidden;
};

const summary = () => dom.document.body.querySelector('[data-role="agents-summary"]').textContent;

test("loading, then HTTP 500: no claim that no client has reported", async () => {
  await until(() => server.gets === 1, "the first poll out");
  openClientsSheet();
  assert.equal(claimsNone(), false, "loading");
  assert.match(summary(), /waiting for the first answer/);
  server.status = 500;
  server.gate = null;
  release();
  // STATE-TRUTH-NITS-1: the open sheet names the error instead of waiting on.
  await until(() => summary() === "Could not load clients: Internal Server Error", "the error in the open sheet");
  openClientsSheet();
  assert.equal(claimsNone(), false, "error without data");
  assert.equal(summary(), "Could not load clients: Internal Server Error");
});

test("a real, empty answer says so", async () => {
  server.status = 200;
  store.refresh("clients");
  await until(() => Array.isArray(store.snapshot("clients")), "the empty answer");
  await until(claimsNone, "the sentence");
  assert.equal(summary(), "Agents: none have reported yet");
});
