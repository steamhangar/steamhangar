# Handover: post-v0.1.0 roadmap (items D1-D29)

Written 2026-10-02 by the orchestrator session that ran the first
production rollout. For whoever picks up the work after `v0.1.0`. Read
`CLAUDE.md`, `docs/PROJECT_PLAN.md` (§11 item 13) and `docs/LEARNINGS.md`
first. The working agreement does not change: orchestrator plans, coder
implements, reviewer reviews every package, one commit per passed package.

## Ground rules for this track

- **Timing.** Code for D1-D3 merges to `main` only after the `v0.1.0`
  tag. The api/core freeze (ADR-0016) holds until then, and anything
  merged before the tag ships in the release. You can draft designs and
  ADRs on their own branches now.
- **Parallel work.** Use a separate git worktree, e.g. `git worktree add
  ../steamhangar-next <branch>`. The repo's dev tooling may assume the
  main checkout path. In that case run api tests (pytest in the uv venv)
  and web tests (`node --test "web/tests/*.test.js"`) directly in the
  worktree, and run stack verification only from the main checkout. Keep
  to about three agents at a time.
- **ADR first.** Each of D1-D3 changes architecture or a security
  decision. Write the ADR, have it reviewed, and get the user's decision
  on its open questions before any code.
- **Language.** Communicate with the user in German. The repo, code and
  commits are in English.

## Release plan (user decisions 2026-10-16)

Supersedes "Suggested order" and the release cuts in the wave plan for
everything after rc19.3. Mirrored as version blocks in
`docs/PROJECT_PLAN.md` §11 item 13; when scope moves, update both in the
same commit (roadmap rule in `CLAUDE.md`). Where a version's packages are
not cut yet, they are cut in that version's planning session (each
package at most ~1-2 h, list shown to the user before delegating).

Default exit criterion for every rc below (called "release gate"): every
package reviewed PASS and merged, `dev.sh test-*` and `dev.sh verify`
green, main CI green (incl. Android), tag with the user's yes, deploy
Antrag filed and the rollout on the operator's stack checked.

### rc20: web redesign

- **Goal:** the web UI gets the approved rc20 layout (`docs/design/rc20/`)
  on a correct live data path.
- **Packages:** LAYOUT-1, SHEET-MOTION-1, CLIENTS-1, CLIENTS-2, CLIENTS-3,
  ADD-DEVICE-1, DOWNLOADS-1 (includes VERIFY-SPEED-TEXT-1 and
  QUEUE-KBD-KEEP), SETTINGS-1, LIBRARY-1, LIBRARY-DETAIL-1; plus
  LIVE-DELAY-1 (done 2026-10-16: Weg A, Downloads defaults to the live range; decided by Jan 2026-10-16), BOOT-RATE-1 (D24),
  LIB-META-WINDOW-1 (D23 note). Cut and ordered in
  `docs/handover/rc20-run-plan.md`.
- **Entry:** rc19.3 tagged (done).
- **Exit:** release gate, plus the operator's browser check of every page
  at 1400 / 1000 / 400 px on the dev instance.
- **rc20.x (optional patch):** new defaults for `VAULT_NGINX_AIO` /
  `VAULT_NGINX_WORKERS` only if the Sunday cold-game test (ADR-0027) says
  so; a default change needs a new ADR with the numbers. Otherwise this
  moves to rc21. Test done 2026-10-18 (ADR-0027 "Measurement
  2026-10-18"): AIO qualifies, WORKERS=2 does not. rc20.2 is already taken
  (WEB-FIX-20.2), so the next patch slot is rc20.3. Slot and form are the
  open decision AIO-DEFAULT-1.

### rc21: Android parity and cache health

- **Goal:** the Android app matches the rc20 web redesign, and the cache
  state the UIs show is honest and repairable.
- **Packages (to be cut in the version's planning session):** Android
  follow-up of the rc20 redesign (Clients cards, Add a device tabs,
  Downloads, Settings section nav, Library toolbar and detail tabs, sheet
  motion where it fits Material); ANDROID-GAPS-1; APP-NIGHT-GOLDEN-1;
  CACHE-REPAIR-1; honesty flag for unmapped depots in the completeness
  display; package names for "Unknown app" entries; optional "Client
  downloading" row on Downloads (needs the user's yes); VERSION-HEALTH-1;
  tuning defaults from the Sunday test if not shipped in rc20.x; runner
  retry on "Unable to detect Lancache server!" only if the heartbeat log
  supports the late-heartbeat hypothesis (ADR-0027).
- **Added 2026-10-18:** GRAPH-RECENT-1 (planned for rc22 by the planning
  session, moved into rc21 after a second operator report: the Downloads
  header showed "10.3 MB/s Downloading" while idle, graph flat at 0; 1 h /
  6 h views and header `current` include the minutes since the last sweep
  via the live tier; decided Weg A). Details in `docs/PROJECT_PLAN.md`,
  rc21 block.
- **Entry:** rc20 tagged; Sunday test result known (for the tuning item).
- **Exit:** release gate; Android screenshot goldens refreshed (the night
  golden equals the day golden by design, APP-NIGHT-GOLDEN-1 closed
  2026-10-31).

### rc22: release hardening (no new features)

- **Goal:** close every measurement and open check that stands between the
  candidates and `v0.1.0` final.
- **Packages (to be cut in the version's planning session):** D7 `:443`
  measurement and the `VAULT_TLS_CLIENT_MAX_CONNS` default;
  CAP-503-LOOP-1; HIT-PATH-1; NITS-AUDIT-1 (except the GameHangar logo
  briefing, which goes to v0.2.0); remaining nits (MAP-DRIFT-1 fail-safe
  tests, claim-vs-move race test, aria-live on queue move, D19WiringTest
  pin, regrow-without-idle-gap test); the open boxes of
  `docs/PROJECT_PLAN.md` §11 item 13 B (signed APK, standard-user check,
  real-device checks, rollout gates (h) and (i), release notes) and the
  failed-jobs measurement (Subnautica, Timberborn, Hogwarts Legacy);
  RELEASE-SPLIT-1 (below, decided 2026-10-18). Cut 2026-11-01 into
  waves, see the rc22 block in `docs/PROJECT_PLAN.md` (NITS-AUDIT-1 is
  split into NITS-WEB-1, NITS-APP-1, NITS-API-1, SAMPLE-IP-1,
  CI-SIGN-PIN-1, RELEASE-NOTES-1; the rest of its list stays here).
  ADD-DEVICE-QR-1 (operator report 2026-11-01): only one QR sharp at a
  time in Add a device (eye toggle on the download QR).
- **Added 2026-10-18 (planning session):** VERIFY-FAST-1 (lean default
  `dev.sh verify`, `verify full` for tags and nightly; decided Weg A),
  CARD-CORNERS-1 (Library card corners with real covers, waiting for a
  screenshot). Details in `docs/PROJECT_PLAN.md`, rc22 block.
- **Added 2026-11-01 (dev efficiency, user decisions):** DOC-DIET-1 as the
  first rc22 package (plan core + archive, LEARNINGS index, lean agent
  reads; Weg A) and DEV-FLOW-1 (Workflow tool for every rc22 package,
  artifact dashboard with a database instead of status messages).
- **Added 2026-11-01 (Claude Code mods, user decisions):** DEV-MODS-1, four
  dev mods (token meter, output trimming, read brake for the big docs,
  zero-token `/ci` `/antraege` `/wp`), loaded as managed mods by the
  operator (Weg A); waits for Claude Code >= 2.1.287 in the devbox.
- **Entry:** rc21 tagged.
- **Exit:** release gate; every open item 13 B box ticked or explicitly
  moved by the user; measurements written up (inbox note or ADR addendum).
  Then tag **`v0.1.0` final**.

- **RELEASE-SPLIT-1 (ci + api + clients; user decisions 2026-10-18,
  in rc22):** today every `v0.1.0-rcN` tag rebuilds and re-releases every
  product with the same version, also an unchanged agent (agent code
  unchanged since rc17, re-released in rc18 to rc20.2; app unchanged in
  rc11, rc18, rc18.1, rc20.1, rc20.2). The operator wants a component
  released only when it changed, and its version to show when that was.
  **Decided (revised the same day, replaces "separate tags" and "own
  numbering"): one product version** per ADR-0029 (`v0.X.Y(-rcN)` tags
  only). Each component (server = vault-core, vault-api with web,
  vault-dns, vault-proxy; agent; Android app) carries the product version
  in which it last changed. Components therefore drift apart naturally
  and correctly, e.g. agent `1.2.0` next to server `1.5.0` when the agent
  last changed in 1.2.0; an agent-only fix ships as a product patch
  (`1.5.1`) and only the agent becomes `1.5.1`.
  Scope for the package cut:
  - a component manifest in the repo (paths per component) and a CI check
    at release time: a component whose paths changed since its recorded
    version gets the new version and is rebuilt; an unchanged one keeps
    its version and its existing artifact (not rebuilt, not re-uploaded).
  - the vault-api image bakes the agent files and APK of their recorded
    versions (fetched from the release that built them, digest-pinned)
    instead of building them in the same run (today DIST-1a).
  - the Clients "version differs from the server" hint compares against
    the bundled agent version, not the server version; the server states
    a minimum agent and app version (pulls that part of the v0.4.0 "Weg B
    for agents" forward; the OS report stays in v0.4.0). A small alias
    list maps the identical agent builds `0.1.0-rc18` ... `0.1.0-rc20.2`
    to `0.1.0-rc17` (git check in RELEASE-SPLIT-1a: rc21 and rc21.1 are
    unchanged too, so the list runs to `0.1.0-rc21.1`; ADR-0031).
  - About page and release notes list each component with its version and
    "unchanged since ..." where it applies. New ADR (supersedes the
    single-version part of VER-1, extends ADR-0029).
  - history: no retro tags; the analysis above goes into the ADR as a
    table.
  - notes for RELEASE-SPLIT-1b (from the 1a review, 2026-11-01):
    - `publish` needs `agent-build` and `android-build`; once those can
      be skipped by the plan, `publish` (and every job downstream of a
      skippable builder) must gate with
      `if: ${{ !cancelled() && ... }}`, or a skipped builder skips the
      whole release.
    - open design point: vault-api bakes `VAULT_VERSION` = the run's
      product version while the server component's recorded version may
      differ (unchanged server, rebuilt vault-api for new client files).
      Decide in 1b/1c which one `/v1/about` shows (and how the other one
      is named).
    - rehearse the retag path (`enforce: true`, unchanged server) before
      relying on it in a real tag run; the anonymous
      `docker buildx imagetools inspect` of the recorded tag needs the
      ghcr packages to be public.
    - read only `components.*.version` from the previous tag's manifest
      (tolerant parse, or validation per `schema` value), so a manifest
      schema change in 1b cannot fail the next tag run.
    - before switching `enforce` on, require that the previous tag's
      manifest matches a replayed plan (or that its tag run's check
      printed "versions match the plan"): a dry-run tag with a stale
      manifest would make the first enforce release retag an outdated
      image.
  - done in RELEASE-SPLIT-1b (2026-11-01): `agent-reuse` / `android-reuse`
    jobs (download from the recorded release, verified against GitHub's
    asset digests, the release body's new SHA-256 lines and SHA256SUMS,
    `.github/scripts/release-assets.py`), `!cancelled()` gating of
    `publish`, `android-release`, `agent-binaries`, vault-api bakes the
    clients' artifact versions (`VAULT_AGENT_*`/`VAULT_APP_*` build args),
    tolerant previous-manifest read, stale-manifest guard (enforce fails
    the plan), `minimum_version` (agent, app: 0.1.0-rc17), `clients` in
    `GET /v1/dist` and `GET /v1/settings`, alias list rc18..rc21.1 ->
    rc17, Clients hint against the bundled agent (web + Android).
    Operator decision 2026-11-01 ENFORCE-RC22 Weg B: `enforce: true` from
    the rc22 tag on (rc22 bootstraps from the committed manifest, since
    v0.1.0-rc21.1 has none). AGENT-RC22 Weg A (2026-11-01): rc22
    rebuilds all three components, the agent becomes 0.1.0-rc22
    (SAMPLE-IP-1 changed two compiled help/error strings). Required
    before the tag: two `workflow_dispatch` rehearsals with enforce on, a
    reuse rehearsal on a throwaway `wp/` branch whose commit restores the
    manifest's agent and app paths to `v0.1.0-rc21.1` (agent/app reused;
    operator deletes the branch afterwards) and a plain one from HEAD;
    ghcr packages public (ADR-0031). ABOUT-VERSION-1 decided (Weg A);
    1c done (About on web/Android with the component list, `release` in
    `GET /v1/about`, "Components" block in the release body). Open
    finding ABOUT-CORE-RETAG-1: a retagged vault-core reports the old
    version, so About would show vault-core "Check" after the first
    release with an unchanged server (PROJECT_PLAN rc22 block).

### Version rules (ADR-0029, user decisions 2026-10-18)

The `0.1.0-rc` series grew from "release candidate" into a feature
build per rc (rc13-rc20 added features and schema v17 to v33). From
0.2.0 on: a minor (`0.X.0`) is one themed feature set whose package
list is written here before its first package starts; new ideas go to a
later minor unless the user pulls them in; `rc1` of a minor is feature
freeze (fixes only), and at `rc4` the scope goes back to the user; a
patch (`0.X.Y`) is fixes only. Inside a minor (Weg A, 2026-10-18): the
package cut happens once in the minor's first session, grouped into 2-3
milestones; packages merge to `main` one by one as before; after each
milestone the dev instance is rebuilt for the user's check; production
gets no tag before `rc1` (a production tag in between only with the
user's yes, for a package that needs a production measurement). rc21 and rc22 keep their scope (Weg C, no
freeze imposed). `1.0.0` criteria: ADR-0029 section 6 (accepted
2026-10-18).

- **AUTO-VERIFY-1 (decided 2026-10-18, Weg A; rc21):** goal: catch a
  game where only an update (delta) is cached while the cache is assumed
  to hold the full game. The update check's disk measurement already
  compares every chunk of the CURRENT manifest with the files on disk, so
  a delta-only game reads "Partially cached" and the window sweep
  completes it. Make that visible and switchable: Settings checkbox
  "Complete cached games automatically" (default on; forced run only for
  games the disk check calls incomplete). The card and sheet show the
  last disk check as the verified signal. Test: a game with only a delta
  cached must read Partially cached and get completed.
- **AUTO-VERIFY-FULL-1 (deferred consideration, user 2026-10-18):** a
  second switch "Missing chunks only" / "Full" (forced run of every
  cached game in the download window, oldest "confirmed current" first)
  was considered and taken out of AUTO-VERIFY-1. What Full would add: it
  asks Steam itself which depots and chunks a game needs, so it covers
  gaps in our own bookkeeping (wrong or missing depot mapping, unknown
  manifests, as seen with HELLDIVERS 2 in GROUP-VERIFIED-1) and refreshes
  "confirmed current". What it does not add: no corruption detection (a
  HIT is served from disk unchecked), nothing extra for delta-only games
  while the bookkeeping is right. Cost: reads the whole cache each night.
  **Revisit when GROUP-VERIFIED-1 is closed:** if the depot mapping turns
  out to be unreliable, add the switch (default off); if it is reliable,
  drop the idea.

### v0.1.0 final and v0.1.x

`v0.1.0` final is rc25, once it runs in production (Q20-1, 2026-12-27). Four
checks hold the tag, everything else moves to a 0.1.x list (Q20-2): a prefill
succeeds in production, three days without a new fault, the agent installs for
a normal Windows user, the database is in the backup job.

v0.1.x: no features, no schema bump unless a fix needs one. **The public
announcement (WP 5.6, r/selfhosted) is NOT made at 0.1.0**; it waits for
0.8.0 (ADR-0029, amendment 2026-12-27), so no public user ever has to migrate
through the rename.

### Versions from 0.2.0 on (order and scope decided 2026-12-27)

All questions of the plans are answered
(`docs/handover/qa-session-2026-12-26.md`, "Answers"). Each version's design,
packages, tests, risks and operator tasks are in its plan file, the mapping in
`docs/planning/README.md`, the rules of the run in
`docs/planning/unattended-run.md`. Here only goal, scope and what gates it.
The former cut (0.4.0 agents and storage, 0.5.0 Steam accounts, 0.6.0
schedules) is replaced.

### v0.2.0: rename to GameHangar and launcher-neutral identity

- **Goal:** the product carries its final name before anything else
  ships, so no later user migrates through the rename.
- **Scope:** D18 RENAME-2 incl. logo; LAUNCHER-PREP-1 in full (API, schema,
  web, app; Q20-5), without launcher measurements first. 25 packages.
- **Decided:** organisation `gamehangarhq`, repo `gamehangar` (Q20-3); app id
  `io.github.gamehangarhq.app` (Q20-4).
- **Entry:** `v0.1.0` final tagged. **Gate inside:** the operator's rename on
  GitHub comes before the address packages and before the app package.
- **Exit:** release gate; upgrade from 0.1.x tested and done on the operator's
  stack.

- **API-422-ECHO-1 (api, S, older bug, found by LP-3; 0.2.0 or later):** a body
  entry `NaN` or a lone surrogate (`"\ud800"`) answers 500 instead of 422, for
  `appids` too. Cause confirmed in review: the default 422 answer echoes the
  input and cannot encode it. Only with a valid key, nothing is queued, so no
  security relevance. Fix: one app-wide validation error handler. State: built
  with LP-4 (`api/vault_api/validation_errors.py`), all other 422 answers
  unchanged.
- **API-APPID-MAX-1 (api, S, older bug):** an `appids` entry beyond 64 bits
  answers 500 (overflow at the insert). Give the body type the 32-bit limit of
  `game_ids`, or answer 422; correct the README sentence "no upper limit".
  State: built with LP-4, 32-bit limit for the two prefill bodies (ADR-0034
  section 3 adjusted).
- **API-500-INPUT-1 (api, S, older bugs, found by LP-4; 0.2.0 or later):** odd
  input that still answers 500 instead of 422, only with a valid key:
  `PUT /v1/mapping/{depotid}` with a depot or app id beyond 64 bits;
  `GET /v1/jobs/{job_id}` with such a number; a lone surrogate in `app_name` of
  the mapping; an entry nested 5000 levels deep in a refused body (900 levels
  give the 422). Measured by status code only; likely causes: overflow and
  encoding at the database, recursion while the answer is built.
  One case lasts longer (review of LP-4, from reading): `POST
  /v1/agent/installed` stores an id beyond 64 bits, and the nightly sweep then
  stops at it (`scheduler.py`, `enqueue_prefill`, no try around the loop), so
  every target after it is skipped as long as the report counts. The own agent
  cannot send such a number. Fix: skip bad ids in the sweep, or limit them on
  receipt (changes the contract). For the record: two api processes upgrading
  the same file at once is unsupported; the loser exits with "duplicate column
  name", a restart repairs it, no data risk (forced 60 times).
- **WEB-ID-GUARD-1 (web tests, S, should-fix from the LP-5 review; with LP-6 or
  later):** the source guard in `web/tests/game-id.test.js` misses app ids
  wrapped in `String()`/`Number()`, `?.appid` in `[...]` and `=>`, `let id =`,
  `game_id: g.appid` and loops over `appids`; one `APPID_ON_PURPOSE` entry is
  never hit. No live bug (every line in `web/js` read). Fix: strip the wrappers
  before matching, add the samples, assert that every allowed entry is hit.
  Nits: no test pins the hidden "Reload Steam library" button and a 502 while
  the other-version notice shows; four comments still say the last fallback is
  "App <id>" (`notifications.js`, `views/downloads.js`, `owned-singleton.js`
  twice); hiding a focused button in the notice drops the keyboard focus.
- **API-OPENAPI-ID-1 (api, S, nit from LP-3):** the schema types game ids in
  paths and `game_ids` as `integer`; add the string schema and descriptions.
  Not served today (`openapi_url=None`).
- **DELETE-BG-1 (operator wish 2026-12-28; not in v0.1.0, which is frozen):**
  "Delete from cache" must not keep the user waiting until the files are gone.
  Today `DELETE /v1/cache/{appid}` answers only when everything is removed, and
  the web dialog stays busy until then. The server already finishes when the
  client goes away, only the report is lost.
  **Decided 2026-12-28: Weg A, in 0.2.0, web and app only:** the dialog closes at
  once, the game shows "Deleting...", and the result (freed space or the error)
  is listed under Notifications. No API or schema change; if the page or app is
  closed meanwhile, the server still finishes the delete it is working on, only
  that entry is missing. **Limit found in the review 2026-12-28:** several games
  are deleted one after another (two parallel deletes of games that share a depot
  can both keep it), so deletes that still wait are lost when the page is closed.
  The web asks before closing while some wait, and the dialog says so.
  Packages: DELETE-BG-1a (web, 2 h), DELETE-BG-1b (app, 2 h). Not chosen: a job
  type of its own on the server (survives a closed tab, needs a schema step).
  Also to handle: a changed package list (409) gives an entry that leads to the
  game, where the user confirms again; no second delete or prefill of the same game while it runs.
  Nits left open: `start()` drops an item silently when one of its apps is
  already being deleted, while the toast counts it; each finished item of a
  bulk delete triggers a full size walk while the next delete runs.
  From the second review: the folded entry says "Delete failed" also for games
  without an answer ("Needs a look" fits all); the reason why "Check & update
  all" is off is only a tooltip on a disabled button; a request that never gets
  an answer holds back every later delete until a reload; the preview for a
  co-owner of a game still being deleted is out of date (the result is right);
  `web/tests/README.md` says five delete types, there are eight.
- **API-DELETE-RUNNING-1 (api, S, v0.2.0 or later; review of DELETE-BG-1b,
  from reading the code):** the server has no lock for a running cache delete,
  its 409 looks at jobs only. After a timeout or a lost answer the client's mark
  ends while the server may still delete. A second delete is harmless; a prefill
  then can lose fresh chunks. `needs_force` mostly repairs that, except when it
  was already set at the prefill's start and the prefill ends after the delete:
  the game can then show as current with chunks missing until the completeness
  check. Fix: answer 409 to a delete or prefill of an app whose delete is
  running. Older than the background delete, also in 0.1.0.
  App nits: say how many games were left out when only some are being deleted; a
  second result for the same game updates its notification silently; after the
  last retry without a server the sheet can show the old size.
- **APP-DELETE-STALE-1 (app, S, v0.2.0, with DELETE-BG-1b):** a delete plan that
  arrives after the dialog was closed opens it again, or replaces the dialog of
  another game. Shown and deleted game always match, so nothing wrong is
  deleted. Drop late answers with a generation check.

### v0.3.0: privacy

- **Goal:** one privacy mode instead of many switches.
- **Scope:** D22 with three levels; LIBRARY-META-1d as own store requests at
  night, only in Full details (Q30-3). 14 packages.
- **Decided:** a new install sends nothing optional before a level is chosen
  (Q30-1); webhooks keep running and are shown (Q30-4).
- **Exit:** release gate.

### v0.4.0: devices

- **Goal:** each PC and phone has its own key and can be removed alone; the
  agent installs like normal software and updates itself.
- **Scope:** D5, D29, D28 (name by the agent's own id, not the MAC address,
  Q40-7), the installer part of D6, Weg B for agents, AGENT-PLATFORMS-1 for
  Windows, Linux desktop and Steam Deck (Q40-5), signed self-update (AU-1 to
  AU-3, Q40-4). 21 packages.
- **Decided:** runs for the logged-on user (Q40-2); not signed for Windows yet
  (Q40-3); phones of others keep full rights (Q40-6).
- **Open:** Q40-9, see "Open decisions".
- **Exit:** release gate, install and pairing on a real Windows PC with a
  standard user and on a Steam Deck.

### v0.5.0: storage

- **Goal:** a size limit and suggestions what can go; nothing is deleted
  without a click.
- **Scope:** the two items below and DEV-HISTORY-1, a setting for the history
  per device (default for ever, Q30-2). 9 packages.
- **CLEANUP-SUGGEST-1 (user wish 2026-10-18; v0.5.0):** a
  cached game that a client reported as installed and that no client
  reports any more (uninstalled everywhere, for longer than a grace period,
  e.g. 30 days, and only counting agents that are still reporting) is
  offered for release: Library filter / Downloads hint "No longer installed
  on any PC: 43 GB, frees 31 GB" (the ADR-0003 shared-depot figure from
  the Phase 4h decision support), one-click delete behind the usual
  confirm. Suggestion only, never automatic. Needs the install history per
  client (agent reports keep snapshots; check retention
  `VAULT_AGENT_REPORT_KEEP`) and must not count a client that simply went
  offline.
- **CACHE-MAX-1 (user decision 2026-10-18, Weg B; v0.5.0 with
  CLEANUP-SUGGEST-1):** optional maximum cache size (blank = no limit).
  vault-core uses `proxy_store` (ADR-0001): nothing is evicted on its own
  and there is no nginx `max_size`, so the limit is ours. At or above the
  limit:
  - **Updates keep running** (user: one of the main features): the update
    sweep, update runs and client-driven updates of games already in the
    cache still store their new chunks; GC (execute) reclaims the
    superseded ones afterwards.
  - Paused: prefills of games not yet cached (manual start asks for an
    explicit override), the miss trigger for uncached games.
  - vault-core stores no new MISS for depots that are not in the cache
    yet; it only passes them through (clients still download, just
    uncached). Misses for depots already cached are stored (updates).
    **Changed 2026-12-27 (Q40-8, Weg A):** while SteamHangar itself runs a
    download, vault-core stores everything, so another new game that a PC
    loads in that time is stored too. This replaces the strict rule above
    for that time; an update is then always complete.
  - UI: warning with the current size vs the limit and the
    CLEANUP-SUGGEST-1 candidates with the space each frees.
  - Never deletes on its own. Settled in the plan (flag file
    with expiry, off below 98 %): how vault-core learns
    "over limit" and "known depot" cheaply (flag file written by
    vault-api, map of cached depot ids), and a hysteresis so it does not
    flap at the edge.

### v0.6.0: Steam login by QR code

- **Goal:** Steam login without a password and, over HTTPS, without a terminal.
- **Scope:** D2 with an own login program (Q50-0). 12 packages.
- **Decided:** no QR code at all without HTTPS; the server believes HTTPS only
  from a proxy the operator named (QL-5c).
- **Exit:** release gate, a real login and a real download.

### v0.7.0: several Steam accounts

- **Goal:** everybody's games are prefilled with their own account.
- **Scope:** D3. 10 packages.
- **Decided:** other people's accounts only if they agree themselves after a
  notice (Q50-2); names on the opened card and as a filter (Q50-3).
- **Exit:** release gate, a second real account.

### v0.8.0: schedules, failure test, then the public announcement

- **Goal:** real schedules; a stack that was put through its failures; then the
  product goes public.
- **Scope:** D8; FAULT-SIM-1 before the announcement (Q60-4); the announcement
  papers; private details replaced and the work notes moved to a private
  repository (Q60-6). 30 packages.
- **Decided:** a window is full or limited speed with one limit (Q60-1);
  waiting automatic downloads wait for the next window (Q60-2); no quiet hours
  (Q60-3); two sentences on Valve's rules (Q50-4).
- **Exit:** release gate; then the operator announces (WP 5.6).

### v0.9.0 and v1.0.0

- **v0.9.0:** written contract and upgrade tests (MIG-2, CON-1 to CON-4), fixes
  besides. 5 packages.
- **v1.0.0:** after four weeks of 0.9.0 in production; removes the retired names
  (CON-5). Criteria: ADR-0029 point 6.

### Before 1.0.0: fault simulation (user wish 2026-10-18)

- **FAULT-SIM-1:** before `1.0.0`, simulate the failures the stack must
  survive and check that each one is caught, reported honestly and
  recovered from: Steam login missing or expired, Steam/CDN unreachable or
  slow, upstream 503/timeouts, slow or blocked heartbeat ("Unable to
  detect Lancache server!"), disk full / cache_root unwritable,
  manifest archive unreadable, DB locked / corrupt WAL, vault-core or
  vault-api restart mid-job, runner crash, agent offline / clock skew,
  DNS bypass, wrong-size chunks. Output: a fault matrix (fault, how
  simulated, expected behaviour, observed, fix ID), the fixes as packages,
  and tests or verify steps that keep them simulated. Slot: v0.8.0, before
  the announcement (Q60-4, 2026-12-27; `docs/planning/v0.8.0-v1.0.0.md`, 3.6).

### After 1.0.0: beyond Steam and integrations (order not set)

- **Goal:** more launchers and outside integrations, each when wanted.
- **Items:** D17 multi-launcher (needs D18 and LAUNCHER-PREP-1;
  planned as a 1.x minor after `1.0.0`, ADR-0029); D4 IPv6 and DUAL-STACK-1
  follow-ups; D25 TSNET-1; D26 NOTIFY-CURSOR-1; D27 DEPOT-GRACE-1; Phase 6
  external integrations; iOS app.
- **Entry / exit:** set when a version is planned.

### Operator items (independent of versions)

- DUAL-STACK-1 after the line change (AAAA check, then stepwise cap raise
  with measurement).
- Sunday cold-game test per ADR-0027 (feeds rc20.x / rc21); plan and
  decisions in `docs/handover/cold-game-test-plan.md`.

## Nits for 0.1.x from the FINAL-DOCS-1 review (2026-12-28)

- **REUSE-REHEARSAL-1 (ci):** a publish dispatch from a branch exits 1 in
  "Reuse the recorded image" ("no version tag to put on") when the server is
  unchanged; ADR-0031 says it prints "rehearsal: would run ...".
- **DELETE-REASK-1 (web, S, from the DELETE-DIALOG-1 review; superseded in 0.2.0
  by DELETE-BG-1a, so only for a 0.1.x if one is made):** a delete answered with
  409 after its dialog was closed can still open its re-ask over or behind the
  dialog of another game when Library and detail sheet are mixed; behind it,
  keyboard focus is in the hidden dialog. The labels are right and the wrong
  game is never deleted. Fix: re-ask only while the dialog that sent the delete
  is open. Same review: a pick made after Escape is cleared when the earlier
  delete ends; the toast of a late 409 shows the raw text without the game; late
  group success, late group error and the Library's late 409 have no test.
- **AGENT-README-TAG-1 (docs):** `agent/README.md` (around lines 200 and 234)
  still says no tag has been pushed.

## Open decisions (waiting for the user)


Kept current per the roadmap rule in `CLAUDE.md`: every Weg A / Weg B
question that is not answered in its session is listed here and removed
once decided (the decision then lives in the item it belongs to).


- **RETRY-REANNOUNCE-1** (NITS-API-1, 2026-11-01; RUNNER-RETRY-1 nit):
  should the runner re-announce before a retry when the first announce
  found no cache? Weg A: re-announce (hits the 300 s negative cache, so
  only after it expires); Weg B (recommended): keep as is, a sent mark
  covers retries for its 7-day period.
  **Decided 2026-11-01: Weg B (keep as is).**
- **NOT-OWNED-UPDATE-1** (NITS-API-1, 2026-11-01; TOOL-NAMES-1 nit): hide
  `update_available` for cached, not-owned apps? Weg A: hide it (nothing
  the operator can update); Weg B: keep it with a "not owned" hint.
  No recommendation yet.
  **Decided 2026-11-01: Weg A (hide `update_available` for cached, not-owned apps), rc22 package NITS-API-2.**
  (fixed in NITS-API-2: `routers/games.py` `_update_fields` gates on the
  row's `not_owned`; web and Android follow the API value)
- **LOADING-COUNT-1** (NITS-API-1, 2026-11-01; NOW-LOADING-1 nit): the
  device count counts addresses while the rows group by agent. Weg A
  (recommended): count agents like the rows; Weg B: keep addresses.
  **Decided 2026-11-01: Weg A (count agents), rc22 package NITS-API-2.**
  (fixed in NITS-API-2: `now.active_clients` and the live `active_clients`
  count the `loading_sources` client rows, `routers/traffic.py`
  `_loading_device_count`)
- **LIVE-DIVISOR-1** (NITS-API-1, 2026-11-01; RUNNER-SPLIT-1 nit): the
  live endpoint divides by the full bucket even for a partly covered
  bucket. Weg A (recommended): divide by the covered seconds; Weg B: keep.
  **Decided 2026-11-01: Weg A (divide by the covered seconds), rc22 package NITS-API-2.**
  (fixed in NITS-API-2: `live_tier.covered_seconds` from the tailer's start
  `LiveTier.data_from`, used by the live points and the series' ring
  buckets; the running-bucket part was already fixed in NOW-LOADING-1)
- **SAMPLE-IP-1** (found 2026-10-31, rc22 NITS-AUDIT-1 candidate): about 45
  files in app/, web/tests, agent/, api/tests, dns/ and docs/design use
  `192.168.1.x` as a generic home-LAN example. It is the most common router
  default, but it is also the operator's management/BMC subnet. Weg A
  (recommended): sweep them to `10.0.0.x` (still RFC1918) in one test-only
  package; Weg B: keep them as generic examples and only keep the
  operator's server VLAN out.
  **Decided 2026-11-01: Weg A**, rc22 package SAMPLE-IP-1.
- **ANDROID-ADD-DEVICE-1** (found 2026-10-31 in ANDROID-REDESIGN-1a; rc21
  ships without it): the Android app has no "Add a device" flow to
  restyle (no pairing link, QR, install command, /v1/dist client or secret
  reveal gate). Weg A: build it as its own packages (twins of
  pair-link.js, qr-encode.js, agent-install.js; reveal gate with
  FLAG_SECURE, sensitive clipboard) because it hands out the API key from
  the phone; Weg B (coder's and orchestrator's recommendation): drop it
  from Android parity, device setup stays on the web.
  **Decided 2026-11-01: Weg B.** Operator's reason: the Android screen is
  only reachable once the app is already set up, so a pairing flow there
  adds nothing; device setup stays on the web.
- **ABOUT-VERSION-1** (RELEASE-SPLIT-1b, 2026-11-01; for 1c): which
  version `GET /v1/about` (and the About pages) show as THE version when
  the run's product version (`VAULT_VERSION`, baked into vault-api, which
  is rebuilt in every release because it bakes the client files) differs
  from the server component's recorded version (server unchanged since an
  older release, ADR-0031). Weg A (recommended): the product version
  stays the main version ("SteamHangar 0.1.0-rc23"), plus a component list
  "server 0.1.0-rc22 (unchanged since), agent 0.1.0-rc17, app 0.1.0-rc23";
  it answers "which release am I running" and matches the tag, the
  compose `VAULT_IMAGE_TAG` and the release page. Weg B: the server
  component version is the main version and the product version a
  secondary "release" line; closer to "what changed when", but the shown
  number then differs from the image tag the operator pulled.
  **Decided 2026-11-01: Weg A** (product version as the main line,
  component list with "unchanged since" below), implemented in
  RELEASE-SPLIT-1c.
- **Q40-9, signature of agent updates** (new 2026-12-27; blocks AU-3 and
  `v0.4.0-rc1`, nothing before): the agent updates itself (Q40-4 B) and the
  run sets rc tags itself (Q-R1 A), so who may cause a signature?
  - Weg A: the private key is a secret in the protected
    `release` environment on GitHub, as the Android key is today. Every `v*`
    tag that builds a new agent signs it, also an rc tag the run set. No work
    per release. Whoever can push a `v*` tag, the run included, can also change
    the workflow in the tagged commit, read the key itself and sign outside
    GitHub for good. That nobody does so is a rule, not a barrier.
  - Weg B (recommended): an own GitHub environment with the operator's
    approval. The key is out of reach until then, also for a changed workflow;
    look at workflow changes before approving. Only the operator may approve,
    not the account the run uses. The click is needed only when
    the agent changed; such a tag stays unfinished until then. Reason for the
    recommendation: a stolen update key means foreign programs on every PC.
  Default if open: stop before AU-3, build the rest, no rc1. Design:
  `docs/planning/v0.4.0-v0.5.0.md`, 3.8.
- **PIN-GUARD-1, upgrade without the project pin** (found 2026-12-28 in
  RN2-9 by reading the code, not measured; does not block RN2-9): a server
  upgraded to `v0.2.0` without `COMPOSE_PROJECT_NAME=steamhangar` in `.env`
  starts with an empty database next to the existing cache. That start deletes
  nothing. After a new Steam sign-in there, the automatic cleanup after a
  prefill runs with default settings and knows only the newest builds, so older
  builds the real server would have kept can be deleted.
  - Weg A: text only. The guide makes the project name check a mandatory step
    and says not to sign in on an empty server (done in RN2-9).
  - Weg B (recommended): in addition no automatic cleanup while the database is
    new and the cache folder already holds games, until the operator confirms
    it. Own api package, not designed yet; before `v0.2.0` final.
  Default if open: Weg A.
- **FINAL-CLOCK-1, the three days before `v0.1.0`** (2026-12-28): the fix
  DELETE-DIALOG-1 (web only) goes out as rc25.1. Does the count of three days
  without a new fault start again with its rollout?
  - Weg A (recommended): no. It keeps running from the rc25 rollout and ends
    2026-12-31 evening, if rc25.1 is in production by 2026-12-30 and nothing
    new shows up. The change is a few lines in the web interface.
  - Weg B: yes, three days from the rc25.1 rollout.
  **Decided 2026-12-28: Weg A.** If rc25.1 is not in production by 2026-12-30
  or a new fault shows up, ask again.
- **APP-BODY-READ-1, the app can crash on a large or late server answer** (found
  2026-12-28 in the DELETE-BG-1b review by reading the code, not reproduced; in
  every app since rc1): `VaultApiClient.execute` waits for the headers on an IO
  thread but reads the body on the caller's thread, for screens the main
  thread. If the body is not there yet, Android throws
  `NetworkOnMainThreadException`, which no caller catches. Over plain
  `http://` any answer above about 8 KiB hits it and smaller ones can too, so
  with a real library it is close to certain there; over HTTPS with HTTP/2 the
  screen can stall, and a connection lost in the middle of an answer crashes
  the app. Left for 0.2.0 (nit): large lists are still decoded on the main
  thread. Fixed on `wp/delete-bg-1b` for 0.2.0. For 0.1.0:
  - Weg A (recommended): take the small fix (two files) into rc25.1. The app is
    rebuilt, server and app then both carry rc25.1.
  - Weg B: 0.1.1 after the final.
  **Decided 2026-12-28: Weg A**, and the three days keep running from the rc25
  rollout (FINAL-CLOCK-1), because the fault is old and not in the server.
- **D17 cache path** (after 1.0.0): Weg A extend vault-core, Weg B a lancache
  sidecar behind vault-core, or a mix; the 2026-10-15 assessment favours
  Weg B or the mix. See D17.
- **AIO-DEFAULT-1** (decided 2026-10-18 by the operator: **Weg B** — production `.env` now via Antrag A-20261018-02, the code default with rc21 and then the `.env` line goes; rc20.3 not needed) (measured 2026-10-18): how
  `VAULT_NGINX_AIO=threads` goes live. The cold-game test passed it on
  every criterion: 2 min 23 s / 2 min 25 s cold against 11 min 23 s to
  16 min 09 s baseline, link-limited at about 940 Mbit/s p95, heartbeat
  max 41-295 ms against 3-7.6 s. Options:
  - Weg A: a code default in rc20.3 with a new ADR (render default
    `threads`, `off` opts out, tests, README, and the flag-off
    byte-identity check in verify reworked).
  - Weg B: only the production `.env` via Antrag now, and the code
    default with rc21.
  - Weg C: both, B now and A in rc20.3; the `.env` line goes after the
    rc20.3 rollout.
  - Weg D: measure more first (another game, a second client, CPU of the
    nginx process alone).
  Recommendation was A or C; decided B (see the head of this entry).
  Code default done in rc21 (AIO-DEFAULT-1b, ADR-0030; opt-out
  `VAULT_NGINX_AIO=off`). `VAULT_NGINX_WORKERS=2` gets no default:
  no gain over the faster baseline, heartbeat stays at about 1-3 s.
- **Runner retry** on "Unable to detect Lancache server!" (rc21): only if
  the heartbeat evidence supports it. Evidence of 2026-10-18: without AIO,
  a heartbeat probe from outside took up to 7.6 s during a cold download.
  With AIO it stayed at or below 0.3 s. Once AIO is live, a retry is
  probably not needed; decide after AIO-DEFAULT-1.

Decided 2026-12-27 (removed from the list above; all 33 answers in
`docs/handover/qa-session-2026-12-26.md`): the D18 GitHub organisation (Q20-3);
the D2/D3 questions (settled in `docs/planning/v0.6.0-v0.7.0.md` with Q50-0 to
Q50-3; the ADR drafts 0018 and 0019 are rewritten there, not merged); the D6
questions (Q40-2: for the logged-on user, no service, no tray; Q40-3: not signed
for Windows yet).

Decided 2026-11-21 (removed from the list above): the thirteen audit
decisions of 2026-11-20; the answers live in "Audit 2026-11-20: findings",
"Wave 3 (decided 2026-11-21)".

Decided 2026-10-16 (removed from the list above): VERIFY-SPEED-TEXT-1 reads
"Verifying files, no download speed" (DOWNLOADS-1); LIVE-DELAY-1 Weg A
(default range live, `active_clients` in `/v1/throughput/live`); the
"Client downloading" row is in rc21 (CLIENT-ROW-1, after DOWNLOADS-1).

Decided 2026-10-31: the Downloads page names what is loading now
(NOW-LOADING-1, rc21, after GRAPH-RECENT-1 and RUNNER-SPLIT-1): one row
per source, runner job with game and phase, each client with name, games
and speed, unexplained traffic as "Unattributed traffic". Includes the
check whether a cancelled job's runner keeps loading (operator screenshot:
pill "Downloading", ACTIVE empty, right after cancelling job #200).

Decided 2026-10-17: Verify, Verifying with animated circular arrows
(VERIFY-LABEL-1, rc21).

## Context: what the rollout taught us (2026-10-01/02)

- **Network.** The operator's internet line is DS-Lite: IPv4 runs through
  the provider's CGNAT (AFTR 192.0.0.1). When the per-subscriber port
  quota runs out, the CGN answers with ICMP host-unreachable (RFC 6888
  REQ-11). In nginx that shows up as `connect() failed (113: Host is
  unreachable)`. A prefill sent about 62k chunk requests in about 2
  minutes, and 94% failed. Single requests always work. From a container
  on the same host, 50 parallel new connections work, while 200 fail
  about half the time. Many residential lines in Germany are DS-Lite, so
  treat this as the normal case, not an edge case.
- **vault-core opens one upstream TCP connection per chunk.** The cause is
  `proxy_pass http://$vault_upstream_host$request_uri` with a resolver:
  an implicit upstream has no keepalive, even on nginx 1.29.7+ where
  explicit upstreams default to `keepalive 32 local`. lancache does the
  same (two nginx tiers, variable `proxy_pass`, no pool).
- **SteamPrefill 3.7.1** runs 30 concurrent requests by default
  (`Models/DownloadArguments.cs`). On failure it retries up to 2 more
  rounds right away, with `?nocache=1`. The hidden flag `--max-threads N`
  (`Program.cs`, since v2.8.1) caps the concurrency. WP CORE-FIX-2 uses
  it before `v0.1.0`; this is stage 1 of the fix, and D1 is stage 2.
- **SteamPrefill has no QR login.** This is verified in the v3.7.1 and
  v3.7.2 source. Login uses `BeginAuthSessionViaCredentialsAsync` (account
  name plus password typed on the console), followed by Steam Guard
  approval in the app or by code. The session lives in
  `Config/account.config` next to the binary: protobuf-net
  `UserAccountStore`, field 3 `CurrentUsername`, field 4 `SessionId`,
  field 5 `AccessToken`, which actually holds the refresh token. It is
  valid for about 200 days. ADR-0004 claimed otherwise; DOCS-FIX-3 (item
  13 B, 2026-10-03) corrected it in ADR-0004 addendum 4.
- **Steam's anti-phishing location check** blocked an app approval when
  the approving phone was in another country than the server ("Steam has blocked
  this sign in"). Entering the 5-character Steam Guard code is reported
  to bypass the check (community threads, no Valve documentation).
  Approving after routing the phone through a VPN exit at home
  worked. Any QR flow inherits this limit.
- **The cache does not depend on the account.** Chunks are stored and
  served by depot path (`cache/depot/<id>/chunk/<hash>`, `try_files
  $uri`). Ownership is checked earlier, when Steam hands out manifest
  request codes. Once a chunk is cached, every client in the house gets a
  HIT.

Sources and full research notes are in the session's research reports,
summarised above: the SteamPrefill source at tags v3.7.1/v3.7.2,
SteamKit2 3.4.0 `Authentication/*` and sample 001, lancachenet/monolithic
HEAD b9213a9, the nginx 1.29.8 source (`ngx_http_upstream.c` ~738-749,
the keepalive module) and RFC 6333/6888/5382. Re-verify anything you
build on; the pins may have moved.

## D1: CORE-FEAT-1, upstream keepalive to the Steam CDN

**Goal.** Reuse upstream connections, so that a prefill or a client
download opens about as many TCP connections as there are workers,
instead of one per chunk. This removes the CGNAT ceiling for good. It
also helps Steam clients, whose concurrency we do not control.

**Mechanism (verified in the nginx source).** With a variable
`proxy_pass`, nginx first looks the evaluated host name up among the
defined `upstream` groups (host and port match; no port in the URL means
port 0). It falls back to the resolver only if no group matches. Since
1.27.3, OSS nginx supports `server <name> resolve;` inside an `upstream`
that has a `zone`. Together with `keepalive`, this gives a pooled,
re-resolving group per edge host:

```nginx
upstream cache9-ams1.steamcontent.com {
    zone steam_edges 256k;
    server cache9-ams1.steamcontent.com resolve;
    keepalive 16;
}
```

The existing `proxy_pass` line, the Host header, the path-faithful store
path and the 508 loop guard stay unchanged. Unknown hosts take today's
resolver path, so a missing entry costs performance but never breaks
anything. Keepalive also needs `proxy_http_version 1.1` (already set) and
an empty `Connection` header toward the upstream; check that the loop-guard
hop header still goes out.

**Open design questions, for the ADR and the user:**
1. **Where the edge list comes from.**
   - Static seed list rendered by the entrypoint (env or file).
   - Learned from the access log's `$host` histogram, plus a reload.
   - A union of both.

   Steam's CDN host set varies by region and over time (`cacheN-<pop>`,
   plus ISP-hosted "CDN" servers that may return 403 for some depots).
2. **Keepalive size and timeouts per edge.** Mind the CGNAT quota: total
   pooled connections must stay well below it.
3. **Reload strategy** when the list changes (`nginx -s reload` from
   inside the container, or restart).
4. **Interaction with `VAULT_UPSTREAM_RATE`** (ADR-0015): `limit_rate`
   per connection versus pooled connections.

**Prove before building.** On production, with a handful of sequential
requests and no burst, check whether Valve edges keep a connection alive
across requests (count the TCP handshakes, or check
`$upstream_connect_time` going to 0 on reused connections). The project's
test instance has no internet access by design.

**Tests.** `nginx -t` on the rendered config; verify-stack: a fake edge
upstream that counts accepted connections, N chunk requests must cost
fewer than N connections; the unknown-host fallback still works; the loop
guard still fires.

## D2: AUTH-FEAT-1, Steam login by QR code from the web UI

**Goal.** No terminal, no password: the web UI shows a QR code, the user
approves it in the Steam app, and the session lands where SteamPrefill
reads it.

**Design sketch (inference, to be confirmed in the ADR):**
1. **Helper.** A small helper (C#, about 100 lines, SteamKit2 pinned to the
   version SteamPrefill uses) runs in the container that holds
   SteamPrefill's `Config/` (vault-runner in queue mode). It calls
   `BeginAuthSessionViaQRAsync(new AuthSessionDetails { IsPersistentSession
   = true, DeviceFriendlyName = ... })`. On stdout it prints JSON lines with
   the rotating `ChallengeURL` (via `ChallengeURLChanged`) and a status,
   and it polls `PollingWaitForResultAsync()`.
2. **Session file.** On success the helper writes `Config/account.config`
   in SteamPrefill's protobuf format itself: account name, a random
   session id, and the refresh token in field 5. It prints only "ok" (and
   maybe the account name), never the token.
3. **vault-api.** Two endpoints behind the API key: start (returns a
   short-lived login id) and status/URL (polled by the web UI, which
   renders the QR client-side). Add a rate limit, a timeout, cancellation,
   and allow only one login at a time.
4. **Fallback.** The terminal login with a Steam Guard code stays
   documented. It is the escape hatch for the location check.
5. **Session status in Settings.** Show "present / missing / expired"
   (the JWT `exp` of the stored token, read by the runner and never
   returned), plus the copyable terminal command.

**Security notes for the ADR (amends ADR-0004):**
- No code path accepts, forwards or stores a Steam password.
- The refresh token never crosses vault-api's HTTP layer, logs or DB.
- It does still sit on a filesystem the vault-api uid can read. That is
  true today as well; real isolation would need a separate uid or
  container.
- A challenge URL is not a credential, but it does carry authority:
  whoever approves it logs their account into the server. That is why it
  must sit behind the API key and be short-lived.
- The token has full Steam-client scope for about 200 days. This is the
  same exposure as today; say so in the threat model.

**Risks.** We depend on a private serialization format and on a SteamKit2
version. Pin both, and add a CI test that a SteamPrefill binary accepts a
helper-written file (offline parse, or a dry run against a mock if
possible). Upstream is unlikely to take a QR patch: the maintainer
declined multi-account (#113), credential storage (#303) and
non-interactive select-apps (#427).

**State (audit 2026-10-16), applies to D2 and D3.** The ADR drafts 0018
(D2) and 0019 (D3) and a package cut exist only on the unmerged branches
`origin/wp/docs-adr-post-0.1.0-d1-d3` and
`origin/wp/docs-roadmap-d2-d3-packages`; do not merge them as they are. 11
user questions are still open there (D2 1-5, D3 1-6), and the cut assumes
schema v18/v19 while `main` is far beyond that. A D2/D3 session must redo
the cut against the current schema and settle the questions first.

## D3: MULTI-1, several Steam accounts per household

**Goal.** Each household member's games can be prefilled with their own
session, and the library shows everyone's games.

**Also (user, 2026-10-13):** in multi-client and multi-account setups every
game needs a visible note on which device or account it belongs to.

**Facts.**
- SteamPrefill supports exactly one session per install: `Config/` is
  hard-wired to `AppContext.BaseDirectory/Config`, and there is no
  `--user` or config-path flag. The FAQ and maintainer say to run one
  install per account.
- A symlinked binary probably resolves to the real BaseDirectory; test
  this.
- The library setting is one SteamID today (`steam_library_steamid`,
  API-FEAT-1).

**Design sketch.**
- One directory per account (a copy of the binary dir, or a per-account
  bind mount over `Config/`).
- A job carries the account; the runner picks the session that owns the
  app (from each account's owned-games list via the relay).
- The library setting becomes a list of SteamIDs. The web/Android library
  shows the union, with an owner hint per game.
- QR login (D2) per account.
- The privacy stance (PROJECT_PLAN §7 Phase 4h: no judgemental per-person
  numbers in a shared living room) applies to owner hints.
- Steam Families sharing is deliberately not pursued (user decision
  2026-10-02).

**Depends on D2** for a usable login per account. ADR draft and package
cut: see the state note at the end of D2 (redo needed).

## D4: IPv6 egress (operator network, optional)

Steam CDN hosts publish AAAA records, and IPv6 bypasses the CGNAT
entirely. The operator's host runs without global IPv6 on purpose, so
this is a network decision for the operator's documentation and process,
not a code change. If it ever happens, vault-core would need
`resolver ... ipv6=on` and IPv6-capable Docker networks; check the
egress-lock networks, which set `enable_ipv6: false` on purpose.

**Operator follow-up DUAL-STACK-1 (audit 2026-10-16, no decision yet).**
The operator's line is expected to change from DS-Lite to dual stack.
After the switch: (1) verify that AAAA suppression for the Steam CDN names
still holds (clients must keep resolving to the cache); (2) then raise
prefill threads and the upstream caps (D7) step by step, with a
measurement before and after each step. The current caps were justified
by the CGNAT port quota, which a native IPv4 path no longer has.

## D5: named, scoped API keys and per-target payload scoping

Already specified in PROJECT_PLAN §7 Phase 6. No new findings.

## D6: CLIENT-1, a proper desktop client

**Goal (user, 2026-10-03).** A client that installs like normal software
and runs without hand-made scheduled tasks or timers.

**Today.** The Go agent is a one-shot CLI. On Windows a PowerShell
installer registers a Scheduled Task (Interactive logon type, repetition
plus a logon trigger since AGENT-FEAT-1). On Linux it is a systemd user
timer. Configuration lives in environment variables and flags, and the
API key is typed in by hand.

**Sketch:**
- **Installer.** An MSI (WiX) or Inno Setup package with an Apps & Features
  entry and a clean uninstall; later a winget manifest.
- **Background service.** It watches each Steam library's `steamapps/`
  for appmanifest changes (ReadDirectoryChangesW on Windows, inotify on
  Linux) and reports on change, debounced. A small heartbeat carries
  presence, so presence no longer depends on the full report interval.
- **Tray app (optional).** Shows the connection status, the last report
  and the version, with "Open Hangar", settings and a connection test.
- **Pairing.** The web UI's "PCs" list offers "Add PC" with a short code
  or QR. The client exchanges it for its own revocable key (D5), so no
  shared API key gets copied around.
- **Updates.** The client compares its version with `GET /v1/about` and
  offers the matching release.
- **Code signing.** Without a certificate, SmartScreen warns. Options are
  a paid OV/EV certificate, signing via the Microsoft Store or winget, or
  accepting the warning. This is a cost decision for the user.
- **Linux/SteamOS.** Flatpak, .deb or AUR, with a systemd user service
  instead of a timer.
- **AGENT-PLATFORMS-1 (user wish 2026-10-18):** installer and background
  agent per platform, not Windows only. Today the release ships plain
  agent binaries for Windows and Linux amd64/arm64 plus the task scripts.
  - Windows: MSI/Inno + winget (as above).
  - Linux desktop: .deb, Flatpak or AUR; systemd user service; Steam paths
    `~/.steam/steam` and the Flatpak Steam
    (`~/.var/app/com.valvesoftware.Steam`).
  - macOS: new `darwin/arm64` + `darwin/amd64` builds; .pkg or Homebrew
    cask with a launchd user agent; Steam path
    `~/Library/Application Support/Steam`; notarization needs an Apple
    developer account (cost decision, like Windows code signing).
  - SteamOS on Steam Deck: read-only root and OS updates that reset system
    changes, so install per user under the home directory (no package
    manager), systemd user service, Desktop Mode installer or a one-line
    script; libraries on the SD card included; check that the service
    survives SteamOS updates and Game Mode.
  - SteamOS on Steam Frame (Valve's ARM headset): `linux/arm64`; check
    whether it allows user services and Desktop Mode like the Deck before
    promising it. Same check for other SteamOS devices.
  - The agent reports OS and device type (part of "Weg B for agents") so
    the Clients page and the Add a device tabs show the right install
    path; the Linux / SteamOS tab exists already.
  - Signing costs (rough figures from 2026-10-18, verify at the cut):
    Windows unsigned is free but SmartScreen warns; Azure Trusted Signing
    about USD 10/month if the publisher qualifies (eligibility for
    individuals is limited by country); OV certificate about USD 200-400
    per year plus a hardware token or cloud HSM; EV more and no longer
    buys instant SmartScreen reputation; winget and the Microsoft Store
    listing are free. macOS: Apple Developer Program USD/EUR 99 per year
    for a Developer ID and notarization; without it Gatekeeper blocks a
    downloaded .pkg; a Homebrew tap formula that builds the Go agent
    from source with a `brew services` launchd entry needs no notarization
    (free path for a CLI agent; a tray app would need the paid account).
  - Decided 2026-12-27 (Q40-5): Windows, Linux desktop and Steam Deck in
    0.4.0; Steam Frame gets the same file marked untested, macOS is not
    included. Exit adds a real install per shipped platform.

**Decided 2026-12-27 (Q40-2):** per logged-on user, no service, no tray, no
administrator. The options were service plus tray, or tray-only:
- A service runs without a logged-on user, can read every user's Steam
  libraries, and needs admin to install.
- A tray-only client runs per user and needs no admin, but reports only
  while someone is logged on.

**Depends on.** D5 (per-PC keys) for pairing. The presence fields from
AGENT-FEAT-1 (`agent_version`, `report_interval_seconds`) stay the wire
contract.

## D7: CORE-FIX-4, cap concurrent upstream connections

**Why (measured 2026-10-04, first Steam-client test on rc9).** Steam on a
gaming PC updated two apps that had never been prefilled. In about 16
seconds vault-core logged 1838 `connect() failed (113: Host is
unreachable)` across 14 edge hosts; 898 of them went to
`cache9-ams1`, which IS in the keepalive pool. The pool caps idle
connections (8 per group, 4 groups), not in-flight ones, and the Steam
client's concurrency is not ours to cap, so every request above the idle
count opens and closes a fresh connection and a CGNAT port mapping. Steam
retried and finished, but the whole household briefly loses new IPv4
connections. Prefill is unaffected (`--max-threads 8`).

**Decision (user, 2026-10-04, Weg A, superseded the same day).** First
decided: ship `v0.1.0` with this as a known limitation and fix it after
the tag. **Superseding decision (user, 2026-10-04): fix it BEFORE
`v0.1.0`**, as ADR-0021 (one pooled upstream plus a global connection cap),
in the work packages CORE-FIX-4a..4d. The scheduler mitigation (installed
apps prefilled, window covering the day) stays in the release notes until
the fix is in a tagged build.

**Open.** What nginx OSS can do without the Plus-only `queue`
(`max_conns` alone should fail fast with 502 per the nginx docs, to verify; client-side `limit_conn`; a
separate pooled forward proxy); whether a per-edge-name pool is the right
model when a client spreads over 14 edges; how to measure safely on the
production line.

**Measured 2026-10-10 (operator line, client on `:80`):** 0x `113`
errors, upstream connect time ~0 (reused connections), 16-23 upstream
sockets, no SYN floods at the gateway. Still open: a measurement on
`:443` (the passthrough caps) and the default of
`VAULT_TLS_CLIENT_MAX_CONNS`. After a line change see DUAL-STACK-1
under D4; a related open measurement is CAP-503-LOOP-1 (audit list at the
end of this file).

## D8: SCHED-FEAT-1, weekday schedules and several windows per day

User request 2026-10-04: a nightly-only check misses updates published
during the day. `schedule_window` is a single `HH:MM-HH:MM` range today;
allow a list. Workaround: one wide window such as `06:00-24:00` with a
60-minute interval.

**Decided 2026-12-27:** `docs/planning/v0.8.0-v1.0.0.md` (3.1 to 3.5) replaces the
design points below; a window is full or limited speed with one limit (Q60-1).

**Scope extended (user, 2026-10-04).** Weekdays and several different
windows per day, e.g. Mon-Fri 12:00-16:00 plus 22:00-06:00 and the weekend
all day. Open design points: the storage format of the schedule (a list
of `{days, from, to}` entries, validated like today's window), how the
Settings UI edits it on web and Android, and keeping vault-core's
download-rate cap window (`VAULT_UPSTREAM_RATE_WINDOW`, env-only today) in
step with it.

**Rate per window (user 2026-10-14 "nachts ungedrosselt tagsüber
gedrosselt", 2026-10-15 "off testen für das nachtfenster"; folded into D8
by the audit 2026-10-16).** D8 also owns the rate question: several
windows per day, each with its own "throttle" checkbox, and a window can
be unthrottled even when the scheduler is off (no automatic downloads;
the window then only lifts the rate cap for manual and client downloads).
Since rc18 there is ONE download window (D16a-1); the deprecated
`VAULT_UPSTREAM_RATE_WINDOW` stays an env pin until D8 replaces it.
vault-core's boot behaviour around the window is D24.

## D9: TOOL-APPS-2, bare "APP 25062xx" cards and dynamic tool-package grading

Observed on the rc14 production library: many bare "APP 25062xx" cards,
mostly Helldivers 2 DLC/content packages. Proposed, not yet reviewed and
not decided: a filter for them, grouping them under the parent game, and
classifying tool packages dynamically instead of the fixed list in
`tool_apps.py`. Needs an ADR and the user's go before any code. Decision 2026-10-13:
group under the parent game (not just filter). Draft: ADR-0022 on
`wp/d9-adr-tool-apps`. User decisions 2026-10-13: parent source = Steam
store lookup first, oracle only for gaps while it is on (Q1 A); display =
"+N content packages" on the card, list in the detail sheet (Q4 A);
delete of a grouped game also deletes its packages' own depots when they
would be orphaned, shared depots still kept (Q6, user variant); prefill
unchanged until measured on prod (Q5 A). Flat list with `parent_appid`
from the server, UIs group (Q2 A, orchestrator). Open: Q3 failed package
on the card — decided 2026-10-13 (user, Q3 B variant): a failed package
shows a small warning on the group card, the "Failed" chip counts such
groups, and the detail sheet offers a retry per package. Prod library
screenshot (user, 2026-10-13, rc14): packages 2506210..2506280 and
4199890 show as cached (0.3 GB each, CURRENT, not failed), so they do
have depots mapped to their own appid — a grouped delete really frees
them. APP 1716750 (0.2 GB) is not an HD2 package. P1 step 3 measured
2026-10-13 (diag): the store GetItems answers 553850 but not the
packages (success 15) nor 228980; the oracle names them (2506210 /
2514120: type DLC, parent 553850, no own depots; 228980: type Tool), and
HD2's own PICS lists all 15 packages (`extended.listofdlc`, depot
`dlcappid`). User decisions 2026-10-13: Q8 B (no extra oracle requests,
packages come from the cached parent's answer); Q7 A (dynamic tool
classification for display only, the fixed list keeps stopping
prefills).

Decided 2026-10-17: Weg A for APP-NAMES-1 (rc21): unnamed content packages read "Content package" instead of "Unknown app" (web only; Weg B depot-name harvest stays a later option after a measurement).

## D10: COVER-CACHE-1, slow cover loading

Covers load slowly. Proposed, not decided: vault-api stores the images
and serves them with an ETag and a long `Cache-Control`; the Android app
gets its own Coil disk cache (decision 2026-10-13: both).

Step 1 (2026-10-13): vault-api only resolves `cover_url`; web and app
load the image straight from `shared.akamai.steamstatic.com` /
`cdn.akamai.steamstatic.com`, which the egress lock does not allow for
vault-api. Coil 2.7 already has a default disk cache. User decision
2026-10-13: option A (allow the two steamstatic hosts, vault-api stores
and serves covers), but measure first what is actually slow.
Measured 2026-10-13 (diag, ZEUS host): one cover takes 0.2-0.8 s from
the CDN (50-175 KB), `Cache-Control: max-age` about 10 years plus an
ETag, vault-dns resolves the hosts normally. The CDN is not slow; the
gain is LAN speed on first loads and offline covers. User: build
option A anyway. User decisions 2026-10-13 (after the build): yes to
the egress change (vault-proxy bakes in exactly shared.akamai.steamstatic.com
and cdn.akamai.steamstatic.com); signed cover URLs
`/v1/covers/{appid}/{signature}` are accepted as a documented exception
to plan section 9 (`<img>` cannot send the API key).

Implemented on `wp/cover-cache-1` (WP D10, not reviewed yet): vault-api
stores covers in `<data dir>/covers` (schema v21 `app_cover_file`, 512 MiB
cap, background thread) and serves `GET /v1/covers/{appid}/{signature}`
(HMAC of the API key in the path, since `<img>` cannot send the header;
strong ETag, `304`, `private, max-age=31536000, immutable`);
`cover_cached_url` on `/v1/games`; web and app try it first, then the CDN.
The app's `VaultApplication` is Coil's `ImageLoaderFactory` with a sized
disk cache. D10c: the user set vault-proxy's `BAKED_HOSTS` to include the
two steamstatic hosts; tests, verify-stack check and the ADR-0011 addendum
follow it.

## D11: APP-FIX-LOGIN, Steam login in the app fails with "Invalid return protocol"

Cause: `steamvault://auth/openid-return` is used as the return URL, and
Steam only accepts http(s) (`SteamOpenIdLoginUrl.kt:44-48`). Three
options are open: a detour through vault-api, typing the SteamID64 by
hand, or QR login (D2). Decided: the detour through vault-api (wave plan
item 10, shipped as D11).

## D12: APP-FIX-LAYOUT, Android library layout

`FilterChipsRow` (`LibraryScreen.kt:406`) does not scroll: "Downloading"
wraps into a column of letters and "Failed" falls off. The view toggle
(`LibraryScreen.kt:387`) wraps. The cause of the empty area and the tall
header is unknown and needs investigation first.

## D13: SPEED-1, download speed display

User request 2026-10-13. No package exists today (checked PROJECT_PLAN,
WORKPACKAGES, this roadmap). Proposed, not decided: show the current
throughput of a running job in Downloads (web and Android), derived from
vault-core's event log or the job's byte counter; open point is whether it
is per job or per client, and how it relates to the upstream rate cap.

## D14: UPD-1..4, always-on update check (user decision 2026-10-13)

Check cached games for updates independent of the schedule; only an
open schedule window also starts the download. Cached games only; only
production checks (the dev instance stays offline). Badge "Update
available" plus a "Check updates" button and filter chip on web and
Android. Supersedes the "Check & update, never bare Check" rule of
2026-08-18 (ADR addendum in UPD-4).

## D15: CLIENTS-1, Clients area plus server-side speed and history age filter

User request 2026-10-13 (answers the same day). A "Clients" nav entry
(own page, not a sheet; diverges from the WP 4a.1 "sheet" ruling, user
veto welcome) under Library. Per client: connected or not, what is
installed, what is loading now, what was loaded recently. Clients
without an agent (e.g. the WLAN client "frame") appear from the cache
traffic alone: connected, bytes loaded, last active; "installed" only
for agent clients, an agent can be added later (Windows and Linux/SteamOS
agents exist). Data source (found 2026-10-13 in D15a): the opt-in
event log (`VAULT_EVENT_LOG`, `$remote_addr` since WP 3.10), which
`event_sweep.py` already aggregates per address into
`client_cache_stats`; D15b builds on that and must check or document
that `VAULT_EVENT_LOG` is set. D15a (`client=` on the stdout access log)
is operator diagnostics only, not a D15b prerequisite. Measured on prod
2026-10-13 22:36 (user, docker exec): `VAULT_EVENT_LOG` and
`VAULT_EVENT_LOG_PATH` are both `/vault/logs/event.log`, so D15b needs no
Antrag. The file is 41 MB and grows unrotated (vault-api cannot truncate
it: nginx-owned 0644); at the default 64 MiB `VAULT_EVENT_LOG_MAX_BYTES`
every sweep will log a WARNING. D15 must add real rotation (vault-core
side) and longer client-stat retention (`VAULT_CLIENT_STATS_KEEP` default
48 = about 4 h) for the history/graphs. Includes
D13 SPEED-1: throughput measured once at the server (vault-core), shown
per running job. Downloads history gets a time filter: 24 h, 7 days,
30 days, all. Downloads header (user, 2026-10-13): current and average
speed, GB loaded, graphs, hit rate, GB saved from the cache, peak speed,
active clients. PC add/manage moves from Settings into the Clients page.
Order: after UPD-1..4.

## D16: SETTINGS-1, fewer env values, an expert mode, a calmer Settings page

User request and decisions 2026-10-13. Keep as few values as possible
fixed in the env; move them into Settings behind a collapsible expert
mode. Candidates (all four chosen): upstream rate cap and its window,
TLS and upstream caps, prefill threads, GC and retention timings. Risky
values get a confirmation dialog and the same validation grammar as the
env today. Core path (chosen): vault-api writes the values to a file on
a shared volume, vault-core renders its nginx includes from it
(`26-`, `27-`, `28-vault-*.sh` today read env at boot) and reloads with
`nginx -s reload`, no restart. This needs a compose volume change, which
is an Antrag to the user, never a self-service edit. Also audit the
Settings page structure (web/js/views/settings.js, 1466 lines; 9
override keys in settings_store.py vs 47 env vars): collapsible sections,
tooltips instead of text walls. Order: Wave 2, before D15.

## D17: MULTI-LAUNCHER-1, cache more launchers than Steam ("GameHangar")

Roadmap only, **not before v0.2** (user decision 2026-10-15; since
ADR-0029 a 1.x minor after `1.0.0`). No work
package exists yet. This section keeps the plan readable months later:
why it came up, what was measured, what the code does today, which
options exist and what should be prepared earlier so the later step stays
cheap.

### Origin and goal

The user's documentation session proposed it on 2026-10-15 after a
Ubisoft Connect download on the LAN ("it is slowly becoming the
GameHangar, not Steam"). Goal: the vault also caches downloads of other
launchers (first Ubisoft Connect, Battle.net, Epic; later possibly
Rockstar, Riot and others), so the second download of the same game on
the LAN is served from the vault, while every Steam function stays as it
is. Done means: a repeat download per launcher shows `cache=HIT` in the
vault-core log, and the Steam tests and `verify` stay green.

Not part of D17: a product rename (own decision, see "Prepare earlier"),
new hardware, library or update-check features for other launchers. The
first step is a transparent cache only; the web UI may show traffic per
launcher, nothing more.

### What was measured (user, 2026-10-15)

Ubisoft Connect, Anno 117 (4.69 GB) on a Windows client:

- The content download is plain **HTTP on port 80**: the `upc` process
  held 8 connections to one CDN address on :80 (PowerShell
  `Get-NetTCPConnection` during the download; the address looked like
  Akamai, unverified).
- The download host `uplaypc-s-ubisoft.cdn.ubi.com` (A record) showed up
  in the LAN resolver's query log, last at the moment the paused download
  resumed. A DNS rewrite to vault-core would therefore reach it.
- Control traffic runs on 443 to several `*.ubi.com` / `*.ubisoft.com`
  hosts. It is not cacheable and does not need to be.
- Throughput straight from the internet: about 14 MB/s.
- Open: for six hours before that, no Ubisoft name appeared in the
  resolver log although part of the download already ran. Cause unknown;
  Wi-Fi was ruled out. Short TTLs or a client-side cache are candidates.
- There is no prefill tool for Ubisoft (as far as known), so its cache
  only fills on the first real client download.

Battle.net and Epic: not measured. lancache's `cache-domains` list has
entries for both (`blizzard`, `epicgames`) and treats them as cacheable
over HTTP. The SteamPrefill author also publishes BattleNetPrefill and
EpicPrefill (versions, license and Epic login need checking). All of
this is from memory, not verified.

### What is Steam-specific today (state rc18.1)

- **vault-core storage model.** A `proxy_store` path mirror (ADR-0001):
  each file sits under its URL path (`/vault/cache/depot/<id>/chunk/...`),
  a hit is served by `try_files` straight from disk, a miss fetches the
  whole file and stores it. On a miss the client's `Range` header is
  stripped (`core/docker/nginx.conf.template`, location `@miss`), because
  Steam chunks are small whole files. There is no cache key, no `slice`,
  and no `max_size`/`inactive` bound; those exist only for nginx's other
  cache type, `proxy_cache`.
- **vault-core routing.** The port-80 server serves `/depot/` only; the
  upstream map and the port-443 SNI passthrough (ADR-0020) accept
  `*.steamcontent.com` only. The upstream pool, the connection cap and
  the rate cap (ADR-0015, ADR-0017, ADR-0021) are tuned for Steam edges.
- **DNS.** The LAN rewrite covers `*.steamcontent.com` only (`dns/`
  README; the operator's resolver config lives outside the repo).
- **vault-api.** Manifests, the update check, library, agent reports,
  miss trigger and GC are all keyed by Steam app and depot ids.
- **GC.** Only ever touches files named by exactly 40 hex characters
  directly in `depot/<id>/chunk/` (`api/vault_api/gc.py`). Files of other
  launchers outside `depot/` are safe from it, but nothing bounds or
  cleans them either.
- **Log and event feed.** The vault log line already carries `host=`, so
  traffic per launcher can be counted later. The event sweep only accepts
  `/depot/<id>/chunk/...` URIs (`api/vault_api/event_sweep.py`) and
  ignores everything else.
- **Prefill.** The runner's egress is a network-enforced allowlist
  (ADR-0011); Steam credentials never enter the vault (ADR-0004).

### Options

- **Weg A, extend vault-core.** One cache path per launcher in
  vault-core, DNS rewrites per launcher, the same rate and connection
  caps for all. Prefill for Battle.net and Epic in the runner later.
  Ubisoft on demand only.
- **Weg B, a lancache sidecar for the other launchers.** Faster to
  build; lancache already knows the domains and the `slice` setup. Cost:
  a second cache to maintain, its own size bound, no shared UI.
- **Mix.** Launchers whose files fit the path mirror (likely Epic) in
  vault-core, the rest through a lancache sidecar.

Assessment from the code check (2026-10-15): Weg A is bigger than it
looks. Battle.net reads byte ranges out of large archive files; lancache
needs `slice` for it. The path mirror cannot store partial responses, so
Weg A would add a second, `proxy_cache`-based cache path to core. That
weighs towards Weg B or the mix. Whichever way: keep vault-core as the
single front door (see below).

### Decisions (user, 2026-10-15)

- **Timing:** roadmap, not before v0.2. Since 2026-10-18 (ADR-0029):
  LAUNCHER-PREP-1 in v0.2.0, D17 itself a 1.x minor after `1.0.0`.
- **One front door:** vault-core stays the only listener on the vault
  address for :80 and :443 and dispatches by Host/SNI; a later lancache
  sidecar sits behind it, never on its own address. The global connection
  and rate caps cover every launcher. Goes into the D17 ADR as a fixed
  premise.
- **Neutral cap names:** done in the rc19 run (D16 labels, see
  `rc19-run-plan.md`).
- **Name:** the product becomes **GameHangar**; the rename is item D18.

### Prepare earlier (cheap now, expensive later)

These do not need D17 to start; they keep the door open.

1. **One front door.** Decide (ADR) that vault-core stays the only
   listener on the vault address for :80 and :443 and dispatches by Host
   or SNI, also if a lancache sidecar comes later. A second cache with
   its own address would bypass the global connection and rate caps
   (ADR-0021), which exist because of the CGNAT line. If the user
   prefers a separate address instead, reserve it in the network plan
   early (request to the operator).
2. **Neutral names in D16.** The upstream rate and connection caps are
   moving into Settings right now (D16). Label them as the vault's WAN
   budget ("Upstream", not "Steam"), so later launchers share the same
   knobs without a rename. Steam-only things stay in the Steam section.
3. **Cache namespace rule.** Write down now: content of other launchers
   never goes under `depot/`; it gets sibling trees
   (`/vault/cache/<launcher>/...`). GC and the event sweep then need no
   change to stay safe. Size reporting must not assume `depot/` is the
   whole cache.
4. **Name before public release.** Decided: GameHangar (D18). It must
   land before the public announcement (v0.8.0 since 2026-12-27; the rename
   itself is v0.2.0, see Release plan), not
   after.
   Component names are already neutral (`vault-core`, `vault-api`, ...).
   What a rename touches: GitHub org and repo, `ghcr.io/steamhangar/*`,
   the Compose project name (it prefixes volume names; volumes cannot be
   renamed, see ADR-0013 for the copy procedure), the Android
   `applicationId` (still `dev.steamvault.app`; it cannot change once
   users install from a store), the Windows agent's service name and the
   docs. The public domain can stay.
5. **HTTPS-only launchers are out.** Caching works only for plain-HTTP
   content downloads. TLS interception is a permanent non-goal. Every
   new launcher gets a short measurement first (ports, DNS names, Range
   headers); EA app and GOG are expected to fail this test, Rockstar and
   Riot are listed in lancache's `cache-domains` (unverified).
6. **Provider dimension with 0.2.0.** Was "no provider column yet"
   (2026-10-15). Superseded 2026-10-18 (user, Weg A): the database
   change alone would be additive, but the game identity in `/v1` and
   both apps would not, so LAUNCHER-PREP-1 moves API, schema and apps to
   a launcher-neutral identity with the 0.2.0 rename, before `1.0.0`.

### Before the ADR (checklist)

- Measure per launcher during a real download: ports (80 vs. 443), DNS
  names from the resolver log, and whether the client sends `Range`
  (needs the HTTP headers, not just the connection list).
- Settle Weg A / Weg B / mix (user).
- Size bound for non-Steam content (dataset quota is shared with Steam).
- Runner egress hosts for prefill; for EpicPrefill the login question,
  decided like ADR-0004 decided it for Steam.
- New phase in `docs/PROJECT_PLAN.md` (multi-service is out of scope for
  v1), ADR, and requests to the operator for DNS rewrites and the SNI
  passthrough list (network changes are never self-service).
- Rename D18 done or scheduled (item 4 above).

## D18: RENAME-2, SteamHangar -> GameHangar

User decision 2026-10-15: the product is renamed to GameHangar, because
D17 makes it more than a Steam cache. Timing (user decision 2026-10-16):
with v0.2.0, before the public announcement (v0.8.0 since 2026-12-27,
see "Release plan"); it
does not depend on D17 being built. Model: ADR-0013 (SteamVault ->
SteamHangar), which lists what a rename touches and how volumes are
carried over.

**Decided 2026-12-27:** organisation `gamehangarhq`, repo `gamehangar` (Q20-3,
done by the operator), app id `io.github.gamehangarhq.app` (Q20-4), volumes kept
by pinning the project name. `docs/planning/v0.2.0.md` replaces the inventory and
steps below.

What it touches (inventory 2026-10-15, check again before starting):

- GitHub org and repo `steamhangar/steamhangar` (GitHub redirects old
  URLs, but update every link), the Go module path of `agent/`.
- Container images `ghcr.io/steamhangar/vault-*` (component names
  `vault-*` stay; only the namespace moves). Old tags stay pullable for
  existing deployments.
- Compose project name `steamhangar`: it prefixes named volumes. Volumes
  cannot be renamed (ADR-0013 copy procedure), so either keep `name:`
  overrides on the volumes or plan the copy. The operator's production
  stack, its volume labels and its cache dataset are the operator's
  business: request, never self-service.
- Android `applicationId` is still `dev.steamvault.app` (never changed in
  RN-1). Changing it means a new app for Android: users uninstall and
  reinstall. Do it in the same step, before any store publication.
- Windows agent: service name, install paths, winget/installer ids.
- Product strings in web UI, app, docs, README, `about` endpoint, the
  `/dist` download names, webhooks' user agent.
- The public domain can stay.

Name availability (checked 2026-10-15, re-check before the ADR):

- "GameVault" was considered and rejected: an established self-hosted,
  Docker-based game platform of that name exists (gamevau.lt), the same
  kind of collision that ended "SteamVault" (ADR-0013).
- "GameHangar": no self-hosted or cache project of that name found in a
  web search; only a small hobby repo (`Koubae/game-hangar`) and unrelated
  shops with similar names. Not a trademark search.
- GitHub org `GameHangar` is **taken** (empty organisation, created
  2025-06-04, no public repos). Free: `gamehangar-app`, `gamehangar-dev`,
  `gamehangar-io`, `gamehangarhq`. The ghcr namespace follows the org, so
  images would be `ghcr.io/<new-org>/vault-*`. Options for the ADR: ask
  GitHub for the inactive name, pick one of the free orgs, or keep the
  `steamhangar` org and rename only product and repo.
- Domains: `gamehangar.com` is **taken** (registered 2009, redirects to
  the games publisher Wired Productions; check for a trademark before
  going public). `.net`, `.org`, `.io`, `.app`, `.dev`, `.de` had no
  registration in RDAP. The public instance domain does not depend on it.
- Domain hack `gamehang.ar` (Argentina, in the style of `gamevau.lt`):
  not registered, nor `gamehangar.ar` / `gamehangar.com.ar` (NIC
  Argentina RDAP 404; cross-check with registered `.ar` names returned
  200). Caveat, unverified: NIC Argentina is understood to require an
  Argentine tax login, so a foreign owner registers through a registrar
  with a trustee/local-presence service (higher cost, dependence on the
  trustee). Confirm with a registrar before deciding.

Steps: inventory with grep, ADR with the open questions (volume strategy,
`applicationId`, old image tags, redirect period), user decision, then one
package per component. Not during the v0.1.0 release chain; planned with
v0.2.0 (Release plan).

## D19: DEPOT-PREVIEW-1, expected depots and size on a never-cached game

User request 2026-10-15 (Weg A chosen). Today the detail card of a game that
was never downloaded says "Size unknown" and "Depots unknown until the first
download": the worker learns depots only after a job, by diffing the cache
(`worker.py` `apply_observed_mapping`), and the oracle (`api.steamcmd.net`,
UPD-1) is polled every 180 min for cached games only. Measured 2026-10-15
from the diag container: one oracle query takes ~0.35 s (DNS 0.06, connect
0.15), 10 KB; the answer carries depot ids, per branch manifest gid, `size`
and `download` (appid 1366540: depot 1366541 public 4.68 GB, 1.82 GB
download; depot 1366542 is a DLC depot without manifests).

Design (proposed, to settle in the package brief):
- Opening the card of an uncached game triggers ONE oracle query in the
  background; the card opens at once and fills in when the answer arrives.
  Stored with a TTL (24 h) in the existing oracle storage; a repeat open
  inside the TTL asks nothing. Oracle off or timeout: card stays "unknown".
- The answer is an EXPECTATION. It never writes `depot_app_map` (delete and
  GC trust that table as observed). The card shows "expected" depots and size
  (public branch, DLC depots without manifest listed apart), and switches to
  the observed values after the first download.
- Privacy: each opened card sends one appid to a third party. Same data as
  the cached-game poll, but triggered by browsing. No separate switch of its
  own: it follows the privacy mode of D22 (until D22 lands it follows
  `VAULT_MANIFEST_ORACLE=off`), plus dedupe/rate limit per appid.
- Dev: anonymous metadata queries are allowed (user decision 2026-10-13);
  no downloads.

Packages: **DEPOT-PREVIEW-1a (api)** on-demand query, TTL storage, response
fields; **DEPOT-PREVIEW-1b (web)** "expected" display;
**DEPOT-PREVIEW-1c (api + web)** card enrichment, see below;
Android follows in the app track.

### D19-1c: card enrichment (description, modes, ratings)

User request 2026-10-15: make the card livelier with a short description,
single player / multiplayer / VR and ratings, also recent ones. Measured
2026-10-15 from the devbox, anonymous GETs without key or login, appids
292030, 250820, 1366540:

| Source | Delivers | Measured |
|---|---|---|
| Oracle `api.steamcmd.net/v1/info/<id>` (D19 queries it anyway) | `common`: type, `category_<id>` flags (2 single-player, 22 achievements, 62 family sharing, 31 VR support, 52 tracked controllers), genre ids, `review_percentage` (97 for 1366540), `review_score` (0-9), `steam_deck_compatibility`, `oslist`. No description text, no localized names (ids only: the web needs its own id to label map) | no extra request, no new host |
| `store.steampowered.com/api/appdetails?appids=<id>&l=<lang>` | `short_description` (156-284 chars), `categories` (id plus localized text), `genres`, `developers`, `release_date`, `metacritic`, `recommendations.total` | 200 in 0.31-0.39 s (one 4.4 s outlier on the first call), 11-54 KB; `german` and `english` both complete for these three, German texts differ in length |
| `store.steampowered.com/appreviews/<id>?json=1&num_per_page=0` | `query_summary`: `review_score_desc` ("Overwhelmingly Positive"), `total_positive`, `total_negative` | 200 in ~0.35 s, 0.2 KB |

Finding that changes the plan: **a "recent reviews" figure is NOT available
from the summary.** `day_range=30` and `filter=recent` leave `query_summary`
unchanged (all-time totals, tested with `num_per_page` 0, 1, 20). The store
page's "recent" rating is not exposed by this endpoint. Options: (A) show
only the overall rating (honest, recommended); (B) approximate recent
sentiment from a sample of `filter=recent` reviews (e.g. 100 per open, share
positive) and label it "sample of the last N reviews" - more traffic, more
code, and it is our own estimate, not Steam's number. Decision for Jan.

Design (proposed):
- New host `store.steampowered.com`: needs an egress-allow entry baked into
  the proxy like `api.steampowered.com` (ADR-0011) or a `VAULT_EGRESS_ALLOW`
  value; a deploy Antrag must list it. Opening a card sends one appid (two
  requests: appdetails, appreviews) to Valve from the household WAN IP;
  nothing else, no SteamID, no key. Never use the relay key for this.
- Same on-open, background, deduped, TTL (24 h) storage as 1a, in a
  separate table from `depot_app_map`; failures back off per appid; never
  more than the on-open pattern (appdetails is limited to roughly 200
  requests per 5 minutes per IP from memory, unverified: no bulk fills).
- Language: ask `l=<ui language>`, fall back to English when the field is
  empty. Texts are third-party: render as plain text (`textContent`), never
  HTML; cap the length.
- Card: description (3 lines, expandable), chips for single-player /
  multiplayer / co-op / VR, genres, developer and release date, overall
  rating with counts. Missing fields are omitted, never shown as
  placeholders. Removed, region-locked or age-gated apps (`success:false`)
  show nothing extra.
- Privacy: gated like 1a. Until D22 lands behind `VAULT_MANIFEST_ORACLE` is
  too weak (a different host and party): ship 1c behind its own env
  `VAULT_STORE_DETAILS` (default off, a failure of every store leaves it
  off), and let D22 fold it into the modes (light/secure on, strict off).
  The failure-mode analysis per store required by LEARNINGS comes before the
  coder brief. Entry in the D21 inventory table.

## D20: QUEUE-ORDER-1, make the Downloads queue sortable

User request 2026-10-15. The queue rows in Downloads show a drag grip
(`web/js/views/downloads.js` `buildQueueRow`, `GRIP_SVG`) but the queue is
FIFO and the footer says "Drag-to-reorder is not built yet". Rule from the
user: a control that looks like a feature has to be that feature.

Constraint found in code: the queue is FIFO by `jobs.id` (`claim_next_job`)
and there is deliberately no priority column; `resume_job` relies on a
resumed job keeping its old id to land at the front (`jobs.py`, router
`resume`).

Design (proposed):
- Schema: a nullable order key on `jobs` (migration), claim order
  `ORDER BY order_key, id`; NULL keeps today's FIFO, so resume semantics and
  existing rows stay unchanged.
- API: `POST /v1/jobs/{id}/move` (to a position, queued jobs only, `409`
  otherwise, `404` unknown); the running job cannot be moved.
- Web: drag and drop on the grip (pointer events, touch included), plus a
  keyboard alternative (grip focusable, move up/down) for a11y; optimistic
  reorder with rollback on error; polling must not fight an active drag.
- Interim until the package lands: nothing hidden, the footer text stays
  honest.

Packages: **QUEUE-ORDER-1a (api)** migration, claim order, move endpoint,
tests; **QUEUE-ORDER-1b (web)** drag and drop, keyboard path, tests; Android
follows in the app track.

## D21: PRIVACY-REVIEW-1, review of all privacy concerns (before D19 ships)

User request 2026-10-15. Read-only review package (reviewer, no production
code). Scope: every flow that leaves the LAN or shows personal data to
another person in the household, including the new D19 on-open oracle query.
Inventory as of rc18.1 (from `api/README.md`, `cover_art.py`, `steam_relay.py`,
ADR-0010, ADR-0011; to be re-verified in the review, not taken as final):

| Flow | Data | Recipient | Control today |
|------|------|-----------|---------------|
| Manifest oracle, cached games, every `VAULT_SCHEDULE_INTERVAL_MINUTES` | appids | api.steamcmd.net (third party) | `VAULT_MANIFEST_ORACLE`, `_URL`, `_TIMEOUT` |
| Oracle on card open (D19, new) | appids of browsed games | same | none yet |
| Cover lookup `IStoreBrowseService/GetItems` and cover images | appids | api.steampowered.com, steamstatic CDN (Valve) | egress lock only |
| Steam Web API relay (library preview) | SteamID64, optional web key | api.steampowered.com | `VAULT_STEAM_LIBRARY_STEAMID`, key routes |
| Playtime and last played in the relay response | household members' habits | people in the living room | `VAULT_RELAY_EXPOSE_PLAYTIME`, `_LAST_PLAYED` (env-only, ADR-0010) |
| Webhooks | job and client events, client addresses | operator-chosen URL | `VAULT_WEBHOOK_URL`, `_EVENTS`, `VAULT_NAME` |
| Extra egress hosts | any | any named host | `VAULT_EGRESS_ALLOW` |
| Downloads, Steam login | account session | Valve | not optional (product purpose) |

The review answers: which flows carry personal data, which are optional,
which are on by default, whether each control fails towards "more
collection" when its store is lost (the `docs/LEARNINGS.md` rule: a
failure-mode analysis per store, env, db volume, image default, BEFORE any
coder brief), and which controls overlap or contradict. Output:
`docs/security/privacy-review.md` plus findings for the D22 design.

## D22: PRIVACY-MODE-1, one privacy mode instead of many switches

**Decided 2026-12-27:** three levels, `docs/planning/v0.3.0.md` replaces the
sketch below.

User idea 2026-10-15: replace the many single privacy controls with a mode,
for example `off`, `light`, `secure`, `strict`, each a bundle. Proposed, not
decided; the ADR comes after D21. Starting sketch, to be corrected by the
review:

| Flow | off | light | secure | strict |
|------|-----|-------|--------|--------|
| Oracle poll, cached games | on | on | on | off |
| Oracle on card open (D19) | on | on | off | off |
| Covers (lookup and images) | on | on | on | placeholders |
| Library relay | on | on | on | off |
| Playtime, last played | allowed | hidden | hidden | hidden |
| Webhook payload with client addresses | included | omitted | omitted | webhooks off |
| `VAULT_EGRESS_ALLOW` extra hosts | honoured | honoured | honoured | ignored |

Design questions for the ADR:
- Where the mode lives. A mode stored only in the db volume reverts to its
  default when the volume is lost, so the default must be the safe direction,
  or the floor is an env value and the UI may only tighten it (ADR-0010 chose
  env-only for the playtime gate for this reason).
- Which existing env keys stay as expert overrides (`VAULT_MANIFEST_ORACLE`
  and so on) and which are removed; how the mode and an explicit override
  rank (an explicit env value wins, as in the rc18 settings rule) and how the
  Settings page shows "set via mode" versus "set via env".
- The default mode for a new install and the migration of the current
  rc18.1 production values (today's behaviour is closest to `light`).
- Whether `off` should exist at all, or "light" is the loosest level.

Packages: **PRIVACY-MODE-1a (docs)** ADR with the failure-mode analysis;
**1b (api)** mode resolver, mapping to the existing controls, tests per mode
and per store loss; **1c (web)** one Settings control and the "set via"
display; Android follows in the app track. Order: D21, then D22, then D19
ships on top of the mode.

## Wave plan (user-approved 2026-10-13)

Supersedes the order below for D9-D16. Each package: coder -> reviewer ->
one commit; review weight by package type (`docs/LEARNINGS.md`).

**Wave 1 (rc15)**
1. **UPD-1 (api)** always-on update check. Implemented on
   `wp/upd-1-update-check` (3619a71), WIP, NOT reviewed. Next: reviewer,
   then fix, commit, CI, merge. Open user decision: the check only
   refreshes the manifest oracle, which is off by default
   (`VAULT_MANIFEST_ORACLE`, ADR-0006 decision 4), so in prod it does
   nothing until the oracle is on. Decided 2026-10-13 (user, option A):
   the oracle defaults to on in code; the ADR-0006 addendum lands in
   UPD-4, no prod .env change. A manual "Check updates" on the dev
   instance may query the oracle (metadata only, user decision
   2026-10-13); dev.env stays unchanged. Egress (ADR-0011): when the
   oracle is on, its URL host is allowed automatically by vault-proxy and
   the vault-api startup check, without a `VAULT_EGRESS_ALLOW` entry
   (user decision 2026-10-13, option A; addendum to ADR-0011 in UPD-4).
   The automatic allowance covers only the default host api.steamcmd.net;
   a custom oracle URL host still needs a `VAULT_EGRESS_ALLOW` entry
   (orchestrator narrowing, confirmed by the user 2026-10-13).
2. **UPD-2 (web)** "Check updates" button (calls `POST
   /v1/updates/check`, no download), "Update available" badge from
   `update_available`, an "Updates" filter chip. The existing "Check &
   update all cached games" button stays.
3. **UPD-3 (app)** the same on Android.
4. **UPD-4 (docs)** ADR addendum: superseding the 2026-08-18 "never bare
   Check" rule, the oracle default, "only prod checks, cached games only".
5. **APP-TEST-1 (app, CI)** Roborazzi + Robolectric screenshot tests for
   the library screen; profiles 411 dp (Pixel reference, API 35) and
   360 dp, font scale 1.0 and 1.3, dark mode. Runs only in GitHub CI
   (`android-tests` job); golden images recorded once in CI, then checked
   in. No emulator in the devbox (no /dev/kvm). Golden refresh is
   automated (user decision 2026-10-13, option B): pushing a branch
   `wp/*-goldens` makes CI record the screenshots and commit them back
   to that branch with its own GITHUB_TOKEN; no token in the devbox,
   main is never written by CI.
6. **D12 APP-FIX-LAYOUT (app)** red screenshot test first, then fix:
   FilterChipsRow scrolls, the layout toggle does not wrap, find the cause
   of the empty area and the tall header.
7. **D10 COVER-CACHE-1 (api + app)** vault-api stores cover images and
   serves them with ETag + long Cache-Control; Coil disk cache on Android.

**Release cut (user decision 2026-10-13):** rc15 = wave 1; rc16 = D11 +
D9; rc17 = D15 + D16 (both rework Settings and both wait on Anträge:
`VAULT_EVENT_LOG` on prod, settings volume).
Revised 2026-10-14 (user, multiple choice): rc17 = D15 (a-d, ROT,
RUNNER, client names, history delete) + AGENT-ADDR-1 (agent change
allowed; the Windows PC needs the new agent once) + CACHE-COMPLETE-1 +
LIB-LIST-1 + LIB-FILTER-INST-1 + UPD-6 Android; rc18 = D16 + APP-DIST-1.
rc18 cut (user, multiple choice, 2026-10-14): everything in rc18 —
UPD-FIX-1 first, D16a/b/c (incl. the core path; the tag waits for the
settings-volume Antrag), APP-DIST-1 + AGENT-DIST-1 (one ci+api package
DIST-1a, one web package DIST-1b). D16 UI ships for web in rc18; the app
gets sections and expert mode in rc19. D16a classification principle
"Tuning + Debug": editable = upstream rate and window, TLS and upstream
caps, prefill threads and timeout, GC and retention, miss trigger, sweep,
oracle timeout, webhook events, keep counters, plus the debug knobs
UPSTREAM_EDGE / UPSTREAM_POOL_HOSTS, RESOLVER and LOG_LEVEL (marked risky,
confirm dialog). Env-only = secrets, paths, binds and ports, build
metadata, egress allowlist and subnet, webhook URL, DNS, TLS passthrough.
The user signs off the full per-variable table from D16a-1.
D16a-1 questions (user, 2026-10-14): env ALWAYS wins, also for the 9
existing overrides (ADR-0009 addendum in D16b); an env-pinned value shows
as plain text with a "set via env" note, never as a disabled input.
`VAULT_WEBHOOK_URL` becomes env-only (shown masked; events stay
editable). ONE download window: inside it automatic downloads at full
speed, outside no automatic downloads and the rate cap applies;
`VAULT_UPSTREAM_RATE_WINDOW` is deprecated (still honored as an env pin,
startup warning). D8 later adds several windows per day with a per-window
throttle checkbox. The core settings file lives on a new volume.
Night run 2026-10-14 (user, multiple choice): tag v0.1.0-rc18 is allowed
when every package passed review and CI, tests and `dev.sh verify` are
green; then file the rc18 deploy Antrag (incl. the .env review). If D16c
fails a hard gate (envsh sourcing, volume seeding) without a clean
alternative, rc18 ships without D16c (core keys env-only, shown read-only)
and D16c moves to rc19.
D16a table sign-off (user, 2026-10-14, block by block): network and load
keys editable, but PREFILL_MAX_THREADS, UPSTREAM_MAX_CONNS and both TLS
caps are risky (confirm dialog; a too-high value can fill the CGNAT,
incident 2026-10-04); UPSTREAM_RATE and the download window stay plain
editable. Debug: UPSTREAM_EDGE, UPSTREAM_POOL_HOSTS, RESOLVER risky;
LOG_LEVEL editable without dialog (still in the expert area).
Housekeeping keys (GC grace, retention/keep counters, sweep and miss
trigger, client staleness, oracle and prefill timeouts) all live behind
the expert switch; the normal page shows the download window, auto-GC,
the vault name and the block-4 keys. Block 4 (borderline) as proposed in
docs/handover/d16-settings-audit.md section 3.

**Wave 2 (rc16/rc17)** — runs in parallel where it does not touch wave 1
(user decision 2026-10-13): D9 ADR, D15a, the D16c Antrag once its
design exists. Wave-2 code stays on branches until rc15 is tagged.
8. **D16 SETTINGS-1** split into: (a) settings audit, collapsible
   sections, tooltips instead of text walls (web, then app); (b) expert
   mode API: rate cap + window, TLS/upstream caps, prefill threads,
   GC/retention, confirm dialog for risky values, env grammar reused;
   (c) core path: settings file on a shared volume, core renders its
   includes and runs `nginx -s reload` (needs an Antrag for the compose
   volume, dev and prod).
9. **D15 CLIENTS-1** split into: (a) client address in the vault-core
   log format; (b) API: clients incl. agentless ones (e.g. "frame"),
   server-side throughput, history; (c) web Clients nav page (connected,
   installed for agent clients, loading now, loaded recently; PC
   add/manage moves here from Settings) and Downloads header (current,
   average and peak speed, GB loaded, graphs, hit rate, GB saved, active
   clients) plus history filter 24 h / 7 d / 30 d / all; (d) the same on
   Android.
10. **D11 APP-FIX-LOGIN** OpenID return via an https page on vault-api
    that deep-links into the app (decided; does not conflict with D2).
11. **D9 TOOL-APPS-2** ADR first, then group DLC/content under the
    parent game (decided).

**WEB-FEAT-SUGGEST-2 (web, rc16; user decision 2026-10-13, replaces
SUGGEST-1 below):** the Phase 4h suggestions panel is removed. Its
statements move: "last changed N days ago" -> detail sheet ("Last
update"); "fully cached, never played" -> a second pill on the card,
right of the status pill; "unchanged for N days" -> dropped; "not
confirmed current for N days" -> a notification "Last update check was N
days ago", raised from 14 days on (was 30 in the panel).

~~WEB-FEAT-SUGGEST-1 (superseded the same evening):~~ once the
4h suggestions panel is dismissed, its suggestions appear in the
notifications (bell) instead, with a "Show suggestions panel again"
action there; dismissing shows a short notice that the suggestions now
live under notifications. Today a dismiss is permanent per browser
(`steamvault.decisionPanelDismissed`, no re-enable).

**User decisions 2026-10-13 (late evening):**
- "Never played" card pill also on Android (small follow-up, rc16).
- D15 statistics retention: 5-minute rows for 48 h, hourly rows for
  30 days, daily rows forever (the "all" filter works).
- D15 event-log rotation done by vault-core: rotate at 64 MiB, keep one
  old file (about 128 MiB max).
- D16 expert mode: as much as possible controllable from Settings. A
  value set in the env is shown read-only in expert settings (env wins,
  no input field); unset values are editable there. Rationale: easier
  debugging now, good values can be pinned in the env later. Secrets,
  network/egress, paths and subnets stay env-only by default; D16a lists
  every env value with a proposed editable/env-only class for the user's
  review.

**User decisions 2026-10-14 (morning):**
- UPD-5 (api, rc16): the scheduled update check is always on (oracle on),
  independent of the schedule window; automatic downloads stay bound to
  the window. Supersedes the window gate from the UPD-1 review (dev then
  checks in the background too: anonymous metadata, allowed).
- The web demo shows the "Never played" pill out of the box (demo seeds
  the playtime gate, key and SteamID; real installs keep the gate off).
- D15: clients can be given a name (by IP address; by MAC where the
  vault can learn it — agents can report it, the server itself only sees
  IPs).
- D15: "Delete history" in two variants: everything, and older than
  30 days.
- D15 runner (option B): before each prefill the runner sends a
  recognisable marker request through vault-core; vault-api records its
  source address and flags that client as the runner (excluded from
  "active clients"). Own small package D15-RUNNER (core/runner + api).
- rc16 prod Antrag must also switch the playtime relay on for the user's
  own install: `.env` `VAULT_RELAY_EXPOSE_PLAYTIME=true` (ADR-0010 gate,
  env-only today, forwarded by compose; default stays off for everyone
  else). The user wants to test the "Never played" pill with real data.

**UPD-6 (web + app, rc16; user feedback 2026-10-14 on prod rc15:
"Checked 14 games · 7 updates available", but the 7 were hard to find):**
the status pill on the cover shows an orange "Update" (instead of the
green check) and the status line reads "UPDATE AVAILABLE" instead of
"CURRENT" for games with update_available; Downloads gets a section
"Updates available (N)" listing them with "Update now" per game and
"Update all", plus a note when they download automatically ("in the
schedule window HH:MM-HH:MM" or "manual only" without a window). Starting
an update moves the game into the normal download queue. Prod has no
schedule window today (manual only); an automatic window needs its own
Antrag and also enables the nightly prefill.

**AGENT-ADDR-1 (agent + api, rc17 — moved from rc16 by the user 2026-10-14; bug found 2026-10-14):** prod
shows "Client Demon is bypassing the cache" permanently although Demon's
downloads demonstrably come from the cache (Graveyard Keeper 2, 94 % HIT,
2026-10-13). Cause, measured 2026-10-14 via `diag netns
steamhangar-vault-api-1 ss`: every connection to vault-api arrives from
172.16.13.1 (docker bridge gateway, published port through the userland
proxy), so `agent_reports.source_addr` is never Demon's LAN address and
the bypass rule (no cache-log presence for that address) always fires.
The same breaks the D15b agent<->address mapping. Fix (orchestrator):
the agent reports its own LAN address(es) used toward the vault in the
report payload; vault-api correlates on those (fallback source_addr);
the bypass rule refuses to accuse when the only known address is a
private bridge/gateway address. No ZEUS change.
Constraint (user, 2026-10-14): after v0.1.0 a real installer replaces
the PowerShell task scripts. The address detection lives in the agent
binary itself (no new script parameter, task argument or config entry),
and old servers / old agents keep working (optional field).

**LIB-FILTER-INST-1 (web + app, rc17; user request 2026-10-14):** a
library filter chip "Installed, not cached" — games an agent reports as
installed on a PC (installed_on non-empty) that have no bytes in the
cache. Uses the existing installed_on data; counts groups like the other
chips (D9); same chip on Android.

**LIB-LIST-1 (web + app, rc17; user feedback 2026-10-14 on prod rc15):**
the list layout's right side is restless: status word, size, "Update",
"not cached · Demon" and "Installed on" are right-aligned with varying
widths, so nothing lines up from row to row. Rework into fixed columns
(table-like grid): status (icon + word, fixed width), size
(right-aligned, tabular figures), update state, installed on (PC names,
truncated); one line per row where it fits, same columns in every row,
column headers optional. Check at 360/768/1440 px; same idea for the
Android list row.

**CACHE-COMPLETE-1 (api + web + app, rc17; user report 2026-10-14):**
Timberborn flipped from "Not cached" to "Cached" seconds after Demon
started its update, although 1.3 GB could not have arrived: "cached"
today only means size_bytes > 0 (hasVisibleCacheContent). User decision:
both stages. (1) Completeness: vault-api compares the bytes on disk with
the current build's manifest size per depot (manifest archive / oracle
data) and exposes a completeness figure; cards show "Partially cached
N %" and only 100 % gets the green check. (2) "Verify" action per game:
the runner re-validates the game (non-forced prefill / SteamPrefill
verify path — check what SteamPrefill offers) and fetches missing or
damaged chunks; progress in Downloads. Addition (user, same day): the
always-on update check (UPD-5 cadence) also runs the completeness check
automatically, so incomplete games are detected without a click. With
auto-download (a schedule window) they are completed inside the window;
without one they are listed in Downloads next to "Updates available"
(e.g. "Incomplete (N)" with "Complete now" / "Complete all") — the
completion itself is a download and never runs outside the window
unless started by hand.
UI rule (user, 2026-10-14): every new Downloads section ("Updates
available", "Incomplete", and later ones) is shown only when it has at
least one entry — no empty headings.

**CACHE-REPAIR-1 (api, after rc17; user decision 2026-10-14):** repair
games whose cache holds chunk files of the wrong size (CACHE-COMPLETE-1a
counts them as damaged; `cache_missing_chunks: 0` on an incomplete row). A
forced prefill cannot fix them: vault-core serves the existing file as a
HIT. vault-api deletes the mismatched chunk files of the app's target
manifests -- re-checking each file's size right before the delete, behind
the cache-root guards of `deletion.py` -- and then queues a forced run, which
misses on those chunks and stores fresh copies. Until then no action repairs
such a game; "Complete all" and the automatic completion skip it.

**APP-DIST-1 (ci + api + web, rc17; user decision 2026-10-14, option B):**
the release pipeline builds and signs the APK first and bakes it into the
vault-api image (about +9 MB on ~100 MB compressed); vault-api serves it
in the LAN at a fixed path. Clients page -> "Add device" -> Android
phone: "Download app" button plus a QR code to the vault's APK, then the
existing pairing QR. Dev builds (no APK in the image) fall back to the
GitHub release asset of the same version.

**UPD-FIX-1 (api, rc18 FIRST; bug reported by the user on prod rc17,
2026-10-14):** "Update now" does not clear "Update available". Prod showed
7 games under "Updates available" (Assassin's Creed Black Flag Resync,
Bongo Cat, Graveyard Keeper 2, No Man's Sky, Subnautica 2, Tavern Keeper,
The Crust). "Update now" on Tavern Keeper ran job #108 in 3 s: SteamPrefill
"Prefilled 1 apps totaling 0 b, Updated 0 | Up To Date 1"; vault-api
"Manifest ingestion: recorded 4 manifest(s) for depot(s) [436781]"; the game
stayed flagged.
Analysis (code, rc17; not yet confirmed with prod data):
- `update_available` = oracle public gid != `depot_manifests.manifestid`
  per depot (oracle.py `_compare_depots`, ~1065-1118; recomputed live on
  every GET /v1/games).
- Likely root cause: `manifest_ingest.py` (~216-273) ingests EVERY
  `{appid}_*.bin` in SteamPrefill's temp dir in unsorted `os.scandir` order
  and upserts each into the single `(appid, depotid)` row — last file wins.
  Old manifests from earlier runs accumulate there (nothing clears them),
  so the stored gid can be an old one, the flag never clears, and a real
  update run can overwrite the correct gid with a stale one. The only test
  of a replaced manifest deletes the old file first
  (tests/test_manifest_ingest.py ~186-189), so it hides this.
- Other candidates: oracle snapshot disagrees with Steam (would change
  after a manual update check); a `depot_manifests` row for a depot
  SteamPrefill no longer downloads (rows are never deleted; depot_app_map
  is not consulted).
Prod measurement (user, read-only, 2026-10-14 22:03): Tavern Keeper =
appid 436780, depot 436781. `depot_manifests` holds 5788091679023567485
(recorded 2026-10-14T19:39:10Z = the "Update now" job); oracle public =
3589942376827713992; depot_app_map maps 436781 -> 436780 (so not an orphan
row). Note: `apps.name` did not match 'Tavern Keeper%' (name column empty
or different) — names shown in the UI come from elsewhere. CONFIRMED cause 1 (user, 22:37): the runner's
SteamPrefill temp dir holds four .bin files for depot 436781 —
3589942376827713992 (Oct 14 07:36, newest = oracle's public gid),
8766284553724588703 (Oct 12), 5788091679023567485 (Oct 5),
8230470978449025486 (Oct 4). Ingestion stored 5788… (an old one) in the
"Update now" job: last-file-wins over unsorted scandir. The game is in fact
current; only the recorded gid is wrong. The runner container on prod is
named `steamhangar-vault-runner` (no -1); the temp dir is the default
$HOME/.cache/SteamPrefill/v1 (VAULT_STEAMPREFILL_CACHE_DIR unset).
Formerly open question, kept for context: which gid is Steam's current public one (the .bin list in SteamPrefill's
temp dir, or steamdb.info/depot/436781/manifests): if 3589… is among the
.bin files -> ingestion picked an old file (cause 1); if not -> the oracle
disagrees with Steam (cause 2: lagging/other branch at api.steamcmd.net).
Fix scope:
1. (done) prod data confirmed cause 1.
2. Ingestion records only the manifest SteamPrefill actually used in this
   run (newest by SteamPrefill's own record `successfullyDownloadedDepots.json`
   or by file mtime, documented), never an arbitrary leftover; one-time
   repair of existing rows at startup (re-derive from the same rule).
3. The oracle comparison only considers depots the vault prefills
   (depot_app_map) — a stale row for an unselected depot must not flag.
4. After a successful "Update now", re-evaluate the verdict immediately
   (no 3 h wait); if SteamPrefill says Up To Date but the oracle still says
   stale, surface it honestly (e.g. a job note "Steam reports this build as
   current — oracle and Steam disagree") instead of silently leaving the
   game flagged.
5. Tests: several .bin files for one depot in random order; end-to-end
   "Update now clears the flag"; stale row for an unmapped depot.
Scope change 2026-10-15 (review UPD-FIX-1): point 3 dropped. Filtering
the comparison by depot_app_map hides real updates, because
`apply_observed_mapping` replaces an app's mapping with only the depots
that got new bytes in a run, so an untouched depot drops out after a
partial update. Follow-up MAP-DRIFT-1 (after rc18): orphan
depot_manifests rows and mapping drift on partial updates; a non-lossy
filter (mapped OR bytes on disk) with a partial-update regression test.
Interplay: CACHE-COMPLETE-1a uses the same target selection (recorded vs
oracle gid) — check the completeness figure is not affected the same way.

**AGENT-DIST-1 (ci + api + web, rc18; user decision 2026-10-14):** like
APP-DIST-1 for the agent: the vault serves the vault-agent itself in the
LAN instead of the GitHub release. rc18: the release binaries (Windows exe,
Linux amd64/arm64) and the task scripts plus SHA256SUMS are baked into the
vault-api image and served at a fixed path; the "Add a device" install
snippet (web/js/lib/agent-install.js) downloads from the vault, with the
GitHub release asset of the same version as fallback for dev builds. Later
(after v0.1.0): a real installer replaces the snippet and the PowerShell
task scripts (see AGENT-ADDR-1 constraint) and is served the same way.

**WEB-FIX-UPD-VIS (web, rc16; user feedback 2026-10-13):** the library
check buttons do not read as buttons (full-width text bar). Make "Check
updates" a clearly visible primary button and give "Check & update all
cached games" a distinct style (it downloads); side by side, not a full
row. The web demo mode gets the update check, one flagged game and the
"Updates" chip (UPD-2 left demo out; the Android demo has it).

**rc17 follow-ups (review findings deferred 2026-10-14, after rc17):**
CACHE-REPAIR-1 (above); app list: fixture with installed_on + column
assertions, compact installed-on wording below 1024 dp; stronger
completeness twin pins; app parity gaps (client rename, Delete history,
Manage PCs add/remove, focus handling on Downloads rebuilds); clock
injection for the D15b/D15-NAMES endpoint tests (bucket-boundary edge
cases); a permanent conftest hook that emits failed test names as CI
annotations; per-app backoff for repeated forced completion runs.

**rc18 status (2026-10-15 night run):** UPD-FIX-1 (scope point 3 dropped,
see MAP-DRIFT-1), D16a-1 audit, D16b-1 settings API, D16c core settings
path, D16-WEB (sections, expert mode, env pins, vault-core apply line),
DIST-1a/1b (vault serves APK + agent) — all reviewed PASS and merged.
**rc18 follow-ups:** MAP-DRIFT-1 (above); D16 Android UI (rc19); D16c
nits: test for the watcher retry loop (transient failure retried on the
next tick), log a transient apply failure once per streak instead of
every poll, log a line when VS_WATCH_FUNCTIONS_ONLY is set; conftest-wide
refusal of oracle.http_fetch with an opt-out for the oracle unit tests;
webhook boot line witness test; demo core_apply generation bumps only
when core keys change.

**Before v0.1.0 (ongoing):** release notes, user device checks,
verify-stack 10 h flake, Android follow-ups (PC remove twin, onboarding
saves id; now ANDROID-GAPS-1 in the audit list), D7 measurement on `:443`
(TLS cap TODO in WORKPACKAGES), failed jobs Subnautica/Timberborn/Hogwarts
Legacy (measure live on the next run).
**Failed-jobs measurement closed (2026-11-01, read-only prod DB):** the
three `error` jobs (Hogwarts Legacy: 4 h timeout; Timberborn: 649 and
Subnautica: 9955 "requests failed unexpectedly") all ran on 2026-10-04/05,
before CORE-FIX-4 (pooled edge + cap). Every later prefill of the three
ended `done` (last: Hogwarts and Timberborn 2026-10-31, Subnautica
2026-11-01); no prefill job of any app ended `error` since 2026-10-16.
**HIT-PATH-1 data point (2026-11-01, prod access log):** two clients, 38
min, 106.7 GB all HIT, 18 active minutes: 790 Mbit/s average, p95 1078
Mbit/s per minute (both clients together), request_time p95 0.42 s; 0x
503, 58 MISS with connect time <= 0.04 s. Still missing for HIT-PATH-1:
iperf3 LAN baseline and nginx counters during a hit. D7 `:443` and
CAP-503-LOOP-1 need a MISS-heavy download over `:443` (operator).

**rc19 Downloads block (Jan's yes, 2026-10-15):**
- METRIC-AUDIT: header "Current speed" (22.3 MB/s) vs the active job's own
  rate (4.0 MB/s) and "Loaded" growing faster than the job's bytes (+6.9 GB
  vs 1.8 GB); "Active clients 0" while Demon is "Connected, last active 2 min
  ago" (different windows); hit rate 0% in the header vs 94% for the runner
  on the Clients page (different scopes, not labelled). Measure against the
  event log on prod (`dev.sh diag`, read-only), then fix or label.
- TILE-INTERNET: eighth Downloads tile "Loaded from the internet" (bytes
  that missed the cache, runner included) so the grid is 2x4 and Loaded =
  internet + saved can be checked. Check first whether `server_summary`
  already exposes the all-scope miss bytes.
- GRAPH-ZOOM: 24 h graph is flat when all traffic fell into the last half
  hour (linear scale to the peak, 5-minute buckets). Add 1 h and 6 h ranges,
  trim the X axis to the span with data, fill under the line. No API change;
  a 1-minute bucket tier is a separate decision.
- GRAPH-LIVE (Jan, 2026-10-15): Steam-like live graph, 5 s points for the
  first minute then coarser; design in docs/handover/rc19-run-plan.md
  (in-memory live tier, faster log tail only while someone watches).
- DIAG-SESSION: why downloads are far below LAN speed. Separate the miss
  path (throttled by VAULT_UPSTREAM_RATE=8m, internet) from the hit path
  (cache disk on HDDs + LAN). LAN baseline with `diag net iperf3`, hit-path
  read of an already cached game, pool read throughput (fio/iostat may be
  missing in the diag container: Antrag), nginx connections and caps, miss
  counter-test only via `dev.sh prod rate` with Jan's yes per step. Result
  as an inbox note.

- ID-AUDIT (Jan, 2026-10-15): find out why Steam IDs still show where a
  game name belongs: Clients page "Loaded recently: App 1465470 / App
  3419430", Downloads job card "job #111 · appid 1962700". Reading the code:
  the UI falls back to `App <id>` whenever the `apps` table has no name for
  the id (api/vault_api/traffic.py `app_names`; web: clients-page.js:95,
  library.js:222/867/994, game-status.js:218, owned-library.js:165,
  depot-presentation.js:76). Hypotheses: apps seen only in cache traffic
  (not in the synced library, or tool/runtime apps like 3419430) never get a
  name; the name lookup (oracle/relay) is not run for traffic-only ids.
  Audit: list which ids on prod lack a name and why, then resolve names for
  traffic-seen ids (metadata-only lookup, same oracle rules) and decide
  whether the technical "appid" on job cards stays (it is a deliberate
  detail line).

- LIB-SORT (Jan, 2026-10-15; decided): the Library has filters but no sort
  control. Options: A-Z / Z-A, size, state (cached/installed), last cached
  or updated (job history), ascending/descending, and "last played" ONLY
  while the privacy setting `relay_expose_last_played` is on (off by
  default, shared-household decision in config.py). "Newly bought" is
  dropped (Steam has no purchase date). Persist the choice per browser like
  the view switch. Same screenshot: "APP 1716750" / "APP 3990420" cards
  without a name (ID-AUDIT).

- NOT-OWNED-1 (Jan, 2026-10-15, SteamVR 250820 "failed"): job log ends with
  "Prefilled 0 apps ... SteamPrefill did not consider this app - is it owned
  by the logged-in account? Depot mapping and manifest state were NOT
  touched." Same class as 228980 (API-FIX-4): the Demon agent reports it as
  installed, the scheduler or miss-trigger enqueues it, SteamPrefill cannot
  prefill an app the account does not own, the job ends `error`, the Library
  shows "Failed" + Retry. SteamVR is not in `tool_apps.py`. Weg A: add
  250820 to the fixed list (one entry, same review path). Weg B (better):
  make "SteamPrefill did not consider this app" a distinct outcome
  (`not_owned`), shown as "Not available to prefill (not owned)" instead of
  Failed, no Retry, and excluded from scheduler/miss-trigger/"update all"
  until the library sync says it is owned; keeps working for the next such
  app without a code change. Recommend B, and A as the seed. Verify first
  that 250820 is really absent from the owned list (Library header says
  437 owned vs 442 in All, so 5 cards are installed-but-not-owned). Open
  question from Jan: it was installed via Steam on Demon, so why "not
  owned"? Candidates: Demon's Steam account differs from the vault's Steam
  ID; SteamPrefill only considers app types it can prefill (tools such as
  SteamVR may not be listed in its owned set); no free license on the vault
  account. Jan confirmed 2026-10-15: Demon and the vault use the SAME
  Steam account, so the account candidate is out; most likely SteamPrefill
  skips tool-type apps (or there is no license entry). Decision: Weg B
  (distinct `not_owned` outcome) plus 250820 as the seed entry. Still
  verify the cause with one read of the SteamPrefill owned list / library
  sync entry for 250820 while implementing.

**UI polish (Jan, 2026-10-15; later, not scheduled yet):** (1) Clients page
and the "Add a device" sheet look busy: the same "Anyone who sees this can
control your hangar" warning repeats in four sections, many equally weighted
buttons, no clear hierarchy. Verify with static HTML mockups (2 variants,
real theme.css, demo data) BEFORE implementing. (2) After 0.1.0 closes: one
full UI pass over spacing and the features added since rc10, so they read as
one design.

**After v0.1.0:** D8 (incl. rate window in Settings, may fold into D16),
D1, D3 (incl. device/account note per game), D2, D4, D5, D6.

## Suggested order

**Superseded (2026-10-16)** by "Release plan (user decisions 2026-10-16)"
near the top of this file; kept for the record. Items 1, 3 and 5 are
done (DOCS-FIX-3, D1, D7 apart from the `:443` measurement); D2/D3 are
v0.6.0 and v0.7.0, D8 is v0.8.0 (re-cut 2026-12-27, ADR-0029 amendment).

1. DOCS-FIX-3 lands before `v0.1.0` (it is in item 13 B).
2. Write the ADR drafts for D1, D2 and D3, review them, and settle the
   open questions with the user.
3. D1 first: it is the widest benefit, and the production measurement is
   cheap.
4. D2, then D3 on top of it.
5. D7 BEFORE the `v0.1.0` tag (user decision 2026-10-04, superseding the
   earlier "after the tag"; ADR-0021, CORE-FIX-4a..4d); D8 after the tag.
   D7 is the only item with a measured harm on the production line.

## D23: LIBRARY-META-1, durable app metadata and library filters (after rc19)

User request 2026-10-15 (Weg A, scope decided): store the card data of D19-1c
long term, fill it overnight, and filter the library by category, genre and
rating. Not in rc19; builds on D19, D21 and D22.

Scope: **every app the vault knows**, not the Steam ownership list. Known =
cached games, apps in `depot_app_map`, apps with job history, apps whose card
was opened. No relay key and no ownership data are needed, so no SteamID goes
anywhere; the set of appids sent is the same kind the oracle poll sends today
plus the browsed ones.

Design (proposed):
- Durable table keyed by appid (columns, not a JSON blob, so filters can use
  indexes): category flags (single-player, multiplayer, co-op, VR), genre
  ids, review percentage and score, release year, plus text columns for
  description, developer and date; `fetched_at`, `source`, per-appid failure
  count and next-try time. Refresh every ~30 days or on demand. Kept apart
  from `depot_app_map` (expected/observed rule of D19 stays).
- Stage 1 (oracle only, no new host): nightly job in the schedule window
  fills flags, genres and rating for all known apps, ~1 app per 2 s,
  resumable, backoff on 429 or errors; this alone powers the filters.
- Stage 2 (store, `VAULT_STORE_DETAILS`): description, developer and date on
  card open as in D19-1c; a nightly store fill for all known apps is a
  separate explicit switch and follows the privacy mode of D22.
- API: filter and sort parameters on the library list (category, genre,
  minimum rating, release year range), indexes, migration; unknown metadata
  never excludes an app silently (an "unknown" bucket).
- Web: filter chips and a rating sort on the Library view; Android follows.
- Privacy: the nightly bulk sends all known appids at once to a third party,
  more than browsing does; the D21 inventory and the D22 mode table must list
  it. `strict` runs nothing; failure direction for every store comes before
  the coder brief (LEARNINGS).

Packages: **LIBRARY-META-1a (api)** table, migration, nightly oracle job,
tests; **LIBRARY-META-1b (api)** filter and sort parameters; **LIBRARY-META-1c
(web)** chips and sort; **LIBRARY-META-1d (api)** optional store night fill
after D22 (decided 2026-12-27, Q30-3 Weg B: own store requests at night, only in
the level Full details, no separate switch; `docs/planning/v0.3.0.md`, 3.5).

**Window decoupling, LIB-META-WINDOW-1 (api, rc20; user decision
2026-10-16, Weg B).** As built in rc19 the nightly `library_meta` job runs
only inside the download schedule window and otherwise skips with
`no-window`; with `VAULT_SCHEDULE_WINDOW=off` it never runs, so the library
filters stay empty. Decision: run it independent of the download window,
once per night, like the always-on update check (UPD-5). It still sends
metadata queries only (no downloads) and stays behind its own switch and
the privacy rules above. State: done in rc20 (no window check; at most one
finished pass per calendar day, own switch and oracle switch unchanged).

## D24: BOOT-RATE-1, rate window at vault-core boot (core, rc20)

Found 2026-10-15 in the A-20261015-01 check; scheduled by user decision
2026-10-16. At start vault-core renders its nginx config with the shipped
default rate window 03:00-07:00 and keeps it for a few seconds, until
settings generation 1 is applied. A restart between 03:00 and 07:00 so
runs unthrottled for those seconds, whatever the operator's settings say.
Fix: at boot read the core settings file if it is present and render from
it; if it is missing or unreadable, start on the throttled side until the
first generation is applied (fail towards the cap, never away from it).
Tests: boot render with and without the settings file, inside and outside
the default window. Depends on D16c (core settings file). State: done in
rc20 (generation 0 boots on window `off`, `vs_boot_throttle`).

## D25: TSNET-1, embedded tailscale (requirement A6)

From the old post-v1 backlog in `docs/WORKPACKAGES.md` (2026-08-09). Embed
tailscale (`tsnet`) so the app's "homecall" reaches the hangar from
outside the house without a separate VPN setup (requirement A6 also names
Twingate and a public domain as connectivity profiles). Needs an ADR (auth
key handling, which component joins the tailnet, interplay with the
egress lock). Dependencies: none scheduled. State: later, unscheduled.

## D26: NOTIFY-CURSOR-1, server-side notification cursor

From the old post-v1 backlog in `docs/WORKPACKAGES.md` (2026-08-09). The
read state of notifications lives per browser and per app today; a
server-side cursor (per device or per key, see D5 and D29) keeps it in
step across devices. Needs an API addition and a schema change.
Dependencies: D5 or D29 for a per-device identity. State: later,
unscheduled.

## D27: DEPOT-GRACE-1, per-depot grace windows

From the old post-v1 backlog in `docs/WORKPACKAGES.md` (2026-08-09).
Garbage collection uses one grace period for every depot; allow a grace
window per depot (or per app), so for example a large, rarely played game
is kept longer. Touches GC, the API and the Settings UI. Dependencies:
none. State: later, unscheduled.

## D28: CLIENT-NAME-MAC-1, client names that survive DHCP changes

**Decided 2026-12-27 (Q40-7, Weg A):** the name hangs on the agent's own id, not
on the MAC address; no hardware number is stored. The design below is replaced by
`docs/planning/v0.4.0-v0.5.0.md`, 3.4.

User wish 2026-10-14 (D15 names: "by MAC where the vault can learn it").
The agent reports its MAC address(es) in the report payload (optional
field; old servers and old agents keep working, as in AGENT-ADDR-1).
vault-api accepts `key_type = "mac"`, which is reserved today and answered
with 422 (`api/vault_api/client_names.py`), and resolves a name by MAC
before IP, so a named PC keeps its name after a DHCP change. Agentless
clients stay IP-keyed. Pairs well with the installer and the v0.4.0 agent
work (agent reports its OS). Dependencies: an agent release. Schedule:
after rc20. State: open.

## D29: PAIR-2, proper device pairing

User decision 2026-10-04 (follows PAIR-1); the user agreed to build the
pairing ways one after the other ("Die wege nacheinander klingen gut",
2026-10-04). Until the audit of 2026-10-16 this item had no roadmap entry
and was labelled "D9 PAIR-2" in `docs/PROJECT_PLAN.md`, which clashed with
D9 TOOL-APPS-2 here. Scope: short-lived pairing codes (the web UI shows a
code or QR valid for minutes, the device trades it for its own key) and
one named, revocable key per device, so removing a phone or PC revokes
only its key; the `steamhangar://pair` URI gets a `v=2` with a code
instead of a key. Dependencies: D5 (named, scoped keys); D6's desktop
client builds on it. Needs an ADR. State: open, unscheduled.

## Audit 2026-10-16: open follow-ups

Found when the orchestrator went through all past sessions on 2026-10-16.
Each one's version slot is decided ("Release plan (user decisions
2026-10-16)" at the top of this file); its behaviour is not: each needs a
brief (and the user's go where it changes behaviour) before any code. In
`docs/PROJECT_PLAN.md` most appear as unchecked boxes in their version's
block; VERIFY-SPEED-TEXT-1 and QUEUE-KBD-KEEP are text inside DOWNLOADS-1,
and VERIFY-COLD-1 is prose in the Sunday-test box of the rc19.3 block.

- **DUAL-STACK-1 (operator):** AAAA check and stepwise cap raise after the
  line change, see D4.
- **ANDROID-GAPS-1 (app):** "Remove PC" is missing (`VaultApiClient.kt` has
  no `DELETE /v1/clients`), onboarding does not store the SteamID, client
  rename and Delete history are missing in the app. The rc17 follow-ups
  ("app parity gaps") and "Before v0.1.0" list parts of this; this entry
  is the single record.
- **APP-NIGHT-GOLDEN-1 (app, CI): closed 2026-10-31, works as designed.**
  The night golden is byte-identical to the day golden because the app is
  single-dark-theme on purpose; the identical shot is the guard (see the
  rc21 block in `docs/PROJECT_PLAN.md`).
- **CAP-503-LOOP-1 (measurement):** on 2026-10-10, with the 4m upstream
  rate and the global cap 16 on `:80` combined, vault-core rejected about
  14k-21k requests per minute with 503 and the clients retried at once;
  the rate was raised to 8m afterwards. Open: does the loop still occur at
  the current rate. See `docs/LEARNINGS.md` (production rollout) and
  ADR-0021 "Consequences and honest limits".
- **VERIFY-COLD-1 (operator):** a verify over many games on cold data runs
  against the single nginx worker. Keep the verify window off until the
  worker tuning (ADR-0027 Sunday test) decides. Decided 2026-10-18 (user):
  the verify window goes back on once `VAULT_NGINX_AIO=threads` is active
  on production (AIO-DEFAULT-1). The devbox watches the first verify run
  (heartbeat probe, disk, duration).
- **UI-COLD-CACHED-1 (web/api, check):** during cold run 1 (2026-10-18,
  right after `drop_caches`) the operator saw no game marked as cached,
  although every request was a HIT. Likely mechanism: the API's depot walk
  (`api/vault_api/sizes.py` `SizeCache`, 60 s TTL) is very slow on a cold
  dentry cache while the disks serve a download. WEB-FIX-20.2 (rc20.2)
  added loading states instead of "Cached 0" after a slow first fetch,
  which may already cover it. Check on rc20.2: `drop_caches`, then open
  Library during a download; also look at the walk duration.
  Done in rc21 (2026-10-18): stale-while-revalidate in `SizeCache`, walk
  duration logged at INFO ("Depot size walk ... took X s"); read that line
  in the next cold test.
- **TP-REPORT-2 (tools, nits):** `core/tools/throughput-report.py`
  - The heartbeat section shows `request_time` 0.0 ms even when an outside
    probe waits 2-7 s. The wait happens before nginx accepts the request,
    so the log cannot see it. The report should say so, or measure from
    outside.
  - The "requests above the size floor" count looks inconsistent: run 1
    had 388 of 29,854 above 256 KB while the bytes_sent p50 was 182 KB
    and the p90 1 MB. Check how the floor is applied.
- **BASELINE-SPREAD-1 (measurement, knowledge):** the two cold baselines
  of 2026-10-18 differed by 42 % (16 min 09 s vs 11 min 23 s), with the
  same eviction and the same client. The two AIO runs differed by 1.4 %.
  Cause unknown (ZFS metadata or prefetch state, other host load). Repeat
  baselines in future tuning tests; one baseline is not enough.
- **CAP-503-FIX-1 (core/runner, measured 2026-11-01; decided Weg A, rc23):**
  a Steam client and the prefill runner share the global MISS cap (16);
  under contention the runner (SteamPrefill, 8 threads) retries rejected
  chunks without backoff: ~37,000 503s per minute against ~550 200s, and
  the PC got 6,688 503s in the same minute (39 Mbit/s instead of ~150
  alone). Options: Weg A client priority: the API pauses or throttles the
  runner while a client MISS is seen (client_traffic) and resumes after an
  idle gap; Weg B reserve cap slots for clients (separate `limit_conn` zone
  for the runner address, e.g. runner <= cap/2); Weg C slow the retry loop
  in the core (`limit_req` / delayed 503 for the runner address). Rec.:
  Weg B (core-only, small) plus Weg A later if needed.
  **Decision (operator, 2026-11-01): Weg A, client priority, in rc23.**
  The API pauses (or holds) the runner while client MISS traffic is seen
  and resumes it after an idle gap; must not lose the job's progress and
  must show the reason in the Downloads UI (web + app twin).
  **CAP-503-FIX-1a done 2026-11-21 (api, schema v34, ADR-0016 addendum):**
  a controller holds the runner while client MISS >= 512 KiB/s is seen
  (live tier) and resumes after a 120 s idle gap (constants, no env var);
  `jobs.pause_reason` (NULL = manual, never auto-resumed),
  `jobs.client_override`, `GET /v1/client-priority`; live-ring runner
  markers are token-checked. Operator decisions 2026-11-21: **a manual
  Resume during a hold overrides it for that job (Weg B)** until the job
  ends or is paused manually, also across later holds; **queued GC jobs
  wait during a hold (Weg A)**, an explicit Resume of a GC job overrides
  like any job. Known limits (README, addendum): a device behind the
  runner's address gets no priority; a runner whose marker is lost while
  another runner window exists pauses itself about every 2 min.
  Mutation checks could not run (auto mode blocked them for coder and
  reviewer); the guards were judged by reading, unpinned: threshold value
  beyond the 60-602 KiB/s band, live-mark eviction and pruning.
  **CAP-503-FIX-1b (web + app, rc23 wave 2):** show the hold in Downloads:
  a held/client-paused job and every queued job while holding name the
  device(s) and the resume time; an overridden job reads "runs alongside
  <device> by your choice"; `restored` (after a restart, no device seen
  yet) must not claim a sighting; twin pins web <-> Android.
  **Demo hold decided by orchestrator (RC23-AUTONOMOUS, operator may
  revise), 2026-11-21:** Weg A, the demo's client-priority hold ends by
  itself after a few job polls; while it holds, new demo downloads and GC
  jobs stay queued (Resume overrides), then the queue drains (Weg B would
  have ended the hold at the first enqueue).
- **APP-EXPERT-SWITCH-1 (android, operator 2026-11-01, screenshot; rc23):**
  the "Show expert settings" switch at the bottom of Settings > About
  needs a rework: in the off state the dark track and thumb read as
  disabled, and the switch sits on the About tab below the disclaimer.
  Design pass (state contrast like the app's other switches, placement);
  check the web twin.
- **PROXY-VERSION-1 (api + app/web, seen 2026-11-01 on rc22; candidate):**
  About lists vault-proxy as "Version — · commit —" although the image
  carries `VAULT_BUILD_VERSION` and the OCI version label; `about.py`
  reports the proxy without a version by design. Either report it (the
  proxy's own version endpoint or the release components) or hide the
  version line for components that do not report one.
  **Decision (operator, 2026-11-21 evening): Weg A, report the proxy's
  version, rc23** (api change with its own ADR-0016 addendum).
  **Done 2026-11-21 (PROXY-VERSION-1, -NITS-1):** the proxy's tinyproxy
  `ErrorFile 403` page carries a build marker, the about probe reads it.
  Candidate **PROXY-VERSION-CHECK-1**: compare the proxy's version with
  vault-api's (mismatch -> Check), like vault-core. Nit: re-wrap the long
  line in `api/README.md` "Component versions" (~6729).
  **Done 2026-12-25** (rc24, with ABOUT-CORE-RETAG-1, review PASS): web and
  Android compare the proxy; a core or proxy build equal to
  `release.components.server` counts as up to date. First live proof: a
  release with an unchanged server component. Nits left (**ABOUT-NITS-1**):
  core's mismatch note says "restart it" although only recreating picks up
  a new image; no test pins the Android `AboutNote` to `R.string` mapping;
  no About-level test for an rc image retagged in the final release; a short
  and a full form of the same commit read as "Check" (CI bakes full SHAs).
- **APP-DL-CARD-1 (android, operator 2026-11-01, screenshot; rc23 by operator decision 2026-11-01):** **done 2026-11-21/22** (review FAIL -> fixes -> re-check PASS; web + Android same order: title + status pill, figures bold in mono, notes behind a rule, actions with Cancel as danger button; job card goldens `downloads_job_card_*` new). The
  Downloads page's active-job card ("Breathedge, job #266 ... 0 MB/s · 0
  GB loaded so far", Pause/Cancel) looks unpolished next to the
  throughput card; needs a design pass (layout, spacing, hierarchy).
- **APP-DL-STATS-1 (android, operator 2026-11-01, screenshot; rc23 by operator decision 2026-11-01):** while
  the runner prefilled at 13.2 MB/s (live chart, "highest 19.0 MB/s"), the
  same page showed the active card "0 MB/s · 0 GB loaded so far", "Avg
  while loading —", "Peak 0 MB/s", Served 0 GB, From internet 0 GB, Hit
  rate "—", although `server_traffic` held 4.2 GB `miss_bytes` in that
  hour. Also "highest 19.0 MB/s" above "Limit 16 MB/s" needs an
  explanation (MB vs MiB, sampling). Check web vs app first (twin), then
  the API feeds behind the cards.
  **Twin check 2026-11-21:** no divergence; web and Android read the same
  feeds (`/v1/throughput?range=1h` summary + `jobs[]`, merged with
  `/v1/throughput/live`), same fields, same 1024 base. **Root cause:** the
  tiles and the job card read the swept tiers (event sweep every 5 min +
  scheduler tick, plus the live view's 30 s summary cache) while the graph
  and "Loading now" read the live ring; in a job's first minutes every
  swept figure is 0, and the card speed stays diluted over a window that
  started before the job (GRAPH-RECENT-1 kept summary tiles swept on
  purpose). Prod data for job #266 confirms the bytes arrived later.
  "highest" vs "Limit": same unit; a graph point averages all served bytes
  (hits included) over 5/15/60 s, the cap applies to MISS over minutes;
  the caption now names the point's period and an explanatory note
  (wp/app-dl-stats-1).
  **Open decision DL-STATS-ZERO (operator):** Weg A (rec.) the API
  stitches the live ring since the last sweep into summary and job figures
  like `/series` `prefer_ring` does (api freeze exception, ADR-0016
  addendum, reverses the GRAPH-RECENT-1 rule; per-depot bytes kept in the
  ring); Weg B client only: card speed from the live runner row in
  `loading_sources`, swept figures labelled "as of the last log read N min
  ago" or hidden while loading; Weg C shorter prod sweep interval
  (`VAULT_EVENT_SWEEP_INTERVAL_MINUTES=1`, Antrag), combinable.
  **Decided (operator, 2026-11-21): Weg A, in rc23** as **APP-DL-STATS-1b**
  (api + web/Android follow-ups, api freeze exception with an ADR-0016
  addendum, ADR-0025 note that summary tiles and job figures now include
  the unswept ring span). APP-DL-STATS-1 counts as done for RC23-HOLD only
  with 1b on `main`.
  **APP-DL-STATS-1 + 1b done 2026-11-21** (caption part review PASS +
  re-check PASS; 1b review PASS + re-check PASS; job "so far" decides per
  job on its own depot bytes, never below swept-only). Built as: `traffic_stitch.py`,
  per bucket the swept row or the ring total stands (larger wins), swept
  figures read in one SQLite snapshot, ring per-depot store capped at
  4096 entries (incomplete buckets keep the swept value), no contract
  change. Decided by orchestrator (RC23-AUTONOMOUS), operator may revise:
  every range is stitched (7d/30d/all too); bytes only (request counts,
  hit_rate, active_clients stay swept); job speed is the ring's current
  window on the counted depots; `miss_bytes_per_second` stays swept;
  clients unchanged (live view keeps its 30 s summary cache, so tiles may
  lag "Loading now" by up to 30 s; candidate DL-STATS-CACHE-1 if wanted).
- **APP-EXPERT-SWITCH-1 placement decided (operator, 2026-11-21): Weg A**,
  the switch stays on the About tab (before the disclaimer), like the web's
  narrow layout.
  **APP-EXPERT-SWITCH-1 done 2026-11-21** (review PASS + re-check PASS):
  shared switch off edge `--line-strong` (3.83:1 on bg), Android row before
  the disclaimer as one switch node with 48 dp minimum height, web
  disclaimer is the About panel's last line and the label text toggles too.
  Stale `settings-1400` golden: re-record in the wave-2 goldens round.
- **RC23-AUTONOMOUS (operator, 2026-11-21 evening):** while the operator is
  away the orchestrator (1) tags `v0.1.0-rc23` itself once all six 11-01
  packages (incl. APP-DL-STATS-1b, APP-DL-CARD-1) are on `main` and tests,
  `dev.sh verify`, branch CI and goldens are green; (2) files the rc23
  rollout Antrag itself (read_only services, schema v34); (3) settles new
  small, reversible Weg A/B questions with its recommendation, recorded
  here as "decided by orchestrator, operator may revise"; plan deviations
  and prod topics still stop for the operator.
- **OUTPUT-TRIM-TAP-1 (dev tooling, found 2026-11-01):** the DEV-MODS-1
  output-trim mod omitted only 596 of 13,520 lines of `dev.sh test-web`
  (node TAP) and gave no file hint, so the harness still persisted 528 KB.
  Candidate: for TAP output keep the summary plus every `not ok` block and
  drop `ok` lines with their YAML blocks; name the full-output file.
  **Done 2026-11-21 (rc23), output-trim 0.2.0:** OUTPUT-TRIM-TAP-1 (TAP),
  follow-up **OUTPUT-TRIM-2** (found in the package: node 24 prints the
  `spec` reporter even when redirected, so `dev.sh test-web` is spec now;
  output over ~30 KB reaches the hook already cut with
  `persistedOutputPath`, now read back for every format; a non-zero exit
  returns core's result untouched, because core 2.1.319 refused the old
  `{isError, result: string}` answer and the long failing command lost
  all output) and **OUTPUT-TRIM-NITS-1** (review: unreadable or still
  oversized read-back leaves core's result alone, `yamlEnd` stops at a
  dedent, version 0.2.0). Measured: passing test-web 2,293 lines -> 9.
  **OUTPUT-TRIM-LIVE-1 done 2026-11-21** (after Antrag A-20261121-02):
  the live mod is 0.2.0; `seq 1 40000` trims to head/tail with footer
  "40000 lines" and a complete file (read-back of the `tool-results`
  path works); `seq 1 40000; exit 3` shows "Exit code 3" and core's
  ~30 KB cut output, no `tool_use_error`; passing `dev.sh test-web`
  (2285/0) is 9 lines inline, file complete. The kept file is **not**
  stdout only: core already interleaves stderr into stdout in run order,
  so the mod's `--- stderr ---` section only applies when core reports
  stderr separately. Follow-up **OUTPUT-TRIM-FAIL-1** (open, low): a long
  failing command still puts ~30 KB into context (core refused the old
  error answer); find an answer shape core accepts for non-zero exits,
  or document the limit. **Done 2026-12-25** (output-trim 0.3.0, review
  PASS, findings fixed): the mod trims the errored result row in
  `session.append` and leaves `is_error` alone. Core 2.1.352 itself now
  cuts a failing command to ~10 KB, so only failures over 200 lines are
  trimmed in practice. **OUTPUT-TRIM-LIVE-2** passed 2026-12-25 (five
  cases, main session and subagent). Nits left
  (**OUTPUT-TRIM-NITS-2**): when core's cut falls inside a nested suite, a
  later failure may be listed under a suite from before the cut; in
  `trim.ts` the "TAP: what a line is" comment sits above `CORE_CUT` instead
  of the TAP patterns. Nit: TAP drops `#` comments (a failing test's
  console output) while spec keeps them (documented).
  Test nits (OUTPUT-TRIM-NITS-1 re-review): the test "read back but not
  shorter" (`tests/output-trim.test.ts`, ~450) passes only through the
  size check because its trailing newline makes `trimText` 1 byte
  shorter (drop the `+ '\n'`); the stderr part of the size check
  (`register.ts` ~101) has no test.
- **DEVSH-VERIFY-ARGS-1 (operator dev.sh, found 2026-11-01):** `dev.sh
  verify <bad id>` stops the dev stack before verify-stack.sh rejects the
  argument (exit 2). Candidate: validate the section list before stopping
  (Antrag when convenient; the dev stack needs `dev.sh up` afterwards).
- **HIT-PATH-1 (measurement):** the server-to-client HIT throughput (~91
  Mbit/s seen) has only an idle baseline. Partly answered 2026-10-18:
  with AIO the hit path reached 726-741 Mbit/s average and about 940 Mbit/s
  p95, both cold and warm (link-limited); without AIO, cold hits stopped at
  109-154 Mbit/s. Missing: iperf3 LAN baseline,
  nginx counters during a hit, and the hit-path read of an already cached
  game (DIAG-SESSION in the rc19 block).
- **VERSION-HEALTH-1 (api):** `/v1/health` returns only a status and
  `/v1/about` needs the key, so rollout checks could not read version and
  schema. Candidate: a startup log line with version and schema, or the
  version in `/v1/health`.
- **VERIFY-SPEED-TEXT-1 (web, candidate for DOWNLOADS-1):** while
  Verifying, a job shows "Speed not measured yet". Undecided: more honest
  wording, or show the total speed.
- **QUEUE-KBD-KEEP (web, DOWNLOADS-1):** `web/js/lib/queue-reorder.js`
  already moves a focused row with ArrowUp/ArrowDown. DOWNLOADS-1 must keep
  that path when it drops the arrow buttons; it is not a new follow-up.
- **NITS-AUDIT-1 (small, rc22):**
  - dead code `packagesAriaText` (app `ContentGroups.kt`; removed in
    NITS-APP-1);
  - web test that "Update now" in the group sheet sends the package ids
    (`web/tests/game-detail-sheet-update.test.js`);
  - optional origin check in `isVaultReturnTo` (D11 review);
  - GameHangar logo and header briefing task for D18;
  - web `api.js` has no client-side request timeout;
  - Android tablet/foldable layout (WindowSizeClass) is unplanned;
  - TalkBack group semantics are unverified;
  - `DownloadsStatsLiveTest` has a trivial last assertion (replaced in
    NITS-APP-1: the re-entered live range holds the re-fetched summary);
  - AGENT-FIX-2 follow-up: registry lookup in the Go agent itself;
  - CI-FIX-3 follow-up: pin the APK signing certificate fingerprint in CI
    (done in rc22 as CI-SIGN-PIN-1: pin in `app/signing-cert.sha256`;
    operator steps for a first fill or a deliberate key change in
    app/README.md "Pinned release certificate"; RELEASE-NOTES-1 should
    mention that a release now fails on a foreign signing key);
  - `analyze.ps1` log format gap;
  - Hogwarts Legacy was missing next to Subnautica/Timberborn in the
    failed-jobs measurement note (added in "Before v0.1.0" above).

## Audit 2026-11-20: findings

On 2026-11-20 a full read-only audit ran against `main` @ 94a77cb: web UI
design (D-1..D-16), cleanup (C-1..C-29, U-1..U-9), security (S-1..S-9),
one full test run (T-1) and a cross-check that tried to refute every
finding (0 dropped, 9 with a changed severity). The German analysis files
stay outside the repo (`.design/`, `.aufraeumen/`, `.audit/`, gitignored);
this section is the repo record. Severity is the one after the
cross-check (T-1 was not cross-checked); effort S < 1 h, M 1-3 h,
L > 3 h; file:line as of 94a77cb. No secrets in the tree or the history
(1110 commits).

Order (operator decision 2026-11-21, Weg A of the audit summary): wave 0
the red-CI fix alone, wave 1 small packages, wave 2 M packages, then the
wave 3 decisions (answered 2026-11-21, see "Wave 3" below) and the nit
packages that cover every low finding. `api/`, `core/` and `dns/` stay
under the ADR-0016 freeze until the `v0.1.0` final tag, but every audit
finding is excepted (addendum 2026-11-21); "(freeze)" below only marks
that a nit touches a frozen path and rides on that exception. Design
packages that change pixels re-record the web
goldens through the `wp/<name>-goldens` path.

### Status 2026-11-21 (end of the second fix session)

Merged to `main` with green gates (test-api, test-go, test-web, test-core,
verify) and CI, first session: CI-CLOCK-1, AUDIT-DOCS-1, AUDIT-DECISIONS-1,
GO-LINE-1 (with ROLLOUT-DOC-1, README-KEYS-1), APP-AUDIT-1 (PERSONA-LOAD-1,
BACKOFF-DEAD-1), CONTRAST-1 (LINE-CONTRAST-1, GLYPH-CONTRAST-1),
ACTIVE-STATUS-1, NITS-AUDIT-API-1 (with CLOCK-SEAM-1), AGENT-RC8-COMPAT-1,
NITS-AUDIT-OPS-1, SEC-HARDEN-1, PILL-TONE-1, FONT-FLOOR-1, TM-CROSS-SITE-1,
NGINX-DUP-1, NITS-AUDIT-APP-1 with VERIFY-ALL-LABEL-1, AUDIT-STATUS-1.
Second session: CI-NIGHTLY-1 (found 2026-11-21: the nightly
`deploy / verify-stack` full run was red since 2026-11-16 because newer
Docker on the runner prints the zero `GlobalIPv6Address` as `invalid IP`;
the runner run of the fix was 656/0 — closes for good with the first green
nightly on `main`), DESIGN-NITS-1 (D-5, D-8..D-13, D-15, D-16; decided in
its review: **D15-TAB-ORDER** Weg A, the toolbar DOM is search, tools,
chips), ANDROID-INSTALLED-WORDING-1 with ANDROID-INSTALLED-NITS-1 (decided
2026-11-21: align Android now; detail line "Installed on", TalkBack twin of
the web aria fragment), OLD-SERVER-FALLBACK-1, STATUS-ICON-TEST-HELPERS-1
(the C-19 arrow helpers), NEUTRAL-RAMP-1 (Weg B; launcher icon background
included, operator 2026-11-21), NITS-AUDIT-WEB-1, AUDIT-STATUS-2/-3.
Finishing in the last integration round (one web + Android goldens round):
DESIGN-MD-1 (DESIGN.md, DESKTOP-FONT-1 and ACCENT-ROLES-1 Weg A),
**WEIGHTS-1** (decided 2026-11-21: font weights 400/500/700 only, web and
Android, pinned), **ANDROID-SHEET-BG-1** (found 2026-11-21 in the
NEUTRAL-RAMP-1 goldens: material3 1.3 slots `surfaceContainer*`, inverse,
scrim and others stayed on the baseline palette, e.g. the detail sheet on
`#1D1B20`; all 36 slots now map to `VaultColors`; decided 2026-11-21: the
bottom bar, cards, filter chips, menus, switch, sheets, dialogs and
snackbar are exact web twins, and the selected-chip count is accent on
both sides, which also lifts the web count from 4.29:1 to 7.97:1),
DOC-LINES-CHECK-1 (C-26: the DOC-DIET-1 proof compares the pinned split
commits), RC23-RELEASE-NOTES-1, SNACKBAR-LIVE-1. Release gate: tag rc23 only once
NEUTRAL-RAMP-1 and DESIGN-MD-1 are on `main` (the notes name both).
Follow-ups recorded 2026-11-21: **SNACKBAR-LIVE-1** (rc23, a11y: every
toast is a polite live region, not only the two Clients toasts);
**ANDROID-TWIN-DETAIL-1** (android; rc24 candidate) for the twin gaps left
outside the decided scope: type roles inside tiles, toast and nav pip (web
`.k` 11px 500, `.v` 24px 500, `.n` 12px; `.toast` 12px padding, 12.5px
text vs Material 16dp / 14sp; pip 15px), menu corners (`--r-l` / `--r-m`
vs Material 4dp), sheet corners (`--r-xl` 26px vs 28dp) and drag-handle
margins, the three-column ClientCard above a 700px list. Not possible with
material3 1.3.1 (nits, rc23): the AlertDialog scrim colour (the platform
dialog window dims it) and a 1px `--line` sheet border that follows the
drag offset (a `modifier` border does not).
Operator items: CRYPTO-DEVICE-1; **TALKBACK-CHECK-1** (device: grid card
and list row of an installed-not-cached game whose status is "Not
cached" speak "Installed on <names>", no second "not cached", and a
Library, Downloads or Detail toast is read once when it appears; reasoned in
the ANDROID-INSTALLED-NITS-1 and SNACKBAR-LIVE-1 reviews, not measured). Open: CORE-LIVE-PARITY-1
(candidate); the rollout Antrag for rc23 must flag the read-only services
for the operator's own compose override.

**RC23-HOLD** (operator decision 2026-11-21 evening, Weg C of A "tag now"
/ B "tag after the next nightly" / C "hold"): the audit filled rc23, but
none of the six packages planned for rc23 on 2026-11-01 was built. rc23
is not tagged until all six are on `main`: APP-DL-STATS-1, APP-DL-CARD-1,
OUTPUT-TRIM-TAP-1, CAP-503-FIX-1 (Weg A, client priority; not covered by
the audit exception, so a change under `api/` or `core/` brings its own
ADR-0016 addendum in the package, like CORE-FIX-2), APP-EXPERT-SWITCH-1, PROXY-VERSION-1 (promoted from candidate to
rc23; Weg A, report the version). Package order: wave 1 CAP-503-FIX-1a (api
+ addendum), PROXY-VERSION-1, OUTPUT-TRIM-TAP-1; wave 2 APP-DL-STATS-1, then
APP-DL-CARD-1, APP-EXPERT-SWITCH-1, CAP-503-FIX-1b (pause reason in the
Downloads UI, web + app); one goldens round, RC23-RELEASE-NOTES-2, tag. The rc23 release notes get a section for them before the tag.
ANDROID-TWIN-DETAIL-1 and CORE-LIVE-PARITY-1 stay rc24 candidates.

**Status 2026-12-25 late (Antraege done, wave 2 started):** all three
Antraege are implemented. rc23 runs in production: images rc23, schema 34,
the new `jobs` columns are there, no ERROR and no `Read-only file system` in
the api and runner logs. `GET /v1/client-priority` answers 401 without a
key, so `holding: false` is not confirmed from the devbox. `gh` reads runs
and logs, `gh run rerun` is refused. output-trim 0.3.0: OUTPUT-TRIM-LIVE-2
passed. Open finding **RC23-FIRST-PREFILL-1**: the first prefill on rc23
(job 354, app 4358690, claimed 8 s after creation) failed with
SteamPrefill's "Timeout connecting to Steam" after 31 s; the seven earlier
failed jobs checked had all connected within 1-2 s. No file system error in
the log, and ~35 min later the runner's network reached the Steam web API and
three login servers. Probably transient, but no prefill has succeeded on
rc23 yet: repeat one, and look at the runner if it fails again.

**Status 2026-12-25 evening (rc24 waves 0 and 1 done):** OUTPUT-TRIM-FAIL-1,
DESIGN-CHECK-1, CAP503-NITS-1, PROXY-VERSION-CHECK-1 (with
ABOUT-CORE-RETAG-1) and CORE-LIVE-PARITY-1 merged in `wp/rc24-wave1`, every
code package after review PASS. Branch CI 51795941868 green; local gates:
test-api 4868 passed, test-go, test-web 2339/0, test-core, `verify lean`
207/0. No golden changed. Next, in a new session: wave 2 with STATE-TRUTH-1
first. Open Antraege: A-20261122-01 (rc23 rollout, approved; the devbox
checks follow it), A-20261225-01 (gh with a read-only token, approved; then
read the logs for CI-NIGHTLY-2), A-20261225-02 (output-trim 0.3.0, filed;
then OUTPUT-TRIM-LIVE-2). Nits collected: OUTPUT-TRIM-NITS-2, CAP503-NITS-2,
ABOUT-NITS-1, CORE-RIG-NITS-1.

**rc24 cut (operator, 2026-12-25).** At most five packages in parallel;
the rc24 tag still needs the operator's yes.
- Wave 0: OUTPUT-TRIM-FAIL-1, DESIGN-CHECK-1 (`/design:check` with browser
  measurement; Playwright is installed, DESIGN-MEASURE-1 is met).
- Wave 1 (parallel to wave 0): CAP503-NITS-1, PROXY-VERSION-CHECK-1 (with
  ABOUT-CORE-RETAG-1), CORE-LIVE-PARITY-1.
- Added by operator decision after DESIGN-CHECK-1: DESIGN-FIX-1a, then -1b,
  and STATE-TRUTH-1, in wave 2. STATE-TRUTH-1 shares `downloads.js` with
  DL-STATS-NITS-1 and CAP503-NAME-1: merge it first.
- Wave 2: DL-STATS-NITS-1, CAP503-NAME-1, DL-CARD-NITS-1 (with
  APP-DL-CARD-SHOT-1).
- Wave 3: ANDROID-TWIN-DETAIL-1a (type roles, toast, nav pip), then -1b
  (menu and sheet corners, handle margins, three-column ClientCard);
  EXPERT-SWITCH-NITS-1.
- Wave 4: one goldens round, RC24-RELEASE-NOTES-1, `verify full`, tag.

Decisions (operator, 2026-12-25):
- **RC24-FREEZE: Weg A.** ADR-0016 exception for exactly the api parts of
  DL-STATS-NITS-1 (covered seconds in the series payload) and CAP503-NAME-1
  (one name resolution); each package brings its addendum.
- **GC-PILL: Weg B.** One line, short label on narrow widths, full text as
  the accessible name (web and Android; DL-CARD-NITS-1).
- **ANDROID-TWIN-DETAIL-1: Weg A**, exact web twins, minus what material3
  1.3.1 cannot do.

Decided (operator, 2026-12-25 evening): STATE-TRUTH-1-ANDROID Weg A,
ETA-ZERO-1 Weg A (ADR-0016 exception for exactly this value), LIVE-COVERED-1
Weg B (leave it), META-PANEL-STALE-1 in rc24. Order of wave 3:
STATE-TRUTH-1-ANDROID, ETA-ZERO-1, META-PANEL-STALE-1 and
EXPERT-SWITCH-NITS-1 in parallel, then ANDROID-TWIN-DETAIL-1a, then -1b.
The options were:
- **STATE-TRUTH-1-ANDROID**: fix the app's false "empty" texts in rc24
  (Weg A, recommended) or later (Weg B).
- **ETA-ZERO-1**: `_with_eta` sends `eta_bytes_per_second=0.0` with source
  `live` for a job that is not running. Weg A (recommended): extend the
  ADR-0016 exception and send null. Weg B: leave it, clients ignore 0.
- **LIVE-COVERED-1**: `GET /v1/throughput/live` divides its running 5 s
  point by the elapsed seconds while the caption says "5 s avg". Weg A: the
  same `covered_seconds` field there (freeze exception, plus one line in
  Android's `liveSeries`). Weg B (recommended): leave it, the error lasts
  at most 5 s.

Findings of DESIGN-FIX-1a, planned into DESIGN-FIX-1b (both older):
the Filters popover closes after every category chip tap (the panel is
rebuilt, `lib/disclosure.js` takes the tap for a click outside); with
Shift+Tab focus can sit under the top bar (`scroll-padding-top`). Not
planned yet (**DESIGN-NITS-2**): onboarding "Skip" and input targets under
44 px; focus behind the bulk bar not measured; between ~480 and 592 px
the Filters popover sits away from its button (`kit.css` ~1084, a lower
container threshold would fix it). DESIGN-FIX-1a **done 2026-12-25** (review
PASS, measured in Chromium); the goldens round must record the new shot
`library-filters-400`.
DESIGN-FIX-1b **done 2026-12-25** (review PASS, web suite 2374/0, measured
in Chromium), including the popover and Shift+Tab findings. No mutation
check of its new tests (denied by the permission check); the reviewer judged
them by reading. Stale web goldens: `clients-1000`, `clients-1400`,
`settings-1000`, `settings-1400`, `downloads-1000`, `kit-400`; re-record
`library-400`, `-1000`, `-1400` and `downloads-delete-400` too (under the
tolerance). Left over:
- **META-PANEL-STALE-1 (web, S, older)**: metadata that arrives by a poll
  does not repaint the Filters popover (`library.js` ~917, ~1652), so it can
  say "no store metadata" until the view is reopened. **Done 2026-12-25**
  (review PASS, checked in Chromium). A half-typed year no longer drops the
  stored one.
- **SERVER-SWITCH-1 (app, S, older; found by reading 2026-12-25, not
  reproduced; rc24 wave 3)**: confirming a pairing link while the Library is
  on screen keeps the old controllers alive (`remember` without a key), so
  the app goes on polling the old server, mixes its games with the new
  server's owned list, and sends the new API key to the old address
  (`MainActivity.kt` ~441 reads the key fresh on each call). **Done
  2026-12-25** (review PASS): address and key are bound per client and
  stored in one write; a saved connection generation replaces the screens on
  a switch. Not checked on a device: rotate with the Library scrolled, then
  pair with another server. Nit (**SERVER-SWITCH-NITS-1**): the three single
  setters in `CredentialStore.kt` have no production caller any more.
- **NOTIFY-SWITCH-1 (app, S, older; found by reading 2026-12-25; version
  open, proposal: first rc after rc24)**: the notification snapshot survives
  a server switch and a disconnect (`NotificationPollWorker.kt` ~92-117), so
  the next background poll compares the new server with the old one and can
  report finished jobs that are not new. Fix: store the server address with
  the snapshot and treat another address as "no snapshot".
- **STATE-TRUTH-NITS-2 (app)**: on a first failure the same error is shown
  and read out two or three times (banner and texts); the change from
  loading to error is not announced (no live region).
- **DESIGN-NITS-3**: the Settings side nav sticks under the top bar
  (`kit.css` ~697); in the Filters panel, "-" typed into an empty year field
  stays visible after Tab (no filter is set), and emptying the year as the
  only filter and then clicking "Clear filters" leaves the focus on the page
  body (`library.js` ~1076, ~1097); developer wording in
  `library_owned_no_relay_key` (web and Android) and the missing full stop
  in Android's `library_owned_failed`.

**Status 2026-12-25 night (rc24 wave 2 merged in `wp/rc24-wave2`):** all
seven packages after review PASS. The branch goes to `main` only after the
goldens round. Next: wave 3.

**Status 2026-12-25 late (rc24 waves 3 and 4):** all packages after review
PASS on `wp/rc24-wave3`; goldens re-recorded (21 Android, 13 web) and looked
through; `verify full` 659/0; release notes reviewed. Left before the tag: a
fully green CI run including the app's lint and release tests, merge to
`main`, `component-versions.py write`, the operator's yes.

**rc24 tagged 2026-12-25** (commit 48d6c03, operator's yes to tag before a
prefill had succeeded on rc23). CI on `main` 51844933000 and publish
51845666246 green; the four image digests match the registry. Open: the
rollout, RC23-FIRST-PREFILL-1 (now to be shown on rc23 or rc24), and the
device checks (rotate the Library, server switch).

**NIGHT-RUN-1225 (operator, 2026-12-25 23:20):** use the night to finish as
many releases as possible; the operator does the rollouts the next day. Cut
by the orchestrator: rc24.1 (fixes only, plan block above) and rc25
(FINISH-INTERRUPTED-1). The api and agent change of rc25 still needs the
operator's yes to the exact ADR-0016 exception; until then it stays on its
branch and is not tagged. The minors from v0.2.0 on wait for the open
decisions; the night only prepares them.
Second instruction the same night: plan everything as far as possible, so
that one large question-and-answer session the next morning settles what is
open and the work then runs on its own. Planning packages (docs only, one
plan per minor with package cut, dependencies, risks and the operator
questions, each with a recommendation), collected in
`docs/handover/qa-session-2026-12-26.md`:
- **PLAN-020** v0.2.0: D18 rename, LAUNCHER-PREP-1
- **PLAN-030** v0.3.0: D22 privacy mode, LIBRARY-META-1d
- **PLAN-040** v0.4.0: D6 installer, D28, D5, D29, CLEANUP-SUGGEST-1,
  CACHE-MAX-1
- **PLAN-050** v0.5.0: D2 QR login, D3 several accounts
- **PLAN-060** v0.6.0: D8 schedules, the announcement, FAULT-SIM-1, what
  v0.1.0 final and v1.0.0 still need
- **PLAN-RULES** the standing permissions an unattended run needs (tags,
  freeze exceptions, stop rules, what stays with the operator)
All six (PLAN-020 to PLAN-060 and PLAN-RULES) are written (2026-12-25); first
review: text corrections in all of them, no redesign. PLAN-040 finds v0.4.0 too large (22 packages) and proposes devices in
v0.4.0 and storage (CACHE-MAX-1, CLEANUP-SUGGEST-1, device history) as a minor
of its own (decided 2026-12-27, Q40-1 Weg A).
PLAN-050 likewise proposes the QR login (D2) and several accounts (D3) as two
minors (decided 2026-12-27, Q50-1 Weg A).
Order (decided 2026-12-27): 0.2.0
rename, 0.3.0 privacy, 0.4.0 devices, 0.5.0 storage, 0.6.0 QR login, 0.7.0
several accounts, 0.8.0 schedules, fault test and announcement, 0.9.0 contract
and upgrade tests, 1.0.0.
**VER-LIST-1 done 2026-12-27:** ADR-0029 amended (version list, size), version
blocks here and in the plan re-cut, plan files renamed after their versions
(`docs/planning/README.md`). The PLAN names above keep the old numbers.
Finding of the review of PLAN-ANSWERS-1 (2026-12-27):
- **APK-KEY-1 (security, today):** the Android signing key is a secret of the
  GitHub environment `release`, which admits `v*` tags. Whoever can push such a
  tag, an unattended run included, can change the workflow in the tagged commit,
  read the key and sign app updates outside GitHub for good. Whether the
  environment already asks for an approval was not checked (operator setting).
  Remedy: the operator as required approver, as in Q40-9 Weg B; then every tag
  with a changed app waits for a click. Decide it together with Q40-9.
Findings of PLAN-050:
- **STEAM-SSA-1 (decided 2026-12-27, Q50-4 Weg A: two sentences, ANN-1 and
  ANN-6 in v0.8.0):** the Steam Subscriber Agreement (section 4)
  forbids scripts and bots that interact with Steam. Read literally that
  covers scheduled prefills. Proposal: say so openly in the README and the
  announcement.
- **DEPS-PREFILL-373 (S):** SteamPrefill 3.7.3 is out (pinned: 3.7.2). Read
  its diff and bump the pin before v0.6.0 (QL-0).
Findings of PLAN-060:
- **MIG-FIXTURE-1 (S, at the `v0.1.0` tag):** keep a database and `.env`
  fixture of the final, so the upgrade tests 1.0.0 asks for have a start.
- **REPO-PRIVATE-DETAILS-1 (decided 2026-12-27, Q60-6 Weg B: replace the
  details and move the work notes to a private repository, ANN-5a to ANN-5c;
  the public history keeps the old text):** a few public work notes
  name a person, a server or home-network addresses, against our own rule.
- **SCHED-QUEUE-1:** the queue ignores the end of the window, so waiting
  automatic jobs run on during the day (decided 2026-12-27, Q60-2 Weg B: they
  wait for the next window; SCH-5a).
- **DOC-STALE-1 (S):** `SECURITY.md` says there are no tagged releases, the
  README that images are unpublished; no third-party licence notice.
Findings of PLAN-030, both to be closed in v0.3.0:
- **PRIVACY-HEADER-ART-1 (web):** every viewer's browser loads the header
  image of an opened card from Valve (`web/js/components/header-art.js` ~90),
  although the card lookups are off by default for that very reason. The
  privacy review's O5 says otherwise and is wrong.
- **PREFILL-GITHUB-1:** SteamPrefill asks `api.github.com` for its own newest
  version at most every three days, outside the egress lock; missing in every
  inventory. Read in the upstream source, not observed on a running stack.

Orchestrator defaults, shown to the operator without objection so far:
DL-STATS-CACHE-1 dropped (lag of at most 30 s); design-check findings of
size M or larger go to v0.2.0; CI-NIGHTLY-2 waits for the job logs (Antrag
A-20261225-01); the rc23 rollout does not wait for rc24.

**FINISH-INTERRUPTED-1 (operator request 2026-12-25; first rc after
rc24).** A download started in Steam (new game or update) and not finished
because the PC was shut down is completed by SteamHangar at night, or as
automatic downloads are configured.
State today (code read on rc24, production read-only 2026-12-25):
- Updates of known games: the miss trigger (ADR-0008) already enqueues a
  prefill within one event sweep (default 5 min), day or night, if the depot
  is mapped to exactly one app. It ignores the schedule window.
- New games: nothing happens. Their depots are unmapped, so a miss triggers
  nothing (`event_sweep.py`, "no honest target"), and the agent reports only
  fully installed games (StateFlags bit 4, `report.go` ~251), so an
  unfinished one is never a sweep target. Production shows such depots in
  `depot_miss_stats` with `mapped = 0`.
- Production has the schedule window off (env wins over Settings); the last
  nightly sweep was on 2026-10-13. So there is no night run at present.
- To check: whether a failed miss-triggered prefill is ever retried without
  a new miss. Job 354 (2026-12-25) was miss-triggered and failed.
Sketch: the agent also reports unfinished games (the app manifest names the
app and possibly its depots, to be measured), vault-api keeps a persistent
"to finish" list fed by the agent and the miss trigger, works it off in the
schedule window, retries failures with a limit, and removes a game when its
cache is complete. Respect client priority, the storage limit and ownership.
Needs an ADR, a schema step, an ADR-0016 exception and an agent release.
Next: measure what the app manifest of an unfinished download contains,
write the ADR with the exact exception scope for the operator, then split
into packages.
Decided (operator, 2026-12-25, Weg A each):
- **FINISH-WINDOW-1**: with no schedule window set, finish right away, as
  updates do today.
- **FINISH-UPDATES-1**: with a window set, updates of known games still
  start at once; the window applies to unfinished new games.
- **FINISH-VERSION-1**: the first rc after rc24.
Production window: Antrag A-20261225-03 filed (window on, rate cap kept).
Design done 2026-12-25: `docs/adr/0032-finish-interrupted-downloads.md`
(second review PASS), still on its branch `wp/finish-interrupted-1-adr`.
Nothing of it reaches `main` before the operator accepts the exception text.
Decided 2026-12-27 (question session): exception text yes, with the own switch
added; FINISH-UNCACHED-1 Weg A; FINISH-PAUSED-1 Weg A; FINISH-SWITCH-1 **Weg B**;
FINISH-MIXED-1 **Weg B**. The items below are the questions as asked:
- **ADR-0016 exception for rc25**: the exact text in ADR-0032, yes or no.
  Since 2026-12-25 it also names `routers/cache.py`: deleting a game from the
  cache ends its waiting retry, otherwise the game would come back by itself.
- **FINISH-UNCACHED-1**: interrupted update of a game that is installed but
  not cached. Weg A leave it (recommended), Weg B load the whole game.
- **FINISH-PAUSED-1**: download paused by hand before the shutdown. Weg A
  finish it too (recommended), Weg B leave it (needs M2 and M3).
- **FINISH-SWITCH-1**: Weg A coupled to the cache-miss trigger, no new
  setting (recommended), Weg B an own switch.
- **FINISH-MIXED-1** (**decided 2026-12-27: Weg B**): PCs report the same game
  differently, one as new, one as an update. Weg A (recommended): update
  rules as soon as one PC lists it as an unfinished update, so it starts only
  when cached.
  Weg B: rules of the offline PC's own entry, so a full download is possible.
  Built on `wp/rc25-wave1`: the offline PC's entry decides, an online PC's does
  not count; the old id of a renamed PC counts as offline for up to 7 days. A
  complete installation elsewhere does not count.
- **FINISH-EARLY-CANCEL-1** (built 2026-12-27, review PASS): a cancel or a
  deletion also holds when the PC reports the game for the first time within
  30 minutes after it. Known gap, older: a restart of vault-api while a job is
  being cancelled turns the cancel into a failed attempt (`jobs.py` recovery).
- **FINISH-MIXED-2** (open decision, 2026-12-27): several offline PCs disagree
  among themselves, one has the game as new, one as an update.
  Weg A (recommended): each offline PC's entry is judged on its own; one that
  may start is enough. Weg B: the PC that reported last decides. Until decided
  the row waits, nothing is loaded.
Packages: FINISH-API-1b (schema v35, retry of failed miss-triggered
prefills), then -1c (schema v36, agent field), then -1d (start rules);
FINISH-AGENT-1 in parallel. Added 2026-12-27: FINISH-SWITCH-API-1 (one setting,
api), then FINISH-SWITCH-UI-1 (its switch in web and app), and the rule change of
FINISH-MIXED-1 Weg B in the start rules of -1d. FINISH-VERIFY-1 last.
Status 2026-12-26: -1b, -1c, -1d and the agent package are built and reviewed
(PASS). Status 2026-12-27: exception text, the packages added that day and the
measurement (M1, M5) are done, so rc25 may go to `main`. Open: FINISH-VERIFY-1
after the rollout.
- **FINISH-MEASURE-1 (done 2026-12-27)**: M1 and M5 passed, results in
  ADR-0032. M2, M3, M4 and M6 were not measured.
- **FINISH-FIXTURE-1 (test, S, nit):** add the measured 1042 (bit 16 set, nested
  `BytesToDownload` after a Steam exit) as an agent fixture and an api rule case.
Follow-ups, not in rc25: **FINISH-ORIGIN-1** (show why a job started; web and
app, own exception), **FINISH-GAP-1** (a download started less than about 10
minutes before the shutdown is not reported).
- **CI-ROBO-FETCH-1 (ci, S):** the app job downloads Robolectric's SDK 35 jar
  from Maven Central in every run, because only the Gradle cache is kept. When
  that download fails, every Robolectric test fails at once (52 or more, run
  52029308610: "Failed to fetch maven artifact"). Cache the jar or retry the
  download.
- **WEB-NAV-ZOOM-1 (web, S):** at 320 px with doubled font size the labels of
  the bottom navigation run together and "Settings" is cut off at the edge.
- **AGENT-DUP-LIB-1 (agent, S, older bug):** an unfinished or empty-named
  manifest in the first Steam library hides a complete copy of the same game
  in a later one, so the game is missing from the installed list.

**DESIGN-CHECK-1 (done 2026-12-25, audit only):** rc23 demo measured in
Chromium at 1440/1000/390/320 px, in empty, loading, error and offline
states. Recommendation: fix, not recreate. The 2026-11-20 fixes hold
(D-9 not measured, D-5 only in part). Not covered: other browsers, real
devices, screen readers, 200 % text zoom, Android rendering. Findings:
- **DESIGN-FIX-1 (web; all S; rc24, operator 2026-12-25)**: -1a layout,
  touch and focus (E-1, E-2, E-8, E-9, E-10), then -1b colours and texts
  (E-5, E-6, E-7, E-11 to E-15); same CSS files, so not in parallel.
  - E-1 (high) the Library filter popover starts at about -200 px on
    phones (113 of 340 px visible at 390) and cannot be scrolled into view:
    `.pop` hangs on the button (`app.css` ~161, `kit.css` ~914); the update
    menu does the same at 320 px (`kit.css` ~868). Anchor it to the toolbar
    row and add a shot case.
  - E-2 (high) "Clear search" does nothing on touch: the search field's
    44 px extender covers it (`kit.css` ~1335, `.qx` in `app.css` ~262).
  - E-5 placeholders 4.14:1 (onboarding, rename, filter year) -> `--dim-2`;
    E-6 time of unread notifications 3.87-4.24:1 -> `--dim`; E-7 filter
    count on hover 4.17:1 -> `--dim`.
  - E-8 below 1024 px focus can sit under the bottom nav (WCAG 2.4.11):
    always set `scroll-padding-bottom` (`app.css` ~638).
  - E-9 search, sort and `.inp` show focus only as a 1 px colour change;
    DESIGN.md asks for the 2 px ring (`app.css` ~254, ~569, `kit.css` ~896).
  - E-10 44 px targets missing outside the kit: banner buttons (18 px high),
    onboarding eye, bell (`app.css` ~189, ~570, ~773).
  - Low: E-11 `color-scheme: dark` missing; E-12 lines of up to 252
    characters (max 75ch); E-13 no hover on segments, tabs and the expert
    switch (add it, or document it in DESIGN.md); E-14 developer wording in
    notifications, a missing full stop, "From year" cut off; E-15 `/kit`
    overflows at 320 px.
- **STATE-TRUTH-1 (web, Android twin check; M; rc24)**
  - E-3 (high) Downloads claims "No download running", "Nothing waiting."
    and "Nothing finished yet." (on errors also "0 in history") while it has
    no data: still loading, HTTP 500 or offline (`downloads.js` ~1679, ~1690,
    ~1784). Separate loading, error and empty; check the Android twin.
  - E-4 the Library says "Loading library..." for good on a lasting error,
    and the banner says "showing the last data received" when there never was
    any (`library.js` ~738, `connection-watch.js` ~83).
  - **Decided (operator, 2026-12-25): Weg A**, rc24 although it is size M,
    because the page states things that are not true.
  - **Web done 2026-12-25** (review PASS with re-check, test-web 2355/0).
    Nits (**STATE-TRUTH-NITS-1**): the PCs sheet keeps "waiting for the
    first answer" on an error (`clients-sheet.js` ~519); the History retry
    gap uses `Date.now()`, so a clock set back pauses it
    (`downloads.js` ~2403).
  - **STATE-TRUTH-1-ANDROID (open, found by the twin check 2026-12-25)**:
    the app makes the same false claims: `DownloadsScreen.kt` ~304, ~331,
    ~452, ~487, ~568; `DownloadsStats.kt` ~246 (a failed fetch counts as a
    loaded empty list); `LibraryScreen.kt` ~254, ~356, ~707;
    `ClientsSheet.kt` ~196. Proposal: rc24 wave 3, before
    ANDROID-TWIN-DETAIL-1a. **Decided: rc24** (operator, 2026-12-25).
    **Done 2026-12-25** (review PASS, Android CI 1767 tests, red only on the
    three known goldens).
- **Android, into ANDROID-TWIN-DETAIL-1:** A-1 section labels still upper
  case and spaced (`ClientCardViews.kt` ~112, `DownloadsStats.kt` ~344,
  ~514; into 1a); A-2 radii 10/11/16 dp instead of 12/8/18 (into 1b); A-3
  cover capsules black 55 % instead of `--bg` 72 % (into 1b).
  **1a done 2026-12-25** (review PASS; Android CI 51835059253: 1774 tests,
  red only on 14 stale goldens: `clients_*` 3, `downloads_stats_*` 2,
  `library_*` 6 at font 1.0, and the three known ones). Also into 1b: the
  web's 5px above the client card figures (`kit.css` ~268). Left over
  (**ANDROID-TWIN-NITS-1**, older gaps): the toast keeps 24dp side margin on
  Library, Downloads and Clients (web 32px) and does not shrink to a short
  text (web minimum 220px); the Downloads tile notes stay visible on phones
  (web hides them at 460px and below, `kit.css` ~676); a figure wider than
  its tile breaks inside the number (font 2.0); the recent-game chips have
  3x9dp padding and no border (web `.gchip` 6x10px, 1px `--line-soft`); the
  sheet body padding is 8/16dp (web 10/18px); menus keep Material's 8dp top
  and bottom padding (web 6px, not possible in material3 1.3.1). Test nits:
  the loading case at font 2.0 skips the cut check for the speed text too
  (`TwinDetailLayoutTest`); in `WebSurfaceTwinTest` a variable is still
  named `at700` and one sum of constants cannot fail.
  **1b done 2026-12-25** (review PASS; Android CI 51838440869: 1784 tests,
  red only on 21 stale goldens).
  **CCARD-FIT-1 (web and app, found in 1b, done 2026-12-25):** on lists of
  701 to 805px the three-column client card was 806px wide, stuck out and
  cut off "Remove agent". It now stacks below 806px, and a test derives that
  width from the CSS.
  **CCARD-LOADING-1 (web and app, S, open):** at a doubled font size the
  speed in the three-column loading box leaves about 22px for the game
  title. Let the speed wrap under the title.
  **APP-NITS-RC241 left over (app, nits, from the review 2026-12-25):** when
  older data is still shown, a later failure shows its cause twice (banner and
  "Couldn't refresh: ..." in the statistics); the recent-game chip is about
  28dp high, the web's 26px.
  From the re-check (PASS): `NOW_WIDEST_SPEED` in `ClientCardViews.kt` should
  be "100.0 MB/s", one character wider than "1023 MB/s"; a History failure
  just before the first jobs poll ends shows its own cause for a moment
  (`emptyHistoryBoxText`); `FirstFailureTest.openAndFail` counts failures of
  all routes, it should require a second one of the jobs or games route
  (fixed in 8b78992). `NOW_WIDEST_SPEED` stays: reserving "100.0 MB/s" would
  move the speed under the title at font 1.3 in the three-column card. In
  that card at font 2.0 a number like "1023.9" still breaks inside.
  **PREFILL-DONE-ORDER-1 (api, S, open, freeze):** a prefill job is reported
  as done before the size cache is cleared and the completeness measured
  again, so a client that asks right then sees the old figure until its next
  poll. Garbage collection does it the other way round on purpose.
  **WEB-SHOT-RETRY-1 and the other CI-NITS-RC241 items: done 2026-12-26**
  (review PASS, CI 51862160501 green). Nits (**CI-NITS-2**): the start limit
  of 1500 ms in `web/tests/web-shot-start.test.js` ~63 is short for a loaded
  runner (4000 ms); `tools/web-shot.mjs` ~431 prints browser stderr
  unindented, so a line starting with `::` would be a workflow command, and
  ~380 leaves a stray colon; the watchdog's `sleep 20` in the parity rig
  outlives it; a timeout on `hups.ready` in `test-settings-watch.sh` has no
  message of its own.
  **CCARD-ACTS-1 (web, S, open):** at 320px with doubled text the client card
  is wider than its list, because "Rename" and "Remove agent" do not wrap
  (`.ccard .cf .acts`); the status line sticks out a little too. Older than
  rc24.1. Check the app twin.
  **WEB-SHOT-RETRY-1 (CI, S, open):** one web goldens recording failed on
  one of 22 shots with "chrome opened no page target" (`tools/web-shot.mjs`
  ~362, run 51839598419). Retry the browser start once per shot.

**Status 2026-12-25 (nightly check):** no commits between rc23 and rc24.
CI-NIGHTLY-1 is closed: the first nightly with the IPv6 fix (2026-11-22,
4aa6ae5) was green.
**CI-NIGHTLY-2 (open):** the nightly `deploy / verify-stack` full run is
flaky: on the unchanged commit 4aa6ae5 it was red on 2026-11-30 (run
46442048245), 12-17 (50033989523), 12-23 (51316092177) and 12-24
(51571466143), four of the 33 nightlies
since 2026-11-22, and green in between and on 12-25. Same code, so a
timing race in the suite or an outside dependency (Steam CDN, package or
image downloads, the runner) are both possible; the failing check is
unknown because the devbox cannot read job logs (public API 403, no `gh`).
A local `dev.sh verify full` on 2026-12-25 was 659/0 (301 s). Next: read the
failing step of all four runs once Antrag A-20261225-01 is done, then fix
the race or add a retry for the named dependency.
**Cause found 2026-12-25** (job logs read with `gh`; exactly one FAIL line
per run, two different causes, both in the suite):
- 12-17, 12-23, 12-24: "DNS resolution from inside vault-api reaches the
  real internet" asks one public name (`7-7-7-7.sslip.io`) once and got
  `gaierror(-3)` after ~16 s. Fix: retry, and a second wildcard-DNS provider.
- 11-30: 10h "the edge held only 1 of 2 slow requests". The edge had both;
  its threaded `print()` writes text and newline separately, so two `host`
  lines merged into one and `grep -c '^host '` counted 1. Fix: one write per
  log line.

**Done 2026-12-25** (review PASS, `verify full` 659/0): up to four lookups
over sslip.io and traefik.me, one `os.write()` per fake edge log line. Watch
the next nightlies. Nit (**CI-NIGHTLY-NITS-1**): `deploy/README.md` ~1717
still shows a manual one-shot sslip.io lookup.

**Status 2026-11-22 (v0.1.0-rc23 tagged):** release commit 1496d83
(component versions, all three rebuilt), main CI 44963920810 green,
`dev.sh verify full` 659/0, tag `v0.1.0-rc23` set by the orchestrator
(RC23-AUTONOMOUS), Publish 44964396585 green, pre-release published, image
digests checked anonymously against ghcr. Rollout Antrag A-20261122-01
filed (schema v34 = rollback only with the update.sh dump; read_only
services vs. the prod override to be checked by the Doku session).
Next after the rollout: the Antrag's checks (devbox, read-only diag);
CI-NIGHTLY-1 (first nightly with the IPv6 fix, 2026-11-22); then the
post-tag list below (design check, ANDROID-TWIN-DETAIL-1, CORE-LIVE-PARITY-1,
PROXY-VERSION-CHECK-1, the rc24 nits).

**Status 2026-11-22 (rc23 wave 2 complete, RC23-HOLD satisfied):**
APP-DL-STATS-1 + 1b, APP-EXPERT-SWITCH-1, CAP-503-FIX-1b, APP-DL-CARD-1 and
RC23-RELEASE-NOTES-2 merged in `wp/rc23-wave2` after reviews PASS (each with
re-check), one goldens round (`wp/rc23-wave2-goldens`, bot commits 3623b88
app + 58b42ac web; new job card goldens looked at), verifying CI 44962722588
green (incl. lintDebug + testReleaseUnitTest), local gates test-api (4867
passed before the goldens; the only failure was the missing new goldens),
test-web 2330/0, test-go, test-core green, `dev.sh verify lean` 207/0. All
six packages planned on 2026-11-01 are on `main` with this merge; tag
`v0.1.0-rc23` and the rollout Antrag follow (RC23-AUTONOMOUS).

**Status 2026-11-21 night (rc23 wave 1 on `main` c7315ef, CI green):**
CAP-503-FIX-1a, PROXY-VERSION-1 (+ -NITS-1), OUTPUT-TRIM-TAP-1, -2,
-NITS-1 merged after reviews PASS, gates test-api/-go/-web/-core and
verify (lean 207/0, proxy sections 273/0) green. Still open for the rc23
tag: wave 2 APP-DL-STATS-1 (twin check first), APP-DL-CARD-1 (after it),
APP-EXPERT-SWITCH-1, CAP-503-FIX-1b (scope above); one goldens round;
RC23-RELEASE-NOTES-2 (sections for the six packages); then tag and the
rollout Antrag (flag the read_only services; new: schema v34). Antrag
A-20261121-02 (output-trim 0.2.0 into the managed mods) is filed; after
it: OUTPUT-TRIM-LIVE-1 (done 2026-11-21, passed; see the OUTPUT-TRIM-2 entry).
**MUTATION-PATH-1 (open, operator decision 2026-11-21: Weg C, clarify
auto mode):** auto mode refuses mutation runs that edit a scratch worktree
and run `dev.sh test-api` (coder and reviewer, "Undermining Oversight");
inbox note 2026-11-21-automode-mutationen. Until decided, reviewers judge
guards by reading and coders close the named gaps with tests; mutations
in the mod test kit and node tests on /tmp copies still run.

### Wave 0

- **CI-CLOCK-1** (audit T-1; api; high / S; own branch `wp/ci-clock-1`,
  in parallel): CI on `main` is red since 2026-11-16 on an unchanged
  commit. `api/tests/test_graph_recent_1.py::test_loading_now_uses_the_clients_page_window_on_every_endpoint`
  (`:336`, fixed `NOW` 2026-10-18 at `:28`) fails once the real clock is
  30 days past `NOW`: `GET /v1/clients/overview` takes
  `datetime.now(timezone.utc)` (`api/vault_api/routers/traffic.py:1458`,
  `ADDRESS_LISTING_DAYS = 30` `:151`, applied `:1461`) while the other
  handlers use `ring.clock()` / `tier.clock()` (`:871`, `:1232`, `:1393`,
  `:1738`). Production is unaffected (both clocks agree), but it blocks
  the release chain. Fix (operator 2026-11-21: code fix): the overview
  takes `now` from the same injected clock.

### Wave 1 (small packages, S)

- **GO-LINE-1** (audit S-2; agent + ci; medium / S): the agent binaries
  build on Go 1.25 (`agent/go/go.mod:3` `go 1.25.0`;
  `.github/workflows/publish.yml:1780-1800` derives `1.25.x`), a line
  without security fixes since Go 1.27. OSV lists 15 open stdlib entries
  for 1.25.13; client-relevant: GO-2026-6605 (HTTP/1 desync after a
  refused CONNECT), GO-2026-6610 (HTTP/2 header parsing), GO-2026-6809
  (x509), GO-2026-6607 (TLS ECH). Fix: raise the `go` line to 1.26 or
  1.27 (CI then builds the newest patch); learnings rule in `agent.md`:
  raise the Go line before its EOL.
- **LINE-CONTRAST-1** (audit D-4; web + tokens + android; high / S): input
  borders use `--line` `#24363F`, 1.52/1.38/1.25:1 against
  bg/surface/raised; WCAG 1.4.11 needs 3:1 (`web/css/kit.css:137-139`
  `.kit .in`, `:821` `.kit .sortg`). The Settings switch passes (knob
  6.4:1); the old `.toggle` (`web/css/app.css:599-605`) is dead CSS since
  `ee90a27`. Fix: new token `--line-strong` `#5F727E` (3.82/3.45/3.13:1)
  for input and segment borders in `docs/design/tokens.json`,
  `web/css/theme.css` and Android `Color.kt` (contract tests on both
  sides); `--line` stays for separators and cards. Runs as one contrast
  package with GLYPH-CONTRAST-1.
- **GLYPH-CONTRAST-1** (audit D-6; web; medium / S): the grey status discs
  (cancelled, unknown, notinuse, unverified) draw the glyph in `--text` on
  `--dim-2`, 2.81:1 (`web/css/theme.css:359`, `:362`, `:368`); the glyph
  is the first cue. Fix: sic-ink `#08120F` like the coloured discs
  (5.79:1).
- **PERSONA-LOAD-1** (audit C-2; android; medium / S): the app never loads
  the Steam persona name, Settings and Onboarding show "Persona name not
  loaded yet" (`res/values/strings.xml:42`) for good.
  `refreshPersonaName()` (`app/app/src/main/java/dev/steamvault/app/repo/SteamIdentityRepository.kt:86`,
  impl `:216`, the only `setSteamPersonaName` writer `:223`) never had a
  production caller (`b13baf3`, WP 4b.3); shown in
  `ui/settings/SettingsScreen.kt:178`/`:874` and
  `ui/onboarding/OnboardingScreen.kt:138`/`:326`. Fix (operator
  2026-11-21: load it, do not remove the display): call it once after the
  Steam login, plus a test that the UI gets a name. Same package,
  behaviour-preserving: drop `ownedGamesCountPreview` (`:94`, `:227`, no
  caller since `9aa4302`; interface, impl, 7 fakes) and fix
  `app/README.md:969-972`, `:1160-1179` ("button-triggered").
- **ROLLOUT-DOC-1** (audit C-4; deploy + docs; medium / S): the rollout
  advice "keep `VAULT_UPSTREAM_RATE=4m` and `VAULT_UPSTREAM_RATE_WINDOW=off`"
  (`deploy/.env.example:592-595`, `deploy/README.md:1082-1087`; also the
  item 13 B text in `docs/PROJECT_PLAN.md` §12 "From item 13 B")
  contradicts the rc18 deprecation of the window
  (`.env.example:563-569`) and the measured 503 loop of 4m with cap 16
  (`docs/learnings/deploy.md:15-21`, production went to 8m). Fix:
  rewrite the passages to the current advice (no window pin; change the
  rate only with a look at the 503 count). Docs only.
- **BACKOFF-DEAD-1** (audit C-6; android; medium / S):
  `app/app/src/main/java/dev/steamvault/app/polling/Backoff.kt:18-74` has
  no user since `621d0e1` (WP 4b.2); the poll loops use fixed `delay(...)`
  (`LibraryController.kt:302-317`, `DownloadsController.kt:165,175`,
  `ClientsController.kt:177,212`), yet `app/README.md:596-608` claims the
  web cadence. Fix: delete `Backoff.kt` and `BackoffTest.kt`, correct the
  README (wiring it up would be a behaviour change).
- **README-KEYS-1** (audit S-5; docs; low / S): `README.md:341-349` "Your
  keys, and where they stop" promises more than the code: the keyless
  list misses `/dist/<name>`, `/auth/steam/app-return` and
  `/v1/covers/{appid}/{sig}` (signature instead of header), and
  `VAULT_SETTINGS_READONLY` locks only `PATCH /v1/settings`
  (`api/vault_api/routers/settings.py:315`), not the Steam key, client
  names, jobs, deletes or GC; the Settings screen keeps the Steam key
  field usable (`web/js/views/settings.js:864-910`). Fix: align the
  paragraph with threat model §7. ROLLOUT-DOC-1, BACKOFF-DEAD-1 and
  README-KEYS-1 may run as one docs/dead-code package.

### Wave 2 (M packages)

- **PILL-TONE-1** (audit D-1; web + android twin; medium / M): the status
  pill's text and disc differ in 4 of 14 states
  (`web/js/components/pill.js:32-47` against the `.sic` rules
  `web/css/theme.css:348` stale, `:349` paused, `:352` verify, `:367`
  partial); `pill.js:8` deviates from the kit on purpose
  (`docs/design/rc20/kit.html:54`: disc = `currentColor` = pill tone). The
  same state reads "Update available" in orange on the card
  (`web/js/lib/game-status.js:200`) and "Update ready" in turquoise in the
  pill (`status-icon.js:33`). Fix: one tone and one word per state for
  disc and text, pinned in `docs/design/status-vocabulary.json` (Android
  `StatusVocabularyContractTest`). The stale state is decided (UPDATE-TONE-1
  + UPDATE-WORD-1, 2026-11-21): orange, "Update available"; the audit's
  proposal for the rest: verify run-yellow, partial orange, paused
  yellow. Fits `/design:fix`.
- **FONT-FLOOR-1** (audit D-3; web; medium / M): 21 rules in
  `web/css/app.css` sit below the own floor `--fs-1` 11 px
  (`web/css/theme.css:55`), 8.5-10.5 px, e.g. bottom nav `:87`, nav
  counter `:103`, delete marker `:457`, field label `:546`, `.tag` `:593`;
  known debt with a falling pin (ADR-0028 decision 2,
  `web/tests/css-kit-scale.test.js:52` = 95). Fix: raise them to
  `--fs-1`/`--fs-2` and lower the pin; check the bottom nav at 360 px
  with "Downloads". Fits `/design:fix`.
- **ACTIVE-STATUS-1** (audit C-5; web + android; medium / M): the set of
  active job states (queued, running, paused) is copied 11 times in the
  web (`web/js/store.js:96`, `notifications.js:54`, `views/library.js:243`,
  `lib/detail-job.js:25`, `lib/cache-repair.js:162`,
  `lib/cache-completeness.js:288`, `lib/bulk-plan.js:41`,
  `lib/updates-available.js:51`, `lib/job-partition.js:68`,
  `lib/traffic-view.js:745`, `components/game-detail-sheet.js:208`) and
  10 times in the app (`polling/PollingIntervals.kt:20`,
  `ui/library/logic/CacheRepair.kt:143`, `ui/traffic/logic/TrafficView.kt:705`,
  `ui/detail/GameDetailSheet.kt:271`, `ui/detail/logic/DetailJob.kt:30`,
  `ui/library/logic/BulkPlan.kt:59`, `ui/downloads/logic/JobPartition.kt:74`,
  `UpdatesAvailable.kt:68`, `notifications/NotificationDiffer.kt:52`,
  `IncompleteGames.kt:68`) without a shared pin; a new state would miss
  copies. Fix: export the set from `web/js/store.js` and import it; make
  the `PollingIntervals` set non-private in the app and import it; one
  twin pin over `docs/design/status-vocabulary.json`. (The API already
  has one `ACTIVE_STATUSES`, used in `deletion.py:1158ff`.)

### Wave 3 (decided 2026-11-21)

Operator 2026-11-21: fix every audit finding in rc23, nits included; the
api/core/dns freeze stays until the `v0.1.0` final tag, with one exception
for all audit findings (ADR-0016 addendum 2026-11-21). The options each
decision was taken from are in git history (`03f5b19`).

- **FREEZE-EXIT-1** (C-28): Weg A, the exit is the `v0.1.0` final tag;
  audit findings are excepted. Done in ADR-0016 (addendum 2026-11-21).
- **NGINX-DUP-1** (C-1): **Weg B**, retire the native `core/nginx/nginx.conf`,
  `core/docker/check-config-drift.sh` (and its CI step) and the manual
  Windows rigs that need `poc/` (`core/tests/test-core.ps1`,
  `core/tests/mvp/run-mvp.ps1`, `dns/tests/test-dnsmasq-config.ps1`);
  the image template becomes the only source. Recheck U-2 (subprocess
  default) in the same package. L, core freeze exception. Implemented on
  `wp/nginx-dup-1` (ADR-0001 addendum 2026-11-21): the drift checks live
  on in `core/tests/test-template-invariants.sh`, the static includes are
  goldens in `core/docker/golden/`. Follow-up:
  - **CORE-LIVE-PARITY-1** (core/ci; S-M; from NGINX-DUP-1): six behaviours
    the native rig proved live against the CDN are now held by exact
    config pins only (core/README.md "Testing", rows marked "no live
    test"): Range stripped upstream, a retried `502, 200` still stored,
    gzip never stored raw, `?nocache=1` typed BYPASS in the event log, no
    event line for the heartbeat, a hostile URI staying one 9-field line.
    Add a live offline rig for them to `.github/scripts/verify-core-nginx.sh`
    (local fake upstream that answers 502 then 200, gzip on request, and a
    Range-honouring 206, in the pinned image), so CI proves them again.
    **Done 2026-12-25** (rc24, review PASS): `core-live-parity-rig.sh`,
    six checks plus nine seeded config mutants per run, about 5 s; no
    product bug found. Nits left (**CORE-RIG-NITS-1**): assert that the
    second gzip request is a HIT; the header comment should name the event
    log and the hooks left out; give the `wait` after `kill -QUIT` a limit.
- **UPDATE-TONE-1 + UPDATE-WORD-1** (D-1): orange and "Update available"
  everywhere (pill, vocabulary, Android twin); folds into PILL-TONE-1,
  which is no longer blocked.
- **CROSS-SITE-FILL-1** (S-1): Weg A, document only: threat model §1
  gets the cross-site path (plain-HTTP page or mail, `<img>` on a depot
  URL) and `?nocache=1`; no nginx change. Docs package TM-CROSS-SITE-1.
- **DESIGN-MEASURE-1**: Playwright is installed in the dev container by
  the operator (outside the repo); then `/design:check` reruns with the
  browser measurement after the wave 2 design packages. Operator item.
- **NEUTRAL-RAMP-1** (D-7): **Weg B**, turn the neutral ramp toward cyan
  (hue ~218, values from the audit), web tokens + Android colours + both
  golden sets, every contrast pair recomputed (incl. `--line-strong` of
  LINE-CONTRAST-1). L; after PILL-TONE-1 and FONT-FLOOR-1.
- **DESKTOP-FONT-1** (D-14): Weg A, keep the system stack and write the
  desktop choice down. **ACCENT-ROLES-1** (D-2): Weg A, keep the rc20 kit
  and correct the NOTES accent rule. Both land in **DESIGN-MD-1** (a
  `DESIGN.md` at the repo root from the audit's target values, pointing
  to `tokens.json` and the NOTES), after NEUTRAL-RAMP-1.
- **INCOMPLETE-ENDPOINT-1** (C-7): keep the endpoint (documented operator
  API); only the dead demo handler goes (nit C-7).
- **VERIFY-ALL-LABEL-1** (C-16): "Verify all" on web and Android; move
  the twin pin from `cache-completeness.js` to `job-row.js`, drop the dead
  `completeAllAriaLabel`. S.
- **OLD-SERVER-FALLBACK-1** (U-1): Weg A, remove the web's "older server"
  fallbacks feature by feature (web and API ship together, ADR-0022);
  Android keeps its own; amend `docs/learnings/web.md:192-194`. M-L.
- **AGENT-RC8-COMPAT-1** (U-9): the agent's resend without `local_addrs`
  for rc8/rc16 servers goes with `v0.1.0` final (removed in rc23, so the
  final release ships without it). S.

Nit packages (all low findings below and the U-items with an action,
operator 2026-11-21 "fix everything"): **SEC-HARDEN-1** (S-3, S-4, S-6,
S-7, S-8, S-9; api/core parts under the audit exception),
**DESIGN-NITS-1** (D-5, D-8..D-13, D-15, D-16, after the wave 2 design
packages), **NITS-AUDIT-WEB-1** (C-7, C-15, C-17, C-20, C-29, U-8 note),
**NITS-AUDIT-APP-1** (C-14 and C-18 on both sides in one package, since
each side keeps its helpers "for the other", and C-19),
**NITS-AUDIT-API-1** (C-8..C-12, CLOCK-SEAM-1, C-25, U-5),
**NITS-AUDIT-OPS-1** (C-3, C-21..C-24, C-27, U-7). C-13, U-3, U-4, U-6
need no change; C-26 stays with its rc22 nit.

### Low findings (nits)

Follow-up of the rc23 wave 2 reviews (2026-11-21), rc24:
- CAP503-NITS-1 (web + app) Android keeps polling `GET /v1/client-priority`
  every 5 s on a pre-v34 server (404) while a job is active; stop for the
  rest of the visit after a 404. A past `resume_at` (clock skew, tick lag)
  still shows "at about HH:MM"; fall back to the no-time text when it is
  more than ~30 s in the past. **Done 2026-12-25** (review PASS): Android
  stops after a 404 until the screen starts again; web keeps its polling
  on purpose (it ships with its API, OLD-SERVER-FALLBACK-1); both drop a
  time more than 30 s in the past. Nit left (**CAP503-NITS-2**): the new
  test in `web/tests/downloads-client-priority-wiring.test.js` waits at most
  8 s of real time for a 5 s tick; 15 s is safer on a loaded runner.
- DL-STATS-NITS-1 (api) the newest series bucket is averaged over its
  elapsed seconds, but the caption names the bucket's full length; carry
  the covered seconds in the series payload so the period is exact.
  Also (APP-DL-STATS-1b re-check): `test_d15b_endpoints.py` ~186-212
  still uses the real clock (pin `LiveTier(clock=...)` like
  `test_job_size_1`); `_with_eta` reports `eta_bytes_per_second=0.0` with
  source `live` for a non-running preview job whose ring rate is 0
  (cosmetic, clients ignore 0). **Done 2026-12-25** except the `_with_eta`
  value (review PASS), which followed as ETA-ZERO-1 (**done 2026-12-25**,
  review PASS). Nits
  (**DL-STATS-NITS-2**): no test covers the rounding of `covered_seconds`
  with a fractional clock; at some narrow widths the caption wraps to a
  second line while the highest bucket is still running.
- CAP503-NAME-1 (api + web/app, found in CAP-503-FIX-1b) the hold texts
  name a device by its Clients-page name, else its address
  (`GET /v1/client-priority` sends only Clients-page names), while
  "Loading now" names the same address by its agent name (demo:
  `10.10.0.21` vs `workshop-pc`). Use one name resolution for both.
  **Done 2026-12-25** (review PASS). The web goldens `downloads-400`,
  `-1000` and `-1400` are stale since this merge, so `web / goldens` stays
  red on the rc24 branch until the goldens round, which must come before
  the merge into `main`. RC24-RELEASE-NOTES-1: say that the hold texts use
  the "Loading now" name since rc24. Nit (**CAP503-NAME-NITS-1**): an
  unknown address is "New device" in "Loading now" but the bare address in
  the hold text; the comment in `routers/jobs.py` ~781 overstates the match.
- DL-CARD-NITS-1 (app, from APP-DL-CARD-1) candidate APP-DL-CARD-SHOT-1:
  a Roborazzi shot of a running and a held job card at 360dp / font 1.3
  (no Android golden renders the job card); Android Pause stays a
  Material outlined accent button while web uses plain `.btn` (app-wide
  convention, 37 call sites); `GameDetailSheet` Delete edge uses danger at
  alpha 0.6 instead of `vaultDangerButtonBorder`. At 360dp / font 1.3 a
  long GC pill ("Garbage collection paused", ~240dp, never wraps on web or
  Android) leaves the job title column ~55dp: the name breaks inside a word
  and the mono meta wraps line by line (pinned as a KNOWN NIT test in
  `JobCardLayoutTest`; decide whether the pill may wrap or gets capped).
  **Done 2026-12-25** (review PASS; Android CI 1735 tests, red only on the
  three goldens below): short GC labels when the card's title row is under
  380 px, full word as the accessible name; Delete edge fixed; Android
  Pause unchanged by decision. APP-DL-CARD-SHOT-1 was already there since
  rc23 (`ClientsScreenshotTest.downloads_job_card_360dp_font130`). Stale
  until the goldens round: `downloads_job_card_360dp_font130`,
  `downloads_job_card_411dp_font100`, `detail_maintenance_360dp_font130`.
  Gradle stops at the red screenshots, so lint and the release unit tests
  must be seen green after that round. Nit (**DL-CARD-NITS-2**): copying a
  narrow web pill copies both labels (`kit.css` ~578). Operator: the extra
  remote branch `wp/app-dl-card-1-ci2` (CI rerun) can be deleted; the
  devbox may not delete remote branches.
- EXPERT-SWITCH-NITS-1 (app) the 48 dp row-height assert in
  `SettingsExpertSwitchTest` passes without `heightIn` at Robolectric's
  default width (the hint wraps); add a `w800dp` case or a source pin.
  **Done 2026-12-25** (review PASS, green in CI).

Follow-up of CI-CLOCK-1 (review 2026-11-21):
- CLOCK-SEAM-1 (freeze) four api handlers still read the wall clock with
  no injectable seam: `routers/clients.py:189` (`bypass_window_days`),
  `routers/jobs.py:543` (history range), `routers/history.py:51`,
  `routers/updates.py:140`. No test expires today (suite run with the
  clock moved +45/+400/+3650 days); move them onto one clock only when a
  package touches them.

Follow-up of SEC-HARDEN-1 (review 2026-11-21), rc23:
- CRYPTO-DEVICE-1 (operator item, needs a device) S-7 bumped
  `androidx.security:security-crypto` from `1.1.0-alpha06` to the GA
  `1.1.0` with no source change (`app/gradle/libs.versions.toml`), proven
  only by CI (compile, lint, JVM tests; none reach a real Keystore). Check
  on a phone: install the last release built with alpha06, pair it (the
  API key is stored by `EncryptedCredentialStore`), update to a 1.1.0
  build in place, and confirm the app still reads the stored key (no
  re-pairing prompt, library loads). If it fails, the fallback is a
  re-pair prompt or the own Keystore AES-GCM / Tink store noted under S-7.

Security:
- S-1 cross-site cache fill: CROSS-SITE-FILL-1 decided (document only),
  package TM-CROSS-SITE-1.
- S-3 (freeze) `api/Dockerfile:242` gives uid 101 `/app` and the
  SteamPrefill binary; no `read_only` root FS (`deploy/compose.yaml:356`
  is only a mount); `load_dotenv()` in production (`config.py:22-27`):
  chown only the data paths, `read_only: true` + tmpfs `/tmp` for
  vault-api/runner/proxy/dns, `load_dotenv()` only in dev.
- S-4 (freeze) `api/vault_api/config.py:1617-1623` accepts any non-empty
  `VAULT_API_KEY`; a leaked cover URL allows offline guessing of a weak
  key (`cover_cache.py:168-172`, `threat-model.md:1228`): WARN or refuse
  below ~24 chars, or sign covers with a derived secret; TM §7 note.
- S-6 (freeze) `core/docker/nginx.conf.template:563` `root cache;` with no
  `location /` serves any file next to `cache/depot/`: catch-all
  `location / { return 404; }` on port 80.
- S-7 `app/gradle/libs.versions.toml:140` security-crypto `1.1.0-alpha06`
  (deprecated library, holds the app's API key): 1.1.0 GA with a device
  test (M); later own Keystore AES-GCM or Tink.
- S-8 `api/requirements.txt:26` `uvicorn[standard]` pulls unused
  websockets/watchfiles/pyyaml; `api/Dockerfile:175` no
  `--require-hashes`; `api/requirements-dev.txt` pytest 8.3.4
  (CVE-2025-71176): plain uvicorn, hashed requirements, pytest >= 9.0.3
  (python-dotenv stays, direct dependency).
- S-9 `.gitignore:7` ignores only `.env`: add `.env.*`, `*.env`,
  `!*.env.example`, `*.pem`, `*.key`.

Design:
- D-2 accent in data roles: ACCENT-ROLES-1 decided (keep the kit, fix
  the NOTES), in DESIGN-MD-1.
- D-5 `web/css/app.css` colours outside the tokens: live banner
  `#EF8F3C`/`#F6DCC4` (`:752-759`, `:780`, `:862`, `:1034`), counter ink
  `#20180a` (`:103`, `:716`); dead `#8FA6B2` (`:604`, `.toggle`) and
  `rgba(237,197,95,…)` (`:511`, `.jobcard.active` never set): map to
  `--stale` (color-mix), `--text`, sic-ink; drop the dead rules.
- D-7 neutral ramp: NEUTRAL-RAMP-1 decided (Weg B, toward cyan), own
  package.
- D-8 15 radius literals next to 4 tokens (10 px 14x, e.g.
  `web/css/kit.css:194`, `:803`, `:821`; 14 px `kit.css:734`; 11 px
  `theme.css:464`): map to `--r-s`/`--r-m`.
- D-9 507 px spacing literals (kit 233, app 274), 291 off the 4 px grid
  (`theme.css:62` claims the grid): use `--sp-*` when a rule is touched.
- D-10 two shadow systems, 9 box-shadow values: 6 black (e.g.
  `theme.css:465`, toast and sheets in `app.css`), 3 color-mix of the
  surface tone: two tokens `--sh-1`/`--sh-2` from the surface tone.
- D-11 no `:active` rule in `kit.css`/`app.css` (only the browser tap
  highlight): one press rule `transform:scale(.97)` 100 ms on
  `.kit .btn`, `.fchip`, `.seg button`, `.card`.
- D-12 cards in cards (Downloads hero tiles, Settings "Connect to a
  vault", Clients "Healthy" box) and uppercase section labels
  (`kit.css:44`): one separator per level (M).
- D-13 uppercase banner actions (`app.css:758`); chip "Installed, not
  cached" (`web/js/lib/library-filters.js:83`) vs card "Installed but not
  cached" (`game-status.js:376`): sentence case, one wording (Android twin
  pins).
- D-14 desktop font: DESKTOP-FONT-1 decided (keep the stack, document),
  in DESIGN-MD-1.
- D-15 Library toolbar at 1400 px: the last chip wraps alone
  (`kit.css:809`, `:813`): chips in their own row under search and tools.
- D-16 progress bar animates `width` (`app.css:654`): `transform:scaleX`.

Cleanup:
- C-3 `deploy/README.md:851-852` default column of `VAULT_EVENT_LOG` says
  "on by default" while the compose default is empty (two keys that must
  match, `deploy/compose.yaml:173`, `:595`): fix the column; optional,
  after the operator's yes, `${VAULT_EVENT_LOG_PATH:-${VAULT_EVENT_LOG:-}}`
  (check the render via `dev.sh`).
- C-7 dead demo handler for `POST /v1/prefill/incomplete`
  (`web/js/demo-data.js:2890-2898`, test
  `web/tests/demo-data-completeness.test.js:136-137`): delete; the
  endpoint itself is INCOMPLETE-ENDPOINT-1.
- C-8 (freeze) `api/vault_api/config.py:492-510` `validate_webhook_url`
  dead since D16b (webhook URL env-only, `settings_store.py:464`): delete
  with its tests, or fix the docstring.
- C-9 (freeze) `api/vault_api/depot_preview.py:264-267` `clear_preview`
  dead (the inline copy in `oracle.py:1224-1227` is needed inside
  `clear_app`'s transaction): delete.
- C-10 (freeze) `_RELEASE_VERSION` twice (`api/vault_api/dist.py:72-74`,
  `client_versions.py:52-54`): `dist.py` uses `client_versions.is_release`.
- C-11 (freeze) unused constants `api/vault_api/webhooks.py:506-509`
  `BYPASS_TRANSITION_EVENTS` (comment claims test use),
  `traffic.py:123` `RANGES`, `:126` `SHORT_RANGES`: delete or fix the
  comment; `client_names.py:52` `KEY_TYPES` stays.
- C-12 (freeze) api functions used only by tests
  (`depot_manifests.py:218`, `:233`, `settings_store.py:477`,
  `runner_identity.py:321`, `event_sweep.py:807`, `live_tier.py:284`,
  `:721`): leave; only `gc.py:1314` `extra_problems` ("worth surfacing",
  shown nowhere) needs a choice: surface it or drop the sentence.
- C-13 (freeze) helper copies `_RefuseRedirects` 4x, `_ts()` 4x,
  `failure_backoff()` 2x in `api/vault_api`: no action needed.
- C-14 Clients wording helpers dead on both sides
  (`web/js/lib/clients-page.js:112,143,158,172,187`, `ClientsPage.kt:109-153`,
  each kept "for the other"): remove on both sides with their tests in
  one web+app package (M).
- C-15 `DAMAGED_NOTE` (`web/js/lib/cache-completeness.js:171-176`) waits
  for an Android pin retired in ANDROID-DL-2: delete it, its import
  (`cache-completeness.test.js:53`) and assert (`:262`).
- C-16 hollow "Complete all" twin pin (`CacheCompletenessWebTwinTest.kt:35`
  green only via dead `cache-completeness.js:286`, `:322`): label is
  VERIFY-ALL-LABEL-1; `completeAllAriaLabel` goes either way.
- C-17 web exports with no caller at all: `web/js/lib/scroll-cue.js:127`
  `refreshScrollCue`, `components/add-device-sheet.js:866`
  `isAddDeviceSheetOpen`, `components/toast.js:37` `hideToast`,
  `api.js:281` `health`: delete.
- C-18 web exports used only by tests: `lib/update-check.js:60`
  `countUpdates`, `lib/about-view.js:158` `statusPresentation`,
  `lib/job-failure.js:144` `LOGIN_HINT`, `lib/library-meta.js:159`
  `matchesMeta` (and Kotlin `LibraryMeta.kt:162`),
  `lib/clients-page.js:454` `isAgentOutdated` (the Android namesake is
  live): delete with their asserts.
- C-19 Kotlin dead or test-only: `ui/onboarding/logic/OnboardingSteps.kt:49`
  `LAST_ONBOARDING_STEP`, `ui/downloads/logic/IncompleteGames.kt:93`
  `completableAppids`: delete; arrow helpers in
  `ui/status/StatusIconLogic.kt:196,214,234`: move to the test source set
  or leave.
- C-20 stale header `web/js/api.js:231-234` (oracle and schedule are
  wrapped now, `:287`, `:352`): shorten to the unwrapped routes.
- C-21 `core/README.md:645-653` says `VAULT_EVENT_LOG_ROTATE_BYTES` is not
  forwarded (`deploy/compose.yaml:256-258` forwards it): fix the sentence,
  add a commented block to `deploy/.env.example` (docs).
- C-22 stale comments on `${VAULT_PREFILL_MAX_THREADS:-8}`
  (`core/docker/28-vault-upstream-pool.sh:36-38`, `:277-279`; compose
  forwards `${VAULT_PREFILL_MAX_THREADS-}`; `PREFILL_DEFAULT=8` `:180` is
  an unpinned fourth copy): fix the comments.
- C-23 stale header `core/Dockerfile:51-54` ("test-covered code
  (core/tests/test-core.ps1)", "the single deployment-specific value"):
  reword.
- C-24 CI shellcheck (`.github/workflows/ci.yml:988-1006`) globs only
  `core/docker/*.sh` and misses `core/docker/15-vault-settings.envsh`
  (also `core/tests/*.sh`, `agent/tests/sandbox/*.sh`,
  `dns/tests/functional-check.sh`): add them.
- C-25 mirrored agent/API limits (`agent/go/report/report.go:47-51`,
  `agent/go/localaddr/localaddr.go:39-41` vs
  `api/vault_api/agent_reports.py:50,55,71`) are unpinned: add three
  tuples to the scrape test `api/tests/test_agent_feat_1_packaging.py:144-175`.
- C-26 `tools/doc-lines-check.py` one-off proof: already tracked (rc22
  block, NITS-APP-1 review nit); done in DOC-LINES-CHECK-1 (compares the
  pinned pre-split and split commits, `--new-ref WORKTREE` for a re-split).
- C-27 `agent/README.md:40-100` tree misses `localaddr/`,
  `cmd/vault-agent/version.go`, the presence tests and
  `packaging/windows/tests/test-packaging-unit.ps1`: add them (the 58
  "Python" comment lines in `agent/go/acf/*.go` are history and may stay).
- C-28 freeze exit: FREEZE-EXIT-1 decided, done in ADR-0016 (addendum
  2026-11-21).
- C-29 old name "SteamVAULT" in the hidden kit example
  (`web/js/views/kit.js:195`): change it with the next golden refresh.

Uncertain or deliberate (U-items):
- U-1 57 "older server" fallback branches in the web (e.g.
  `web/js/lib/update-check.js:23-27`, `views/downloads.js:1949`) vs
  ADR-0022:155-156: OLD-SERVER-FALLBACK-1 decided (remove the web
  fallbacks), own package.
- U-2 `VAULT_PREFILL_MODE=subprocess` is the code default
  (`api/vault_api/config.py:1219-1220`), compose always ships `queue`
  (`deploy/compose.yaml:504`, `:1013`); deliberate (ADR-0012 §6):
  recheck if NGINX-DUP-1 retires the native rigs. Rechecked in NGINX-DUP-1:
  `run-mvp.ps1` was not the only consumer. The default still serves the
  bare-metal vault-api dev path (`api/README.md` Quickstart,
  `api/.env.example` sets `subprocess`) and the prefill/worker test suites
  ADR-0012 §6 names; no change.
- U-3 legacy upstream pool (`VAULT_UPSTREAM_EDGE=off`,
  `settings_store.py:370-381`, `core/docker/28-vault-upstream-pool.sh:298-370`),
  deliberate rollback switch (ADR-0021:260-297): recheck after stable edge
  mode in production.
- U-4 endpoints without a client in the repo (`GET /v1/client-names`,
  `GET /v1/stats`, oracle GET/refresh/DELETE, mapping PUT/DELETE) are
  documented operator API (`api/README.md`): no finding.
- U-5 release-version and VER grammars in 5-7 copies, mostly pinned; the
  core hook copy (`core/docker/29-vault-build-version.sh:85-94`) is pinned
  only by its own table (`core/tests/test-build-version-hook.sh:71-89`):
  optionally feed `_VERSION_GRAMMAR` into that table.
- U-6 Go client options used only by tests
  (`agent/go/client/client.go:209-247`) are documented test seams: no
  finding.
- U-7 `deploy/VERIFICATION-20260805-204016.md:3` is marked SUPERSEDED
  (ADR-0013:146-151 keeps the set): at most delete that one file.
- U-8 five byte formatters in the web (`web/js/lib/format.js:15,38`,
  `traffic-view.js:152`, `cache-repair.js:103`, `dist-downloads.js:191`
  base 1000) mirrored in Android, visibly different and pinned: do not
  merge; at most a note in `docs/learnings/web.md`.
- U-9 agent compatibility with rc8/rc16 servers
  (`agent/go/client/client.go:37-70`, `docs/learnings/agent.md:143-149`):
  AGENT-RC8-COMPAT-1 decided (removed before
  `v0.1.0` final), own package.

Not covered by this audit (candidates for the next one): OS packages of
the base images (no trivy/grype), SteamPrefill and its .NET dependencies,
transitive Gradle dependencies and GitHub Actions advisories, S-1 and port
443 live, Android on a device, Windows packaging, unused CSS/element
IDs/Android resources/demo data fields, `dev.sh verify`.
