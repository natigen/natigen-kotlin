#!/bin/sh
# Run the packaged binary as a natigen worker against the three real libraries and a broken header.
# System-library output is not committed: zlib, sqlite, and curl headers differ by OS, so the checks
# are on the keys cinterop needs and on the exit codes of the worker contract
# (natigen-cli docs/contract.md). Fixture goldens are covered by the GoldenTest unit tests.
set -eu

script_dir=$(CDPATH='' cd -- "$(dirname "$0")" && pwd)
# shellcheck disable=SC1091
. "$script_dir/lib.sh"

bin=${NATIGEN_BIN:?NATIGEN_BIN is required}
root=$(CDPATH='' cd -- "$script_dir/.." && pwd)
fixtures=${NATIGEN_FIXTURES:-$root/fixtures}
[ -x "$bin" ] || die "not executable: $bin"
[ -d "$fixtures" ] || die "fixtures not found: $fixtures"

work=$(mktemp -d "${TMPDIR:-/tmp}/natigen-smoke.XXXXXX")
trap 'rm -rf "$work"' EXIT INT TERM

include_roots() {
    if [ "$(uname -s)" = Darwin ]; then
        sdk=$(xcrun --show-sdk-path)
        printf '%s\n' "$sdk/usr/include"
        printf '%s\n' /usr/include
    else
        # Multiarch directories first so `#include <curl/curl.h>` stays `curl/curl.h`
        # instead of `aarch64-linux-gnu/curl/curl.h` when /usr/include is also a root.
        printf '%s\n' /usr/include/x86_64-linux-gnu
        printf '%s\n' /usr/include/aarch64-linux-gnu
        printf '%s\n' /usr/include
    fi
}

find_header() {
    _rel=$1
    _found=
    while IFS= read -r root; do
        if [ -f "$root/$_rel" ]; then
            _found="$root/$_rel"
            break
        fi
    done <<EOF
$(include_roots)
EOF
    [ -n "$_found" ] || return 1
    printf '%s\n' "$_found"
}

# request <name> <header> -> a worker request on stdout (paths use forward slashes, as the contract says).
request() {
    _options=
    while IFS= read -r root; do
        [ -d "$root" ] || continue
        _options="$_options${_options:+,}\"-I$root\""
    done <<EOF
$(include_roots)
EOF
    printf '{"contract_version":1,"base_dir":"%s","name":"%s","output":"gen","platforms":{"linux":{"driver":"c","headers":["%s"],"compiler_options":[%s]}}}\n' \
        "$work" "$1" "$2" "$_options"
}

check_library() {
    _header_rel=$1
    _name=$2
    header=$(find_header "$_header_rel") || die "header not found: $_header_rel (install the library's development package)"
    out="$work/$_name.json"
    request "$_name" "$header" | "$bin" --worker > "$out" || die "$_name: worker exited $?"
    grep -F "\"path\":\"gen/linux/$_name.def\"" "$out" >/dev/null || die "$_name: no gen/linux/$_name.def in the response"
    grep -F "headers = $_header_rel\\n" "$out" >/dev/null || die "$_name: def is missing headers = $_header_rel"
    grep -F "package = $_name\\n" "$out" >/dev/null || die "$_name: def is missing package = $_name"
    grep -F '"diagnostics":[]' "$out" >/dev/null || die "$_name: unexpected diagnostics: $(cat "$out")"
    printf 'library %s\n' "$_name"
}

parse_error_exits_4() {
    _status=0
    request broken "$fixtures/parse_error/broken.h" | "$bin" --worker > "$work/broken.json" 2>/dev/null || _status=$?
    [ "$_status" -eq 4 ] || die "parse_error fixture exited $_status, expected 4"
    grep -F '"files":[]' "$work/broken.json" >/dev/null || die "parse_error response carries files"
    printf 'parse_error\n'
}

bad_request_exits_2() {
    _status=0
    printf '{}' | "$bin" --worker > "$work/bad.json" 2>/dev/null || _status=$?
    [ "$_status" -eq 2 ] || die "empty request exited $_status, expected 2"
    printf 'bad_request\n'
}

check_library zlib.h zlib
check_library sqlite3.h sqlite3
check_library curl/curl.h curl
parse_error_exits_4
bad_request_exits_2
printf 'smoke checks passed\n'
