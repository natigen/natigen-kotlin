#!/bin/sh
# Runs inside a clean Ubuntu container. The first install must fail closed without libclang.
set -eu

export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get install -y --no-install-recommends tar gzip coreutils findutils

export HOME=/tmp/home
export NATIGEN_INSTALL_DIR=/tmp/home/.local/bin
export NATIGEN_STATE_DIR=/tmp/home/share
export NATIGEN_RELEASE_DIR=/release
export NATIGEN_REQUIRE_LIBCLANG=1
mkdir -p "$HOME"

status=0
sh /src/packaging/install.sh install > /tmp/install.out 2> /tmp/install.err || status=$?
[ "$status" -eq 5 ] || {
    printf 'fresh container: install exited %s, expected 5\n' "$status" >&2
    cat /tmp/install.err >&2
    exit 1
}
grep -q 'does not bundle libclang' /tmp/install.err
[ -x "$NATIGEN_INSTALL_DIR/natigen" ]
status=0
printf '{"contract_version":1,"base_dir":"/tmp","name":"functions","output":"gen","platforms":{"linux":{"driver":"c","headers":["/src/fixtures/functions/functions.h"]}}}\n' | "$NATIGEN_INSTALL_DIR/natigen" --worker >/tmp/probe.json 2>/tmp/probe.err || status=$?
[ "$status" -eq 5 ] || {
    printf 'fresh container: natigen exited %s without libclang, expected 5\n' "$status" >&2
    exit 1
}

apt-get install -y --no-install-recommends \
    libclang-18-dev zlib1g-dev libsqlite3-dev libcurl4-openssl-dev diffutils
sh /src/packaging/install.sh upgrade
export PATH="$NATIGEN_INSTALL_DIR:$PATH"
export NATIGEN_BIN="$NATIGEN_INSTALL_DIR/natigen"
export NATIGEN_FIXTURES=/src/fixtures
sh /src/packaging/smoke-checks.sh
printf 'fresh libclang check passed\n'
