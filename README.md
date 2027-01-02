# SteamHangar

A self-hosted, Docker-first Steam LAN download cache with **true per-game
management** — see which game occupies how much space, and delete individual
games from the cache. Built for homelab operators and LAN party organizers.

> SteamHangar is a community project and is not affiliated with Valve
> Corporation. "Steam" is a trademark of Valve Corporation.

![The web interface's library view in demo mode: a bypass-detection banner, "120 owned · 79 on the cache", per-game size and status badges over placeholder gradient art, and a used/free disk footer](docs/img/web-library.png)

*The web interface, running in demo mode — the game names and the gradient
art are invented fixtures (the invented app IDs have no artwork on Valve's
public content-delivery network, so every card falls back to a tile
generated from the ID); what's load-bearing on screen is the "120 owned ·
79 on the cache" count, the per-card size and status badges, the
bypass-detection banner, and the used/free footer.*

## Why this exists

- **The evening you only have two hours.** You want to play, and Steam wants
  to download a 40 GB update first. By default, SteamHangar's scheduler
  checks whatever the vault-agent on your gaming PCs last reported as
  installed, without forcing a full re-download — so by the time you sit
  down, an update that already shipped is often already sitting in the
  cache instead of about to start. And this no longer needs a single
  vault-agent reporting in: the scheduler also keeps every game already
  sitting in the cache current by default (the "keep the cache current"
  mode in the FAQ below), so a guests-only vault with no agent installed
  anywhere still has something for the schedule to check. Either way, the
  two hours you have go into the game, not the progress bar.
- **Wanting a game while you're away from home.** Start the download from
  work or on holiday, and find it ready when you get back. That's what the
  Android app is for — not a dashboard bolted onto the cache, but a remote
  control for the hangar: something a general-purpose LAN cache does not
  offer, because it has no server-side control plane for a phone to reach in
  the first place.
- **The cold cache on LAN-party night.** Preload every game before the
  guests arrive, instead of six people each pulling the same 60 GB from the
  internet at once when the party starts.
- **Cached games going stale silently.** The same scheduled check as above
  keeps refreshing what it already knows about, without you standing over
  it — and, by default, that widens to every game already cached, installed
  or not, so nothing sitting in the vault goes stale just because no PC
  currently reports it installed. (Paired, by default, with actually
  reclaiming the disk space that keeping things current frees up along the
  way — see "The terabyte black box" below and
  [ADR-0014](docs/adr/0014-sweep-cached-and-auto-gc-default-on.md) for why
  the two go together. An operator with a small disk or a headless
  deployment can turn either or both back off — `.env` or one `PATCH
  /v1/settings` call, see that ADR.)
- **The terabyte black box.** See which game takes how much space, and
  delete one game — not all or nothing. This is the core design goal (see
  "Why not just use LanCache?" below for why general-purpose caches can't do
  this cleanly).
- **No tool should need your Steam account.** Credentials never touch this
  software — see architecture decision record
  [ADR-0004](docs/adr/0004-steam-credentials-never-touch-steamvault.md)
  and "Your keys, and where they stop" below for exactly what that means and
  where the boundary actually sits.

## Why not just use LanCache?

[LanCache](https://lancache.net/) is the de-facto standard for LAN caching of
game downloads across multiple services (Steam, Epic, Battle.net, ...), and
it works well for that. SteamHangar is not a replacement or a "LanCache
killer" — it is a **Steam-only, narrower alternative** that trades LanCache's
multi-service breadth for one specific capability LanCache's design can't
offer: because it stores cached files under a generic hashed cache key,
LanCache has no clean way to delete a single game from the cache. Community
tools like `lancache-manager` work around this by parsing access logs after
the fact.

SteamHangar inverts the approach. The Steam content delivery network (CDN)
already encodes the depot ID in the URL (`/depot/<depotid>/chunk/<hash>`), so
storing the cache **path-faithfully** (nginx `proxy_store` instead of
`proxy_cache`) makes the game-to-file mapping part of the directory structure
from day one. Deleting a game means deleting its depot folders — no log
parsing, no key reconstruction, no heuristics.

If you want to cache Epic, Battle.net, or Riot downloads too, use LanCache.
If you only care about Steam and want per-game visibility and cleanup,
SteamHangar is built for exactly that.

## Architecture

```mermaid
flowchart LR
    subgraph lan["Home LAN"]
        client["Steam clients<br/>(Windows, Linux / SteamOS)"]
        agent["vault-agent<br/>(Go, on each gaming PC)"]
        dns["LAN DNS<br/>existing AdGuard Home / Pi-hole / dnsmasq<br/>or optional vault-dns"]
        webui["Web UI<br/>(served by vault-api)"]
    end

    subgraph away["Anywhere with network access"]
        app["Android app<br/>the remote control for the hangar"]
    end

    subgraph server["Cache server (Docker Compose)"]
        core["vault-core<br/>nginx, store-on-miss<br/>/vault/cache/depot/depotid/..."]
        api["vault-api<br/>FastAPI + SQLite<br/>control plane, no direct internet route"]
        runner["vault-runner<br/>claims prefill jobs, runs SteamPrefill"]
        proxy["vault-proxy<br/>egress-lock allowlist proxy"]
    end

    cdn["Steam CDN<br/>*.steamcontent.com"]
    valve["Steam Web API<br/>api.steampowered.com"]

    client -- "DNS query for *.steamcontent.com" --> dns
    dns -- "A record: cache server IP" --> client
    client -- "HTTP GET /depot/..." --> core
    core -- "cache miss: fetch + store" --> cdn
    agent -- "POST /v1/agent/installed<br/>(installed app IDs)" --> api
    api -- "hands off prefill jobs" --> runner
    runner -- "prefills depots into" --> core
    webui -- "REST + X-Api-Key" --> api
    app -- "REST + X-Api-Key" --> api
    api -- "the only route out" --> proxy
    proxy -- "allow-listed hosts only" --> valve
```

### Components

| Component | Role |
|---|---|
| **vault-core** | nginx with `proxy_store` — the cache itself. Path-faithful depot storage, no LRU/eviction (deletion is explicit, by design). Optional upstream rate cap: one aggregate Steam → vault limit, divided across the requests in flight and by default lifted during the schedule window, while cache hits stay at LAN speed ([ADR-0015](docs/adr/0015-upstream-rate-cap.md), [`deploy/README.md`](deploy/README.md) "Upstream rate cap"). |
| **vault-dns** | Optional bundled dnsmasq container for LANs with no existing DNS server. Not needed if you already run AdGuard Home, Pi-hole, dnsmasq, or Unbound. |
| **vault-api** | FastAPI + SQLite control plane: depot→app mapping, per-game size/deletion, scheduler, manifest-based garbage collection, settings, webhooks. Hands prefill work off to vault-runner rather than running it itself, and — see "Your keys, and where they stop" below — has no direct route to the internet. |
| **vault-runner** | Claims prefill jobs handed off by vault-api and actually runs [SteamPrefill](https://github.com/tpill90/steam-lancache-prefill) against the real Steam CDN. Splitting this out of vault-api is what makes the egress lock on vault-api possible: this is the one component that genuinely needs an ordinary route to the internet. |
| **vault-proxy** | The egress lock: a filtering proxy that any outbound call from vault-api's container must pass through, refusing anything not on an allow-list. |
| **vault-agent** | Small Go binary on each gaming PC/Steam Deck. Reports installed app IDs and unfinished Steam downloads to vault-api — the reporting path is read-only, no control logic on the device. It also has an *opt-in* hosts-file mode that, only when explicitly invoked, writes a managed block into the local hosts file. |
| **Web UI** | Browser single-page application (SPA) served directly by vault-api — no separate deploy step, works over the LAN or a VPN like Tailscale as soon as vault-api is reachable. Shipped with a CI-gated test suite (see [`web/tests/README.md`](web/tests/README.md); the CI run shows the count). |
| **Android app** | Kotlin/Compose app — the remote control for the hangar from "Wanting a game while you're away from home" above. Shipped with a CI-gated test suite (see [`app/README.md`](app/README.md); the CI run shows the count) that runs on the Java virtual machine (JVM). The signed app is in use on a real phone, but there are no automated tests on a device or emulator — see [Roadmap](#roadmap). |

Full architecture details, the cache storage layout, and the API surface are
in [`docs/PROJECT_PLAN.md`](docs/PROJECT_PLAN.md) (§2–6). Design decisions
that shaped the components above are recorded as ADRs in
[`docs/adr/`](docs/adr/).

## Quickstart (5 minutes)

Prerequisites:

- An x86-64 (amd64) host: the vault-api image is not published for ARM
- Docker Engine with Compose v2 (`docker compose`, not `docker-compose`)
- A LAN DNS server you can add a rewrite to (AdGuard Home, Pi-hole, dnsmasq,
  Unbound — or use the bundled `vault-dns` container if you have none)
- Outbound internet access (the cache fetches from the Steam CDN on a miss)

```bash
git clone --branch v0.1.0 https://github.com/steamhangar/steamhangar steamhangar
cd steamhangar/deploy
cp .env.example .env
$EDITOR .env                      # set VAULT_API_KEY — the one mandatory value
docker compose pull               # the published images from ghcr.io
docker compose up -d
```

This runs release `0.1.0`: the image tag comes from the checkout unless you
set `VAULT_IMAGE_TAG` in `.env`. All releases, with their notes and image
digests, are on the
[Releases page](https://github.com/steamhangar/steamhangar/releases). To
build the images from the checkout instead, or to upgrade later, see
[`deploy/README.md`](deploy/README.md#quickstart).

Check the stack came up (export the key you just set so the curls below can use it):

```bash
export VAULT_API_KEY=<the value you put in deploy/.env>

curl http://<server>/health                     # -> ok                (vault-core)
curl -I http://<server>/lancache-heartbeat       # -> X-LanCache-Processed-By: steamhangar
curl http://<server>:8080/v1/health              # -> {"status":"ok"}  (vault-api)
curl -H "X-Api-Key: $VAULT_API_KEY" http://<server>:8080/v1/games
```

**Security note before you go further:** the defaults above publish
`vault-core` on `0.0.0.0:80` (intentional — every LAN Steam client must reach
it) and `vault-api` on `0.0.0.0:8080`. Never port-forward vault-core to the
internet, and never port-forward vault-api either — reach it from outside
the LAN only via Tailscale/Twingate or your own TLS reverse proxy with
forward-auth on top of the API key. See `docs/PROJECT_PLAN.md` §10,
["Your keys, and where they stop"](#your-keys-and-where-they-stop) below, and
[`docs/security/threat-model.md`](docs/security/threat-model.md) for the full
trust-boundary writeup — what an untrusted device on your LAN can already
do, where credentials actually live, and what this project does not defend
against.

### Point Steam at the cache (pick one DNS mode)

1. **You already run a local DNS server** (recommended): add a rewrite for
   `*.steamcontent.com` → this host's IP, and make sure `AAAA` queries for
   the same zone return no address (`AAAA` is the DNS record type for IPv6,
   the sixth-generation internet protocol — if a lookup for it returns a
   real address, IPv6-capable clients connect straight to Valve over IPv6
   and silently skip the cache, with no error and nothing in any log to
   notice it by). Copy-paste instructions for AdGuard Home, Pi-hole, and
   plain dnsmasq/Unbound are in [`dns/README.md`](dns/README.md).
2. **No local DNS server yet**: enable the bundled dnsmasq container and
   point your router's DHCP-advertised DNS at it:
   ```bash
   # in deploy/.env:
   #   CACHE_IP=10.0.0.50        <- LAN IP of this host
   #   VAULT_DNS_BIND=10.0.0.50  <- publish :53 on that IP only, never 0.0.0.0
   docker compose --profile dns up -d
   ```
3. **Single gaming PC, no DNS server at all**: use vault-agent's opt-in
   hosts-file mode instead (Windows and Linux/SteamOS both work — this mode
   is not Windows-only) — see [`agent/README.md`](agent/README.md).

**Modes 1 and 2 also need port 443.** Set `VAULT_TLS_BIND` in `deploy/.env`
to the address the DNS rewrite answers (in mode 2, the same as `CACHE_IP`),
then run `docker compose up -d` again. Without it, HTTPS connections to the
Steam CDN names fail, because vault-core's port 443 is not reachable from the
LAN by default. See
[Port 443](deploy/README.md#port-443-the-https-passthrough), also if another
service already uses port 443 on this host.

### One-time SteamPrefill login

SteamPrefill needs a real Steam session, created once, interactively, by you
— vault-api and vault-runner never see, store, or log your Steam credentials
([ADR-0004](docs/adr/0004-steam-credentials-never-touch-steamvault.md)).
SteamPrefill itself runs inside the `vault-runner` container (not
`vault-api` — see the Architecture section above), so that is where the
login has to happen:

```bash
cd deploy
docker compose up -d          # make sure vault-runner is actually running first
docker compose exec -it vault-runner \
    /opt/steamprefill/SteamPrefill select-apps
```

Enter your account name and password when prompted, then approve in the
Steam Mobile App or type the Steam Guard code. Then exit the app selector
(vault-api overwrites the app selection per job anyway). The session
persists in a dedicated volume and survives restarts and image upgrades. [`deploy/README.md`](deploy/README.md#first-run-the-one-time-steamprefill-login)
covers the fallback command if you've reconfigured the stack to run
SteamPrefill inside `vault-api` itself instead.

Until you do this, everything else already works (`/v1/games`, the cache
itself) — only prefill jobs are blocked, with an actionable error message.

### Verify it's actually caching

- Install or update any Steam game on a client behind your LAN DNS. The
  first download is a **MISS**: vault-core fetches from the real Steam CDN
  and stores the response path-faithfully under
  `/vault/cache/depot/<depotid>/...` as it streams to the client.
- Delete and reinstall the same game (or install it on a second machine on
  the LAN). This time every chunk already on disk is a **HIT** — served at
  local disk/LAN speed, no *chunk* request reaches the Steam CDN. (Manifest
  requests are small and always go upstream, by design — they carry
  per-request codes and don't dedupe by URL.)
- `curl -H "X-Api-Key: $VAULT_API_KEY" http://<server>:8080/v1/cache/summary`
  shows total cache usage, free disk space, unmapped depots, and the top 10
  consumers once something has been cached; `GET /v1/games` has the
  full per-game breakdown.

Full deployment reference — volumes, backup, log rotation, the port-80/
dedicated-IP story, security posture, and the stack verification script
(`deploy/tests/verify-stack.sh`) — lives in
[`deploy/README.md`](deploy/README.md).

## Android app

The Android app is the remote control for the hangar from "Wanting a game
while you're away from home" above: start a download from work or on
holiday, and find it ready when you get back.

- **Connectivity.** Two ways to reach a vault ship today: a system-VPN
  profile (works over a regular Tailscale app, or any other VPN/LAN route
  you already have to the vault) and a public-domain profile (HTTPS only,
  for a vault reachable at a domain of its own). An embedded Tailscale
  client that would remove the need for a separate VPN app is designed as
  a future profile but not built yet — see [Roadmap](#roadmap).
- **Identity.** Signing in happens on Valve's own "Sign in with Steam" page,
  opened inside the app — the app never sees your password, only the
  resulting Steam identity. Since the app's library fetch moved onto the
  vault relay, **no phone carries a Steam Web API key any more**: one key
  lives entirely server-side, entered once by the operator. See "Your keys,
  and where they stop" below and
  [ADR-0004](docs/adr/0004-steam-credentials-never-touch-steamvault.md)'s
  second addendum for the full boundary and the trade-off accepted to get
  there.
- **Getting it.** There is no Play Store listing. Tagged releases publish a
  signed Android application package (APK) to the project's GitHub
  Releases: take `steamhangar-app-v<version>.apk` from the
  [latest release](https://github.com/steamhangar/steamhangar/releases/latest).
  Its version can be older than the release if the app did not change. To
  build it yourself, see the release-signing section of
  [`app/README.md`](app/README.md).
- **Looking at it without a vault.** The app has a demo mode, reached
  through the skip link on the onboarding screen: screenshot-grade fixtures
  with no account, no vault and no network, marked by a "DEMO MODE" banner
  on every surface (see [`app/README.md`](app/README.md), "Demo mode"). What
  is still missing are in-repo screenshots of the app taken on a real
  device.

<!--
Uncomment once the two files below exist in docs/img/:

![The Android app's library view: a grid of cached and Steam-owned games with download-status badges](docs/img/app-library.png)

*The Android app's library view — the app-side counterpart to the web
screenshot above.*

![The Android app's downloads screen with a prefill job in progress](docs/img/app-downloads.png)

*The Android app's downloads screen mid-download — the "ready when you get
home" promise, made visible.*
-->

## Your keys, and where they stop

Three separate secrets are involved in running SteamHangar, and each one is
contained a different way.

**1. The Steam Web API key.** This key powers the library/cover-art lookup
for both the web UI and the Android app. It is entered exactly once, by the
operator, in the web UI's settings screen, and stored server-side —
**no phone carries a Steam Web API key any more.** Both frontends read
library data through vault-api's own relay instead of calling Valve
directly. This closes a real gap (previously the Android app used its
own, device-local key) at a real, stated cost: through the relay, a
private Steam profile can look identical to a genuinely empty library,
and the app says so honestly rather than guessing. See
[ADR-0004](docs/adr/0004-steam-credentials-never-touch-steamvault.md)'s
addenda for the full boundary and trade-off.

**2. The egress lock.** The container holding that relay's outbound calls
(vault-api) has no default route to the internet at all — reaching
anything beyond the LAN, including Valve's own API, requires passing
through `vault-proxy`, a filtering proxy whose allow-list ships, by
default, as Valve's API and nothing else. That promise lives in the
Docker Compose network topology, not in application code, which means you
can verify it yourself in about 25 lines of `docker compose exec`/`tcpdump`
commands instead of reading the whole project —
[`deploy/README.md`](deploy/README.md#egress-lock-vault-api-loses-its-default-route-out)
walks through exactly that. **Two channels stay open on purpose, named here
rather than left for you to discover:** DNS lookups from inside that
container still reach the real internet (the resolver Docker uses runs in
the host's own network namespace, not the container's, so a process that
controls what hostname it looks up controls what leaves inside that name);
and the Docker host's own published addresses — vault-core's port, for
one — stay directly reachable regardless of the lock, because a reply from
the host to a container needs no network address translation. Neither
channel lets vault-api reach an arbitrary device on your LAN or the
internet, which is the actual guarantee the lock makes; see
[ADR-0011](docs/adr/0011-egress-lock.md) and the threat model for the full
reasoning behind leaving both open rather than overstating what's closed.

**3. The vault's own API key.** Every vault-api route that returns or
changes data requires an `X-Api-Key` header matching `VAULT_API_KEY` — one
shared secret, set once in `.env`, never committed and never present in
`compose.yaml`. The exceptions, all named here:

- the health check, `GET /v1/health`, a fixed `{"status": "ok"}` with no
  data;
- the web UI's own static files (its `index.html`, its JavaScript, its
  CSS): the UI shell itself isn't API data, and every API call that
  JavaScript then goes on to make still needs the key, exactly like a call
  you'd make yourself;
- `GET /auth/steam/app-return`, which only hands the Steam sign-in reply
  (checked for shape only; the app verifies it) on to the Android app's
  deep link and reads no key, no database and no network;
- `/dist/<name>`, the release files baked into the vault-api image
  (signed APK, vault-agent binaries, task scripts, systemd units,
  `SHA256SUMS`), so that a phone or PC without a key can install from the
  vault. They are the same files as on the public GitHub release, but
  anyone on your LAN can read the exact version from their names; their
  index, `GET /v1/dist`, stays behind the key;
- cover images, `GET /v1/covers/{appid}/{signature}`, which take the key
  in derived form instead of a header, because an `<img>` cannot send one:
  the signature is an HMAC keyed with `VAULT_API_KEY`, handed out only by
  the authenticated game list. Without the key no cover URL can be built;
  a URL that leaks shows that one cover until the cover changes or the
  key is rotated.

`VAULT_SETTINGS_READONLY` is narrower than its name: it makes
`PATCH /v1/settings` answer `403` and does nothing else. The Steam Web API
key (`PUT`/`DELETE /v1/steam/key`, its field in the Settings screen stays
usable), client names, prefill and other jobs, cache deletes and garbage
collection all stay writable for anyone holding the key. It keeps a
headless or GitOps setup's settings in `.env`; it is not a second, weaker
key. The shipped compose file forwards it. Details: threat model
[§7](docs/security/threat-model.md#7-the-api-key-and-the-read-only--bypass-modes).

## FAQ

**Does this work for guests, without installing anything?**
Yes — that's the point. Any Steam client on the LAN that resolves
`*.steamcontent.com` to this cache server (because of the DNS rewrite) is
served automatically: no account, no vault-agent install, no app, zero
per-device setup. Because vault-core stores on the first miss
([ADR-0001](docs/adr/0001-proxy-store-feasibility.md)), the very first
guest's download already fills the cache for everyone downloading the same
game afterward — nobody has to be "first" on purpose.

**What about clients that bypass the cache (IPv6, DNS-over-HTTPS)?**
DNS-based redirection only works if the client actually asks *your* DNS
server and only for the record types you've overridden. If your resolver
still forwards `AAAA` queries (the IPv6 lookup — see the DNS section above)
for `*.steamcontent.com` upstream, IPv6-capable clients will silently
connect straight to Valve over IPv6 — no error, no log entry, the cache
just never gets used for that client. `dns/README.md` documents closing
this for every common resolver. Per-client bypass detection is shipped:
`GET /v1/clients` (surfaced in both the web UI and the Android app) groups
clients into bypassing/healthy, and it fails toward *not* accusing a
client — a false accusation is treated as worse than a missed one. A
client that uses Steam's own LAN peer-to-peer transfers instead of the
cache is expected and not a bypass.

**Can I delete just one game from the cache?**
Yes — this is the core design goal. `DELETE /v1/cache/{appid}` removes that
app's depot folders. Depots shared between multiple tracked games are
detected and protected from deletion while any co-owning game still has
cached content (see `docs/PROJECT_PLAN.md` §4).

**What happens when a game updates — does the cache go stale?**
The primary check is a scheduled SteamPrefill run *without* `--force`
([ADR-0006](docs/adr/0006-staleness-via-nonforced-prefill.md)):
SteamPrefill's own up-to-date bookkeeping makes this a ~3-second,
zero-download no-op for an app that's already current, and a real (but
minimal — only the changed chunks) fetch when it isn't; by default, that
sweep widens to include cached-but-not-installed games too — a game with
nobody currently reporting it installed still gets kept current
([ADR-0014](docs/adr/0014-sweep-cached-and-auto-gc-default-on.md), an
operator can opt back out). Between sweeps, a third-party manifest oracle
(`VAULT_MANIFEST_ORACLE`, **on by default** since 2026-10-13, `off` to opt
out) checks every cached game for updates in the background, independent of
the schedule window, by sending its app id to `api.steamcmd.net` (metadata
only, no download); `GET /v1/games` carries the resulting
`update_available` flag, which web and app show as "Update available".
Garbage collection (**GC**: clearing out
the chunks a game update leaves behind that no cached version of the game
needs any more) reclaims that orphaned space via
`POST /v1/cache/{appid}/gc`, diffing cached chunks against the current
manifest rather than guessing by file age. Manual calls to that endpoint
are **dry-run by default at every layer**; deleting anything through it
requires the explicit opt-in `{"execute": true}`
([ADR-0007](docs/adr/0007-manifest-diff-gc.md)). The *automatic* GC that
runs after a scheduled prefill actually updates something is a separate
setting (`VAULT_AUTO_GC`) that now defaults to `execute` — paired with the
cached-sweep default above so keeping the cache current doesn't quietly
grow it forever; see ADR-0014 for that pairing and how to turn it back to
`dry-run`/`off`.

**Is my Steam account safe?**
SteamHangar's own components never see your Steam password. The one-time
SteamPrefill login happens interactively in your own terminal (inside the
`vault-runner` container). Signing in to the web UI or the Android app both
use Steam's own "Sign in with Steam" OpenID flow against Valve's login
page — the credential never passes through anything in this repository.
Library data for both frontends is fetched through vault-api's own opt-in
relay using one operator-entered key, never each user's own — see "Your
keys, and where they stop" above for exactly what that buys you and what it
costs ([ADR-0004](docs/adr/0004-steam-credentials-never-touch-steamvault.md)).

## Status

**v0.1.0 is the first stable release.** Container images, the signed Android
app and the vault-agent files are published with every
[release](https://github.com/steamhangar/steamhangar/releases); v0.1.x gets
bug fixes only. The code is covered by automated tests and its release
candidates run on the maintainer's home server, which is one setup, not
many: what has not been tested is listed under [Roadmap](#roadmap) below and
in the [release notes](docs/release-notes/v0.1.0.md#known-limitations).
[`docs/PROJECT_PLAN.md`](docs/PROJECT_PLAN.md) §7, §11 and §12 hold the
detailed checklists.

| Phase | What it covers | Status |
|---|---|---|
| 0 — Feasibility proof of concept | Validate path-faithful storage against real Steam traffic | Done |
| 1 — vault-core + vault-api minimum viable product (MVP) | Cache core, API skeleton, prefill orchestration, size/deletion, Docker Compose | Done |
| 2 — vault-agent | Windows + Linux/SteamOS PC listener, hosts-file mode, task/service packaging | Done |
| 3 — Scheduler & update logic | Staleness detection, manifest-based garbage collection, job pause/cancel, per-client bypass detection, webhooks | Done |
| 4a — Web UI | Browser single-page application served by vault-api | Done — CI-gated test suite |
| 4b — Android app | Kotlin/Compose app with system-VPN and public-domain connectivity profiles | Done — CI-gated JVM test suite, in use on a real phone (no automated device tests; see Roadmap) |
| 5 — Community release | README, license, continuous integration, security policy & threat model | Done — images, app and agent are published; the public announcement comes later |

## Roadmap

The next versions are planned in [`docs/planning/`](docs/planning/README.md):
first a rename to GameHangar, then privacy settings, one key per device with
an agent installer, storage limits, Steam login by QR code, several Steam
accounts and more flexible schedules. Order and content can change, and there
are no dates.

Still open today; nothing in this list is done, and not all of it is planned
for a version:

- **An embedded Tailscale client inside the Android app itself (`tsnet`).**
  The app already reaches a vault over a regular Tailscale app installed
  separately on the phone today (the system-VPN connectivity profile
  covers this); folding Tailscale's own userspace client directly into the
  app, so that separate app is no longer needed, is designed as an
  additive profile but not built.
- **Android tests on a device.** The signed app is in use on a real phone,
  but the automated suite runs only on the JVM: no instrumented tests, no
  emulator run, and no check with a screen reader (TalkBack).
- **The web UI's own still-open validation list:** real screen-reader
  testing, how cover art actually renders on a phone browser, and
  performance at a much larger library size than has been tested so far —
  none blocking, all honestly unverified rather than assumed fine.
- **A macvlan deploy example for hosts whose port 80 is already taken.**
  Steam clients require plain HTTP on port 80, so on a server where a
  reverse proxy (Traefik, Nginx Proxy Manager) already owns that port,
  the cache needs a second LAN address. Today that means a host-side IP
  alias plus pinning the proxy to the primary address — which works and
  is the established pattern for cache setups on a single host, but
  involves platform-specific network clicks. Planned: a documented
  compose override giving the cache container its own LAN IP via a
  macvlan network, shipped as an example with its trade-offs stated
  (the host itself cannot reach a macvlan container directly, which
  affects same-host health probes and DNS targets).
- **External integrations beyond the generic webhook already shipped:**
  delivering to several webhook targets at once instead of exactly one,
  native Discord/Slack payload formats (Discord currently needs a relay in
  between, since it rejects the generic JSON envelope outright), named API
  keys scoped to read / enqueue / destructive actions instead of one key
  for everything, structured log export for external log-aggregation
  tools, and per-target payload scoping so a shared notification channel
  doesn't have to see every device's IP address.
- **Announcement.** The project is published but not announced yet. That is
  planned for a later version — framed as a complement or alternative, never
  a "LanCache killer".

## More documentation

- [`docs/PROJECT_PLAN.md`](docs/PROJECT_PLAN.md) — vision, requirements, full
  architecture, phase plan, deployment notes, and open risks
- [`docs/adr/`](docs/adr/) — architecture decision records: feasibility,
  Linux/SteamOS agent scope, depot mapping, credentials, agent language,
  staleness, garbage collection, the cache-event feed, persisted settings,
  the relay privacy gate, the egress lock, the prefill-runner split, the
  product rename to SteamHangar, and the cached-sweep/auto-GC default-on
  decision
- [`DESIGN.md`](DESIGN.md) — design rules for the web UI and the Android
  app: colour roles, status tones, type, spacing, motion, and where the
  token values live
- [`core/README.md`](core/README.md) — vault-core (nginx cache) internals
- [`api/README.md`](api/README.md) — vault-api endpoints, schema, and
  configuration
- [`agent/README.md`](agent/README.md) — vault-agent build, install, and
  hosts-file mode
- [`dns/README.md`](dns/README.md) — vault-dns and DNS rewrite instructions
  for AdGuard Home / Pi-hole / dnsmasq / Unbound
- [`deploy/README.md`](deploy/README.md) — full deployment reference,
  including ["Egress lock"](deploy/README.md#egress-lock-vault-api-loses-its-default-route-out) —
  vault-api's container has no default route to the internet, with a
  five-minute recipe to verify that yourself
- [`docs/security/threat-model.md`](docs/security/threat-model.md) — the
  trust boundary, the cache contents, where credentials actually live, the
  personal-data surface, outbound data flows, and what this project
  deliberately does not defend against, cited by file/line against shipped
  code
- [`SECURITY.md`](SECURITY.md) — how to report a vulnerability privately

## License

**Apache-2.0** — permissive, includes a patent grant, chosen deliberately
over AGPL to keep the barrier low for contributors and companies alike
(see `docs/PROJECT_PLAN.md` §7, Phase 5 and [`LICENSE`](LICENSE)).
Contributions are accepted under the same license — see
[`CONTRIBUTING.md`](CONTRIBUTING.md).
