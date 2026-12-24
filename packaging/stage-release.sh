#!/bin/sh
# Collect the per-target archives into the directory a GitHub release uploads.
# Checksums are recomputed here; a hash that does not match the build job is a failed release.
set -eu

script_dir=$(CDPATH='' cd -- "$(dirname "$0")" && pwd)
# shellcheck disable=SC1091
. "$script_dir/lib.sh"
# shellcheck disable=SC1091
. "$script_dir/triples.sh"

parts=${1:?usage: stage-release.sh <parts-dir> <out-dir>}
out=${2:?usage: stage-release.sh <parts-dir> <out-dir>}
root=$(CDPATH='' cd -- "$script_dir/.." && pwd)
version=$(tr -d '[:space:]' < "$root/VERSION")
repo=${NATIGEN_REPO:-natigen/natigen-kotlin}

rm -rf "$out"
mkdir -p "$out"
: > "$out/SHA256SUMS"

for triple in $(natigen_release_triples); do
    dir="$parts/$triple"
    [ -d "$dir" ] || die "missing release part: $dir"
    part_version=$(tr -d '[:space:]' < "$dir/VERSION")
    [ "$part_version" = "$version" ] || die "$triple was built as $part_version, VERSION is $version"
    asset="natigen-${version}-${triple}.tar.gz"
    [ -f "$dir/$asset" ] || die "missing $dir/$asset"
    actual=$(sha256_file "$dir/$asset")
    expected=$(lookup_sha256 "$dir/SHA256SUMS" "$asset") || die "$dir/SHA256SUMS has no hash for $asset"
    [ "$actual" = "$expected" ] || die "$asset hash $actual does not match the build job ($expected)"
    cp "$dir/$asset" "$out/$asset"
    printf '%s  %s\n' "$actual" "$asset" >> "$out/SHA256SUMS"
done

# The published script runs on its own (curl | sh), so the files it sources are written into it.
awk -v dir="$script_dir" '
    /^\. "\$script_dir\/[a-z]+\.sh"$/ {
        file = $0
        sub(/^.*\//, "", file)
        sub(/"$/, "", file)
        file = dir "/" file
        while ((status = (getline line < file)) > 0) print line
        if (status < 0) exit 1
        close(file)
        next
    }
    { print }
' "$script_dir/install.sh" > "$out/install.sh" || die "could not assemble install.sh"
chmod 755 "$out/install.sh"
sh "$script_dir/render-formula.sh" "$out/SHA256SUMS" "$version" "$out/natigen.rb"

for extra in install.sh natigen.rb; do
    printf '%s  %s\n' "$(sha256_file "$out/$extra")" "$extra" >> "$out/SHA256SUMS"
done

cat > "$out/RELEASE_NOTES.md" <<EOF
# natigen $version

Native binaries for macOS Apple Silicon, Linux x86_64, and Linux arm64.
Installing one does not need a JVM, Gradle, or a C compiler.

natigen does not bundle libclang. Install it separately before generating \`.def\` files:

- macOS: \`brew install llvm\`
- Debian/Ubuntu: \`sudo apt-get install libclang-18-dev\`

The install script checks \`SHA256SUMS\` before it replaces an existing binary and does not use sudo.
GitHub artifact attestations are published for the archives; mise checks those when it installs \`github:$repo\`.

## Install

\`\`\`sh
curl -fsSL https://github.com/$repo/releases/download/v$version/install.sh | sh
\`\`\`

Homebrew, from the formula attached to this release:

\`\`\`sh
brew install https://github.com/$repo/releases/download/v$version/natigen.rb
\`\`\`

mise:

\`\`\`sh
mise use -g github:$repo@$version
\`\`\`

## Archives

| Platform | Asset |
| --- | --- |
| macOS Apple Silicon | \`natigen-$version-aarch64-apple-darwin.tar.gz\` |
| Linux x86_64 | \`natigen-$version-x86_64-unknown-linux-gnu.tar.gz\` |
| Linux arm64 | \`natigen-$version-aarch64-unknown-linux-gnu.tar.gz\` |
EOF

printf '%s\n' "$out"
