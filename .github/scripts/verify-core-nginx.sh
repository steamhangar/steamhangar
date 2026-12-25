#!/usr/bin/env bash
# vault-core CI gate (WP 5.1): `nginx -t` against the RENDERED container
# config, inside the exact pinned upstream nginx image -- the template
# core/docker/nginx.conf.template is the one config source since
# NGINX-DUP-1 (the native core/nginx/nginx.conf is retired; see
# core/README.md "The Docker image").
#
# Explicitly OUT of scope here (per the WP 5.1 brief): no `docker build` of
# any SteamHangar image (that would start crossing into image-publishing
# territory, WP 5.5's job, and it is unnecessary anyway -- rendering the
# template needs only the stock upstream image plus core/docker/*.sh, none
# of which requires a build step). This script only ever `docker pull`s a
# public, by-digest-pinned base image and `docker run`s it.
#
# --- Review round 2 (S1): the REAL render path, not a hand-rolled one ------
# Round 1 of this script called `envsubst` itself instead of the base
# image's actual /docker-entrypoint.d/20-envsubst-on-templates.sh hook, to
# avoid depending on that hook's exact file name (an upstream implementation
# detail). The reviewer correctly pushed back: that also means round 1 never
# exercised the REAL render wiring (NGINX_ENVSUBST_FILTER and friends) at
# all -- it only ever tested this script's own idea of what that wiring
# does. This version mounts the template + our five owned hook scripts into
# their REAL container paths, sets the exact ENV vars core/Dockerfile sets,
# and lets the image's OWN stock /docker-entrypoint.sh run every hook in
# /docker-entrypoint.d/ (the stock ones this repo doesn't own, plus our
# 25-, 26-, 27-, 28- and 40-) in the same sorted order the real container uses, before
# `nginx -t` runs. The only deviation from "just run the image normally" is
# mechanical: --entrypoint is overridden to `sh` for one setup step (copying
# the two hook scripts into a real, non-bind-mounted, chmod-able location --
# a read-only bind mount cannot be chmod'd, and the stock entrypoint only
# executes hooks it can see are +x), and to let this script capture `nginx
# -t`'s exit code and still run the invariant assertions below afterward
# (calling /docker-entrypoint.sh as a plain foreground command, not via our
# own `exec`, returns control here once it's done). Functionally identical
# to `docker run ... "$IMAGE" nginx -t -p /vault -c /etc/nginx/nginx.conf`
# with no --entrypoint override at all, which is what actually ships.
#
# Runs on ubuntu-latest, which ships Docker preinstalled
# (actions/runner-images). No local Docker is required to develop this
# script -- it was written and read-reviewed without Docker (none available
# on the dev machine, a standing constraint noted in docs/LEARNINGS.md /
# memory) and is therefore CI-only verified beyond the docker-free checks below;
# see the WP 5.1 coder report for what *was* verified locally.
set -euo pipefail

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
repo_root="$(cd "$script_dir/../.." && pwd)"
core_dir="$repo_root/core"
dockerfile="$core_dir/Dockerfile"

for f in "$dockerfile" \
         "$core_dir/docker/nginx.conf.template" \
         "$core_dir/docker/21-vault-volume-ownership.sh" \
         "$core_dir/docker/25-vault-eventlog.sh" \
         "$core_dir/docker/26-vault-tls-passthrough.sh" \
         "$core_dir/docker/27-vault-upstream-rate.sh" \
         "$script_dir/tls-sni-probe.sh" \
         "$script_dir/tls-preflight-tamper.cases" \
         "$script_dir/core-live-parity-rig.sh" \
         "$core_dir/docker/golden/vault-upstream-rate.conf" \
         "$core_dir/docker/28-vault-upstream-pool.sh" \
         "$core_dir/docker/golden/vault-upstream-pool.conf" \
         "$core_dir/docker/golden/vault-upstream-cap.conf" \
         "$core_dir/docker/golden/vault-settings-generation.conf" \
         "$core_dir/tests/test-upstream-pool-hook.sh" \
         "$core_dir/tests/test-tls-caps-hook.sh" \
         "$core_dir/docker/29-vault-build-version.sh" \
         "$core_dir/tests/test-build-version-hook.sh" \
         "$core_dir/tests/build-version-race-rig.sh" \
         "$core_dir/tests/test-root-only-dir.sh" \
         "$core_dir/tests/volume-ownership-race-rig.sh" \
         "$core_dir/docker/31-vault-debug-throughput.sh" \
         "$core_dir/tests/test-debug-throughput-hook.sh" \
         "$core_dir/tests/test_throughput_report.py" \
         "$core_dir/tests/fixtures/throughput-sample.log" \
         "$core_dir/tools/throughput-report.py" \
         "$core_dir/docker/40-vault-preflight.sh" \
         "$core_dir/docker/45-vault-eventlog-rotate.sh" \
         "$core_dir/tests/test-eventlog-rotate-hook.sh" \
         "$core_dir/tests/test-template-invariants.sh" \
         "$core_dir/docker/vault-settings-lib.sh" \
         "$core_dir/docker/15-vault-settings.envsh" \
         "$core_dir/docker/47-vault-settings-watch.sh" \
         "$core_dir/tests/fixtures/settings-grammar.tsv" \
         "$core_dir/tests/test-settings-grammar.sh" \
         "$core_dir/tests/test-settings-lib.sh" \
         "$core_dir/tests/test-settings-watch.sh"; do
    [ -f "$f" ] || { echo "missing expected file: $f" >&2; exit 1; }
done

# --- 0a. every COPY source is in the build context --------------------------
# A file that is COPY-ed but excluded by core/.dockerignore passes every
# docker-free check and only fails in the image build ("not found" in the
# build context; CORE-FIX-4a vault-upstream-cap.conf). Since NGINX-DUP-1 the
# image COPYs from docker/ only (the goldens moved to docker/golden/), and no
# .dockerignore pattern may match a COPY source or one of its parent
# directories. Matched with bash patterns, where `*` also crosses `/`: that
# is stricter than Docker's own matching, never looser, and `!` re-includes
# are not honoured (an image input must simply not be excluded). Docker-free,
# fails fast.
copy_srcs=()
while read -r _copy src _rest; do
    copy_srcs+=("$src")
    case "$src" in
        docker/*) [ -e "$core_dir/$src" ] || { echo "FAIL: Dockerfile COPYs '$src', which does not exist" >&2; exit 1; } ;;
        *) echo "FAIL: Dockerfile COPYs '$src' from outside core/docker/ (keep every image input under docker/, see core/.dockerignore)" >&2; exit 1 ;;
    esac
done < <(grep -E '^COPY [^ ]+ ' "$dockerfile")
while IFS= read -r pat || [ -n "$pat" ]; do
    pat=${pat%$'\r'}
    case "$pat" in ''|'#'*|'!'*) continue ;; esac
    pat=${pat#/}; pat=${pat%/}; pat=${pat//\*\*/*}
    for src in "${copy_srcs[@]}"; do
        p=$src
        while :; do
            # shellcheck disable=SC2053  # $pat is a pattern on purpose
            if [[ $p == $pat ]]; then
                echo "FAIL: core/.dockerignore pattern '$pat' matches '$p', which holds the image input '$src'" >&2
                exit 1
            fi
            case "$p" in */*) p=${p%/*} ;; *) break ;; esac
        done
    done
done < "$core_dir/.dockerignore"
[ "${#copy_srcs[@]}" -gt 0 ] || { echo "FAIL: no COPY line found in $dockerfile" >&2; exit 1; }

# --- 0. template invariants first (S3): pure POSIX, no Docker, ~1s ---------
# Fails fast and cheaply if the one config source broke a pinned invariant
# (the successor of the retired native-vs-template drift check, see the
# script's header) -- no point spending a docker pull/run cycle validating a
# rendered config that already failed this much narrower, much faster check.
echo "--- core/tests/test-template-invariants.sh ---"
sh "$core_dir/tests/test-template-invariants.sh"

# --- 0b. the upstream keepalive pool hook, docker-free (WP CORE-FEAT-1b) ---
# ADR-0017: renders VAULT_UPSTREAM_POOL_HOSTS lists through the real
# 28-vault-upstream-pool.sh (under `sh`, as the container runs it) into a
# temp dir and asserts the group shape and every refusal rule. Still no
# Docker; `nginx -t` on a rendered pool include in the pinned image is WP
# CORE-FEAT-1b2's job in the docker-based steps below.
echo "--- core/tests/test-upstream-pool-hook.sh ---"
bash "$core_dir/tests/test-upstream-pool-hook.sh"

# --- 0b-tls. the HTTPS passthrough caps, docker-free (WP CORE-FIX-4d) -------
# VAULT_TLS_CLIENT_MAX_CONNS / VAULT_TLS_MAX_CONNS through the real
# 26-vault-tls-passthrough.sh against a copy of the template: defaults,
# valid tuning, every refusal. nginx -t and the live cap: the tuned-caps
# render_and_test scenario below.
echo "--- core/tests/test-tls-caps-hook.sh ---"
bash "$core_dir/tests/test-tls-caps-hook.sh"

# --- 0b-ver. the build-version hook, docker-free (WP VER-2) -----------------
# 29-vault-build-version.sh writes vault-core's version file for vault-api's
# GET /v1/about. The docker-free test covers its grammar, the fail-closed
# "invalid", the atomic write, symlinks and the event-log collision refusal;
# render_and_test below runs it inside the REAL entrypoint chain and checks
# its order, and render_must_fail checks that the collision stops the boot.
echo "--- core/tests/test-build-version-hook.sh ---"
bash "$core_dir/tests/test-build-version-hook.sh"

# --- 0b-rot. the event-log rotation hook's start decisions (WP D15-ROT) ----
# Grammar refusals and every "loop not started" case, docker-free; the
# rotation itself runs live below ("event-log rotation").
echo "--- core/tests/test-eventlog-rotate-hook.sh ---"
bash "$core_dir/tests/test-eventlog-rotate-hook.sh"

# --- 0b-tp. the throughput debug hook (WP THROUGHPUT-DEBUG-1) ----------------
# Flag grammar, limits, marker rendering and the age/size pruning, docker-free;
# the directory, the startup line and the real nginx -t run in render_and_test
# ("throughput debug ON/OFF"). Then the analysis script's unit tests.
echo "--- core/tests/test-debug-throughput-hook.sh ---"
bash "$core_dir/tests/test-debug-throughput-hook.sh"
echo "--- core/tests/test_throughput_report.py ---"
python3 -m unittest "$core_dir/tests/test_throughput_report.py"

# --- 0b-d16c. the core settings path, docker-free (D16c) --------------------
# The shared grammar table against the real hooks (the Python twins run the
# same rows in api/tests/test_d16b_core_grammar.py), and the settings
# library + the boot hook 15- without a valid file. The render with a valid
# file runs in the pinned image below ("D16c: core settings at boot"); the
# runtime apply (watcher, reload, rollback) in deploy/tests/verify-stack.sh.
echo "--- core/tests/test-settings-grammar.sh ---"
bash "$core_dir/tests/test-settings-grammar.sh"
echo "--- core/tests/test-settings-lib.sh ---"
bash "$core_dir/tests/test-settings-lib.sh"
echo "--- core/tests/test-settings-watch.sh ---"
bash "$core_dir/tests/test-settings-watch.sh"

# --- 0b-own. the root-only directory predicate, docker-free (WP SEC-FIX-5) -----
# 21-, 25- and 29- decide with one predicate whether root may act on names in
# a directory; the three copies must be identical and the predicate right.
echo "--- core/tests/test-root-only-dir.sh ---"
bash "$core_dir/tests/test-root-only-dir.sh"

# --- 0c. ADR-0017 decision 5A: the upstream rate cap stays in @miss --------
# The keepalive pool (WP CORE-FEAT-1b) ships with the cap untouched, and the
# ADR asks for a CI assertion that `proxy_limit_rate $vault_upstream_rate;`
# is still inside location @miss of the config (both copies until
# NGINX-DUP-1, the template alone since). core/tests/test-template-invariants.sh
# (step 0, 2b and the exact @miss list in 2g) pins the same line and 2d pins
# the pool include's place directly after the rate include -- neither is
# repeated here beyond this one named assertion, docker-free, so a moved cap
# fails under the ADR's own name.
echo "--- ADR-0017 decision 5A: proxy_limit_rate \$vault_upstream_rate stays in @miss ---"
f="$core_dir/docker/nginx.conf.template"
n=$(grep -v '^[[:space:]]*#' "$f" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]][[:space:]]*/ /g' \
    | awk '/^location @miss [{]$/ { f = 1 } f { print; d += gsub(/[{]/, "&") - gsub(/[}]/, "&"); if (d <= 0) exit }' \
    | grep -c -x -F "proxy_limit_rate \$vault_upstream_rate;" || true)
if [ "$n" != "1" ]; then
    echo "FAIL (ADR-0017 decision 5A): 'proxy_limit_rate \$vault_upstream_rate;' found $n times inside location @miss of $f, expected exactly 1" >&2
    exit 1
fi
echo "decision 5A OK: proxy_limit_rate \$vault_upstream_rate; exactly once in @miss of ${f#"$repo_root"/}"

# --- S2: derive the pinned image ref from core/Dockerfile itself -----------
# Round 1 duplicated the tag+digest as a literal in this script -- a bump to
# core/Dockerfile's FROM line would silently leave this check validating a
# stale image. Read it from the one place that is actually allowed to change
# it.
IMAGE=$(sed -n 's/^FROM[[:space:]]\{1,\}//p' "$dockerfile" | head -n1)
case "$IMAGE" in
    *@sha256:*) : ;;
    *)
        echo "core/Dockerfile's FROM line does not pin a digest (@sha256:...): '$IMAGE'" >&2
        echo "Refusing to test against an unpinned/mutable image reference." >&2
        exit 1
        ;;
esac
echo "Pinned base image (from core/Dockerfile): $IMAGE"

# --- S-B: the NGINX_ENVSUBST_* values passed to `docker run -e` below are
# hand-duplicated from core/Dockerfile's ENV block (there is no equivalent
# of S2's "read the FROM line" trick for values spread across several ENV
# continuation lines). Assert they still match before relying on them, so a
# future edit to the Dockerfile's ENV block can't silently leave this script
# validating wiring the real image no longer uses.
for expected in \
    'NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates' \
    'NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx' \
    'NGINX_ENVSUBST_FILTER=^VAULT_'; do
    grep -qF -- "$expected" "$dockerfile" || {
        echo "core/Dockerfile no longer sets '$expected' -- this script's" >&2
        echo "hand-duplicated docker run -e flags are stale. Update both." >&2
        exit 1
    }
done

# --- WP SEC-FIX-5: vault-core's capability set, from deploy/compose.yaml -----
# Docker's default set includes CAP_FOWNER; the shipped compose does not
# (cap_drop ALL + five cap_add). A start hook that chmods a directory root no
# longer owns passed here with the default set and crash-looped the real
# stack (measured in verify-stack, WP SEC-FIX-5). The renders and rigs that
# model a real start run with exactly the compose set, read from the file.
mapfile -t core_caps < <(awk '/^  vault-core:$/ { svc = 1; next } svc && /^  [a-z]/ { exit }
    svc && /^    cap_add:$/ { c = 1; next } c && /^[[:space:]]*#/ { next }
    c && /^      - [A-Z_]+$/ { print $2; next } c { exit }' "$repo_root/deploy/compose.yaml")
if [ "${#core_caps[@]}" -lt 1 ]; then
    echo "could not read vault-core's cap_add list from deploy/compose.yaml" >&2
    exit 1
fi
CORE_CAP_ARGS=(--cap-drop ALL)
for c in "${core_caps[@]}"; do CORE_CAP_ARGS+=(--cap-add "$c"); done
echo "vault-core capability set (deploy/compose.yaml): ${core_caps[*]}"
case " ${core_caps[*]} " in
    *" FOWNER "*) echo "note: compose now grants FOWNER; the no-FOWNER renders below no longer model a restriction" ;;
esac

echo "docker pull $IMAGE"
docker pull "$IMAGE"

# --- WP CORE-FIX-3: the stream modules are compiled in, statically ----------
# The HTTPS passthrough needs ngx_stream_module and
# ngx_stream_ssl_preread_module. Both must be STATIC in the pinned image
# (no load_module line in the config); a base-image bump that drops them or
# turns them into dynamic modules fails here, before any render.
echo "--- nginx -V: stream + ssl_preread compiled in statically ---"
nginx_v=$(docker run --rm --network none --entrypoint nginx "$IMAGE" -V 2>&1)
printf '%s\n' "${nginx_v%%$'\n'*}"   # first line, no pipe: head exiting early SIGPIPEs printf under pipefail
for want in "--with-stream " "--with-stream_ssl_preread_module"; do
    case "$nginx_v" in
        *"$want"*) echo "module OK: $want" ;;
        *) echo "FAIL: '$want' missing from nginx -V of $IMAGE" >&2; exit 1 ;;
    esac
done
case "$nginx_v" in
    *"--with-stream=dynamic"*|*"--with-stream_ssl_preread_module=dynamic"*)
        echo "FAIL: the stream modules are dynamic in $IMAGE; the config has no load_module" >&2; exit 1 ;;
esac

# render_and_test <label> <VAULT_EVENT_LOG value> <expected access_log/vault_event directive count> [probe-guards] [VAULT_UPSTREAM_RATE] [VAULT_UPSTREAM_RATE_WINDOW] [rate mode: off|cap|window] [VAULT_TLS_PASSTHROUGH, "" = unset] [VAULT_UPSTREAM_POOL_HOSTS] [volume layout: new|old] [passthrough caps "client:total", "" = unset = 64:256]
#
# A non-empty 4th argument additionally STARTS the rendered nginx and probes
# the location /depot/ request guards over loopback (once is enough; the
# guards do not depend on the event-log state).
#
# Renders and validates once per VAULT_EVENT_LOG state -- the ADR-0008
# feature has two materially different code paths in
# core/docker/25-vault-eventlog.sh (strip the two access_log lines entirely
# vs. keep-and-validate them), and core/Dockerfile's own default is the OFF
# state, so both need their own `nginx -t` pass rather than trusting one to
# imply the other.
#
# Args 5-7 (WP TH-1a): the upstream rate cap env and which render shape the
# include must have -- "off" (no cap: one map, default 0), "cap" (800k
# around the clock: the 1024-bucket share map IS $vault_upstream_rate) or
# "window" (800k outside 22:30-06:15, a window that wraps midnight and has
# minute boundaries on both edges). The bucket/window assertions below are
# written for exactly those two inputs.
#
# Arg 8 (WP CORE-FIX-3): VAULT_TLS_PASSTHROUGH for this run; empty = not set
# at all (the hook's default, on). On: the stream block is asserted in the
# rendered config and, with probe-guards, .github/scripts/tls-sni-probe.sh
# sends raw ClientHellos at the live listener. Off: no stream trace may be
# rendered and, with probe-guards, nothing may answer on 443.
#
# Arg 9 (WP CORE-FEAT-1b2, ADR-0017): the upstream keepalive pool list,
# passed as VAULT_UPSTREAM_POOL_HOSTS the way args 5/6 pass the rate env.
# Every scenario asserts the rendered pool include against the number of
# hosts in that list (0 for the scenarios that do not set it: the empty
# render, still included). A non-empty list runs with --network none, see
# the pool block inside the container script.
#
# Arg 10 (WP SEC-FIX-5): the /vault layout before the entrypoint runs. "new"
# (default) is what core/Dockerfile ships: /vault, cache/, tmp/, logs/
# root:root 0755, cache/depot 101:101. "old" is a volume from an image before
# SEC-FIX-5: everything 101:101, an existing 101-owned event.log and version
# file -- the upgrade, which 21-vault-volume-ownership.sh must migrate. Every
# scenario asserts the ownership map the entrypoint leaves behind.
render_and_test() {
    local label="$1" event_log="$2" expected_directives="$3"
    local rate="${5:-}" window="${6:-}" rate_mode="${7:-off}" tls="${8:-}" tls_mode=on
    local pool="${9:-}" pool_n layout="${10:-new}" tls_caps="${11:-}"
    local -a tls_args=()
    [ -n "$tls" ] && tls_args=(-e VAULT_TLS_PASSTHROUGH="$tls")
    # Arg 11 (WP CORE-FIX-4d): the passthrough caps for this run; the
    # rendered lines and the live per-client cap (tls-sni-probe.sh reads
    # VAULT_TLS_CLIENT_MAX_CONNS) must follow them.
    local tls_client=64 tls_total=256
    if [ -n "$tls_caps" ]; then
        tls_client=${tls_caps%%:*}; tls_total=${tls_caps##*:}
        tls_args+=(-e VAULT_TLS_CLIENT_MAX_CONNS="$tls_client" -e VAULT_TLS_MAX_CONNS="$tls_total")
    fi
    case "$tls" in 0|false|off|no) tls_mode=off ;; esac
    pool_n=$(printf '%s' "$pool" | wc -w | tr -d ' ')
    # SEC-FIX-1: the guard-probe run gets no network at all. Its Host-allowlist
    # probes count any resolver or upstream attempt as a failure, and without
    # a network such an attempt can only show up locally (error log, access
    # log), never as a real DNS query or connection from the CI runner.
    # The pool scenarios run without a network too: `server <host> resolve`
    # is registered with no_resolve set, so `nginx -t` must parse a group
    # without looking its name up (ADR-0017 (d)); a network here would hide
    # a regression of that property.
    local -a net_args=()
    { [ -n "${4:-}" ] || [ -n "$pool" ]; } && net_args=(--network none)
    echo "--- nginx -t: $label (VAULT_EVENT_LOG='$event_log', VAULT_UPSTREAM_RATE='$rate', VAULT_UPSTREAM_RATE_WINDOW='$window', VAULT_TLS_PASSTHROUGH='${tls:-<unset>}', VAULT_UPSTREAM_POOL_HOSTS='$pool', layout $layout, TLS caps $tls_client/$tls_total) ---"
    docker run --rm "${net_args[@]}" "${tls_args[@]}" "${CORE_CAP_ARGS[@]}" \
        -v "$core_dir/docker:/workspace/core-docker:ro" \
        -v "$script_dir:/workspace/ci:ro" \
        -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
        -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
        -e NGINX_ENVSUBST_FILTER='^VAULT_' \
        -e VAULT_RESOLVER="1.1.1.1" \
        -e VAULT_EVENT_LOG="$event_log" \
        -e VAULT_DEBUG_THROUGHPUT="${DEBUG_TP:-}" \
        -e VAULT_NGINX_AIO="${TUNE_AIO:-}" \
        -e VAULT_NGINX_WORKERS="${TUNE_WORKERS:-}" \
        -e EXPECTED_TP="${DEBUG_TP_EXPECT:-0}" \
        -e EXPECTED_DIRECTIVES="$expected_directives" \
        -e PROBE_GUARDS="${4:-}" \
        -e VAULT_UPSTREAM_RATE="$rate" \
        -e VAULT_UPSTREAM_RATE_WINDOW="$window" \
        -e RATE_MODE="$rate_mode" \
        -e TLS_MODE="$tls_mode" \
        -e EXPECTED_TLS_CLIENT="$tls_client" \
        -e EXPECTED_TLS_TOTAL="$tls_total" \
        -e VAULT_UPSTREAM_POOL_HOSTS="$pool" \
        -e EXPECTED_POOL_GROUPS="$pool_n" \
        -e LAYOUT="$layout" \
        -e VAULT_BUILD_VERSION="0.1.0-rc9" \
        -e VAULT_BUILD_COMMIT="0123456789abcdef0123456789abcdef01234567" \
        --entrypoint sh \
        "$IMAGE" -c '
            set -eu

            # The /vault layout this scenario starts from (arg 10).
            # (chmod first: these containers run with the compose capability
            # set, no CAP_FOWNER, so root may chmod only what it owns.)
            mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp /vault/logs
            chmod 0755 /vault /vault/cache /vault/cache/depot /vault/tmp /vault/logs
            if [ "$LAYOUT" = old ]; then
                chown -R nginx:nginx /vault
                su -s /bin/sh -c ": > /vault/logs/event.log; printf old > /vault/logs/vault-core-version.json" nginx
            else
                chown root:root /vault /vault/cache /vault/tmp /vault/logs
                chown nginx:nginx /vault/cache/depot
            fi

            # Place the template + our five owned hooks at their REAL
            # container paths. Copied (not bind-mounted) specifically so
            # they land as regular files in this container'"'"'s own
            # writable layer -- a read-only bind mount cannot be chmod'"'"'d,
            # and the hooks need +x for the stock entrypoint to run
            # them at all (matching core/Dockerfile'"'"'s own
            # `chmod 0755 /docker-entrypoint.d/25-... ... /docker-entrypoint.d/40-...`
            # RUN step, reproduced here instead of via a build).
            cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
            # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
            sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
            cp /workspace/core-docker/21-vault-volume-ownership.sh /docker-entrypoint.d/21-vault-volume-ownership.sh
            cp /workspace/core-docker/25-vault-eventlog.sh /docker-entrypoint.d/25-vault-eventlog.sh
            cp /workspace/core-docker/26-vault-tls-passthrough.sh /docker-entrypoint.d/26-vault-tls-passthrough.sh
            cp /workspace/core-docker/27-vault-upstream-rate.sh /docker-entrypoint.d/27-vault-upstream-rate.sh
            cp /workspace/core-docker/28-vault-upstream-pool.sh /docker-entrypoint.d/28-vault-upstream-pool.sh
            cp /workspace/core-docker/29-vault-build-version.sh /docker-entrypoint.d/29-vault-build-version.sh
            cp /workspace/core-docker/31-vault-debug-throughput.sh /docker-entrypoint.d/31-vault-debug-throughput.sh
            cp /workspace/core-docker/40-vault-preflight.sh /docker-entrypoint.d/40-vault-preflight.sh
            cp /workspace/core-docker/45-vault-eventlog-rotate.sh /docker-entrypoint.d/45-vault-eventlog-rotate.sh
            chmod 0755 /docker-entrypoint.d/21-vault-volume-ownership.sh /docker-entrypoint.d/25-vault-eventlog.sh /docker-entrypoint.d/26-vault-tls-passthrough.sh /docker-entrypoint.d/27-vault-upstream-rate.sh /docker-entrypoint.d/28-vault-upstream-pool.sh /docker-entrypoint.d/29-vault-build-version.sh /docker-entrypoint.d/31-vault-debug-throughput.sh /docker-entrypoint.d/40-vault-preflight.sh /docker-entrypoint.d/45-vault-eventlog-rotate.sh

            # The REAL stock entrypoint: runs every /docker-entrypoint.d/*.sh
            # hook in sorted order (stock 10-/15-/20-envsubst, our 25-, stock
            # 30-, our 40-), using the real NGINX_ENVSUBST_FILTER mechanism,
            # then execs its argument list ("nginx -t ..."). Called as a
            # plain foreground command (no `exec` here) so control returns
            # to THIS shell afterward for the invariant assertions below --
            # everything up to and including nginx -t is otherwise exactly
            # what a real `docker run ... "$IMAGE" nginx -t -p /vault -c
            # /etc/nginx/nginx.conf` (no entrypoint override) would do.
            nginx_t_status=0
            # Output captured (and replayed) so the hook order can be read
            # back below (WP VER-2).
            /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf > /tmp/entrypoint.log 2>&1 || nginx_t_status=$?
            cat /tmp/entrypoint.log

            conf=/etc/nginx/nginx.conf
            [ -f "$conf" ] || { echo "FATAL: $conf was never rendered"; exit 1; }

            # --- S-A (WP 5.1 review round 3, latent false green) ----------
            # The stock 20-envsubst-on-templates.sh hook SOFT-FAILS: if the
            # template dir is missing, the output dir is unwritable, or a
            # future base image drops the hook entirely, it (or the
            # entrypoint around it) can return 0 without ever rendering our
            # template -- and the stock image already ships its OWN
            # /etc/nginx/nginx.conf at that exact path. In the OFF scenario
            # that stock config would ALSO show directive_count=0, matching
            # EXPECTED_DIRECTIVES and passing this check for entirely the
            # wrong reason. Guard against validating the wrong file: only
            # the SteamHangar template declares the vault_event log format,
            # so its absence means rendering never happened.
            grep -q "log_format vault_event" "$conf" || {
                echo "FATAL: $conf is not the SteamHangar config -- the template was never rendered"
                exit 1
            }

            # --- B1 pinned invariant (WP 5.1 review, blocker) -------------
            # Independent of nginx -t (a syntax check -- it has no opinion
            # on WHICH access_log directives are present): assert the
            # cache-event-log directive count matches this scenario exactly,
            # and that no half-rendered marker survives either way.
            directive_count=$(grep -cE "^[[:space:]]*access_log[[:space:]].*vault_event" "$conf" || true)
            marker_count=$(grep -c "# VAULT_EVENT_LOG_LINE" "$conf" || true)
            echo "directive_count=$directive_count (expected $EXPECTED_DIRECTIVES), marker_count=$marker_count (expected 0)"

            status=0
            if [ "$nginx_t_status" != "0" ]; then
                # N-a: this is the exit status of the WHOLE entrypoint
                # chain, not necessarily nginx -t itself -- a hook (e.g. our
                # own 40-vault-preflight.sh) aborting before nginx -t ever
                # runs lands here too, and "nginx -t exited N" would misname
                # it.
                echo "FAIL: entrypoint/nginx -t exited $nginx_t_status"
                status=1
            fi
            if [ "$directive_count" != "$EXPECTED_DIRECTIVES" ]; then
                echo "FAIL: expected $EXPECTED_DIRECTIVES vault_event access_log directive(s), found $directive_count"
                status=1
            fi
            if [ "${marker_count:-0}" != "0" ]; then
                echo "FAIL: $marker_count VAULT_EVENT_LOG_LINE marker(s) survived -- half-rendered config"
                status=1
            fi

            # --- WP THROUGHPUT-DEBUG-1: the opt-in debug log -----------------
            # OFF (flag unset): no vault_tp directive, no marker, and nothing
            # on disk. ON: exactly 3 directives (/depot/, @miss, heartbeat),
            # the directory exists (nginx -t opened the log), and this
            # `nginx -t` run wrote no startup line (not a server start).
            tp_count=$(grep -cE "^[[:space:]]*access_log[[:space:]].*vault_tp" "$conf" || true)
            tp_marker=$(grep -c "VAULT_DEBUG_TP_LINE" "$conf" || true)
            echo "debug throughput: directives=$tp_count (expected $EXPECTED_TP), markers=$tp_marker (expected 0)"
            [ "$tp_count" = "$EXPECTED_TP" ] || { echo "FAIL: vault_tp directive count $tp_count, expected $EXPECTED_TP"; status=1; }
            [ "$tp_marker" = 0 ] || { echo "FAIL: VAULT_DEBUG_TP_LINE marker(s) survived"; status=1; }
            if [ "$EXPECTED_TP" = 0 ]; then
                if grep -qE "vault_tp|throughput|VAULT_DEBUG" "$conf"; then
                    echo "FAIL: debug flag off but the rendered config still mentions vault_tp/throughput/VAULT_DEBUG"; status=1
                fi
                if [ -e /vault/logs/throughput-debug ]; then
                    echo "FAIL: debug flag off but /vault/logs/throughput-debug exists"; status=1
                fi
                grep -q "31-vault-debug-throughput.sh: VAULT_DEBUG_THROUGHPUT off" /tmp/entrypoint.log \
                    || { echo "FAIL: 31- did not report the flag off"; status=1; }
            else
                [ -d /vault/logs/throughput-debug ] || { echo "FAIL: debug flag on but the directory is missing"; status=1; }
                if [ -s /vault/logs/throughput-debug/throughput.log ]; then
                    echo "FAIL: nginx -t wrote into the debug log"; status=1
                fi
                grep -q "31-vault-debug-throughput.sh: throughput debug log ENABLED (not a server start" /tmp/entrypoint.log \
                    || { echo "FAIL: 31- did not report ON / not-a-server-start"; status=1; }
                # The $tcpinfo_* variables must exist in this nginx build:
                # nginx -t above already parsed them (an unknown variable is a config error).
                grep -q "tcpinfo_rtt" "$conf" || { echo "FAIL: log_format lacks tcpinfo_rtt"; status=1; }
            fi

            # --- WP TUNE-1a / AIO-DEFAULT-1b: the tuning switches ---------------
            # VAULT_NGINX_AIO unset/empty/threads: `aio threads;` + `sendfile
            # off;` (the default since rc21, ADR-0030), and nginx -t above
            # accepted them. `off` (the opt-out): no aio, the shipped
            # `sendfile on;` stays. WORKERS unset: the shipped line stays.
            if [ "$VAULT_NGINX_AIO" != off ]; then
                [ "$(grep -cx "    aio threads;" "$conf")" = 1 ] || { echo "FAIL: VAULT_NGINX_AIO=[$VAULT_NGINX_AIO] (default threads) but not exactly one aio threads line"; status=1; }
                grep -qx "    sendfile      off;" "$conf" || { echo "FAIL: aio threads but sendfile is not off"; status=1; }
                ! grep -qx "    sendfile      on;" "$conf" || { echo "FAIL: sendfile on survived"; status=1; }
                grep -q "31-vault-debug-throughput.sh: VAULT_NGINX_AIO=.*aio threads;. added to http" /tmp/entrypoint.log \
                    || { echo "FAIL: 31- did not log the aio threads render"; status=1; }
            else
                ! grep -qE "^[[:space:]]*aio[[:space:]]" "$conf" || { echo "FAIL: aio set while VAULT_NGINX_AIO=off"; status=1; }
                grep -qx "    sendfile      on;" "$conf" || { echo "FAIL: shipped sendfile on line missing with VAULT_NGINX_AIO=off"; status=1; }
                grep -q "31-vault-debug-throughput.sh: VAULT_NGINX_AIO=off: no aio" /tmp/entrypoint.log \
                    || { echo "FAIL: 31- did not log the AIO opt-out"; status=1; }
            fi
            if [ -n "$VAULT_NGINX_WORKERS" ]; then
                grep -qx "worker_processes  $VAULT_NGINX_WORKERS;" "$conf" || { echo "FAIL: worker_processes  $VAULT_NGINX_WORKERS; not rendered"; status=1; }
            else
                grep -qx "worker_processes  1;" "$conf" || { echo "FAIL: shipped worker_processes  1; missing"; status=1; }
            fi
            echo "tuning: aio=${VAULT_NGINX_AIO:-} workers=${VAULT_NGINX_WORKERS:-} checked"

            # --- WP VER-2: the build-version hook ran in the real chain ------
            # The stock entrypoint logs "Launching <hook>" per hook in sorted
            # order. 29- must run after the envsubst render and 25..28 and
            # before the preflight; it touches no config, but the order is
            # the contract core/README.md states. The file it wrote must be
            # exactly the reviewed JSON for the -e values above, 0644, under
            # /vault/logs (outside the document root, on the shared volume).
            launch_line() { grep -n "Launching /docker-entrypoint.d/$1" /tmp/entrypoint.log | head -n1 | cut -d: -f1; }
            l20=$(launch_line 20-envsubst-on-templates.sh); l21=$(launch_line 21-vault-volume-ownership.sh)
            l25=$(launch_line 25-vault-eventlog.sh); l28=$(launch_line 28-vault-upstream-pool.sh)
            l29=$(launch_line 29-vault-build-version.sh); l40=$(launch_line 40-vault-preflight.sh)
            if [ -n "$l20" ] && [ -n "$l28" ] && [ -n "$l29" ] && [ -n "$l40" ] \
               && [ "$l20" -lt "$l29" ] && [ "$l28" -lt "$l29" ] && [ "$l29" -lt "$l40" ]; then
                echo "VER-2 OK: hook order 20-envsubst ($l20) < 28-pool ($l28) < 29-build-version ($l29) < 40-preflight ($l40)"
            else
                echo "FAIL (VER-2): hook order wrong or a hook did not run: 20=$l20 28=$l28 29=$l29 40=$l40"
                status=1
            fi
            # SEC-FIX-5: 21- fixes the volume before any hook touches it.
            if [ -n "$l20" ] && [ -n "$l21" ] && [ -n "$l25" ] && [ "$l20" -lt "$l21" ] && [ "$l21" -lt "$l25" ]; then
                echo "SEC-FIX-5 OK: hook order 20-envsubst ($l20) < 21-volume-ownership ($l21) < 25-eventlog ($l25)"
            else
                echo "FAIL (SEC-FIX-5): hook order wrong or a hook did not run: 20=$l20 21=$l21 25=$l25"
                status=1
            fi
            # WP D15-ROT: 45- runs after the preflight and, for this
            # `nginx -t` run, never forks its rotation loop (a forked loop
            # would hold a reader of this output open).
            l45=$(launch_line 45-vault-eventlog-rotate.sh)
            if [ -n "$VAULT_EVENT_LOG" ]; then
                want45="45-vault-eventlog-rotate.sh: not a server start"
            else
                want45="45-vault-eventlog-rotate.sh: VAULT_EVENT_LOG unset/empty -- no cache-event log, no rotation"
            fi
            if [ -n "$l40" ] && [ -n "$l45" ] && [ "$l40" -lt "$l45" ] && grep -qF "$want45" /tmp/entrypoint.log \
               && ! grep -q "45-vault-eventlog-rotate.sh: rotating " /tmp/entrypoint.log; then
                echo "D15-ROT OK: 40-preflight ($l40) < 45-eventlog-rotate ($l45), loop not started for nginx -t"
            else
                echo "FAIL (D15-ROT): 45-vault-eventlog-rotate.sh did not run after 40- (40=$l40 45=$l45) or did not log \"$want45\""
                status=1
            fi
            vf=/vault/logs/vault-core-version.json
            if grep -qx "{\"component\":\"vault-core\",\"version\":\"0.1.0-rc9\",\"commit\":\"0123456789abcdef0123456789abcdef01234567\",\"recorded_at\":\"[0-9]\{4\}-[0-9][0-9]-[0-9][0-9]T[0-9][0-9]:[0-9][0-9]:[0-9][0-9]Z\"}" "$vf" 2>/dev/null \
               && [ ! -L "$vf" ] && [ "$(stat -c %a "$vf")" = "644" ] && [ "$(stat -c %u:%g "$vf")" = "0:0" ]; then
                echo "VER-2 OK: $vf rendered by the real entrypoint, mode 0644, owned by root in a root-only logs/ (SEC-FIX-5)"
            else
                echo "FAIL (VER-2): $vf missing, wrong, not 0644 or not owned 0:0: $(stat -c "%a %u:%g" "$vf" 2>&1) $(head -c 300 "$vf" 2>&1)"
                status=1
            fi

            # --- SEC-FIX-5: the ownership map the entrypoint leaves ---------
            # Root (hooks, nginx master) opens names in these four; uid 101
            # must not be able to rename any of them. The workers write
            # cache/depot and the temp dirs. Same map for both layouts: the
            # old one must have been migrated.
            own_expect() {
                got=$(stat -c "%u:%g %a" "$2" 2>&1)
                if [ "$got" = "$1" ]; then echo "SEC-FIX-5 OK ($LAYOUT): $2 is $got"; else echo "FAIL (SEC-FIX-5, $LAYOUT): $2 is $got, expected $1"; status=1; fi
            }
            for d in /vault /vault/cache /vault/tmp /vault/logs; do own_expect "0:0 755" "$d"; done
            own_expect "101:101 755" /vault/cache/depot
            for t in proxy client_body fastcgi uwsgi scgi; do own_expect "101:101 700" "/vault/tmp/$t"; done
            for d in /vault /vault/cache /vault/tmp /vault/logs; do
                if su -s /bin/sh -c "ln -s / $d/.uid101-probe" nginx 2>/dev/null; then
                    echo "FAIL (SEC-FIX-5, $LAYOUT): uid 101 can create a name in $d"
                    rm -f "$d/.uid101-probe"; status=1
                else
                    echo "SEC-FIX-5 OK ($LAYOUT): uid 101 cannot create a name in $d"
                fi
            done
            if [ "$LAYOUT" = old ]; then
                if grep -q "21-vault-volume-ownership.sh: /vault: 101:101 755 -> 0:0 755 (migrated)" /tmp/entrypoint.log; then
                    echo "SEC-FIX-5 OK (old): 21- logged the migration of /vault"
                else
                    echo "FAIL (SEC-FIX-5, old): no migration line for /vault in the entrypoint output"; status=1
                fi
            fi
            if grep -q "vault-core-version" "$conf"; then
                echo "FAIL (VER-2): the rendered nginx config mentions the version file; it must not be served"
                status=1
            fi

            # --- Pre-freeze review S3/P6: event-log file ownership ---------
            # (SEC-FIX-5: in the root-only logs/ checked above, so uid 101
            # owns the file -- vault-api truncates it -- but cannot rename it.)
            # nginx -t (like a real start) opens every access_log from the
            # root master process. 25-vault-eventlog.sh must have created
            # the file first and owned it to uid/gid 101 -- the numeric
            # identity vault-api runs as (api/Dockerfile), whose sweeper
            # truncates this file. A root:root file here is the regression.
            if [ -n "$VAULT_EVENT_LOG" ]; then
                nginx_ids="$(id -u nginx):$(id -g nginx)"
                if [ "$nginx_ids" != "101:101" ]; then
                    echo "FAIL: nginx user is $nginx_ids in this image, expected 101:101 (api/Dockerfile pins vault-api to 101)"
                    status=1
                fi
                owner=$(stat -c %u:%g "$VAULT_EVENT_LOG" 2>/dev/null || echo missing)
                echo "event log owner=$owner (expected 101:101)"
                if [ "$owner" != "101:101" ]; then
                    echo "FAIL: $VAULT_EVENT_LOG owner is $owner, expected 101:101 -- vault-api could not truncate it"
                    status=1
                fi
            fi

            # --- WP TH-1a: the upstream rate cap, structurally ----------
            # proxy_limit_rate only acts on buffered responses; pin the
            # wiring in the RENDERED config (not just the template), then
            # the include 27-vault-upstream-rate.sh rendered for this
            # scenario env.
            for want in "include vault-upstream-rate.conf;" "proxy_buffering on;" \
                        "proxy_ignore_headers X-Accel-Buffering;" "proxy_limit_rate \$vault_upstream_rate;"; do
                n=$(grep -v "^[[:space:]]*#" "$conf" | sed -e "s/^[[:space:]]*//" -e "s/[[:space:]][[:space:]]*/ /g" | grep -c -x -F "$want" || true)
                if [ "$n" != "1" ]; then
                    echo "FAIL: expected exactly 1 \"$want\" in the rendered $conf, found $n"
                    status=1
                fi
            done
            # ... and all three INSIDE location @miss: a named location
            # inherits nothing from /depot/, so the counts above would still
            # be 1 with the lines moved one block up and the cap gone.
            miss=$(grep -v "^[[:space:]]*#" "$conf" | sed -e "s/^[[:space:]]*//" -e "s/[[:space:]][[:space:]]*/ /g" \
                | awk "/^location @miss [{]\$/ { f = 1 } f { print; d += gsub(/[{]/, \"&\") - gsub(/[}]/, \"&\"); if (d <= 0) exit }")
            [ -n "$miss" ] || { echo "FAIL: no location @miss block in the rendered $conf"; status=1; }
            for want in "proxy_buffering on;" "proxy_ignore_headers X-Accel-Buffering;" "proxy_limit_rate \$vault_upstream_rate;"; do
                n=$(printf "%s\n" "$miss" | grep -c -x -F "$want" || true)
                if [ "$n" != "1" ]; then
                    echo "FAIL: \"$want\" is not inside location @miss in the rendered $conf (found $n there)"
                    status=1
                fi
            done
            if grep -q "^[[:space:]]*proxy_buffering[[:space:]][[:space:]]*off" "$conf"; then
                echo "FAIL: proxy_buffering off in $conf -- the upstream cap would not apply"
                status=1
            fi
            rc=/etc/nginx/vault-upstream-rate.conf
            rate_ok() {
                if grep -qx -F -- "$1" "$rc"; then :; else echo "FAIL ($RATE_MODE): \"$1\" missing from $rc"; status=1; fi
            }
            rate_absent() {
                if grep -q -F -- "$1" "$rc"; then echo "FAIL ($RATE_MODE): \"$1\" must not be in $rc"; status=1; fi
            }
            if [ ! -f "$rc" ]; then
                echo "FAIL: $rc was never rendered"
                status=1
            else
                buckets=$(grep -cE "^    [0-9]+ [1-9][0-9]*;$" "$rc" || true)
                patterns=$(grep -c "^    \"~" "$rc" || true)
                case "$RATE_MODE" in
                    off)
                        rate_ok "map \$time_iso8601 \$vault_upstream_rate {"
                        rate_ok "    default 0;"
                        rate_absent "connections_"
                        [ "$buckets" = "0" ] || { echo "FAIL (off): $buckets bucket lines rendered"; status=1; } ;;
                    cap)
                        rate_ok "map \$connections_writing \$vault_upstream_rate {"
                        rate_ok "    1 819200;"
                        rate_ok "    8 102400;"
                        rate_ok "    1024 800;"
                        rate_ok "    default 800;"
                        rate_absent "time_iso8601"
                        [ "$buckets" = "1024" ] || { echo "FAIL (cap): expected 1024 bucket lines, found $buckets"; status=1; } ;;
                    window)
                        rate_ok "map \$connections_writing \$vault_upstream_rate_share {"
                        rate_ok "    1 819200;"
                        rate_ok "    8 102400;"
                        rate_ok "    1024 800;"
                        rate_ok "    default 800;"
                        rate_ok "map \$time_iso8601 \$vault_upstream_in_window {"
                        rate_ok "    default 0;"
                        # 22:30-06:15: minute edge at 22:30 (inclusive) and
                        # 06:15 (exclusive), whole hours 23 and 00-05 between,
                        # across midnight.
                        P="^[0-9]{4}-[0-9]{2}-[0-9]{2}T"
                        rate_ok "    \"~${P}22:(?:3[0-9]|4[0-9]|5[0-9])\" 1;"
                        for hh in 23 00 01 02 03 04 05; do rate_ok "    \"~${P}${hh}:\" 1;"; done
                        rate_ok "    \"~${P}06:(?:0[0-9]|1[0-4])\" 1;"
                        [ "$patterns" = "9" ] || { echo "FAIL (window): expected 9 time patterns, found $patterns"; status=1; }
                        rate_ok "map \$vault_upstream_in_window \$vault_upstream_rate {"
                        rate_ok "    1 0;"
                        rate_ok "    default \$vault_upstream_rate_share;"
                        [ "$buckets" = "1024" ] || { echo "FAIL (window): expected 1024 bucket lines, found $buckets"; status=1; } ;;
                    *) echo "FAIL: unknown RATE_MODE $RATE_MODE"; status=1 ;;
                esac
                echo "upstream rate include ($RATE_MODE): $buckets bucket line(s), $patterns time pattern(s)"
            fi

            # --- WP CORE-FIX-3: the HTTPS passthrough, structurally -------
            # Counted on the RENDERED directives (comments stripped), for
            # the mode 26-vault-tls-passthrough.sh was asked for.
            directives=$(grep -v "^[[:space:]]*#" "$conf" | sed -e "s/^[[:space:]]*//" -e "s/[[:space:]][[:space:]]*/ /g")
            tls_n() { printf "%s\n" "$directives" | grep -c -x -F -- "$1" || true; }
            if [ "$TLS_MODE" = "on" ]; then
                for want in "stream {" "listen 443;" "ssl_preread on;" "proxy_next_upstream off;" \
                            "proxy_pass \$vault_tls_upstream;" "access_log /dev/stdout vault_tls;" \
                            "limit_conn vault_tls_client $EXPECTED_TLS_CLIENT;" "limit_conn vault_tls_total $EXPECTED_TLS_TOTAL;"; do
                    [ "$(tls_n "$want")" = "1" ] || { echo "FAIL (tls on): expected exactly 1 \"$want\" in the rendered $conf, found $(tls_n "$want")"; status=1; }
                done
                [ "$(tls_n "resolver 1.1.1.1 ipv6=off valid=30s;")" = "2" ] || { echo "FAIL (tls on): the stream block does not use VAULT_RESOLVER (expected 2 rendered resolver lines)"; status=1; }
            else
                n=$(printf "%s\n" "$directives" | grep -c -E "^(stream [{]|ssl_preread |listen ([^;]*:)?443[ ;])|vault_tls" || true)
                [ "$n" = "0" ] || { echo "FAIL (tls off): $n stream/443/vault_tls directive(s) survived in the rendered $conf"; status=1; }
                [ "$(tls_n "resolver 1.1.1.1 ipv6=off valid=30s;")" = "1" ] || { echo "FAIL (tls off): expected exactly the http resolver line"; status=1; }
                [ "$(tls_n "listen 80;")" = "1" ] || { echo "FAIL (tls off): the HTTP listener is gone"; status=1; }
            fi
            echo "tls passthrough ($TLS_MODE): rendered as requested"

            # --- WP CORE-FEAT-1b2 (ADR-0017): the upstream keepalive pool --
            # The include is wired in the RENDERED config (its place directly
            # after the rate include is pinned in the template by
            # core/tests/test-template-invariants.sh, step 2d -- not repeated here), and
            # 28-vault-upstream-pool.sh rendered the group file for this
            # scenario'"'"'s VAULT_UPSTREAM_POOL_HOSTS: N upstream blocks, N
            # `server <host> resolve max_fails=0;`, N `keepalive 8;`, N
            # `keepalive_timeout 50s;`, N zone lines of which exactly one
            # carries the size (none for N = 0), and no resolver directive
            # (the groups inherit the http-level one). nginx -t has already
            # accepted this file via the include -- and did so with
            # --network none for N > 0, because `server ... resolve` sets
            # no_resolve at parse time (ADR-0017 (d)): the names are only
            # ever looked up at run time through the http-level resolver.
            # The rendered file is printed so the gate log shows the groups.
            n=$(grep -v "^[[:space:]]*#" "$conf" | sed -e "s/^[[:space:]]*//" -e "s/[[:space:]][[:space:]]*/ /g" | grep -c -x -F "include vault-upstream-pool.conf;" || true)
            if [ "$n" != "1" ]; then
                echo "FAIL: expected exactly 1 \"include vault-upstream-pool.conf;\" in the rendered $conf, found $n"
                status=1
            fi
            pc=/etc/nginx/vault-upstream-pool.conf
            if [ ! -f "$pc" ]; then
                echo "FAIL: $pc was never rendered"
                status=1
            else
                echo "--- rendered $pc (VAULT_UPSTREAM_POOL_HOSTS='"'"'$VAULT_UPSTREAM_POOL_HOSTS'"'"') ---"
                cat "$pc"
                pool_expect() {
                    c=$(grep -c -- "$2" "$pc" || true)
                    if [ "$c" != "$1" ]; then echo "FAIL (pool): expected $1 $3 line(s) in $pc, found $c"; status=1; fi
                }
                pool_expect "$EXPECTED_POOL_GROUPS" "^upstream [a-z0-9.-]* {\$"                      "upstream block"
                pool_expect "$EXPECTED_POOL_GROUPS" "^    server [a-z0-9.-]* resolve max_fails=0;\$" "server <host> resolve max_fails=0;"
                pool_expect "$EXPECTED_POOL_GROUPS" "^    keepalive 8;\$"                            "keepalive 8;"
                pool_expect "$EXPECTED_POOL_GROUPS" "^    keepalive_timeout 50s;\$"                  "keepalive_timeout 50s;"
                pool_expect "$EXPECTED_POOL_GROUPS" "^    zone vault_edges"                          "zone vault_edges"
                if [ "$EXPECTED_POOL_GROUPS" = "0" ]; then sized=0; else sized=1; fi
                pool_expect "$sized" "^    zone vault_edges 256k;\$" "sized zone (the shared zone is sized exactly once)"
                # Anchored to the directive, not the bare word, so a future
                # header comment in the render cannot trip it (LEARNINGS).
                if grep -q "^[[:space:]]*resolver[[:space:]]" "$pc"; then
                    echo "FAIL (pool): a resolver directive inside $pc -- groups must inherit the http-level one (ADR-0017 (c))"
                    status=1
                fi
                echo "upstream pool include: $(grep -c "^upstream " "$pc" || true) group(s), expected $EXPECTED_POOL_GROUPS"
            fi

            # --- WP CORE-FIX-4a (ADR-0021): edge mode parses ----------------
            # The scenario own render is the legacy/no-edge shape; re-render
            # the pool include in edge mode (one pooled group, map default =
            # the edge, limit_conn cap include) and let nginx -t parse the same
            # template with it: a variable proxy_pass naming the group, the
            # limit_conn inside @miss, the log variables. Then restore the
            # scenario render so the live probes below run against it. A
            # minimal proof; the full edge scenario matrix is CORE-FIX-4b.
            if [ "$nginx_t_status" = "0" ]; then
                VAULT_UPSTREAM_EDGE=dist-fra1.discovery.steamserver.net VAULT_UPSTREAM_MAX_CONNS=16 \
                    sh /docker-entrypoint.d/28-vault-upstream-pool.sh > /tmp/edge-render.log 2>&1 \
                    || { echo "FAIL (edge): the hook refused the default edge"; cat /tmp/edge-render.log; status=1; }
                if nginx -t -p /vault -c "$conf" > /tmp/edge-nginx-t.log 2>&1; then
                    echo "edge mode OK: nginx -t accepts the pooled edge + limit_conn cap include"
                else
                    echo "FAIL (edge): nginx -t rejects the edge-mode render:"; cat /tmp/edge-nginx-t.log; status=1
                fi
                sh /docker-entrypoint.d/28-vault-upstream-pool.sh > /tmp/edge-restore.log 2>&1 \
                    || { echo "FAIL (edge): could not restore the scenario render"; cat /tmp/edge-restore.log; status=1; }
            fi

            # --- Pre-freeze review S1/S2/P3/N5: request guards, LIVE -------
            # nginx -t proves the directives parse, not that they answer.
            # Start the rendered config for real and probe the guards in
            # location /depot/ over loopback. Every probe below is answered
            # locally by a `return` in the rewrite phase, so none of them
            # needs DNS or the Steam CDN -- this runs offline.
            if [ -n "${PROBE_GUARDS:-}" ] && [ "$nginx_t_status" = "0" ]; then
                command -v curl >/dev/null 2>&1 || { echo "FAIL: curl missing in the base image, cannot probe guards"; exit 1; }
                # The config logs to /dev/stdout and /dev/stderr. nginx opens
                # those paths at start, so redirecting them here sends the
                # access log and error log to two files the SEC-FIX-1 Host
                # probes below can read back.
                : > /tmp/probe-access.log
                : > /tmp/probe-error.log
                nginx -p /vault -c "$conf" >> /tmp/probe-access.log 2>> /tmp/probe-error.log
                obj=http://127.0.0.1/depot/70403/chunk/773d10050d99b2544665873ec2125b3bf273e8b2
                probe() {
                    want=$1; what=$2; shift 2
                    got=$(curl -s -m 5 -o /dev/null -w "%{http_code}" "$@" || echo curl-error)
                    if [ "$got" = "$want" ]; then
                        echo "guard OK: $what -> $got"
                    else
                        echo "FAIL: $what -> $got, expected $want"
                        status=1
                    fi
                }
                probe 508 "S1 hop header (self-proxy loop)" -H "X-SteamHangar-Hop: 1" "$obj"
                probe 405 "P3 POST"                          -X POST "$obj"
                probe 405 "P3 HEAD"                          -I "$obj"
                probe 404 "S2 trailing slash (cached-depot oracle)" http://127.0.0.1/depot/70403/chunk/
                probe 404 "S2 trailing slash, depot root"   http://127.0.0.1/depot/70403/
                probe 200 "/health still answers"           http://127.0.0.1/health
                # WP D15-RUNNER: the marker is answered locally with 204 and
                # the header the runner checks; with the event log OFF (this
                # scenario) it is logged nowhere but the access log.
                mark=http://127.0.0.1/steamhangar/runner-mark/0123456789abcdef0123456789abcdef
                probe 204 "D15-RUNNER marker answered locally" "$mark"
                mark_hdr=$(curl -s -m 5 -o /dev/null -D - "$mark" | tr -d "\r" | sed -n "s/^[Xx]-[Ss]team[Hh]angar-[Rr]unner-[Mm]ark:[[:space:]]*//p")
                if [ "$mark_hdr" = "steamhangar" ]; then
                    echo "guard OK: D15-RUNNER marker header present"
                else
                    echo "FAIL: D15-RUNNER marker header is '"'"'$mark_hdr'"'"', expected steamhangar"
                    status=1
                fi
                # WP VER-2: the version file is NOT served (decision: the
                # authenticated GET /v1/about is the only place that shows it).
                probe 404 "VER-2 no /vault-version location"  http://127.0.0.1/vault-version
                probe 404 "VER-2 version file outside the document root" http://127.0.0.1/logs/vault-core-version.json
                probe 400 "VER-2 no traversal to the version file" --path-as-is http://127.0.0.1/../logs/vault-core-version.json
                # SEC-HARDEN-1 (audit S-6): the catch-all `location /`. Without
                # it `root cache` serves a stray file next to cache/depot/ (200:
                # root plants it 0644 in its own 0755 cache/). The probes above
                # already show /depot/, /health and the runner mark still answer
                # through their own locations; the heartbeat is checked here.
                stray=/vault/cache/sec-harden-1-stray.txt
                printf "stray\n" > "$stray"
                if [ -f "$stray" ]; then
                    probe 404 "S-6 stray file next to cache/depot/ is not served" http://127.0.0.1/sec-harden-1-stray.txt
                else
                    echo "FAIL: could not plant the S-6 stray file $stray"
                    status=1
                fi
                rm -f "$stray"
                probe 404 "S-6 bare / goes to the catch-all"  http://127.0.0.1/
                probe 404 "S-6 /depot without the slash"      http://127.0.0.1/depot
                probe 200 "S-6 heartbeat still answers"       http://127.0.0.1/lancache-heartbeat
                server_hdr=$(curl -s -m 5 -o /dev/null -D - http://127.0.0.1/health | tr -d "\r" | sed -n "s/^[Ss]erver:[[:space:]]*//p")
                if [ "$server_hdr" = "nginx" ]; then
                    echo "guard OK: N5 Server header carries no version ($server_hdr)"
                else
                    echo "FAIL: N5 Server header is '"'"'$server_hdr'"'"', expected bare '"'"'nginx'"'"'"
                    status=1
                fi

                # --- WP D15a: the vault log ends with client=$remote_addr ---
                # Appended after limit_conn=, so every older field keeps its
                # position. A loopback request must log client=127.0.0.1 as
                # the LAST field of exactly the line it produced.
                c0=$(wc -l < /tmp/probe-access.log)
                curl -s -m 5 -o /dev/null http://127.0.0.1/health?d15a-client-probe || true
                i=0
                while [ "$(wc -l < /tmp/probe-access.log)" -le "$c0" ] && [ $i -lt 30 ]; do sleep 0.1; i=$((i + 1)); done
                cline=$(tail -n +$((c0 + 1)) /tmp/probe-access.log | grep -F "d15a-client-probe" | tail -n 1)
                if printf "%s\n" "$cline" | grep -qE " limit_conn=[A-Z-]+ client=127[.]0[.]0[.]1\$"; then
                    echo "log OK: D15a access line ends with client=127.0.0.1"
                else
                    echo "FAIL: D15a access line does not end with limit_conn=... client=127.0.0.1: $cline"
                    status=1
                fi

                # --- SEC-FIX-1 (WP 5.3 review U-1): Host allowlist, LIVE -----
                # Threat: a Host such as "127.0.0.1?x.steamcontent.com" passes
                # a suffix-only allowlist, and proxy_pass splits the URL at
                # "?" and dials 127.0.0.1. Each crafted Host below must be
                # refused locally, and the status code alone does not prove
                # that: a request relayed to 127.0.0.1 also comes back 403,
                # because there is no index for "/". So every probe also needs
                # exactly ONE new access-log line (a request relayed to this
                # server would add a second one), upstream_status "-" on it,
                # and no new error-log line. This container has no network, so
                # a resolver or connect attempt always logs an error. One
                # error-log line is expected and ignored: the "uninitialized
                # vault_cache_status" warning nginx writes when it rejects a
                # request before the server-level `set` runs.
                #
                # "400 403" = either refusal is fine. Measured on 1.29.8
                # (SEC-FIX-1): nginx rejects a Host containing "?", "@", "#",
                # a backslash, a space or a slash with 400 before any map is
                # evaluated; "%" and "_" get through to the allowlist. The
                # allowlist itself is pinned against every one of those
                # characters by the raw map probe further down.
                host_probe() {
                    want=$1; what=$2; shift 2
                    a0=$(wc -l < /tmp/probe-access.log); e0=$(wc -l < /tmp/probe-error.log)
                    got=$(curl -s -m 10 -o /dev/null -w "%{http_code}" "$@" || echo curl-error)
                    i=0
                    while [ "$(wc -l < /tmp/probe-access.log)" -le "$a0" ] && [ $i -lt 30 ]; do sleep 0.1; i=$((i + 1)); done
                    sleep 0.3
                    new=$(tail -n +$((a0 + 1)) /tmp/probe-access.log)
                    nnew=$(printf "%s\n" "$new" | grep -c . || true)
                    errs=$(tail -n +$((e0 + 1)) /tmp/probe-error.log | grep -v -F "using uninitialized \"vault_cache_status\" variable while logging request" || true)
                    why=""
                    case " $want " in *" $got "*) : ;; *) why="$why status $got, expected one of: $want;" ;; esac
                    [ "$nnew" = "1" ] || why="$why $nnew access-log lines, expected 1;"
                    case "$new" in *" status=$got "*" upstream_status=- "*) : ;; *) why="$why access line is not status=$got with upstream_status=-;" ;; esac
                    [ -z "$errs" ] || why="$why error log grew;"
                    if [ -z "$why" ]; then
                        echo "host guard OK: $what -> $got, no upstream attempt"
                    else
                        echo "FAIL: host guard: $what ->$why"
                        printf "%s\n" "$new" | sed "s/^/    access: /"
                        [ -z "$errs" ] || printf "%s\n" "$errs" | sed "s/^/    error:  /"
                        status=1
                    fi
                }
                obj0=http://127.0.0.1/depot/1/chunk/0000000000000000000000000000000000000000
                host_probe 403       "control: off-list Host"               -H "Host: evil.example.com" "$obj0"
                host_probe 403       "control: Steam name as a prefix"      -H "Host: x.steamcontent.com.evil.example.com" "$obj0"
                host_probe 403       "control: bare apex"                   -H "Host: steamcontent.com" "$obj0"
                host_probe "400 403" "? (query) delimiter"                  -H "Host: 127.0.0.1?x.steamcontent.com" "$obj0"
                host_probe "400 403" "? delimiter, steamserver.net"         -H "Host: 127.0.0.1?x.steamserver.net" "$obj0"
                host_probe "400 403" "@ (userinfo) delimiter"               -H "Host: evil.example.com@x.steamcontent.com" "$obj0"
                host_probe "400 403" "# (fragment) delimiter"               -H "Host: 127.0.0.1#x.steamcontent.com" "$obj0"
                host_probe 403       "% (percent-encoded ?)"                -H "Host: 127.0.0.1%3fx.steamcontent.com" "$obj0"
                host_probe 403       "_ (not a hostname character)"         -H "Host: x_y.steamcontent.com" "$obj0"
                host_probe "400 403" ": port, then ?"                       -H "Host: 127.0.0.1:80?x.steamcontent.com" "$obj0"
                host_probe "400 403" "backslash"                            -H "Host: 127.0.0.1\\x.steamcontent.com" "$obj0"
                host_probe "400 403" "space"                                -H "Host: 127.0.0.1 x.steamcontent.com" "$obj0"
                host_probe "400 403" "slash"                                -H "Host: 127.0.0.1/x.steamcontent.com" "$obj0"
                host_probe "400 403" "trailing dot after a ? delimiter"     -H "Host: 127.0.0.1?x.steamcontent.com." "$obj0"
                host_probe 403       "trailing dot, off-list"               -H "Host: evil.example.com." "$obj0"
                host_probe 403       "request-line host beats a Steam Host" -H "Host: cache2-ams1.steamcontent.com" \
                    --request-target "http://evil.example.com/depot/1/chunk/0000000000000000000000000000000000000000" http://127.0.0.1/
                host_probe "400 403" "@ in the request-line host"           \
                    --request-target "http://evil.example.com@x.steamcontent.com/depot/1/chunk/0000000000000000000000000000000000000000" http://127.0.0.1/

                # --- SEC-FIX-1: what the two Host maps evaluate to -----------
                # A legitimate Host would need the real CDN, and nginx rejects
                # most delimiter Hosts before any map runs. So a throwaway
                # server includes the two Host maps exactly as rendered and
                # returns "$vault_host_allowed|$vault_upstream_host".
                #   - maps-host.conf: unchanged, keyed on $host, for what nginx
                #     normalises (case, ":port", one trailing dot).
                #   - maps-raw.conf: the same maps with $host replaced by an
                #     X-Probe-Host request header, so the regexes see the raw
                #     delimiter strings nginx would otherwise reject first.
                # A refused Host must map to an EMPTY upstream host, so
                # proxy_pass can never dial a name the allowlist did not match.
                mkdir -p /tmp/hostprobe/logs
                awk "/^[[:space:]]*map[[:space:]].*[\$]vault_(host_allowed|upstream_host)[[:space:]]*[{]/ { f = 1 } f { print; d += gsub(/[{]/, \"&\") - gsub(/[}]/, \"&\"); if (d <= 0) { f = 0; d = 0 } }" \
                    "$conf" > /tmp/hostprobe/maps-host.conf
                nmaps=$(grep -c "^[[:space:]]*map[[:space:]]" /tmp/hostprobe/maps-host.conf || true)
                [ "$nmaps" = "2" ] || { echo "FAIL: expected the 2 Host maps in $conf, extracted $nmaps"; status=1; }
                sed "s/[\$]host\([^a-z_]\)/\$http_x_probe_host\1/g" /tmp/hostprobe/maps-host.conf > /tmp/hostprobe/maps-raw.conf
                grep -q "[\$]host[^a-z_]" /tmp/hostprobe/maps-raw.conf && { echo "FAIL: a \$host survived in maps-raw.conf"; status=1; }
                mapprobe_start() {
                    printf "%s\n" \
                        "worker_processes 1;" \
                        "pid /tmp/hostprobe/nginx.pid;" \
                        "error_log /dev/stderr warn;" \
                        "events { worker_connections 16; }" \
                        "http {" \
                        "    access_log off;" \
                        "    map_hash_bucket_size 128;" \
                        "    include $1;" \
                        "    server {" \
                        "        listen 127.0.0.1:8099;" \
                        "        location / { return 200 \"\$vault_host_allowed|\$vault_upstream_host\"; }" \
                        "    }" \
                        "}" > /tmp/hostprobe/nginx.conf
                    nginx -p /tmp/hostprobe -c /tmp/hostprobe/nginx.conf
                }
                mapprobe_stop() {
                    nginx -p /tmp/hostprobe -c /tmp/hostprobe/nginx.conf -s quit || true
                    i=0; while [ -f /tmp/hostprobe/nginx.pid ] && [ $i -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
                }
                map_probe() {
                    hdr=$1; h=$2; want=$3
                    got=$(curl -s -m 5 -H "$hdr: $h" http://127.0.0.1:8099/ | head -c 200 || echo curl-error)
                    if [ "$got" = "$want" ]; then
                        echo "host map OK ($hdr): \"$h\" -> \"$got\""
                    else
                        echo "FAIL: host map ($hdr): \"$h\" -> \"$got\", expected \"$want\""
                        status=1
                    fi
                }
                mapprobe_start /tmp/hostprobe/maps-host.conf
                map_probe Host "cache2-ams1.steamcontent.com"        "1|cache2-ams1.steamcontent.com"
                map_probe Host "CACHE2-AMS1.SteamContent.COM:80"     "1|cache2-ams1.steamcontent.com"
                map_probe Host "cache2-ams1.steamcontent.com."       "1|cache2-ams1.steamcontent.com"
                map_probe Host "lancache.steamcontent.com"           "1|dist-fra1.discovery.steamserver.net"
                map_probe Host "127.0.0.1%3fx.steamcontent.com"      "0|"
                map_probe Host "evil.example.com"                    "0|"
                mapprobe_stop
                mapprobe_start /tmp/hostprobe/maps-raw.conf
                map_probe X-Probe-Host "cache2-ams1.steamcontent.com"         "1|cache2-ams1.steamcontent.com"
                map_probe X-Probe-Host "dist-fra1.discovery.steamserver.net"  "1|dist-fra1.discovery.steamserver.net"
                map_probe X-Probe-Host "lancache.steamcontent.com"            "1|dist-fra1.discovery.steamserver.net"
                map_probe X-Probe-Host "127.0.0.1?x.steamcontent.com"         "0|"
                map_probe X-Probe-Host "127.0.0.1?x.steamserver.net"          "0|"
                map_probe X-Probe-Host "evil.example.com@x.steamcontent.com"  "0|"
                map_probe X-Probe-Host "127.0.0.1#x.steamcontent.com"         "0|"
                map_probe X-Probe-Host "127.0.0.1%3fx.steamcontent.com"       "0|"
                map_probe X-Probe-Host "127.0.0.1:80?x.steamcontent.com"      "0|"
                map_probe X-Probe-Host "127.0.0.1\\x.steamcontent.com"        "0|"
                map_probe X-Probe-Host "127.0.0.1 x.steamcontent.com"         "0|"
                map_probe X-Probe-Host "127.0.0.1/x.steamcontent.com"         "0|"
                map_probe X-Probe-Host "x_y.steamcontent.com"                 "0|"
                map_probe X-Probe-Host "x..steamcontent.com"                  "0|"
                map_probe X-Probe-Host ".steamcontent.com"                    "0|"
                map_probe X-Probe-Host "steamcontent.com"                     "0|"
                map_probe X-Probe-Host "x.steamcontent.com.evil.example.com"  "0|"
                mapprobe_stop

                # --- WP CORE-FIX-3: the passthrough, LIVE (offline) -------
                # On: raw ClientHellos with hostile SNI values against the
                # running listener (see tls-sni-probe.sh for the verdict
                # rules). Off: nothing may accept a connection on 443.
                # Listening sockets on port 443 (0x01BB), from the kernel:
                # /proc/net/tcp state 0A = LISTEN. No client tool involved.
                l443=$(cat /proc/net/tcp /proc/net/tcp6 2>/dev/null | awk "\$2 ~ /:01BB\$/ && \$4 == \"0A\"" | wc -l)
                if [ "$TLS_MODE" = "on" ]; then
                    if [ "$l443" -ge 1 ]; then echo "tls on: nginx listens on 443"; else echo "FAIL (tls on): nothing listens on 443"; status=1; fi
                    sh /workspace/ci/tls-sni-probe.sh /tmp/probe-access.log /tmp/probe-error.log || status=1
                else
                    if [ "$l443" = "0" ]; then
                        echo "tls off OK: nothing listens on 443"
                    else
                        echo "FAIL (tls off): $l443 listening socket(s) on port 443"
                        status=1
                    fi
                fi

                nginx -p /vault -c "$conf" -s quit || true
            fi
            exit $status
        '
}

# render_must_fail <label> <VAULT_EVENT_LOG value> [hook] [setup] [post] [docker args...]
#
# Pre-freeze review P6: the VAULT_EVENT_LOG validation in
# core/docker/25-vault-eventlog.sh guards config injection and a chown of
# arbitrary directories, but only the two happy paths were ever rendered.
# Each bad value below must abort the entrypoint chain (non-zero) AND the
# abort must come from <hook> itself (default 25-vault-eventlog.sh) -- a
# failure anywhere else (pull, a later hook, nginx -t) would otherwise pass
# for the wrong reason.
#
# The volume starts in the layout of an image from before SEC-FIX-5
# (everything 101:101), i.e. the upgrade case. Optional shell snippets, run as
# root inside the container (WP SEC-FIX-5; replaces the earlier link/target
# pair of pre-freeze review S5):
#   setup -- after the layout, before the hooks are installed (plant a
#            symlink, change a mode);
#   post  -- after the refusal; must exit 0, e.g. "the planted link's target
#            is unchanged". A failing post check fails this case.
# Extra args after <post> go to `docker run`. PATH stubs cannot be used
# here: the stock entrypoint SOURCES 15-local-resolvers.envsh, which resets
# PATH for every later hook -- see hook21_must_fail below for stubbed cases.
render_must_fail() {
    local label="$1" event_log="$2" hook="${3:-25-vault-eventlog.sh}" setup="${4:-}" post="${5:-}" out rc=0
    if [ "$#" -ge 5 ]; then shift 5; else shift "$#"; fi
    echo "--- must refuse: $label (VAULT_EVENT_LOG='$event_log') ---"
    out=$(docker run --rm "${CORE_CAP_ARGS[@]}" "$@" \
        -v "$core_dir/docker:/workspace/core-docker:ro" \
        -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
        -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
        -e NGINX_ENVSUBST_FILTER='^VAULT_' \
        -e VAULT_RESOLVER="1.1.1.1" \
        -e VAULT_EVENT_LOG="$event_log" \
        -e RMF_SETUP="$setup" \
        -e RMF_POST="$post" \
        --entrypoint sh \
        "$IMAGE" -c '
            set -eu
            mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp /vault/logs
            chown -R nginx:nginx /vault
            eval "$RMF_SETUP"
            cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
            # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
            sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
            cp /workspace/core-docker/21-vault-volume-ownership.sh /docker-entrypoint.d/21-vault-volume-ownership.sh
            cp /workspace/core-docker/25-vault-eventlog.sh /docker-entrypoint.d/25-vault-eventlog.sh
            cp /workspace/core-docker/26-vault-tls-passthrough.sh /docker-entrypoint.d/26-vault-tls-passthrough.sh
            cp /workspace/core-docker/27-vault-upstream-rate.sh /docker-entrypoint.d/27-vault-upstream-rate.sh
            cp /workspace/core-docker/28-vault-upstream-pool.sh /docker-entrypoint.d/28-vault-upstream-pool.sh
            cp /workspace/core-docker/31-vault-debug-throughput.sh /docker-entrypoint.d/31-vault-debug-throughput.sh
            cp /workspace/core-docker/29-vault-build-version.sh /docker-entrypoint.d/29-vault-build-version.sh
            cp /workspace/core-docker/40-vault-preflight.sh /docker-entrypoint.d/40-vault-preflight.sh
            cp /workspace/core-docker/45-vault-eventlog-rotate.sh /docker-entrypoint.d/45-vault-eventlog-rotate.sh
            chmod 0755 /docker-entrypoint.d/21-vault-volume-ownership.sh /docker-entrypoint.d/25-vault-eventlog.sh /docker-entrypoint.d/26-vault-tls-passthrough.sh /docker-entrypoint.d/27-vault-upstream-rate.sh /docker-entrypoint.d/28-vault-upstream-pool.sh /docker-entrypoint.d/29-vault-build-version.sh /docker-entrypoint.d/31-vault-debug-throughput.sh /docker-entrypoint.d/40-vault-preflight.sh /docker-entrypoint.d/45-vault-eventlog-rotate.sh
            rc=0
            /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf || rc=$?
            if [ -n "$RMF_POST" ] && ! sh -c "$RMF_POST"; then
                echo "RMF POST-CHECK FAILED: $RMF_POST"
            fi
            exit $rc
        ' 2>&1) || rc=$?
    if [ "$rc" = "0" ]; then
        printf '%s\n' "$out"
        echo "FAIL: $label (VAULT_EVENT_LOG='$event_log') was accepted (exit 0), expected a refusal" >&2
        return 1
    fi
    # Here-strings, not `printf | grep -q`: under pipefail grep -q's early exit
    # can SIGPIPE the printf and turn a match into a failure (it did, once the
    # output grew, WP SEC-FIX-5).
    if ! grep -qF "$hook: FATAL" <<<"$out"; then
        printf '%s\n' "$out"
        echo "FAIL: $label (VAULT_EVENT_LOG='$event_log') failed (exit $rc), but not in $hook" >&2
        return 1
    fi
    if grep -q "RMF POST-CHECK FAILED" <<<"$out"; then
        printf '%s\n' "$out"
        echo "FAIL: $label: refused by $hook, but the post check failed (something was changed before the refusal)" >&2
        return 1
    fi
    echo "refused as expected (exit $rc): $(printf '%s\n' "$out" | grep -F "$hook: FATAL" | head -n1)"
}

render_and_test "cache-event log OFF (core/Dockerfile default)" "" 0 probe-guards
render_and_test "cache-event log ON" "/vault/logs/event.log" 3
# WP THROUGHPUT-DEBUG-1: the opt-in throughput log, on top of the event log
# off and on (two independent features, one config).
DEBUG_TP=1 DEBUG_TP_EXPECT=3 render_and_test "throughput debug ON" "" 0
DEBUG_TP=1 DEBUG_TP_EXPECT=3 render_and_test "throughput debug ON, event log ON" "/vault/logs/event.log" 3
# WP TUNE-1a: the tuning switches through the real entrypoint, with the
# debug flag off (they are independent of it): nginx -t accepts the render,
# which carries aio threads, sendfile off and worker_processes 2. Every other
# scenario runs with VAULT_NGINX_AIO empty, i.e. the rc21 default (aio
# threads, ADR-0030), checked in each of them.
TUNE_AIO=threads TUNE_WORKERS=2 render_and_test "tuning AIO=threads WORKERS=2" "" 0
# WP AIO-DEFAULT-1b: the opt-out renders the pre-rc21 config (no aio,
# sendfile on) and still passes nginx -t and the preflight.
TUNE_AIO=off render_and_test "tuning AIO=off (opt-out of the rc21 default)" "" 0
# Bad values stop the boot in hook 31.
render_must_fail "bad VAULT_NGINX_AIO" "" 31-vault-debug-throughput.sh "" "" -e VAULT_NGINX_AIO=on
render_must_fail "bad VAULT_NGINX_WORKERS" "" 31-vault-debug-throughput.sh "" "" -e VAULT_NGINX_WORKERS=17
# WP SEC-FIX-5: the upgrade -- a volume from an image before SEC-FIX-5
# (everything 101:101, an existing event.log and version file) is migrated by
# 21-vault-volume-ownership.sh, through the real entrypoint, event log on.
render_and_test "upgrade from a 101-owned volume, event log ON" "/vault/logs/event.log" 3 "" "" "" off "" "" old
# WP CORE-FIX-3: the passthrough switched off, live (the runs above use the
# default, on).
render_and_test "HTTPS passthrough OFF" "" 0 probe-guards "" "" off 0
# WP CORE-FIX-4d: operator-tuned passthrough caps render, pass nginx -t and
# the preflight's exact stream block, and the per-client cap bites live at
# the tuned value (tls-sni-probe.sh opens cap + 6 connections).
render_and_test "HTTPS passthrough ON, tuned caps 32/128" "" 0 probe-guards "" "" off "" "" new "32:128"

# WP TH-1a: the three upstream-cap render shapes (cap off is the two runs
# above), each through the real entrypoint chain and nginx -t.
render_and_test "upstream cap ON, no window" "" 0 "" "800k" "" cap
render_and_test "upstream cap ON, window wrapping midnight" "" 0 "" "800k" "22:30-06:15" window

render_must_fail "relative path"            "logs/event.log"
render_must_fail "injection character"      "/vault/logs/e;vent.log"
render_must_fail "outside /vault"           "/etc/nginx/event.log"
render_must_fail "'..' escape out of /vault" "/vault/../etc/event.log"
# Pre-freeze review S5, SEC-FIX-5: symlinks planted while the volume still
# belonged to uid 101 are refused, never followed (their targets unchanged).
# The snippets are shell code for the container, hence single-quoted.
# shellcheck disable=SC2016
{
# (Targets get a mode 21- would never set, 0700: a chmod 0755 that went
# through the link shows; the link itself always stats as 0777.)
render_must_fail "symlinked log directory"  "/vault/logs/event.log" 21-vault-volume-ownership.sh \
    'rm -rf /vault/logs; mkdir -p /etc/rig-l; chmod 0700 /etc/rig-l; ln -s /etc/rig-l /vault/logs' \
    '[ "$(stat -c "%u:%g %a" /etc/rig-l)" = "0:0 700" ] && [ -L /vault/logs ]'
render_must_fail "symlinked log file"       "/vault/logs/event.log" 25-vault-eventlog.sh \
    'ln -s /etc/passwd /vault/logs/event.log' \
    '[ "$(stat -c "%u:%g %a" /etc/passwd)" = "0:0 644" ] && [ -s /etc/passwd ]'
render_must_fail "symlinked tmp/proxy"      "" 21-vault-volume-ownership.sh \
    'mkdir -p /etc/rig-t; chmod 0700 /etc/rig-t; ln -s /etc/rig-t /vault/tmp/proxy' \
    '[ "$(stat -c "%u:%g %a" /etc/rig-t)" = "0:0 700" ]'
render_must_fail "symlinked cache/depot"    "" 21-vault-volume-ownership.sh \
    'rm -rf /vault/cache/depot; mkdir -p /etc/rig-d; chmod 0700 /etc/rig-d; ln -s /etc/rig-d /vault/cache/depot' \
    '[ "$(stat -c "%u:%g %a" /etc/rig-d)" = "0:0 700" ]'
render_must_fail "symlinked cache/"         "" 21-vault-volume-ownership.sh \
    'mv /vault/cache /vault/cache.real; ln -s /vault/cache.real /vault/cache' \
    '[ "$(stat -c "%u:%g" /vault/cache.real)" = "101:101" ]'
render_must_fail "hard-linked event log"    "/vault/logs/event.log" 25-vault-eventlog.sh \
    ': > /vault/logs/event.log; ln /vault/logs/event.log /vault/cache/depot/other-name'
render_must_fail "event log under cache/depot (owned by uid 101)" "/vault/cache/depot/event.log" 25-vault-eventlog.sh
render_must_fail "event log under tmp/proxy (owned by uid 101)" "/vault/tmp/proxy/event.log" 25-vault-eventlog.sh
# WP D15-ROT: a bad rotation threshold stops the boot in 45- (after 40-).
render_must_fail "rotation threshold below 1 MiB" "/vault/logs/event.log" 45-vault-eventlog-rotate.sh "" "" \
    -e VAULT_EVENT_LOG_ROTATE_BYTES=4096
}

# hook21_must_fail <label> <setup> <stub-install> <post> <expected FATAL text>
#
# WP SEC-FIX-5: refusals of 21-vault-volume-ownership.sh that need PATH stubs
# (render_must_fail cannot use them, see above). The hook runs directly, as
# root, on the 101-owned layout of an image before SEC-FIX-5, after <setup>,
# with <stub-install> having put stubs into /rigbin. It must exit non-zero
# with its own FATAL containing <expected FATAL text> and naming the
# host-side chown, and <post> (run with the real tools) must exit 0. The
# expected text matters: the hook's checks back each other up (a failed
# chown, a mode that does not stick and the uid-101 probe all end in a
# refusal), so only the message shows WHICH layer refused -- each layer is
# pinned by its own case (LEARNINGS, WP 4b.2 review).
hook21_must_fail() {
    local label="$1" want="$5" out rc=0
    echo "--- must refuse: $label (21-vault-volume-ownership.sh, stubbed) ---"
    out=$(docker run --rm --network none "${CORE_CAP_ARGS[@]}" \
        -v "$core_dir/docker:/workspace/core-docker:ro" \
        -e H21_SETUP="$2" -e H21_STUBS="$3" -e H21_POST="$4" \
        --entrypoint sh \
        "$IMAGE" -c '
            set -eu
            mkdir -p /vault/cache/depot /vault/tmp /vault/logs /rigbin
            chown -R nginx:nginx /vault
            eval "$H21_SETUP"
            eval "$H21_STUBS"
            rc=0
            PATH="/rigbin:$PATH" sh /workspace/core-docker/21-vault-volume-ownership.sh || rc=$?
            if ! sh -c "$H21_POST"; then echo "H21 POST-CHECK FAILED: $H21_POST"; fi
            exit $rc
        ' 2>&1) || rc=$?
    local fatal
    fatal=$(grep -F "21-vault-volume-ownership.sh: FATAL" <<<"$out" || true)
    if [ "$rc" = "0" ] || [ -z "$fatal" ] \
       || grep -q "H21 POST-CHECK FAILED" <<<"$out" \
       || ! grep -qF "chown root:root <dir>" <<<"$out" \
       || ! grep -qF "$want" <<<"$fatal"; then
        printf '%s\n' "$out"
        echo "FAIL: $label: expected a 21-vault-volume-ownership.sh FATAL with '$want', naming the host-side chown, volume untouched (exit $rc)" >&2
        return 1
    fi
    echo "refused as expected (exit $rc): $(printf '%s\n' "$out" | grep -F "21-vault-volume-ownership.sh: FATAL" | head -n1)"
}

# chown refused (no CAP_CHOWN, a user-namespaced daemon, a root-squashing
# share): 21- cannot migrate and must refuse, naming the host-side commands,
# with the volume left as it was. A failing `chown` stub here; the real
# capability drop (--cap-drop CHOWN) on a prepared volume is
# deploy/tests/verify-stack.sh's.
# shellcheck disable=SC2016
hook21_must_fail "chown not permitted for the migration" "" \
    'printf "%s\n" "#!/bin/sh" "echo \"chown: \$*: Operation not permitted\" >&2" "exit 1" > /rigbin/chown; chmod 0755 /rigbin/chown' \
    '[ "$(stat -c %u:%g /vault) $(stat -c %u:%g /vault/logs)" = "101:101 101:101" ]' \
    "cannot make /vault owned by root"
# A mode that does not stick (a filesystem that ignores chmod): /vault is
# root:root 0777 and a no-op `chmod` stub; the after-check must refuse.
# shellcheck disable=SC2016
hook21_must_fail "a mode that does not stick" 'chown root:root /vault; chmod 0777 /vault' \
    'printf "%s\n" "#!/bin/sh" "exit 0" > /rigbin/chmod; /bin/chmod 0755 /rigbin/chmod' \
    '[ "$(stat -c "%u:%g %a" /vault/logs)" = "101:101 755" ]' \
    "is still '0:0 777' after chown/chmod"
# A filesystem whose mode bits do not decide access (an ACL): modelled with a
# `stat` stub that reports root:root 0755 for a /vault that is really 101:101
# 0777. Only 21-'s probe as uid 101 can notice; it must refuse before acting
# on any name below /vault.
# shellcheck disable=SC2016
hook21_must_fail "mode bits that do not decide access (probe)" 'su -s /bin/sh -c "chmod 0777 /vault" nginx' \
    'printf "%s\n" "#!/bin/sh" "case \"\$2\" in \"%u:%g %a\") echo \"0:0 755\"; exit 0 ;; \"%u %a\") echo \"0 755\"; exit 0 ;; esac" "exec /bin/busybox stat \"\$@\"" > /rigbin/stat; chmod 0755 /rigbin/stat' \
    '[ "$(stat -c %u:%g /vault/logs) $(find /vault -name ".vault-owner-probe*" | wc -l)" = "101:101 0" ]' \
    "could still create a name in"
# The probe counts only EACCES/EPERM as "closed" (SEC-FIX-5 review): a name
# that already exists made the fixed-name `ln -s` fail with EEXIST, read as
# closed. (1) A probe name planted before the start (an `od` stub pins the
# "random" part so the planted name is the one the hook picks) is refused.
# (2) Any other failure of the probe (an `ln` stub answering "File exists")
# is inconclusive and refused, not taken as closed.
# shellcheck disable=SC2016
hook21_must_fail "probe name already exists" \
    'ln -s / /vault/.vault-owner-probe.0123456789abcdef' \
    'printf "%s\n" "#!/bin/sh" "echo \" 01 23 45 67 89 ab cd ef\"" > /rigbin/od; chmod 0755 /rigbin/od' \
    '[ -L /vault/.vault-owner-probe.0123456789abcdef ]' \
    "already exists in /vault"
# shellcheck disable=SC2016
hook21_must_fail "probe fails for another reason (inconclusive)" "" \
    'printf "%s\n" "#!/bin/sh" "echo \"ln: \$*: File exists\" >&2" "exit 1" > /rigbin/ln; chmod 0755 /rigbin/ln' \
    '[ "$(stat -c %u:%g /vault/logs)" = "101:101" ]' \
    "probe in /vault is inconclusive"
# WP VER-2: an event log on the build-version file's name would be replaced by
# the version JSON at every start; 25- accepts the path, 29- stops the boot.
render_must_fail "event log on the build-version file" "/vault/logs/vault-core-version.json" 29-vault-build-version.sh

# WP VER-2 review M1, reworked in SEC-FIX-5: the build-version hook writes as
# root, and only into a root-only directory chain.
# core/tests/build-version-race-rig.sh, DETERMINISTIC mode: mktemp/mkdir
# wrappers put a real uid-101 attacker into every window (temp file swapped
# for a symlink to a root-only file, logs/ planted right before mkdir) and
# count that each attack ran, so the result never depends on scheduling. The
# stochastic racer is a manual mode only (see the rig's header).
echo "--- VER-2 M1 / SEC-FIX-5: the build-version hook never writes through a name uid 101 can swap ---"
docker run --rm --network none "${CORE_CAP_ARGS[@]}" \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -v "$core_dir/tests:/workspace/core-tests:ro" \
    --entrypoint sh \
    "$IMAGE" /workspace/core-tests/build-version-race-rig.sh /workspace/core-docker/29-vault-build-version.sh

# WP SEC-FIX-5 (VER-2 review): root must never follow a name uid 101
# controls -- neither 25-'s mkdir/create windows nor the nginx master's open
# of the event log. core/tests/volume-ownership-race-rig.sh runs
# 21-vault-volume-ownership.sh and 25-vault-eventlog.sh with chown/mkdir
# wrappers that make a real uid-101 attacker strike inside each window, then
# swaps the log for a link and runs `nginx -t` as root. The hooks from before
# SEC-FIX-5 fail every scenario that boots (see the rig's header).
echo "--- SEC-FIX-5: no root process follows a name uid 101 can swap on the volume ---"
docker run --rm --network none "${CORE_CAP_ARGS[@]}" \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -v "$core_dir/tests:/workspace/core-tests:ro" \
    --entrypoint sh \
    "$IMAGE" /workspace/core-tests/volume-ownership-race-rig.sh /workspace/core-docker

# Pre-freeze review S5: 40-vault-preflight.sh must refuse the base image's
# STOCK /etc/nginx/nginx.conf (what is left at that path when the envsubst
# hook soft-fails and never renders the template). Run the hook directly
# against the untouched image -- no template copied, no envsubst -- and
# require its specific FATAL, so an abort for any other reason fails here.
echo "--- must refuse: 40-vault-preflight.sh against the stock nginx.conf ---"
stock_rc=0
stock_out=$(docker run --rm \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -e VAULT_RESOLVER="1.1.1.1" \
    --entrypoint sh \
    "$IMAGE" -c 'sh /workspace/core-docker/40-vault-preflight.sh' 2>&1) || stock_rc=$?
if [ "$stock_rc" = "0" ] || ! printf '%s\n' "$stock_out" | grep -qF "40-vault-preflight.sh: FATAL: /etc/nginx/nginx.conf is NOT the SteamHangar config"; then
    printf '%s\n' "$stock_out"
    echo "FAIL: 40-vault-preflight.sh did not refuse the stock nginx.conf (exit $stock_rc)" >&2
    exit 1
fi
echo "refused as expected (exit $stock_rc): $(printf '%s\n' "$stock_out" | grep -F 'FATAL' | head -n1)"

# --- WP TH-1a: invalid VAULT_UPSTREAM_RATE / _WINDOW must stop the boot ------
# nginx reads an unparseable proxy_limit_rate as 0 = UNLIMITED (TH-0b,
# measured), so every bad value must abort the REAL entrypoint chain, and
# the abort must come from 27-vault-upstream-rate.sh itself. One container,
# one entrypoint run per case. Cases are "rate|window".
echo "--- must refuse: invalid VAULT_UPSTREAM_RATE / VAULT_UPSTREAM_RATE_WINDOW ---"
rate_cases='0|
0800k|
800kb|
8.5m|
 800k|
63|
1023|
1234567890|
2g|
abc|
800k|25:00-03:00
800k|03:00-03:00
800k|24:00-03:00
800k|3:00-07:00
800k|03:00-07:00-08:00
800k|03:60-07:00
800k|03:00-24:01
800k|03:00
|25:00-03:00'
docker run --rm \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="1.1.1.1" \
    -e VAULT_EVENT_LOG="" \
    -e RATE_CASES="$rate_cases" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp
        chown -R nginx:nginx /vault
        cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
        # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
        sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
        for h in 21-vault-volume-ownership.sh 25-vault-eventlog.sh 26-vault-tls-passthrough.sh 27-vault-upstream-rate.sh 28-vault-upstream-pool.sh 31-vault-debug-throughput.sh 40-vault-preflight.sh; do
            cp "/workspace/core-docker/$h" "/docker-entrypoint.d/$h"
            chmod 0755 "/docker-entrypoint.d/$h"
        done
        status=0
        n=0
        printf "%s\n" "$RATE_CASES" > /tmp/cases
        while IFS="|" read -r r w; do
            n=$((n + 1))
            rc=0
            out=$(VAULT_UPSTREAM_RATE="$r" VAULT_UPSTREAM_RATE_WINDOW="$w" \
                  /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf 2>&1) || rc=$?
            if [ "$rc" = "0" ]; then
                echo "FAIL: rate=\"$r\" window=\"$w\" was accepted (exit 0)"
                status=1
            elif ! printf "%s\n" "$out" | grep -qF "27-vault-upstream-rate.sh: FATAL"; then
                printf "%s\n" "$out"
                echo "FAIL: rate=\"$r\" window=\"$w\" failed (exit $rc), but not in 27-vault-upstream-rate.sh"
                status=1
            else
                echo "refused (exit $rc): rate=\"$r\" window=\"$w\": $(printf "%s\n" "$out" | grep -F "27-vault-upstream-rate.sh: FATAL" | head -n1 | cut -c1-110)"
            fi
        done < /tmp/cases
        [ "$n" = "19" ] || { echo "FAIL: ran $n rate/window cases, expected 19"; status=1; }
        exit $status
    '

# --- WP TH-1a: 40-vault-preflight.sh re-checks the include independently -----
# A cap configured but not rendered (hook missing/out of order) must stop the
# boot. Render with NO cap through the real chain, then run the preflight
# with VAULT_UPSTREAM_RATE set (stale cap-off include) and with the include
# deleted; both must hit the preflight's own FATAL.
echo "--- must refuse: 40-vault-preflight.sh against a missing / cap-off include ---"
docker run --rm \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="1.1.1.1" \
    -e VAULT_EVENT_LOG="" \
    -e VAULT_UPSTREAM_RATE="" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp
        chown -R nginx:nginx /vault
        cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
        # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
        sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
        for h in 21-vault-volume-ownership.sh 25-vault-eventlog.sh 26-vault-tls-passthrough.sh 27-vault-upstream-rate.sh 28-vault-upstream-pool.sh 31-vault-debug-throughput.sh 40-vault-preflight.sh; do
            cp "/workspace/core-docker/$h" "/docker-entrypoint.d/$h"
            chmod 0755 "/docker-entrypoint.d/$h"
        done
        /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf >/dev/null 2>&1
        status=0
        expect_preflight_fatal() {
            what=$1; shift
            rc=0
            out=$("$@" sh /docker-entrypoint.d/40-vault-preflight.sh 2>&1) || rc=$?
            if [ "$rc" != "0" ] && printf "%s\n" "$out" | grep -qF "40-vault-preflight.sh: FATAL"; then
                echo "refused as expected ($what): $(printf "%s\n" "$out" | grep -F FATAL | head -n1 | cut -c1-110)"
            else
                printf "%s\n" "$out"
                echo "FAIL: 40-vault-preflight.sh did not refuse ($what), exit $rc"
                status=1
            fi
        }
        expect_preflight_fatal "cap set, include rendered without it" env VAULT_UPSTREAM_RATE=800k
        rm /etc/nginx/vault-upstream-rate.conf
        expect_preflight_fatal "include missing" env VAULT_UPSTREAM_RATE=
        exit $status
    '

# --- WP TH-1a: the rendered value, LIVE (offline) -----------------------------
# Map contents prove the shape; this proves what nginx actually evaluates.
# A throwaway server includes the rendered file and returns
# $vault_upstream_rate for one loopback request ($connections_writing = 1,
# i.e. bucket 1 = the total). Window cases are built around the container's
# CURRENT local minute, so both "inside" (expect 0 = full speed) and
# "outside" (expect the cap) run against the real $time_iso8601. Needs no
# DNS and no CDN. The probe config is written with printf (no here-doc) so
# no line of it can ever terminate an enclosing here-doc.
echo "--- upstream cap: evaluated value of \$vault_upstream_rate (live, loopback) ---"
docker run --rm \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        command -v curl >/dev/null 2>&1 || { echo "FAIL: curl missing in the base image"; exit 1; }
        mkdir -p /tmp/probe/logs
        printf "%s\n" \
            "worker_processes 1;" \
            "pid /tmp/probe/nginx.pid;" \
            "error_log /dev/stderr warn;" \
            "events { worker_connections 16; }" \
            "http {" \
            "    access_log off;" \
            "    include /tmp/probe/vault-upstream-rate.conf;" \
            "    server {" \
            "        listen 127.0.0.1:8099;" \
            "        location / { return 200 \"\$vault_upstream_rate\"; }" \
            "    }" \
            "}" > /tmp/probe/nginx.conf
        hhmm() { printf "%02d:%02d" $(( ($1 % 1440) / 60 )) $(( ($1 % 1440) % 60 )); }
        now_h=$(date +%H); now_m=$(date +%M)
        now_h=${now_h#0}; now_m=${now_m#0}
        now=$(( ${now_h:-0} * 60 + ${now_m:-0} ))
        inside="$(hhmm $((now + 1440 - 2)))-$(hhmm $((now + 3)))"
        outside="$(hhmm $((now + 3)))-$(hhmm $((now + 6)))"
        echo "container local time $(date +%H:%M) (TZ=${TZ:-unset}); inside window $inside, outside window $outside"
        status=0
        probe_value() {
            label=$1 rate=$2 window=$3 want=$4
            VAULT_UPSTREAM_RATE="$rate" VAULT_UPSTREAM_RATE_WINDOW="$window" \
                sh /workspace/core-docker/27-vault-upstream-rate.sh /tmp/probe/vault-upstream-rate.conf >/dev/null
            nginx -p /tmp/probe -c /tmp/probe/nginx.conf
            got=$(curl -s -m 5 http://127.0.0.1:8099/ || echo curl-error)
            nginx -p /tmp/probe -c /tmp/probe/nginx.conf -s quit || true
            i=0; while [ -f /tmp/probe/nginx.pid ] && [ $i -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
            if [ "$got" = "$want" ]; then
                echo "rate OK: $label -> $got"
            else
                echo "FAIL: $label -> \"$got\", expected \"$want\""
                status=1
            fi
        }
        probe_value "no cap"                       ""   ""         0
        probe_value "800k, no window, 1 request"   800k ""         819200
        probe_value "800k, inside the window"      800k "$inside"  0
        probe_value "800k, outside the window"     800k "$outside" 819200
        # 24:00 as the END value: [now+3min, end of day) excludes now --
        # unless now+3 already crossed midnight, when that window is empty
        # territory for this probe; skip it then rather than build a wrong
        # expectation.
        if [ $((now + 3)) -lt 1440 ]; then
            probe_value "2m, outside a window ending 24:00" 2m "$(hhmm $((now + 3)))-24:00" 2097152
        fi
        exit $status
    '

# --- WP CORE-FIX-3: VAULT_TLS_PASSTHROUGH grammar ------------------------------
# Every accepted spelling must render the requested mode through the real
# entrypoint chain and nginx -t; everything else must stop the boot in
# 26-vault-tls-passthrough.sh itself. Cases are "value|expect".
echo "--- VAULT_TLS_PASSTHROUGH: accepted spellings and refusals ---"
tls_cases='1|on
true|on
on|on
yes|on
|on
0|off
false|off
off|off
no|off
2|refuse
On|refuse
TRUE|refuse
 1|refuse
0 |refuse
enabled|refuse
1;listen 8443|refuse'
docker run --rm --network none \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="1.1.1.1" \
    -e VAULT_EVENT_LOG="" \
    -e TLS_CASES="$tls_cases" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp
        chown -R nginx:nginx /vault
        cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
        # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
        sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
        for h in 21-vault-volume-ownership.sh 25-vault-eventlog.sh 26-vault-tls-passthrough.sh 27-vault-upstream-rate.sh 28-vault-upstream-pool.sh 31-vault-debug-throughput.sh 40-vault-preflight.sh; do
            cp "/workspace/core-docker/$h" "/docker-entrypoint.d/$h"
            chmod 0755 "/docker-entrypoint.d/$h"
        done
        status=0
        n=0
        printf "%s\n" "$TLS_CASES" > /tmp/cases
        while IFS= read -r case_line; do
            v=${case_line%|*}; want=${case_line##*|}
            n=$((n + 1))
            rc=0
            out=$(VAULT_TLS_PASSTHROUGH="$v" /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf 2>&1) || rc=$?
            streams=$(grep -v "^[[:space:]]*#" /etc/nginx/nginx.conf | grep -c "^[[:space:]]*stream[[:space:]]*{" || true)
            case "$want" in
                on|off)
                    exp=1; [ "$want" = "off" ] && exp=0
                    if [ "$rc" = "0" ] && [ "$streams" = "$exp" ]; then
                        echo "tls switch OK: \"$v\" -> $want"
                    else
                        printf "%s\n" "$out" | tail -n 5
                        echo "FAIL: VAULT_TLS_PASSTHROUGH=\"$v\": exit $rc, $streams stream block(s), expected exit 0 and $exp"
                        status=1
                    fi ;;
                refuse)
                    if [ "$rc" != "0" ] && printf "%s\n" "$out" | grep -qF "26-vault-tls-passthrough.sh: FATAL"; then
                        echo "tls switch OK: \"$v\" refused (exit $rc)"
                    else
                        printf "%s\n" "$out" | tail -n 5
                        echo "FAIL: VAULT_TLS_PASSTHROUGH=\"$v\" was not refused by 26-vault-tls-passthrough.sh (exit $rc)"
                        status=1
                    fi ;;
            esac
        done < /tmp/cases
        [ "$n" = "16" ] || { echo "FAIL: ran $n VAULT_TLS_PASSTHROUGH cases, expected 16"; status=1; }
        exit $status
    '

# --- WP CORE-FIX-3: 40-vault-preflight.sh re-checks the passthrough ----------
# Render with the passthrough ON through the real chain, then run the
# preflight against a switch that disagrees and against tampered copies of
# the rendered config. Each must hit the preflight's own FATAL with its own
# message: these are the states 26-vault-tls-passthrough.sh exists to
# prevent (a widened or missing allowlist, a block left behind although
# switched off, retries, terminated TLS), and the preflight is the second
# look. The sed edits live in a file so no shell quoting stands between
# them and the config.
echo "--- must refuse: 40-vault-preflight.sh against a mismatched / tampered passthrough ---"
docker run --rm --network none \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -v "$script_dir:/workspace/ci:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="1.1.1.1" \
    -e VAULT_EVENT_LOG="" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp
        chown -R nginx:nginx /vault
        cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
        # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
        sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
        for h in 21-vault-volume-ownership.sh 25-vault-eventlog.sh 26-vault-tls-passthrough.sh 27-vault-upstream-rate.sh 28-vault-upstream-pool.sh 31-vault-debug-throughput.sh 40-vault-preflight.sh; do
            cp "/workspace/core-docker/$h" "/docker-entrypoint.d/$h"
            chmod 0755 "/docker-entrypoint.d/$h"
        done
        VAULT_TLS_PASSTHROUGH=1 /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf >/dev/null 2>&1
        cp /etc/nginx/nginx.conf /tmp/rendered-on.conf
        status=0
        # The untampered render must pass, or every refusal below could be
        # for the wrong reason.
        if out=$(VAULT_TLS_PASSTHROUGH=1 sh /docker-entrypoint.d/40-vault-preflight.sh 2>&1); then
            echo "preflight OK on the untampered render: $(printf "%s\n" "$out" | grep -F "HTTPS passthrough" | head -n1)"
        else
            printf "%s\n" "$out"; echo "FAIL: the preflight refuses the untampered passthrough render"; status=1
        fi
        n=0
        while IFS="|" read -r what switch want edit; do
            n=$((n + 1))
            cp /tmp/rendered-on.conf /etc/nginx/nginx.conf
            if [ -n "$edit" ]; then
                printf "%s\n" "$edit" > /tmp/edit.sed
                sed -i -f /tmp/edit.sed /etc/nginx/nginx.conf
                if cmp -s /tmp/rendered-on.conf /etc/nginx/nginx.conf; then
                    echo "FAIL: ($what) the tamper edit did not change the config -- the case tests nothing"
                    status=1
                    continue
                fi
            fi
            rc=0
            out=$(VAULT_TLS_PASSTHROUGH="$switch" sh /docker-entrypoint.d/40-vault-preflight.sh 2>&1) || rc=$?
            if [ "$rc" != "0" ] && printf "%s\n" "$out" | grep -F "40-vault-preflight.sh: FATAL" | grep -qF -- "$want"; then
                echo "refused as expected ($what): $(printf "%s\n" "$out" | grep -F FATAL | head -n1 | cut -c1-110)"
            else
                printf "%s\n" "$out" | tail -n 8
                echo "FAIL: 40-vault-preflight.sh did not refuse ($what) with \"$want\", exit $rc"
                status=1
            fi
        done < /workspace/ci/tls-preflight-tamper.cases
        [ "$n" = "11" ] || { echo "FAIL: ran $n tamper cases, expected 11"; status=1; }
        exit $status
    '

# --- WP CORE-FIX-3 (review S3): the loop probe's own-address branch ----------
# 40-vault-preflight.sh refuses a resolver answer that equals one of the
# container's own interface addresses even when it is PUBLIC (network_mode:
# host on a public IP), which the private-range check cannot see. Offline,
# nslookup and ip are replaced by PATH stubs: the resolver "answers"
# 203.0.113.7 (a public documentation address). With the container "owning"
# that address the preflight must stop with the own-address FATAL; owning a
# different one, it must pass. The stub leaves a marker so a probe that
# never ran cannot pass for the wrong reason.
echo "--- must refuse: a resolver answer equal to the container's own (public) address ---"
docker run --rm --network none \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="192.0.2.53" \
    -e VAULT_EVENT_LOG="" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp /tmp/stub
        chown -R nginx:nginx /vault
        cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
        # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
        sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
        for h in 21-vault-volume-ownership.sh 25-vault-eventlog.sh 26-vault-tls-passthrough.sh 27-vault-upstream-rate.sh 28-vault-upstream-pool.sh 31-vault-debug-throughput.sh 40-vault-preflight.sh; do
            cp "/workspace/core-docker/$h" "/docker-entrypoint.d/$h"
            chmod 0755 "/docker-entrypoint.d/$h"
        done
        rm /docker-entrypoint.d/40-vault-preflight.sh
        /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf >/dev/null 2>&1
        printf "%s\n" "#!/bin/sh" \
            "touch /tmp/stub/nslookup.used" \
            "printf \"Server:\\t\\t%s\\nAddress:\\t%s:53\\n\\nNon-authoritative answer:\\nName:\\t%s\\nAddress: 203.0.113.7\\n\" \"\$3\" \"\$3\" \"\$2\"" \
            > /tmp/stub/nslookup
        printf "%s\n" "#!/bin/sh" \
            "echo \"1: lo    inet 127.0.0.1/8 scope host lo\"" \
            "echo \"2: eth0    inet \$STUB_OWN/24 brd 203.0.113.255 scope global eth0\"" \
            > /tmp/stub/ip
        chmod 0755 /tmp/stub/nslookup /tmp/stub/ip
        status=0
        for own in 203.0.113.7 198.51.100.9; do
            rm -f /tmp/stub/nslookup.used
            rc=0
            out=$(STUB_OWN=$own PATH="/tmp/stub:$PATH" sh /workspace/core-docker/40-vault-preflight.sh 2>&1) || rc=$?
            if [ ! -f /tmp/stub/nslookup.used ]; then
                printf "%s\n" "$out" | tail -n 5
                echo "FAIL: own=$own: the nslookup stub was never called -- this case tests nothing"; status=1; continue
            fi
            if [ "$own" = "203.0.113.7" ]; then
                if [ "$rc" != "0" ] && printf "%s\n" "$out" | grep -F "40-vault-preflight.sh: FATAL" | grep -qF "which is one of"; then
                    echo "refused as expected (answer = own address $own): $(printf "%s\n" "$out" | grep -F FATAL | head -n1 | cut -c1-110)"
                else
                    printf "%s\n" "$out" | tail -n 8
                    echo "FAIL: own address $own answered by the resolver was not refused (exit $rc)"; status=1
                fi
            else
                if [ "$rc" = "0" ] && printf "%s\n" "$out" | grep -qF "resolver loop probe OK"; then
                    echo "control OK (own address $own, answer 203.0.113.7): $(printf "%s\n" "$out" | grep -F "loop probe OK" | cut -c1-110)"
                else
                    printf "%s\n" "$out" | tail -n 8
                    echo "FAIL: control case (own $own) did not pass the preflight (exit $rc)"; status=1
                fi
            fi
        done
        exit $status
    '

# =============================================================================
# WP CORE-FEAT-1b2: upstream keepalive pool renders and refusals (ADR-0017)
#
# Step 0b proved the hook's renders and refusals docker-free. This section
# proves that nginx itself, the pinned image, ACCEPTS a rendered pool
# include through the real entrypoint chain (`server <host> resolve
# max_fails=0` inside a shared `zone`, `keepalive`, `keepalive_timeout`),
# for 1 host and for the 4-host ceiling, and that the refusals stop the
# real boot with the hook's FATAL. All runs are --network none: a
# `server ... resolve` entry is parsed with no_resolve (ADR-0017 (d)), so
# `nginx -t` on a pooled group needs no DNS and no network; the 4-host
# scenario also carries the rate cap (decision 5A: the cap and the pool
# render into the same config). The per-scenario assertions on the rendered
# include live inside render_and_test (the pool block) and run for every
# scenario above as well, where they pin the empty render.
# =============================================================================

# Docker-free first: core/Dockerfile declares the variable in its ENV block
# next to VAULT_UPSTREAM_RATE (the hook treats unset and empty alike, so
# this is symmetry and documentation, pinned so it cannot drift away).
grep -qE '^[[:space:]]*VAULT_UPSTREAM_POOL_HOSTS=' "$dockerfile" || {
    echo "core/Dockerfile no longer declares VAULT_UPSTREAM_POOL_HOSTS= in its ENV block (WP CORE-FEAT-1b2)" >&2
    exit 1
}

render_and_test "upstream keepalive pool, 1 edge" "" 0 "" "" "" off "" \
    "cache1-fra2.steamcontent.com"
render_and_test "upstream keepalive pool, 4 edges (the ceiling), with the cap ON" "" 0 "" "800k" "" cap "" \
    "cache1-fra2.steamcontent.com cache2-fra2.steamcontent.com dist-fra1.discovery.steamserver.net cache1-ams1.steamcontent.com"

# Each bad list must abort the REAL entrypoint chain, and the abort must come
# from 28-vault-upstream-pool.sh itself (a failure anywhere else would pass
# for the wrong reason). One container, one entrypoint run per case, like
# the TH-1a rate cases; --network none, a refused boot needs none either.
# Cases: 5 hosts (above the 32-idle ceiling), a host outside the two
# allowlist families, a port, uppercase, a duplicate.
echo "--- must refuse: invalid VAULT_UPSTREAM_POOL_HOSTS ---"
pool_cases='cache1-fra2.steamcontent.com cache2-fra2.steamcontent.com cache3-fra2.steamcontent.com cache4-fra2.steamcontent.com dist-fra1.discovery.steamserver.net
cache1.example.com
cache1-fra2.steamcontent.com:80
Cache1-fra2.steamcontent.com
cache1-fra2.steamcontent.com cache1-fra2.steamcontent.com'
docker run --rm --network none \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="1.1.1.1" \
    -e VAULT_EVENT_LOG="" \
    -e POOL_CASES="$pool_cases" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp
        chown -R nginx:nginx /vault
        cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
        # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
        sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
        for h in 21-vault-volume-ownership.sh 25-vault-eventlog.sh 26-vault-tls-passthrough.sh 27-vault-upstream-rate.sh 28-vault-upstream-pool.sh 31-vault-debug-throughput.sh 40-vault-preflight.sh; do
            cp "/workspace/core-docker/$h" "/docker-entrypoint.d/$h"
            chmod 0755 "/docker-entrypoint.d/$h"
        done
        status=0
        n=0
        printf "%s\n" "$POOL_CASES" > /tmp/cases
        while IFS= read -r hosts; do
            n=$((n + 1))
            rc=0
            out=$(VAULT_UPSTREAM_POOL_HOSTS="$hosts" \
                  /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf 2>&1) || rc=$?
            if [ "$rc" = "0" ]; then
                echo "FAIL: VAULT_UPSTREAM_POOL_HOSTS=\"$hosts\" was accepted (exit 0)"
                status=1
            elif ! printf "%s\n" "$out" | grep -qF "28-vault-upstream-pool.sh: FATAL"; then
                printf "%s\n" "$out"
                echo "FAIL: VAULT_UPSTREAM_POOL_HOSTS=\"$hosts\" failed (exit $rc), but not in 28-vault-upstream-pool.sh"
                status=1
            else
                echo "refused (exit $rc): hosts=\"$hosts\": $(printf "%s\n" "$out" | grep -F "28-vault-upstream-pool.sh: FATAL" | head -n1 | cut -c1-110)"
            fi
        done < /tmp/cases
        [ "$n" = "5" ] || { echo "FAIL: ran $n pool cases, expected 5"; status=1; }
        exit $status
    '

# --- WP D15-ROT: event-log rotation, LIVE (offline) ---------------------------
# The real entrypoint chain starts a real nginx server (not nginx -t) with the
# event log on, a 1 MiB threshold and a 1 s check interval; the log is seeded
# above the threshold before the start. Asserted: the hook starts its loop
# (and only for the server start), rotates by rename into event.log.1 with one
# log line per rotation, the fresh event.log is 101:101 0644 with one link,
# nginx writes the next request's line into the NEW file (the reopen worked),
# a second rotation replaces event.log.1 (one old file kept, no .2), and the
# loop still rotates after an `nginx -s reload`. No DNS, no CDN.
echo "--- event-log rotation (WP D15-ROT, live, loopback) ---"
docker run --rm --network none "${CORE_CAP_ARGS[@]}" \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="1.1.1.1" \
    -e VAULT_EVENT_LOG=/vault/logs/event.log \
    -e VAULT_EVENT_LOG_ROTATE_BYTES=1048576 \
    -e VAULT_EVENT_LOG_ROTATE_INTERVAL=1 \
    -e VAULT_BUILD_VERSION="0.1.0-rc9" \
    -e VAULT_BUILD_COMMIT="0123456789abcdef0123456789abcdef01234567" \
    --entrypoint sh \
    "$IMAGE" -c '
        set -eu
        command -v curl >/dev/null 2>&1 || { echo "FAIL: curl missing in the base image"; exit 1; }
        mkdir -p /etc/nginx/templates /vault/cache/depot/4242/chunk /vault/tmp /vault/logs
        chmod 0755 /vault /vault/cache /vault/cache/depot /vault/tmp /vault/logs
        chown root:root /vault /vault/cache /vault/tmp /vault/logs
        printf rot > /vault/cache/depot/4242/chunk/d15rot0001
        chown -R nginx:nginx /vault/cache/depot
        cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
        # D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
        sh -c ". /workspace/core-docker/vault-settings-lib.sh && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0"
        for h in 21-vault-volume-ownership 25-vault-eventlog 26-vault-tls-passthrough 27-vault-upstream-rate \
                 28-vault-upstream-pool 29-vault-build-version 31-vault-debug-throughput 40-vault-preflight 45-vault-eventlog-rotate; do
            cp "/workspace/core-docker/$h.sh" "/docker-entrypoint.d/$h.sh"
            chmod 0755 "/docker-entrypoint.d/$h.sh"
        done
        seed=1153434
        head -c "$seed" /dev/zero | tr "\0" "s" > /vault/logs/event.log
        logf=/vault/logs/event.log
        status=0
        fail() { echo "FAIL: $*"; status=1; }
        rotations() { grep -c "45-vault-eventlog-rotate.sh: rotated $logf " /tmp/ep.log || true; }
        # wait_until <tenths> <shell test>: polls, true once the test holds.
        wait_until() {
            _n=0
            while [ "$_n" -lt "$1" ]; do
                if sh -c "$2"; then return 0; fi
                sleep 0.1; _n=$((_n + 1))
            done
            return 1
        }
        export logf
        /docker-entrypoint.sh nginx -g "daemon off;" -p /vault -c /etc/nginx/nginx.conf > /tmp/ep.log 2>&1 &
        ep=$!

        wait_until 300 "grep -q \"rotated $logf ($seed bytes) -> $logf.1, nginx master \" /tmp/ep.log" \
            || fail "no rotation of the seeded $seed-byte log within 30 s"
        grep -q "45-vault-eventlog-rotate.sh: rotating $logf at 1048576 bytes into $logf.1 (one old file kept), checked every 1s" /tmp/ep.log \
            || fail "the loop start line is missing"
        master=$(cat /var/run/nginx.pid 2>/dev/null || echo none)
        [ "$master" = "$ep" ] || fail "nginx master pid $master is not the entrypoint process $ep"
        grep -q "rotated $logf ($seed bytes) -> $logf.1, nginx master $ep reopened its logs" /tmp/ep.log \
            || fail "the rotation line does not name the master $ep"
        [ "$(rotations)" = 1 ] || fail "expected exactly 1 rotation line, found $(rotations)"
        [ "$(head -c 8 "$logf.1")" = ssssssss ] || fail "$logf.1 does not hold the seeded content"
        [ "$(stat -c %s "$logf.1")" -ge "$seed" ] || fail "$logf.1 is smaller than the seed"
        got=$(stat -c "%u:%g %a %h %F" "$logf")
        [ "$got" = "101:101 644 1 regular empty file" ] || [ "$got" = "101:101 644 1 regular file" ] \
            || fail "the fresh $logf is \"$got\", expected 101:101 644, one link, a regular file"
        [ ! -e "$logf.2" ] || fail "$logf.2 exists"

        # The reopen: a HIT after the rotation lands in the NEW file
        # (flush=5s, so a bounded wait -- LEARNINGS WP 4g).
        code=$(curl -s -m 5 -o /dev/null -w "%{http_code}" -H "Host: cache2-ams1.steamcontent.com" \
            http://127.0.0.1/depot/4242/chunk/d15rot0001 || echo curl-error)
        [ "$code" = 200 ] || fail "the HIT request answered $code"
        wait_until 150 "grep -q d15rot0001 $logf" \
            || fail "the HIT line never reached the new $logf (nginx did not reopen)"
        if grep -q d15rot0001 "$logf.1"; then fail "the HIT line went into $logf.1"; fi
        [ "$(rotations)" = 1 ] || fail "a small log was rotated again ($(rotations) rotation lines)"

        # WP D15-RUNNER: the runner marker lands in the event log as a
        # 9-field v1 line with cache status RUNNER, no depot, status 204.
        token=fedcba9876543210fedcba9876543210
        code=$(curl -s -m 5 -o /dev/null -w "%{http_code}" "http://127.0.0.1/steamhangar/runner-mark/$token" || echo curl-error)
        [ "$code" = 204 ] || fail "the runner marker answered $code"
        wait_until 150 "grep -q $token $logf" || fail "the runner marker never reached $logf"
        mline=$(grep "$token" "$logf" | tail -n 1)
        mfields=$(printf "%s\n" "$mline" | awk -F "\t" "{ print NF }")
        mstatus=$(printf "%s\n" "$mline" | cut -f 4)
        mdepot=$(printf "%s\n" "$mline" | cut -f 5)
        muri=$(printf "%s\n" "$mline" | cut -f 6)
        mcode=$(printf "%s\n" "$mline" | cut -f 9)
        if [ "$mfields" = 9 ] && [ "$mstatus" = RUNNER ] && [ "$mdepot" = - ] \
            && [ "$muri" = "/steamhangar/runner-mark/$token" ] && [ "$mcode" = 204 ]; then
            echo "D15-RUNNER OK: marker line v1, 9 fields, RUNNER, depot -, status 204"
        else
            fail "the runner marker line is malformed: $mline"
        fi

        # Second rotation: event.log.1 is replaced, never a second old file.
        head -c "$seed" /dev/zero | tr "\0" "t" >> "$logf"
        wait_until 300 "[ \$(grep -c \"rotate.sh: rotated $logf \" /tmp/ep.log) -ge 2 ]" \
            || fail "no second rotation within 30 s"
        grep -q d15rot0001 "$logf.1" || fail "the second rotation did not move the HIT line into $logf.1"
        if grep -q sss "$logf.1"; then fail "$logf.1 still holds the first seed (two old files kept?)"; fi
        [ ! -e "$logf.2" ] || fail "$logf.2 exists after the second rotation"

        # A reload in between changes nothing.
        nginx -s reload -p /vault -c /etc/nginx/nginx.conf
        sleep 1
        head -c "$seed" /dev/zero | tr "\0" "u" >> "$logf"
        wait_until 300 "[ \$(grep -c \"rotate.sh: rotated $logf \" /tmp/ep.log) -ge 3 ]" \
            || fail "no rotation after nginx -s reload within 30 s"
        [ "$(cat /var/run/nginx.pid)" = "$ep" ] || fail "the master pid changed across the reload"
        [ "$(stat -c "%u:%g %a" "$logf")" = "101:101 644" ] || fail "after the third rotation $logf is $(stat -c "%u:%g %a" "$logf")"
        [ "$(rotations)" = 3 ] || fail "expected exactly 3 rotation lines, found $(rotations)"

        grep "45-vault-eventlog-rotate.sh" /tmp/ep.log | sed "s/^/    /"
        kill -QUIT "$ep" 2>/dev/null || true
        wait "$ep" 2>/dev/null || true
        if [ "$status" != 0 ]; then echo "--- entrypoint/nginx output ---"; tail -n 40 /tmp/ep.log; fi
        [ "$status" = 0 ] && echo "rotation OK: rename into event.log.1, fresh 101:101 file, reopen, one old file, survives a reload"
        exit $status
    '

# --- WP CORE-LIVE-PARITY-1: six cache-path behaviours, LIVE (offline) ---------
# core-live-parity-rig.sh drives the rendered config against a local fake
# upstream (a second nginx in the same container): Range stripped upstream, a
# retried "502, 200" stored, gzip never stored raw, ?nocache=1 typed BYPASS,
# no event line for the heartbeat, a hostile URI kept as one 9-field line.
# It then replays the traffic against seeded mutants of the config and fails
# unless each one turns exactly its own check red. One --rm container with
# --network none: no network is created and nothing outlives a failed run.
echo "--- cache path and event log against a fake upstream (WP CORE-LIVE-PARITY-1, live, loopback) ---"
docker run --rm --network none "${CORE_CAP_ARGS[@]}" \
    -v "$core_dir/docker:/workspace/core-docker:ro" \
    -v "$script_dir:/workspace/ci:ro" \
    -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
    -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
    -e NGINX_ENVSUBST_FILTER='^VAULT_' \
    -e VAULT_RESOLVER="1.1.1.1" \
    -e VAULT_BUILD_VERSION="0.1.0-rc9" \
    -e VAULT_BUILD_COMMIT="0123456789abcdef0123456789abcdef01234567" \
    --entrypoint sh \
    "$IMAGE" /workspace/ci/core-live-parity-rig.sh /workspace/core-docker

# --- D16c: core settings at boot, in the pinned image ----------------------
# The real stock entrypoint with 15-vault-settings.envsh (sourced), the
# library and 47-: a settings file as vault-api writes it reaches the
# renders (file value, env pin over file, defaults for the rest), the
# /health generation include carries its generation, and 47- does not fork
# its watcher for `nginx -t`. A file the hooks refuse does not stop the
# boot: vault-core starts on env + defaults with generation 0.
d16c_boot() {
    local label="$1" file_lines="$2"
    echo "--- D16c: core settings at boot: $label ---"
    docker run --rm --network none "${CORE_CAP_ARGS[@]}" \
        -v "$core_dir/docker:/workspace/core-docker:ro" \
        -e NGINX_ENVSUBST_TEMPLATE_DIR=/etc/nginx/templates \
        -e NGINX_ENVSUBST_OUTPUT_DIR=/etc/nginx \
        -e NGINX_ENVSUBST_FILTER='^VAULT_' \
        -e VAULT_RESOLVER= -e VAULT_UPSTREAM_EDGE= -e VAULT_UPSTREAM_RATE_WINDOW= -e VAULT_UPSTREAM_RATE= \
        -e VAULT_TLS_MAX_CONNS=300 -e VAULT_TLS_CLIENT_MAX_CONNS= -e VAULT_UPSTREAM_MAX_CONNS= \
        -e VAULT_EVENT_LOG= \
        -e FILE_LINES="$file_lines" -e LABEL="$label" \
        --entrypoint sh "$IMAGE" -c '
            set -eu
            mkdir -p /etc/nginx/templates /vault/cache/depot /vault/tmp /vault/logs /etc/vault-settings /opt/vault
            chmod 0755 /vault /vault/cache /vault/cache/depot /vault/tmp /vault/logs
            chown root:root /vault /vault/cache /vault/tmp /vault/logs
            chown nginx:nginx /vault/cache/depot
            cp /workspace/core-docker/nginx.conf.template /etc/nginx/templates/nginx.conf.template
            cp /workspace/core-docker/vault-settings-lib.sh /opt/vault/vault-settings-lib.sh
            cp /workspace/core-docker/15-vault-settings.envsh /docker-entrypoint.d/15-vault-settings.envsh
            for h in 21-vault-volume-ownership.sh 25-vault-eventlog.sh 26-vault-tls-passthrough.sh 27-vault-upstream-rate.sh 28-vault-upstream-pool.sh 29-vault-build-version.sh 31-vault-debug-throughput.sh 40-vault-preflight.sh 45-vault-eventlog-rotate.sh 47-vault-settings-watch.sh; do
                cp "/workspace/core-docker/$h" "/docker-entrypoint.d/$h"
                chmod 0755 "/docker-entrypoint.d/$h"
            done
            chmod 0755 /docker-entrypoint.d/15-vault-settings.envsh
            printf "%s\n" "# generated by vault-api -- do not edit" $FILE_LINES > /etc/vault-settings/core-settings.env
            # chmod before chown: the compose capability set has no CAP_FOWNER.
            chmod 0644 /etc/vault-settings/core-settings.env
            chown nginx:nginx /etc/vault-settings /etc/vault-settings/core-settings.env
            rc=0
            /docker-entrypoint.sh nginx -t -p /vault -c /etc/nginx/nginx.conf > /tmp/ep.log 2>&1 || rc=$?
            status=0
            fail() { echo "FAIL (D16c $LABEL): $*"; status=1; }
            [ "$rc" = 0 ] || fail "entrypoint/nginx -t exited $rc"
            grep -q "Sourcing /docker-entrypoint.d/15-vault-settings.envsh" /tmp/ep.log || fail "the stock entrypoint did not source 15-"
            grep -q "47-vault-settings-watch.sh: not a server start" /tmp/ep.log || fail "47- did not skip the watcher for nginx -t"
            pool_default=$(grep "^    default " /etc/nginx/vault-upstream-pool.conf || true)
            case "$LABEL" in
                valid)
                    grep -q "15-vault-settings.envsh: settings file: applied, generation 3" /tmp/ep.log || fail "no applied line for generation 3"
                    grep -qx "    1 819200;" /etc/nginx/vault-upstream-rate.conf || fail "the file rate 800k is not rendered"
                    grep -q "^# 03:00-07:00 (container local time" /etc/nginx/vault-upstream-rate.conf || fail "the default window 03:00-07:00 is not rendered"
                    [ "$pool_default" = "    default \$vault_upstream_host;" ] || fail "VAULT_UPSTREAM_EDGE=off from the file did not select legacy mode ($pool_default)"
                    grep -qE "^[[:space:]]*limit_conn vault_tls_total[[:space:]]+300;" /etc/nginx/nginx.conf || fail "the env pin VAULT_TLS_MAX_CONNS=300 did not win over the file value 128"
                    grep -qF "add_header X-Vault-Settings-Generation \"3\" always;" /etc/nginx/vault-settings-generation.conf || fail "the generation include does not say 3"
                    grep -q "VAULT_TLS_MAX_CONNS=300 (env)" /tmp/ep.log || fail "15- did not log the env source" ;;
                refused)
                    grep -q "15-vault-settings.envsh: WARNING: settings file generation 4 rejected: 27-vault-upstream-rate.sh: FATAL: VAULT_UPSTREAM_RATE=.0. starts with 0" /tmp/ep.log || fail "no rejected warning naming 27- and the value"
                    grep -q "settings file: rejected, generation 0 (file generation 4)" /tmp/ep.log || fail "no rejected summary line naming the file generation 4"
                    grep -qx "    default 0;" /etc/nginx/vault-upstream-rate.conf || fail "the rate is not the default (off) after the rejected file"
                    [ "$pool_default" = "    default dist-fra1.discovery.steamserver.net;" ] || fail "the default edge is not rendered after the rejected file ($pool_default)"
                    grep -qF "add_header X-Vault-Settings-Generation \"0\" always;" /etc/nginx/vault-settings-generation.conf || fail "the generation include does not say 0" ;;
                rotate)
                    # Review D16c B1: 45- refuses the size; the render must
                    # refuse the FILE, so the boot goes on with the default
                    # instead of dying in 45- (a boot loop).
                    grep -q "15-vault-settings.envsh: WARNING: settings file generation 9 rejected: 45-vault-eventlog-rotate.sh: FATAL: VAULT_EVENT_LOG_ROTATE_BYTES=.abc." /tmp/ep.log || fail "no rejected warning naming 45- and the size"
                    grep -q "settings file: rejected, generation 0 (file generation 9)" /tmp/ep.log || fail "no rejected summary line"
                    grep -q "VAULT_EVENT_LOG_ROTATE_BYTES=67108864 (default)" /tmp/ep.log || fail "the rotation size is not the default after the rejected file"
                    grep -qx "$(printf "VAULT_EVENT_LOG_ROTATE_BYTES=67108864\tdefault")" /etc/nginx/vault-settings.effective || fail "vault-settings.effective does not carry the default rotation size" ;;
            esac
            grep -c "resolver 1.1.1.1 ipv6=off valid=30s;" /etc/nginx/nginx.conf | grep -qx 2 || fail "the default resolver 1.1.1.1 is not rendered twice"
            if [ "$status" != 0 ]; then sed "s/^/    /" /tmp/ep.log; fi
            [ "$status" = 0 ] && echo "D16c boot ($LABEL) OK"
            exit $status
        '
}
d16c_boot valid "GENERATION=3 VAULT_UPSTREAM_RATE=800k VAULT_UPSTREAM_EDGE=off VAULT_TLS_MAX_CONNS=128"
d16c_boot refused "GENERATION=4 VAULT_UPSTREAM_RATE=0"
d16c_boot rotate "GENERATION=9 VAULT_EVENT_LOG_ROTATE_BYTES=abc"

echo "OK: rendered core/docker/nginx.conf.template passes 'nginx -t' and the" \
     "access_log/vault_event invariant for both VAULT_EVENT_LOG states;" \
     "the event log is owned 101:101; the /depot/ request guards answer live;" \
     "crafted Hosts are refused with no upstream attempt and the Host maps" \
     "full-match only Steam hostnames;" \
     "four bad VAULT_EVENT_LOG values and two planted symlinks are refused;" \
     "the preflight refuses the stock nginx.conf; the upstream cap renders in" \
     "all three shapes, refuses invalid rates/windows, is re-checked by the" \
     "preflight and evaluates to the expected value live;" \
     "the HTTPS passthrough has static stream modules, renders on and off," \
     "passes only *.steamcontent.com SNI names live, caps connections per" \
     "client, refuses bad switch values, and is re-checked by the preflight" \
     "(exact stream block, own-address loop answer); the upstream" \
     "keepalive pool renders for 1 and 4 edges pass nginx -t offline and" \
     "five bad VAULT_UPSTREAM_POOL_HOSTS lists are refused by the hook;" \
     "the build-version hook (WP VER-2) runs between 28- and 40-, writes the" \
     "reviewed 0644 JSON, is never served, and stops the boot only when" \
     "VAULT_EVENT_LOG names its file; the volume ownership (WP SEC-FIX-5)" \
     "leaves /vault, cache/, tmp/ and logs/ root:root 0755 on a fresh and a" \
     "migrated volume under the compose capability set, planted links, a" \
     "hard-linked log, a log under a uid-101 directory, a refused chown and" \
     "an open probe stop the boot, and no root process follows a name a" \
     "real uid-101 attacker swaps (race rigs); the event log rotates by" \
     "rename at its threshold into one old file, nginx reopens, and the" \
     "rotation hook refuses bad values and starts only for a server start;" \
     "against a local fake upstream the cache path strips Range and" \
     "Accept-Encoding, stores a retried 502-then-200, types ?nocache=1 BYPASS," \
     "logs no heartbeat and keeps a hostile URI on one 9-field line, and each" \
     "of these checks catches its seeded config mutants."
