# ADR-0033: Product rename, SteamHangar to GameHangar

Status: Accepted (operator decisions Q20-1 to Q20-5, 2026-12-27; design in
`docs/planning/v0.2.0.md`). Written 2026-12-28, WP RN2-0

Date: 2026-12-28

Related: ADR-0013 (the previous rename, superseded in part, see the end),
ADR-0004 (Steam credentials), ADR-0029 (version numbering), ADR-0031
(component versions), roadmap entries D17 and D18.

File references were checked against the tree with rc25 merged (`c0b207a`).
`api:` is `api/vault_api/`, `kt:` is `app/app/src/main/java/dev/steamvault/app/`,
`tpl` is `core/docker/nginx.conf.template`.

**(T3)** marks a name that depends on the organisation rename on GitHub
(operator task T3), which is not done yet. Such a name must not be merged
anywhere before T3 is done and checked.

## Context

The product will hold games of other launchers after 1.0, so the name moves
from SteamHangar to **GameHangar** in v0.2.0. On this tree `steamhangar` (any
case) occurs 1045 times in 228 files, `steamvault` (the name before it) 3450
times in 554 files, nearly all of that the Kotlin package path of 422 files.

Most occurrences are text. Some are addresses, storage keys or wire names that
an installed server, phone, browser or PC relies on. This ADR decides each of
those once, so that the packages RN2-1 to RN2-15 do not decide them again.

## Decision

Spelling: `GameHangar` in text, `gamehangar` in identifiers.

### Group A: renamed, the old name stops working or never mattered

| Name today | Where | New name | Package |
|---|---|---|---|
| Product text `SteamHangar` | `web/js/lib/product.js:14`, `web/index.html:6,29`, `kt:Product.kt:16`, `strings.xml:3`, log and error texts, READMEs, script comments | `GameHangar` | RN2-1 to RN2-6 |
| Heartbeat header value | `tpl:948` | `X-LanCache-Processed-By: gamehangar` (header name unchanged) | RN2-1; the docs that quote it: RN2-6 |
| Outgoing `User-Agent` | `api:cover_cache.py:120`, `api:oracle.py:231`, `api:steam_relay.py:207` | `GameHangar-vault-api/0.1 (...)`, the rest of the string unchanged | RN2-2 |
| Runner `User-Agent` (LAN only) | `api:runner_mark.py:125` | `gamehangar-runner` | RN2-2 |
| Demo vault name (web and app twins) | `web/js/demo-data.js:1241`, `kt:demo/DemoState.kt:1263` | `gamehangar-demo` | RN2-3, RN2-5 |
| Hosts temp file | `agent/go/hostsfile/write.go:185` | `.gamehangar-hosts-*.tmp` | RN2-4 |
| Windows test harness names | `agent/packaging/windows/tests/` | `GameHangar-...` | RN2-4 |
| Gradle root project | `app/settings.gradle.kts:17` | `gamehangar-app` | RN2-5 |
| Example names in docs (cache folder, keystore, `/etc/dnsmasq.d/02-steamhangar.conf`) | `deploy/examples/`, `deploy/README.md`, `app/keystore.properties.example`, `dns/README.md:177` | `gamehangar...` | the package that owns the file |
| Compose default project | `deploy/compose.yaml:16`, fallback in `:992` | `gamehangar` | RN2-9 |
| Volume, network and container names and the backup file name in the guide | `deploy/README.md:211-218,372,393,737-789,1547-1548,1760-1772` | `gamehangar_...`, `gamehangar-state-*` | RN2-9 |
| Image namespace | `deploy/compose.yaml:147,428,970,1214,1286`, `.github/components.json:30-33`, `.github/workflows/publish.yml:671`, every image name in `deploy/tests/verify-stack.sh` (from `:339`, and the filter `:505` with the full prefix), `api/tests/test_version_pin.py:98`, `api/tests/test_release_split_1c.py:178`, `deploy/.env.example:1063`, `deploy/README.md:108-145,1400`, `deploy/examples/minimal-lan.md:32` | `ghcr.io/gamehangarhq/vault-*` **(T3)** | RN2-10a |
| Repository links | `api:dist.py:66`, `web/js/lib/agent-install.js:91,93`, `web/js/lib/dist-downloads.js:45`, `web/js/demo-data.js:971`, four Dockerfile labels, systemd `Documentation=`, `.github/ISSUE_TEMPLATE/config.yml:4,9`, READMEs | `github.com/gamehangarhq/gamehangar` **(T3)** | RN2-10b |
| Go module path | `agent/go/go.mod:1` and all imports | `github.com/gamehangarhq/gamehangar/agent` **(T3)** | RN2-10b |
| APK file name | `api:dist.py:116`, `publish.yml`, `components.json:88`, `web/js/demo-data.js:950` | `gamehangar-app-v<version>.apk` | RN2-11 |
| APK alias | `api:dist.py:61` | `/dist/gamehangar-app.apk`; the old path answers 404 | RN2-11 |
| Android `applicationId` | `app/app/build.gradle.kts:133` | `io.github.gamehangarhq.app` **(T3)** | RN2-12 |
| Encrypted store file | `kt:storage/EncryptedCredentialStore.kt:7` | `gamehangar_secure_prefs` (the new app starts empty anyway) | RN2-12 |

### Group B: renamed, the old name is still understood

| Old name | New name | Who still understands the old one | Until |
|---|---|---|---|
| `steamhangar://pair` (`web/js/lib/pair-link.js:32`, `kt:net/pairing/PairingLink.kt:31`, `AndroidManifest.xml:84`) | `gamehangar://pair`, same query | the new app reads both; the web emits only the new one | 1.0.0 |
| `/auth/steam/app-return` to `steamvault://auth/openid-return` (`api:routers/app_return.py:50,55`) | `/auth/steam/app-return/gamehangar` to `gamehangar://auth/openid-return` | vault-api serves both pages | 1.0.0 |
| Hosts markers `# BEGIN steamhangar-agent`, `# END steamhangar-agent` (`hostsfile.go:73-77`) | `gamehangar-agent` | the agent finds, rewrites and removes the old block; the old prefixes join `legacyBeginPrefixes` and `legacyEndPrefixes` (`:96-106`) | for good |
| Backup suffix `.steamhangar.bak` (`hostsfile.go:110`) | `.gamehangar.bak` | nothing reads it; an old backup stays on disk and is not deleted | - |
| Compose project `steamhangar` | `gamehangar` as default | `COMPOSE_PROJECT_NAME=steamhangar` in `.env`, the operator's own setting | for good |
| GitHub web and git links | **(T3)** | GitHub redirects them | while nobody reuses the old names |

No grace period: `ghcr.io/steamhangar/*` pulls and GitHub API calls with the
old organisation name end with T3; `/dist/steamhangar-app.apk` ends with 0.2.0.

### Group C: kept for good

| Name | Where | Why |
|---|---|---|
| `X-SteamHangar-Hop` | `tpl:644,768` | loop guard between caches, see below |
| `/steamhangar/runner-mark/`, `X-SteamHangar-Runner-Mark` and its value `steamhangar` | `tpl:919,923`, `api:runner_identity.py:97`, `api:runner_mark.py:60` | wire names between our own containers, which may run different versions |
| `/__steamhangar_force_miss__` | `tpl:321` | nginx-internal path in the hit path, never sent |
| `steamhangar-about-probe.invalid` | `api:about.py:103` | reserved name that never resolves; the documented proxy log line is matched by it |
| `steamhangar-cover-v1` | `api:cover_cache.py:127` | signature context, a change voids every signed cover URL |
| `<!-- steamhangar:verify:start -->`, `...:end -->` | `.github/scripts/release-assets.py:44-45`, `publish.yml:2274-2320` | must match the bodies of old releases |
| `steamhangar.screenshots.record` | `app/app/build.gradle.kts:287`, `ci.yml:594` and their tests | build switch, invisible to users |
| `steamhangar-verify` | `deploy/tests/verify-stack.sh` | host tooling outside the repo refers to it |
| `steamhangar-dev-mods` | `tools/claude-mods/.claude-plugin/marketplace.json:2` | same |
| Kotlin `namespace` and package `dev.steamvault.app`, `SteamVaultTheme`, `Theme.SteamVault` | `app/app/build.gradle.kts:129`, 422 Kotlin files | large diff, invisible to users |
| `steamvault.*` localStorage keys, 14 in use | `web/js/api.js:37-38` and others | a rename signs every browser out |
| `# BEGIN steamvault-agent` and the other older markers | `hostsfile.go:96-106` | hosts files in the field |
| The words "SteamHangar app" on the **old** sign-in page | `api:routers/app_return.py:127,137,142` | that page only serves the old app, which carries this label on the phone |
| Signing key and `app/signing-cert.sha256` | - | the new app is signed with the same key |

Also unchanged, because they never carried the product name: the `vault-*`
components and image names, `VAULT_*` keys, `vault_api`, `/vault`, `X-Api-Key`,
all `/v1` paths, the `/v1/dist` keys, the agent file names, the Windows task
`VaultAgentReport` and folder `%LOCALAPPDATA%\VaultAgent`
(`install-task.ps1:251,254`) and the systemd unit names. **No agent has to be
reinstalled.**

History is not rewritten: `docs/adr/`, `docs/plan-archive/`,
`docs/WORKPACKAGES.md`, `docs/handover/`, `docs/planning/`, `docs/learnings/`,
the mockups under `docs/design/`, notes of 0.1.x releases, `poc/` and
`deploy/VERIFICATION-*.md`.

#### `X-SteamHangar-Hop` is visible to Valve and stays

vault-core sends this header in plain HTTP with every miss (`tpl:768`), so
Valve and everyone on the path can tell that the request comes from this
product. It is the guard that stops two caches from forwarding to each other
without end: a request that already carries it is answered 508 (`tpl:644`). The
two caches may run different versions. If one sent only a new name, the other
would not recognise it and the loop would be open again. Sending both names
would tell Valve more, not less. It is the only old name that still goes to the
internet; the privacy review lists it (`docs/security/privacy-review.md`, O13)
and must go on doing so.

### Compose project: a pin, not a volume copy

`name:` becomes `gamehangar`. Compose gives `COMPOSE_PROJECT_NAME` in `.env`
precedence over it. An existing server adds one line,
`COMPOSE_PROJECT_NAME=steamhangar` (or the project name it uses), and keeps
its volumes, networks and container names. No data is moved.

Without the line the new project starts with empty volumes, or fails on port 80
or the fixed egress subnet (`deploy/compose.yaml`, `vault-egress`). Corrected in
RN2-9, this section first said "nothing is lost":

- The server starts with an empty database. That start alone deletes nothing in
  the cache: GC is only queued after a successful prefill, and prefills fail
  because the Steam login is in a volume of its own that is empty too.
- With `VAULT_CACHE_PATH` the empty server works on the real cache folder.
  **Nobody may sign in to Steam or prefill there:** after a new sign-in,
  automatic GC runs without the settings made in the web interface (values in
  `.env` still apply) and without the other games' manifest records, and can delete older builds
  the real server would have kept.
- Way back: `down` (never with `-v`), add the line, `up -d`.
- Side effect: the empty server reads the event log from the start and may
  truncate it at 64 MiB, so lines the real server had not read yet are missing
  from its statistics.

The check in step 3 of the upgrade is therefore mandatory. Whether vault-api
gets a technical safeguard is a separate decision.

Rejected: copying the volumes (double disk use, downtime, no benefit) and a
fixed `name:` on every volume (warnings, and new installs carry the old name).

### GitHub **(T3)**

The organisation is renamed to `gamehangarhq` and the repository to
`gamehangar`; it is not a transfer to a new organisation, which would leave the
images behind. Consequences:

- Images move to the new address, old tags too, also for a rollback.
- The old name becomes free. Whoever takes it could publish images at the
  address old installs pull from. The operator creates an empty organisation
  `steamhangar` in the same sitting and never puts a repository `steamhangar`
  into it, which would break the redirects.
- The variable `GHCR_NAMESPACE` is set in the same sitting, so a 0.1.x fix
  release still publishes to the right place.
- The rename may not be reversible: GitHub can retire a busy old name.
- If GitHub refuses the name, RN2-10a, RN2-10b and RN2-12 stop and the operator
  is asked again. Nobody picks another name.

### Android app

The new `applicationId` makes it a different app: it installs next to the old
one, starts empty, is paired once and signs in to Steam again. The id contains
the organisation name and can never be changed after the first published APK.

- **Pairing.** The new app registers both schemes. The old app cannot read a
  new code. On a phone with both apps, Android asks which one opens an old code.
- **Sign-in.** The new app uses only the new page and registers only
  `gamehangar://auth/openid-return`. It must **not** register `steamvault://`:
  with a shared link the wrong app could receive the answer. Both pages have a
  fixed target and the same query checks; neither takes a target from the
  request. The new app therefore needs a 0.2.0 server for Steam sign-in.
- **Old app.** Already paired, it keeps working against a 0.2.0 server.
  Users are asked to remove it, or notifications arrive twice.

## What each package of milestone 1 changes

Common rules:

- A file has one owner per milestone. Outside its files a package changes only
  the lines named here and the pins under "Pins across components".
- **No package of milestone 1** changes a Group C name or any of these, which
  belong to milestone 2: `ghcr.io/steamhangar`, `github.com/steamhangar/...`,
  the Go module path, `steamhangar-app` file names and `/dist` alias, the
  Compose `name:`, volume and container names, `applicationId`.
- A **test** line that quotes a changed value changes in the same commit as the
  value, whoever owns the test file. This wins over the ownership rule.
- **Docs** that quote a changed value follow the ownership rule. They may lag
  until the owner's package is merged.

| Package | Changes | Must not touch, besides the common rules |
|---|---|---|
| RN2-1 | `core/**`, `dns/**`, `deploy/proxy/**`, their READMEs; heartbeat value `gamehangar`; `.github/scripts/verify-core-nginx.sh` (it pins core texts); `deploy/tests/verify-stack.sh` title lines `:2,395` and the heartbeat check `:1502`; `verify-sections.sh`; local build tags in Dockerfile comments (`gamehangar/vault-*`) | header `X-SteamHangar-Hop`, runner-mark path, header **and value** (`tpl:923`), `/__steamhangar_force_miss__`, `image.source` labels, `verify-stack.sh:505,1919` and step 6m; the heartbeat value in `README.md` and `deploy/` docs (RN2-6) |
| RN2-2 | `api/**` texts and `api/README.md`; the four user agents; second sign-in page; sample names in tests (`com.steamhangar...`); the proxy paragraph `deploy/README.md:1929-1937` (new page is also public) | the old page, its path, target and wording; `api:about.py:103`, `api:cover_cache.py:127`, runner-mark names; `api:dist.py`; `api/tests/test_webui.py:74,117` (RN2-3), `api/tests/test_release_split_1c.py:259` (RN2-6) and the other pins listed below |
| RN2-3 | `web/**` texts; `gamehangar://pair?v=1` as the only emitted link; demo vault name; the page title pins `verify-stack.sh:1919` and `api/tests/test_webui.py:74,117` | every `steamvault.*` key; GitHub links and APK names in `web/js` and `web/tests` |
| RN2-4 | `agent/**` texts; hosts markers, backup suffix, temp file, `steamhangar-agent` added to both legacy lists; a test that pins the literal new `BeginMarker`, `EndMarker` and `BackupSuffix`; harness names; systemd `Description=` | existing legacy prefixes; task, folder, unit and binary names; `go.mod`, imports; systemd `Documentation=` |
| RN2-5 | `app/**` texts, `Product.kt`, `strings.xml`, demo vault name, Gradle root project, keystore example; second pairing scheme next to the old one | `namespace`, package path, theme names, encrypted store name; all sign-in names (`kt:net/steam/SteamOpenIdLoginUrl.kt:33-40`, `AndroidManifest.xml:66`), they are RN2-12; screenshot property |
| RN2-6 | root `README.md`, `SECURITY.md`, `CONTRIBUTING.md`, `DESIGN.md`, `LICENSE`, `CLAUDE.md`, `.claude/agents/`; prose in `.github/ISSUE_TEMPLATE/`, `deploy/README.md`, `deploy/examples/`, `docs/PROJECT_PLAN.md`, `docs/security/`, `tools/`; product word in the release body (`publish.yml:2288`) and its pin `api/tests/test_release_split_1c.py:259`; the heartbeat value in `README.md:164`, `deploy/README.md:157,337,373,431,434`, `deploy/examples/truenas-scale-dockge.md:347,406` | history listed above; the two README blocks pinned by `verify-stack.sh` step 6m; `deploy/compose.yaml`, `deploy/.env.example` (RN2-9); release-body markers; marketplace name; clone directory and repo tree (RN2-10b); image, volume and container names in `deploy/README.md`; the paragraph `deploy/README.md:1929-1937` (RN2-2) |
| RN2-15 | after RN2-2 and RN2-6: new sections in `docs/security/threat-model.md` and `SECURITY.md` (second public sign-in page, both link schemes on one phone, freed organisation name); in `docs/security/privacy-review.md` O13 the stale references `nginx.conf.template:703` (Hop header, now `:768`) and `:363,506` (`X-Forwarded-For`, now `:403,548`) | the product name in these files, RN2-6 has changed it already |

Order: RN2-3 alone turns two Android tests red (first two rows below). RN2-5 is
built on the branch of RN2-3 and both reach the integration branch together.

### Pins across components

Every test that reads or serves a file of another component and pins a name
that changes. Tests that pin only their own component, or a Group C name, are
not listed.

| Test | Pins | Changes with |
|---|---|---|
| app `ProductNameWebTwinTest.kt:21-29` | `web/js/lib/product.js` against `Product.kt` | RN2-3 and RN2-5 together |
| app `JobFailureWebTwinTest.kt:73-` | `web/js/lib/job-failure.js:115` against `JobFailure.kt:138` | RN2-3 and RN2-5 together |
| `api/tests/test_webui.py:74,117` | name in `web/index.html` | RN2-3 |
| `verify-stack.sh:1919` | title in `web/index.html` | RN2-3 |
| `verify-stack.sh:1502` | heartbeat value of core | RN2-1 |
| `.github/scripts/verify-core-nginx.sh:1352` | preflight message of core | RN2-1 |
| `api/tests/test_release_split_1c.py:259` | release body in `publish.yml:2288` | RN2-6 |
| `verify-stack.sh:2605-2687`, `api/tests/test_backup_restore_1.py:115,207,236,245-246` | backup and restore blocks in `deploy/README.md` | RN2-9 |
| `api/tests/test_version_pin.py:98` | image names in `deploy/compose.yaml` | RN2-10a |
| `verify-stack.sh` image names | the images `deploy/compose.yaml` starts | RN2-10a |
| `api/tests/test_release_split_1a.py:96,540-541`, `test_release_split_1b.py:333,545,564,656-657,676`, `test_release_split_1c.py:268`, `test_dist_1a.py:589,618,623,632,651,659,662` | APK name in `publish.yml` and `components.json`; `:632` is a "not in" check that stays green if forgotten | RN2-11 |
| `web/tests/demo-data-shape-guard.test.js:234-236` | `APK_ALIAS` in `api:dist.py:61` | RN2-11 |

The stand-in heartbeat answers in `api/tests/test_d15_runner.py:571,731` are
not a pin, because the runner only checks that the header is present; RN2-2
changes them. Agent tests read no file of another component.

Named here because it is easy to miss in milestone 2:

- **RN2-9** also owns the backup and restore blocks: `verify-stack.sh` step 6m
  pins them by SHA-256 (`:2612-2613`) and keeps them off a real project by
  replacing the text `steamhangar_` (`:2634`). When the guide says
  `gamehangar_`, that `sed`, both SHA-256 values, the file name in `:2687` and
  `api/tests/test_backup_restore_1.py` change in the same commit.
  Otherwise the verify run works on the volumes of a real `gamehangar` project.
- **RN2-12** adds a manifest test: exactly the schemes `gamehangar` (pair,
  auth) and `steamhangar` (pair only), and the new `applicationId`. The
  allowlist cannot see an unchanged `applicationId`, because it equals the
  Kotlin package that stays.

## Kept names, for the allowlist test (RN2-13)

One rule per line: path pattern, spaces, literal. `*` as the literal allows the
whole file. The test takes every tracked text file, removes the literals
allowed for its path (longest first, ignoring case) and fails when
`steamhangar` or `steamvault` is left. `**` also matches no folder at all. The
block is the state at the end of v0.2.0; a new line needs a reason in this ADR.
The test builds its two search words from parts, so that it does not find
itself.

The list only finds a forgotten name where no rule allows it. Two cases need a
test of their own: the hosts markers and backup suffix (the old ones stay in the
legacy lists, see RN2-4) and the `applicationId` (see RN2-12).

```rename-allowlist
# Group C: wire names, contexts, tooling
**                                  X-SteamHangar-Hop
**                                  x_steamhangar_hop
**                                  X-SteamHangar-Runner-Mark "steamhangar"
**                                  X-SteamHangar-Runner-Mark: steamhangar
**                                  X-SteamHangar-Runner-Mark
**                                  /steamhangar/runner-mark/
.github/scripts/verify-core-nginx.sh  "$mark_hdr" = "steamhangar"
.github/scripts/verify-core-nginx.sh  expected steamhangar
**                                  /__steamhangar_force_miss__
**                                  steamhangar-about-probe.invalid
**                                  steamhangar-cover-v1
**                                  steamhangar:verify:start
**                                  steamhangar:verify:end
**                                  steamhangar.screenshots.record
**                                  steamhangar-verify
**                                  steamhangar-dev-mods
# Group B: old names still understood
app/**                              steamhangar://
app/app/src/main/AndroidManifest.xml  android:scheme="steamhangar"
app/app/src/main/java/dev/steamvault/app/net/pairing/PairingLink.kt  "steamhangar"
app/app/src/test/java/dev/steamvault/app/net/pairing/**  "steamhangar"
app/app/src/test/**                 steamhangar:
app/app/src/test/java/dev/steamvault/app/ProductNameWebTwinTest.kt  SteamHangar|GameHangar
web/tests/product-name.test.js      SteamHangar|GameHangar
app/app/src/test/**                 android:scheme=\"steamhangar\"
app/README.md                       `steamhangar`
agent/go/hostsfile/**               steamhangar-agent
agent/README.md                     steamhangar-agent
agent/README.md                     .steamhangar.bak
api/**                              SteamHangar app, and this request
api/**                              Open SteamHangar
api/**                              Back to SteamHangar
api/tests/**                        /dist/steamhangar-app.apk
**                                  COMPOSE_PROJECT_NAME=steamhangar
# Upgrade guide and security notes name the old state
README.md                           formerly SteamHangar
deploy/README.md                    formerly SteamHangar
deploy/README.md                    /dist/steamhangar-app.apk
docs/release-notes/v0.2.0.md        formerly SteamHangar
docs/release-notes/v0.2.0.md        ghcr.io/steamhangar/
docs/release-notes/v0.2.0.md        /dist/steamhangar-app.apk
SECURITY.md                         `steamhangar`
SECURITY.md                         steamhangar://pair
docs/security/**                    `steamhangar`
docs/security/**                    steamhangar://pair
# Names from the rename before (ADR-0013)
**                                  dev.steamvault
**                                  dev/steamvault
**                                  "dev", "steamvault"
**                                  "dev" / "steamvault"
**                                  SteamVaultTheme
**                                  Theme.SteamVault
**                                  0004-steam-credentials-never-touch-steamvault
**                                  0013-product-rename-steamvault-to-steamhangar
web/**                              steamvault.
web/tests/**                        steamvault\.
tools/**                            steamvault.
app/**                              steamvault.settingsExpert
api/**                              steamvault:
api/vault_api/routers/app_return.py  ``steamvault``
deploy/README.md                    steamvault://auth/openid-return
docs/security/**                    steamvault://auth/openid-return
docs/security/**                    steamvault.
app/**                              steamvault:
app/app/src/test/**                 android:scheme=\"steamvault\"
agent/go/hostsfile/**               steamvault
.gitignore                          steamvault_projektplan.md
# History, whole files
docs/adr/**                         *
docs/plan-archive/**                *
docs/WORKPACKAGES.md                *
docs/PROJECT_PLAN.md                *
docs/handover/**                    *
docs/planning/**                    *
docs/learnings/**                   *
docs/release-notes/v0.1*            *
docs/design/rc20/**                 *
docs/design/rc21/**                 *
docs/design/vault-app-mockup*       *
poc/**                              *
deploy/VERIFICATION-*.md            *
```

`docs/PROJECT_PLAN.md` is allowed whole because its version blocks quote old
names; RN2-6 still changes its title and the prose of the current sections.
`deploy/README.md` gets no rule for old volume, container or image names,
because it would hide a forgotten rename: the upgrade guide speaks of "the old
image address", the release notes spell it out. The database fixture of MIG-1
gets its own line when its path is known.

## Upgrade

1. Back up the database and `.env`. Look up the project name in use with
   `docker compose ls`.
2. Take the 0.2.0 compose file, add `COMPOSE_PROJECT_NAME=steamhangar` (or the
   name in use), set `VAULT_IMAGE_TAG=0.2.0`. Change private overrides that name
   the old image address **(T3)**.
3. **Mandatory:** `docker compose config | grep '^name:'` must print the project
   name in use.
   Only then `pull` and `up -d`. (`config --volumes` prints names without the
   project, and `ls` lists what already runs; neither shows a missing pin.)
   Started without the pin: do not sign in to Steam and do not prefill, see
   "Compose project" above.
4. Check library, history, one cached game, agents and a signed-in browser.
5. Install the new app, pair it, sign in to Steam, remove the old one.
6. Run the agent install again whenever convenient. Until then nothing stops
   working.

A reverse proxy that lets single paths through must also let
`/auth/steam/app-return/gamehangar` through. A Pi-hole or cache folder set up
with an old example name keeps it; do not create a second file.

## Rollback

Set the old image tag and compose file back, with the images from the new
address **(T3)**, and restore the database backup: v0.2.0 raises the schema and
the older server refuses the newer database. What was recorded since the
upgrade is lost; cache files are untouched. The new app stays paired with the
older server but cannot sign in to Steam there, because that server lacks the
new page.

Agent: an older `vault-agent` does not know the `gamehangar-agent` block. It
sees an entry it does not own and refuses instead of adding a second one. Run
`vault-agent hosts remove` with the new version before going back, then
`vault-agent hosts apply --cache-ip ...` with the older one, whose own
`hosts remove` would report nothing to do and leave the new entry active.

Points of no return, in this order:

1. **Organisation rename (T3)**, may not be reversible. 0.1.x fixes still work.
2. **First published APK with the new `applicationId`.** The id is final.
3. **Production database upgrade**, only back through the backup.

## What this supersedes in ADR-0013

- Tier 1 and Tier 2: the values `SteamHangar` and `steamhangar` they
  introduced, except the names in Group C here.
- Tier 3: `applicationId` stays unchanged. Now it changes; the Kotlin package
  stays.
- Tier 3: `steamvault://` as the app's only sign-in link. It now serves the old
  app only.
- "Two additional persisted-state identifiers": the encrypted store name
  changes with the new app; the localStorage keys stay.
- Consequences: the volume copy as the way across a project rename. The pin
  replaces it.

The reasoning of ADR-0013 (three groups, history is not rewritten, markers heal
themselves) still holds.

## Consequences

- Every user reinstalls the Android app once; servers add one line to `.env`;
  agents and browsers need nothing.
- Old names stay in the code for good (Group C). The allowlist test keeps their
  number from growing.
- Between milestone 1 and 2 the branch carries mixed names. No release is made
  from it in that state.
- Removing the old pairing scheme and the old sign-in page is a task for the
  contract freeze before 1.0.0.
