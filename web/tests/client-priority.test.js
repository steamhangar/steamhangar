/**
 * WP CAP-503-FIX-1b: the client-priority texts of the Downloads view
 * (`web/js/lib/client-priority.js`), one test per state: held (devices
 * seen), queued while holding, override, restored (no sighting claimed),
 * manual (no text, the view keeps its own note). Expected texts are string
 * literals, never built from WORDING (a mutated constant must fail here).
 * The Android twin pins the same literals (`ClientPriorityWebTwinTest`).
 *
 * Run: node --test "web/tests/*.test.js"   (see web/tests/README.md)
 */
import { test } from "node:test";
import assert from "node:assert/strict";
import {
  WORDING,
  CLIENT_PRIORITY_POLL_MS,
  RESUME_PAST_GRACE_MS,
  clientHoldNote,
  clientOverrideNote,
  clientPausingNote,
  holdDevices,
  holdResumeClock,
  joinDevices,
  queueHoldNote,
} from "../js/lib/client-priority.js";

const RESUME = "2026-11-21T10:02:00Z";
// The tests' clock: one minute before RESUME, unless a test passes its own.
const NOW = Date.parse("2026-11-21T10:01:00Z");
// Local wall clock of RESUME, computed independently of the module.
const d = new Date(Date.parse(RESUME));
const CLOCK = `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`;

const holding = (over = {}) => ({
  enabled: true,
  holding: true,
  since: "2026-11-21T10:00:00Z",
  last_client_at: "2026-11-21T10:00:00Z",
  resume_at: RESUME,
  idle_gap_seconds: 120,
  clients: [{ addr: "10.0.0.21", name: "Desk PC", miss_bytes_per_second: 9_000_000 }],
  paused_job_ids: [1],
  override_job_ids: [],
  restored: false,
  runner_address_unknown: false,
  ...over,
});
const idle = () => holding({ holding: false, since: null, resume_at: null, clients: [], paused_job_ids: [] });
const restored = () => holding({ restored: true, clients: [] });
const job = (id, status, over = {}) => ({ id, appid: 10 + id, game_id: `steam:${10 + id}`, type: "prefill", status, stop_request: null, pause_reason: null, client_override: false, ...over });

test("poll cadence is the controller's 5 s", () => {
  assert.equal(CLIENT_PRIORITY_POLL_MS, 5000);
});

test("joinDevices: one, two, three names", () => {
  assert.equal(joinDevices([]), "");
  assert.equal(joinDevices(["A"]), "A");
  assert.equal(joinDevices(["A", "B"]), "A and B");
  assert.equal(joinDevices(["A", "B", "C"]), "A, B and C");
});

test("holdDevices: the server's name, else the address; none while restored or idle", () => {
  assert.equal(holdDevices(holding()), "Desk PC");
  assert.equal(
    holdDevices(holding({ clients: [{ addr: "10.0.0.21", name: "Desk PC" }, { addr: "10.0.0.22", name: null }, { addr: "10.0.0.23", name: "  " }] })),
    "Desk PC, 10.0.0.22 and 10.0.0.23",
  );
  // One PC loading from two addresses: two rows, one name.
  assert.equal(
    holdDevices(holding({ clients: [{ addr: "10.0.0.21", name: "Desk PC" }, { addr: "10.0.0.22", name: "Deck" }, { addr: "10.0.0.31", name: "Desk PC" }] })),
    "Desk PC and Deck",
  );
  assert.equal(holdDevices(restored()), null);
  assert.equal(holdDevices(idle()), null);
  assert.equal(holdDevices(null), null);
});

test("holdResumeClock is local time: 10:02Z reads 11:02 in Europe/Berlin (CET) and 10:02 in UTC", () => {
  const saved = process.env.TZ;
  try {
    process.env.TZ = "Europe/Berlin";
    assert.equal(holdResumeClock(holding(), NOW), "11:02");
    process.env.TZ = "UTC";
    assert.equal(holdResumeClock(holding(), NOW), "10:02");
  } finally {
    if (saved === undefined) delete process.env.TZ;
    else process.env.TZ = saved;
  }
});

test("holdResumeClock: local HH:MM of resume_at, null without a hold or a time", () => {
  assert.equal(holdResumeClock(holding(), NOW), CLOCK);
  assert.match(holdResumeClock(holding(), NOW), /^\d\d:\d\d$/);
  assert.equal(holdResumeClock(idle(), NOW), null);
  assert.equal(holdResumeClock(holding({ resume_at: null }), NOW), null);
  assert.equal(holdResumeClock(holding({ resume_at: "garbage" }), NOW), null);
});

test("MUTATION PIN: held (client-paused, device seen) names the device and the resume time", () => {
  assert.equal(
    clientHoldNote(job(1, "paused", { pause_reason: "client" }), holding(), NOW),
    `Paused to give Desk PC the full speed through the cache. Resumes by itself at about ${CLOCK} unless a device keeps loading. Resume runs it now, alongside Desk PC.`,
  );
  assert.equal(
    clientHoldNote(job(1, "paused", { pause_reason: "client" }), holding({ clients: [{ addr: "10.0.0.21", name: "Desk PC" }, { addr: "10.0.0.30", name: "Deck" }] }), NOW),
    `Paused to give Desk PC and Deck the full speed through the cache. Resumes by itself at about ${CLOCK} unless a device keeps loading. Resume runs it now, alongside Desk PC and Deck.`,
  );
});

test("MUTATION PIN: restored names no device and claims no sighting", () => {
  const text = clientHoldNote(job(1, "paused", { pause_reason: "client" }), restored(), NOW);
  assert.equal(
    text,
    `Paused for device priority before vault-api restarted. No device has been seen loading since; resumes by itself at about ${CLOCK} unless one starts.`,
  );
  // Even with a stale client in the answer, a restored hold names nobody.
  assert.equal(clientHoldNote(job(1, "paused", { pause_reason: "client" }), holding({ restored: true }), NOW), text);
  assert.doesNotMatch(text, /Desk PC|to give/);
});

test("client-paused without a current hold (answer not in yet, hold just ended): no device, no time", () => {
  const pending = "Paused for device priority. Resumes by itself once no device is loading.";
  assert.equal(clientHoldNote(job(1, "paused", { pause_reason: "client" }), null, NOW), pending);
  assert.equal(clientHoldNote(job(1, "paused", { pause_reason: "client" }), idle(), NOW), pending);
  assert.equal(clientHoldNote(job(1, "paused", { pause_reason: "client" }), holding({ clients: [] }), NOW), pending);
});

test("MUTATION PIN: a manual pause (pause_reason manual or null) gets no client text, also during a hold", () => {
  assert.equal(clientHoldNote(job(1, "paused", { pause_reason: "manual" }), holding(), NOW), null);
  assert.equal(clientHoldNote(job(1, "paused", { pause_reason: null }), holding(), NOW), null);
  assert.equal(clientHoldNote(job(1, "paused", { pause_reason: undefined }), holding(), NOW), null);
  assert.equal(clientHoldNote(job(1, "running", { pause_reason: "client" }), holding(), NOW), null, "not paused yet");
});

test("pausing for a device: its own stop note; a manual pause request keeps the view's", () => {
  assert.equal(
    clientPausingNote(job(1, "running", { stop_request: "pause", pause_reason: "client" })),
    "Pausing so a device loading through the cache gets the full speed. It resumes by itself, from the cache, not from zero.",
  );
  assert.equal(clientPausingNote(job(1, "running", { stop_request: "pause", pause_reason: "manual" })), null);
  assert.equal(clientPausingNote(job(1, "running", { stop_request: "cancel", pause_reason: "client" })), null);
});

test("MUTATION PIN: override reads 'Runs alongside <device> by your choice.' only while holding", () => {
  const over = job(2, "running", { client_override: true });
  assert.equal(clientOverrideNote(over, holding()), "Runs alongside Desk PC by your choice.");
  assert.equal(clientOverrideNote(job(2, "queued", { client_override: true }), holding()), "Runs alongside Desk PC by your choice.");
  assert.equal(clientOverrideNote(over, restored()), "Runs alongside any loading device by your choice.");
  // The restored guard: a stale client in a restored answer is never named.
  assert.equal(clientOverrideNote(over, holding({ restored: true })), "Runs alongside any loading device by your choice.");
  assert.equal(clientOverrideNote(over, idle()), null, "no hold: nothing runs alongside anything");
  assert.equal(clientOverrideNote(over, null), null);
  assert.equal(clientOverrideNote(job(2, "running"), holding()), null, "no override");
});

test("MUTATION PIN: queued while holding names the device and the time; override-only queues get none", () => {
  const queued = [job(3, "queued"), job(4, "queued", { type: "gc" })];
  assert.equal(
    queueHoldNote(queued, holding(), NOW),
    `Queued downloads wait to give Desk PC the full speed through the cache. They carry on at about ${CLOCK} unless a device keeps loading.`,
  );
  assert.equal(
    queueHoldNote(queued, restored(), NOW),
    `Queued downloads wait: device priority was on before vault-api restarted, and no device has been seen loading since. They carry on at about ${CLOCK} unless one starts.`,
  );
  assert.equal(queueHoldNote(queued, holding({ resume_at: null }), NOW), "Queued downloads wait for device priority.");
  assert.equal(queueHoldNote(queued, idle(), NOW), null);
  assert.equal(queueHoldNote([], holding(), NOW), null);
  assert.equal(queueHoldNote([job(5, "queued", { client_override: true })], holding(), NOW), null);
});

test("MUTATION PIN: a resume_at up to 30 s in the past keeps its time, beyond that the texts name none (WP CAP503-NITS-1)", () => {
  assert.equal(RESUME_PAST_GRACE_MS, 30000);
  const resume = Date.parse(RESUME);
  const paused = job(1, "paused", { pause_reason: "client" });
  const queued = [job(3, "queued")];
  // On time, just past, and exactly on the boundary: still "at about".
  for (const now of [resume, resume + 1_000, resume + 30_000]) {
    assert.equal(holdResumeClock(holding(), now), CLOCK);
    assert.match(clientHoldNote(paused, holding(), now), /^Paused to give Desk PC .* at about \d\d:\d\d /);
    assert.match(queueHoldNote(queued, holding(), now), /^Queued downloads wait to give Desk PC .* at about \d\d:\d\d /);
  }
  // One millisecond more, and a clock far ahead: the texts without a time.
  for (const now of [resume + 30_001, resume + 3_600_000]) {
    for (const cp of [holding(), restored()]) {
      assert.equal(holdResumeClock(cp, now), null);
      assert.equal(clientHoldNote(paused, cp, now), "Paused for device priority. Resumes by itself once no device is loading.");
      assert.equal(queueHoldNote(queued, cp, now), "Queued downloads wait for device priority.");
    }
  }
  // The override note names no time, so it does not change.
  assert.equal(clientOverrideNote(job(2, "running", { client_override: true }), holding()), "Runs alongside Desk PC by your choice.");
});

test("MUTATION PIN: without a clock argument the texts use the real time", () => {
  const paused = job(1, "paused", { pause_reason: "client" });
  const at = (offsetMs) => holding({ resume_at: new Date(Date.now() + offsetMs).toISOString() });
  assert.match(clientHoldNote(paused, at(60_000)), / at about \d\d:\d\d /);
  assert.match(queueHoldNote([job(3, "queued")], at(60_000)), / at about \d\d:\d\d /);
  assert.equal(clientHoldNote(paused, at(-60_000)), "Paused for device priority. Resumes by itself once no device is loading.");
  assert.equal(queueHoldNote([job(3, "queued")], at(-60_000)), "Queued downloads wait for device priority.");
});

test("every WORDING literal is used by a test above (no untested text)", () => {
  assert.deepEqual(Object.keys(WORDING).sort(), [
    "heldPending",
    "heldRestored",
    "heldSeen",
    "overrideAny",
    "overrideSeen",
    "pausingClient",
    "queuePending",
    "queueRestored",
    "queueSeen",
  ]);
});
