#!/bin/sh
# WP CORE-LIVE-PARITY-1: live offline proof of six vault-core behaviours the
# retired native rig (core/tests/test-core.ps1) showed against the real CDN.
# Run INSIDE the pinned nginx image by .github/scripts/verify-core-nginx.sh,
# in one container with NO network.
#
# Usage: sh core-live-parity-rig.sh <core/docker directory>
#
# Set-up: the REAL entrypoint chain renders the template in edge mode (the
# compose default) with the event log on (VAULT_EVENT_LOG as deploy/.env.example
# sets it; three checks read that log), then this script points the edge's
# upstream group at two local fakes by replacing the group's one
# `server <edge> resolve` line. That line is the only difference from what the
# image renders for these values: nginx.conf is byte-identical.
# No DNS is needed, because a variable proxy_pass matches a defined group by
# name before it asks the resolver.
#
# Two of core's hooks are left out, because both only serve settings that come
# from vault-api: 15-vault-settings.envsh (this script writes its /health
# generation include itself, generation 0) and 47-vault-settings-watch.sh (its
# watcher would re-render the config under the mutants). verify-core-nginx.sh
# covers them in its D16c steps.
#
# The fake upstream is a second nginx from the same image, on two ports:
#   18101 (primary)  answers 502 for the retry depot, else like 18102;
#   18102 (backup)   200 with one fixed body for every /depot/ path, a real
#                    206 for a Range request, gzip for Accept-Encoding: gzip.
# "backup" makes the order fixed: every request tries 18101 first. Both log
# the request headers they received.
#
# Checks (run_checks; the names are what the self-test below matches on):
#   range      a cold Range request reaches the fake without Range; client
#              and stored file are the whole object
#   retry      502 then 200: the client gets 200 and the object is stored
#   gzip       Accept-Encoding: gzip never reaches the fake; MISS, stored file
#              and HIT are the plain bytes, and the event log types them so
#   nocache    MISS, HIT, then ?nocache=1 goes upstream and is typed BYPASS
#   heartbeat  /lancache-heartbeat answers but writes no event line
#   hostile    a URI with encoded tab, quote, newline and UTF-8 stays one
#              9-field event line with the full escaped path
#
# Every check must be able to fail: after the shipped config passed, the same
# traffic runs once per seeded mutant of the rendered nginx.conf, and each
# mutant must turn exactly its own check red and leave the others green.
#
# Exit 0 = the shipped config passes and every mutant is caught.

# shellcheck disable=SC2015 # A && B || die/bad: the fallback is meant to run when either test fails
# shellcheck disable=SC2016 # the mutants quote config lines literally
set -u

SRC=${1:?core/docker directory}
EDGE=dist-fra1.discovery.steamserver.net
CLIENT_HOST=cache1-fra2.steamcontent.com
CONF=/etc/nginx/nginx.conf
POOL=/etc/nginx/vault-upstream-pool.conf
EVENTS=/vault/logs/event.log
W=/tmp/parity
FAKE=$W/fake
BODY=$FAKE/www/body
FAKELOG=$FAKE/access.log

D_RANGE=9900101 D_RETRY=9900102 D_GZIP=9900103 D_NOCACHE=9900104 D_HOSTILE=9900105 D_LAST=9900199
HOSTILE_PATH="/depot/$D_HOSTILE/chunk/a%09b%22c%0Av1%09injected%C3%A9end"
HOSTILE_LOGGED="/depot/$D_HOSTILE/chunk/"'a\x09b\x22c\x0Av1\x09injected\xC3\xA9end'

STOP_LIMIT=20
core_pid=""
trap 'exit 1' INT TERM

die() {
    echo "FAIL (live parity rig): $*"
    for f in "$W/ep.log" "$FAKE/error.log" "$W/error.log"; do
        [ -s "$f" ] && { echo "--- $f ---"; tail -n 20 "$f"; }
    done
    exit 1
}

# --- render through the real entrypoint chain -------------------------------
command -v curl >/dev/null 2>&1 || die "curl missing in the base image"
mkdir -p "$FAKE/www" /etc/nginx/templates /vault/cache/depot /vault/tmp /vault/logs || die "mkdir"
chmod 0755 /vault /vault/cache /vault/cache/depot /vault/tmp /vault/logs
chown root:root /vault /vault/cache /vault/tmp /vault/logs
chown nginx:nginx /vault/cache/depot
cp "$SRC/nginx.conf.template" /etc/nginx/templates/nginx.conf.template || die "copy of the template"
# D16c: the /health generation include 15-vault-settings.envsh writes (generation 0, no settings file).
sh -c ". '$SRC/vault-settings-lib.sh' && vs_write_generation_conf /etc/nginx/vault-settings-generation.conf 0" \
    || die "the generation include"
for h in 21-vault-volume-ownership 25-vault-eventlog 26-vault-tls-passthrough 27-vault-upstream-rate \
         28-vault-upstream-pool 29-vault-build-version 31-vault-debug-throughput 40-vault-preflight 45-vault-eventlog-rotate; do
    cp "$SRC/$h.sh" "/docker-entrypoint.d/$h.sh" || die "copy of $h.sh"
    chmod 0755 "/docker-entrypoint.d/$h.sh"
done
VAULT_UPSTREAM_EDGE=$EDGE VAULT_EVENT_LOG=$EVENTS \
    /docker-entrypoint.sh nginx -t -p /vault -c "$CONF" > "$W/ep.log" 2>&1 || die "the entrypoint chain refused the config"

# The one seam: the edge group's server line.
n=$(grep -c "^    server $EDGE resolve max_fails=0;\$" "$POOL")
[ "$n" = 1 ] || die "expected one 'server $EDGE resolve max_fails=0;' line in $POOL, found $n"
sed -i "s|^    server $EDGE resolve max_fails=0;\$|    server 127.0.0.1:18101 max_fails=0;\n    server 127.0.0.1:18102 max_fails=0 backup;|" "$POOL"
cp "$CONF" "$W/shipped.conf" || die "copy of the rendered config"

# --- the fake upstream --------------------------------------------------------
seq 1 20000 | head -c 65536 > "$BODY"
printf '%s\n' \
    'user nginx;' \
    'worker_processes 1;' \
    "pid $FAKE/nginx.pid;" \
    "error_log $FAKE/error.log warn;" \
    'events { worker_connections 64; }' \
    'http {' \
    '    default_type application/octet-stream;' \
    "    log_format fake '\$server_port uri=\$request_uri range=[\$http_range] ae=[\$http_accept_encoding] status=\$status';" \
    "    access_log $FAKELOG fake;" \
    "    root $FAKE/www;" \
    '    gzip on;' \
    '    gzip_types *;' \
    '    gzip_proxied any;' \
    '    server {' \
    '        listen 127.0.0.1:18101;' \
    "        location /depot/$D_RETRY/ { return 502; }" \
    '        location /depot/ { try_files /body =404; }' \
    '    }' \
    '    server {' \
    '        listen 127.0.0.1:18102;' \
    '        location /depot/ { try_files /body =404; }' \
    '    }' \
    '}' > "$FAKE/nginx.conf"
nginx -p "$FAKE" -c "$FAKE/nginx.conf" || die "the fake upstream did not start"

# get <output file> <url> [curl args]: prints "<status> <Content-Encoding>".
get() {
    _o=$1 _u=$2; shift 2
    curl -s -m 10 -o "$_o" -w '%{http_code} %header{content-encoding}' "$@" "$_u" || echo curl-error
}

# The fake really does what a hostile-to-the-cache edge would do; otherwise
# the checks below could not fail.
got=$(get "$W/f1" "http://127.0.0.1:18101/depot/1/chunk/x" -r 0-1023)
[ "$got" = "206 " ] && [ "$(wc -c < "$W/f1")" -eq 1024 ] || die "the fake does not honour Range (got '$got')"
got=$(get "$W/f2" "http://127.0.0.1:18101/depot/1/chunk/x" -H "Accept-Encoding: gzip")
[ "$got" = "200 gzip" ] && ! cmp -s "$W/f2" "$BODY" || die "the fake does not gzip on request (got '$got')"
got=$(get "$W/f3" "http://127.0.0.1:18101/depot/$D_RETRY/chunk/x")
[ "$got" = "502 " ] || die "the fake's primary does not answer 502 for the retry depot (got '$got')"
echo "fake upstream OK: 206 for Range, gzip on request, 502 on the primary for depot $D_RETRY"

# --- one pass of traffic and checks -------------------------------------------
# bad <check> <message>: collects the name; a pass prints its messages only
# for the shipped config.
bad() {
    case " $red " in *" $1 "*) ;; *) red="$red $1" ;; esac
    echo "FAIL ($1): $2" >> "$W/messages"
}
# vget <output file> <path> [curl args]: one request to vault-core.
vget() {
    _vo=$1 _vp=$2; shift 2
    get "$_vo" "http://127.0.0.1$_vp" -H "Host: $CLIENT_HOST" "$@"
}
stored() { echo "/vault/cache$1"; }
# wait_stored <path>: nginx may rename the temp file just after the client
# has the last byte.
wait_stored() {
    _n=0
    while [ ! -f "$(stored "$1")" ] && [ $_n -lt 20 ]; do sleep 0.1; _n=$((_n + 1)); done
}
same() { cmp -s "$1" "$BODY"; }
# events_of <depot> <field>: that field of every event line of the depot.
events_of() { awk -F '\t' -v d="$1" -v f="$2" '$5 == d { print $f }' "$EVENTS"; }
fake_of() { grep -F "uri=/depot/$1/" "$FAKELOG"; }

# stop_core: graceful quit with a limit. `wait` has none of its own, so a
# watchdog kills a vault-core that is still there after STOP_LIMIT seconds,
# and that ends the rig with its logs instead of hanging the CI job.
stop_core() {
    kill -QUIT "$core_pid"
    ( sleep "$STOP_LIMIT"; kill -KILL "$core_pid" ) >/dev/null 2>&1 &
    watchdog=$!
    rc=0
    wait "$core_pid" || rc=$?
    kill "$watchdog" 2>/dev/null
    [ "$rc" -ne 137 ] || die "vault-core did not quit within $STOP_LIMIT s of SIGQUIT"
}

run_checks() {
    red=""
    : > "$W/messages"
    rm -rf /vault/cache/depot/*
    : > "$EVENTS"; : > "$FAKELOG"
    nginx -g 'daemon off;' -p /vault -c "$CONF" > "$W/access.log" 2> "$W/error.log" &
    core_pid=$!
    n=0
    until curl -s -m 2 -o /dev/null http://127.0.0.1/health; do
        n=$((n + 1)); [ $n -lt 50 ] || die "vault-core did not answer /health"
        sleep 0.1
    done

    # Traffic. Sequential, one worker: the event lines are written in order.
    p_range=/depot/$D_RANGE/chunk/r p_retry=/depot/$D_RETRY/chunk/t
    p_gzip=/depot/$D_GZIP/chunk/g p_nocache=/depot/$D_NOCACHE/chunk/n
    r_range=$(vget "$W/o.range" "$p_range" -r 0-1023)
    r_retry=$(vget "$W/o.retry" "$p_retry")
    r_gz1=$(vget "$W/o.gz1" "$p_gzip" -H "Accept-Encoding: gzip"); wait_stored "$p_gzip"
    r_gz2=$(vget "$W/o.gz2" "$p_gzip" -H "Accept-Encoding: gzip")
    r_nc1=$(vget "$W/o.nc1" "$p_nocache"); wait_stored "$p_nocache"
    r_nc2=$(vget "$W/o.nc2" "$p_nocache")
    r_nc3=$(vget "$W/o.nc3" "$p_nocache?nocache=1")
    hb=$(curl -s -m 10 -D - -o /dev/null http://127.0.0.1/lancache-heartbeat || true)
    r_hostile=$(vget "$W/o.hostile" "$HOSTILE_PATH")
    r_last=$(vget "$W/o.last" "/depot/$D_LAST/chunk/last")
    [ "$r_last" = "200 " ] || die "the closing request answered '$r_last'"

    # The event log is buffered (64k, flush=5s). A reopen flushes at once; the
    # closing request's line is the last one, so once it is there every
    # earlier line is too, and a missing line is really missing.
    n=0
    until grep -q "/depot/$D_LAST/" "$EVENTS"; do
        n=$((n + 1)); [ $n -le 100 ] || die "the closing request's event line never arrived"
        nginx -p /vault -c "$CONF" -s reopen 2>/dev/null
        sleep 0.1
    done

    # range
    [ "$r_range" = "200 " ] && same "$W/o.range" \
        || bad range "client got '$r_range', $(wc -c < "$W/o.range") bytes; expected 200 with the whole object"
    fake_of $D_RANGE | grep -qF "range=[-]" || bad range "the fake saw: $(fake_of $D_RANGE)"
    same "$(stored "$p_range")" || bad range "the stored file is missing or not the whole object"

    # retry
    [ "$r_retry" = "200 " ] && same "$W/o.retry" || bad retry "client got '$r_retry', expected 200 with the object"
    grep -F "uri=\"$p_retry\"" "$W/access.log" | grep -qF "upstream_status=502, 200 " \
        || bad retry "no 'upstream_status=502, 200' line: $(grep -F "uri=\"$p_retry\"" "$W/access.log")"
    same "$(stored "$p_retry")" || bad retry "the retried object was not stored intact"

    # gzip
    [ "$r_gz1" = "200 " ] && same "$W/o.gz1" || bad gzip "MISS answered '$r_gz1' or a changed body"
    fake_of $D_GZIP | grep -qF "ae=[-]" || bad gzip "the fake saw: $(fake_of $D_GZIP)"
    same "$(stored "$p_gzip")" || bad gzip "the stored file is missing or not the plain bytes"
    [ "$r_gz2" = "200 " ] && same "$W/o.gz2" || bad gzip "HIT answered '$r_gz2' or a changed body"
    v=$(events_of $D_GZIP 4 | tr '\n' ' ')
    [ "$v" = "MISS HIT " ] || bad gzip "event statuses '$v', expected 'MISS HIT '"

    # nocache
    [ "$r_nc1$r_nc2$r_nc3" = "200 200 200 " ] || bad nocache "answers '$r_nc1' '$r_nc2' '$r_nc3', expected 200 three times"
    v=$(events_of $D_NOCACHE 4 | tr '\n' ' ')
    [ "$v" = "MISS HIT BYPASS " ] || bad nocache "event statuses '$v', expected 'MISS HIT BYPASS '"
    v=$(fake_of $D_NOCACHE | wc -l)
    [ "$v" -eq 2 ] || bad nocache "the fake saw $v request(s), expected 2 (the MISS and the bypass)"

    # heartbeat
    printf '%s\n' "$hb" | head -n 1 | grep -q " 200 " && printf '%s\n' "$hb" | grep -qi '^X-LanCache-Processed-By:' \
        || bad heartbeat "the heartbeat did not answer 200 with its header"
    if grep -q "lancache-heartbeat" "$EVENTS"; then bad heartbeat "event line: $(grep "lancache-heartbeat" "$EVENTS")"; fi

    # hostile
    [ "$r_hostile" = "200 " ] || bad hostile "the request answered '$r_hostile', expected 200"
    v=$(events_of $D_HOSTILE 6)
    [ "$v" = "$HOSTILE_LOGGED" ] || bad hostile "logged path is '$v', expected one line with '$HOSTILE_LOGGED'"
    v=$(awk -F '\t' 'NF != 9 || $1 != "v1"' "$EVENTS")
    [ -z "$v" ] || bad hostile "line(s) that are not 9 fields starting with v1: $v"

    stop_core
}

# --- the shipped config --------------------------------------------------------
run_checks
if [ -n "$red" ]; then
    cat "$W/messages"
    die "the shipped config fails:$red"
fi
echo "live parity OK: Range stripped, 502 then 200 stored, gzip never stored, nocache typed BYPASS, no heartbeat event line, hostile URI one 9-field line"

# --- self-test: seeded mutants ----------------------------------------------------
# mutant <check> <config line, blanks squeezed> <replacement, "" = delete>
# The line must exist exactly once, so a reworded template fails here with a
# clear message instead of testing an unmutated config.
mutant() {
    OLD=$2 NEW=$3 awk '
        { t = $0; gsub(/[ \t]+/, " ", t); sub(/^ /, "", t); sub(/ $/, "", t) }
        t == ENVIRON["OLD"] { hits++; if (ENVIRON["NEW"] != "") print ENVIRON["NEW"]; next }
        { print }
        END { exit hits != 1 }' "$W/shipped.conf" > "$W/mutant.conf" \
        || die "mutant for '$1': the rendered config does not hold exactly one line '$2' -- update the mutant"
    cat "$W/mutant.conf" > "$CONF"
    nginx -t -q -p /vault -c "$CONF" 2> "$W/error.log" || die "mutant for '$1' ('$2' -> '$3') is not a valid config"
    run_checks
    if [ "$red" != " $1" ]; then
        cat "$W/messages"
        die "mutant '$2' -> '$3' must turn exactly '$1' red, got: '${red:- none}'"
    fi
    echo "mutant caught by $1: '$2' -> '${3:-<deleted>}'"
}
mutant range     'proxy_set_header Range "";' ''
mutant retry     '"~, 200$" "$document_root$uri";' ''
mutant retry     'proxy_next_upstream error timeout http_502 http_503 http_504;' 'proxy_next_upstream error timeout http_503 http_504;'
mutant gzip      'proxy_set_header Accept-Encoding "";' ''
mutant nocache   '"MISS:1" BYPASS;' ''
mutant nocache   '"1" "/__steamhangar_force_miss__$uri";' ''
mutant heartbeat 'root cache;' "root cache; access_log $EVENTS vault_event buffer=64k flush=5s;"
mutant hostile   'log_format vault_event escape=default' 'log_format vault_event escape=none'
mutant hostile   '"~^(?s)(?<bounded_uri>.{1,300})" $bounded_uri;' '"~^(?<bounded_uri>.{1,300})" $bounded_uri;'

nginx -p "$FAKE" -c "$FAKE/nginx.conf" -s quit
echo "live parity rig OK: 6 checks on the shipped config, 9 mutants caught"
