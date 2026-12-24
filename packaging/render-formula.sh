#!/bin/sh
# Fill the Homebrew formula from a SHA256SUMS file. The checksums exist only after the archives do.
set -eu

script_dir=$(CDPATH='' cd -- "$(dirname "$0")" && pwd)
# shellcheck disable=SC1091
. "$script_dir/lib.sh"

sums=${1:?usage: render-formula.sh <SHA256SUMS> <version> <outfile>}
version=${2:?usage: render-formula.sh <SHA256SUMS> <version> <outfile>}
outfile=${3:?usage: render-formula.sh <SHA256SUMS> <version> <outfile>}
repo=${NATIGEN_REPO:-natigen/natigen-kotlin}

hash_of() {
    _triple=$1
    _name="natigen-${version}-${_triple}.tar.gz"
    lookup_sha256 "$sums" "$_name" || die "SHA256SUMS has no hash for $_name"
}

sha_darwin=$(hash_of aarch64-apple-darwin)
sha_linux_x64=$(hash_of x86_64-unknown-linux-gnu)
sha_linux_arm=$(hash_of aarch64-unknown-linux-gnu)

work=$(mktemp -d "${TMPDIR:-/tmp}/natigen-formula.XXXXXX")
cleanup() { rm -rf "$work"; }
trap cleanup EXIT INT TERM
cp "$script_dir/homebrew/natigen.rb.tmpl" "$work/formula"
subst() {
    replace_literal "$1" "$2" "$work/formula" "$work/next"
    mv "$work/next" "$work/formula"
}
subst @VERSION@ "$version"
subst @REPO@ "$repo"
subst @SHA_AARCH64_APPLE_DARWIN@ "$sha_darwin"
subst @SHA_X86_64_UNKNOWN_LINUX_GNU@ "$sha_linux_x64"
subst @SHA_AARCH64_UNKNOWN_LINUX_GNU@ "$sha_linux_arm"
grep -q '@' "$work/formula" && die "formula still contains a placeholder"
cp "$work/formula" "$outfile"
