#!/bin/sh
# Installer behavior that does not need a real natigen binary or a network.
set -eu

script_dir=$(CDPATH='' cd -- "$(dirname "$0")" && pwd)
# shellcheck disable=SC1091
. "$script_dir/lib.sh"

tmp=$(mktemp -d "${TMPDIR:-/tmp}/natigen-install-test.XXXXXX")
cleanup() {
    chmod -R u+w "$tmp" 2>/dev/null || true
    rm -rf "$tmp"
}
trap cleanup EXIT INT TERM

export NATIGEN_SUDO_LOG="$tmp/sudo.log"
mkdir -p "$tmp/bin"
cat > "$tmp/bin/sudo" <<'EOF'
#!/bin/sh
echo invoked >> "$NATIGEN_SUDO_LOG"
exit 99
EOF
chmod 755 "$tmp/bin/sudo"
export PATH="$tmp/bin:$PATH"

fail() {
    printf 'install_test: %s\n' "$1" >&2
    exit 1
}

# $1 version, $2 path, $3 probe: fail (exit 5) or ok
write_fake() {
    _ver=$1
    _path=$2
    _probe=$3
    if [ "$_probe" = ok ]; then
        _body='exit 0'
    else
        _body='printf "libclang not found\n" >&2; exit 5'
    fi
    cat > "$_path" <<EOF
#!/bin/sh
if [ "\${1:-}" = "--version" ]; then
    printf 'natigen %s\n' '$_ver'
    exit 0
fi
$_body
EOF
    chmod 755 "$_path"
}

run_install() {
    _status=0
    # Callers prefix assignments onto this function. Export them so the child shell sees them in dash.
    export NATIGEN_REQUIRE_LIBCLANG="${NATIGEN_REQUIRE_LIBCLANG:-0}"
    export NATIGEN_OS="${NATIGEN_OS:-linux}"
    export NATIGEN_ARCH="${NATIGEN_ARCH:-x64}"
    export NATIGEN_REPO="${NATIGEN_REPO:-natigen/natigen-kotlin}"
    if [ -n "${NATIGEN_RELEASE_DIR:-}" ]; then export NATIGEN_RELEASE_DIR; fi
    if [ -n "${NATIGEN_INSTALL_DIR:-}" ]; then export NATIGEN_INSTALL_DIR; fi
    if [ -n "${NATIGEN_STATE_DIR:-}" ]; then export NATIGEN_STATE_DIR; fi
    if [ -n "${NATIGEN_VERSION:-}" ]; then export NATIGEN_VERSION; fi
    if [ -n "${HOME:-}" ]; then export HOME; fi
    sh "$script_dir/install.sh" "$@" >"$tmp/out" 2>"$tmp/err" || _status=$?
    printf '%s\n' "$_status"
}

assert_status() {
    _got=$1
    _want=$2
    _label=$3
    [ "$_got" -eq "$_want" ] || fail "$_label: exit $_got, expected $_want; stderr: $(cat "$tmp/err")"
}

prefix() {
    _name=$1
    printf '%s\n' "$tmp/prefixes/$_name"
}

release_of() {
    _name=$1
    _ver=$2
    _probe=$3
    _dir="$tmp/releases/$_name"
    rm -rf "$_dir"
    write_fake "$_ver" "$tmp/fake" "$_probe"
    NATIGEN_VERSION="$_ver" sh "$script_dir/package.sh" x86_64-unknown-linux-gnu "$tmp/fake" "$_dir" >/dev/null
    printf '%s\n' "$_dir"
}

# Happy path, then upgrade to a different version.
old=$(release_of old 0.1.0 fail)
new=$(release_of new 0.1.1 ok)
missing=$(release_of missing 0.1.1 fail)
p=$(prefix upgrade)
mkdir -p "$p"
status=$(
    NATIGEN_RELEASE_DIR="$old" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 run_install install
)
assert_status "$status" 0 "install 0.1.0"
[ "$("$p/bin/natigen" --version)" = "natigen 0.1.0" ] || fail "version after install"
[ -x "$p/bin/natigen" ] || fail "binary is not executable"
[ "$(tr -d '[:space:]' < "$p/share/VERSION")" = "0.1.0" ] || fail "state version"
before="$tmp/before-upgrade"
cp "$p/bin/natigen" "$before"
status=$(
    NATIGEN_RELEASE_DIR="$new" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION=0.1.1 run_install upgrade
)
assert_status "$status" 0 "upgrade 0.1.1"
[ "$("$p/bin/natigen" --version)" = "natigen 0.1.1" ] || fail "version after upgrade"
cmp -s "$before" "$p/bin/natigen" && fail "upgrade did not replace the binary"

# A bad checksum must not roll the new binary back or forward.
bad="$tmp/releases/bad"
rm -rf "$bad"
mkdir -p "$bad"
cp "$new"/* "$bad/"
asset=$(basename "$bad"/*.tar.gz)
hash=$(sha256_file "$bad/$asset")
flipped=$(printf '%s' "$hash" | awk '{ print ($1 ~ /^a/) ? "b" substr($1, 2) : "a" substr($1, 2) }')
printf '%s  %s\n' "$flipped" "$asset" > "$bad/SHA256SUMS"
cp "$p/bin/natigen" "$before"
status=$(
    NATIGEN_RELEASE_DIR="$bad" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION=0.1.1 run_install upgrade
)
assert_status "$status" 1 "bad checksum"
cmp -s "$before" "$p/bin/natigen" || fail "bad checksum changed the installed binary"
grep -q 'existing install was left untouched' "$tmp/err" || fail "bad checksum did not explain that the install was kept"

# Empty download.
empty="$tmp/releases/empty"
rm -rf "$empty"
mkdir -p "$empty"
cp "$new/SHA256SUMS" "$empty/SHA256SUMS"
cp "$new/VERSION" "$empty/VERSION"
: > "$empty/$asset"
status=$(
    NATIGEN_RELEASE_DIR="$empty" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION=0.1.1 run_install upgrade
)
assert_status "$status" 1 "empty download"
cmp -s "$before" "$p/bin/natigen" || fail "empty download changed the installed binary"
grep -q 'empty' "$tmp/err" || fail "empty download was not reported"

# Bytes that hash correctly but are not an archive.
garbage="$tmp/releases/garbage"
rm -rf "$garbage"
mkdir -p "$garbage"
printf 'not a tar\n' > "$garbage/$asset"
hash=$(sha256_file "$garbage/$asset")
printf '%s  %s\n' "$hash" "$asset" > "$garbage/SHA256SUMS"
printf '0.1.1\n' > "$garbage/VERSION"
status=$(
    NATIGEN_RELEASE_DIR="$garbage" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION=0.1.1 run_install upgrade
)
assert_status "$status" 1 "corrupt archive"
cmp -s "$before" "$p/bin/natigen" || fail "corrupt archive changed the installed binary"

# A symlink must not be installed over the real binary.
linkrel="$tmp/releases/symlink"
rm -rf "$linkrel"
mkdir -p "$linkrel/stage"
ln -s /etc/passwd "$linkrel/stage/natigen"
tar -czf "$linkrel/$asset" -C "$linkrel/stage" natigen
hash=$(sha256_file "$linkrel/$asset")
printf '%s  %s\n' "$hash" "$asset" > "$linkrel/SHA256SUMS"
printf '0.1.1\n' > "$linkrel/VERSION"
status=$(
    NATIGEN_RELEASE_DIR="$linkrel" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION=0.1.1 run_install upgrade
)
assert_status "$status" 1 "symlink archive"
cmp -s "$before" "$p/bin/natigen" || fail "symlink archive changed the installed binary"

# Missing checksum entry.
nosum="$tmp/releases/nosum"
rm -rf "$nosum"
mkdir -p "$nosum"
cp "$new/$asset" "$nosum/"
printf '0.1.1\n' > "$nosum/VERSION"
printf 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  other.tar.gz\n' > "$nosum/SHA256SUMS"
status=$(
    NATIGEN_RELEASE_DIR="$nosum" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION=0.1.1 run_install upgrade
)
assert_status "$status" 1 "missing checksum"
cmp -s "$before" "$p/bin/natigen" || fail "missing checksum changed the installed binary"

# libclang absence is visible and still leaves the verified binary in place.
status=$(
    NATIGEN_RELEASE_DIR="$missing" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=1 NATIGEN_VERSION=0.1.1 run_install upgrade
)
assert_status "$status" 5 "missing libclang"
[ -x "$p/bin/natigen" ] || fail "libclang failure removed the binary"
grep -q 'does not bundle libclang' "$tmp/err" || fail "libclang failure hid the dependency"
grep -q 'libclang-18-dev' "$tmp/err" || fail "libclang failure did not name the apt package"
grep -q 'brew install llvm' "$tmp/err" || fail "libclang failure did not name the Homebrew package"

# The 0.1.1 fake exits 5 for a probe, so switch back to skipping the probe for uninstall.
status=$(
    NATIGEN_RELEASE_DIR="$old" NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION=0.1.0 run_install install
)
assert_status "$status" 0 "reinstall after libclang failure"
status=$(
    NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 run_install uninstall
)
assert_status "$status" 0 "uninstall"
[ ! -e "$p/bin/natigen" ] || fail "uninstall left the binary"
[ ! -e "$p/share/VERSION" ] || fail "uninstall left the version file"
status=$(
    NATIGEN_INSTALL_DIR="$p/bin" NATIGEN_STATE_DIR="$p/share" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 run_install uninstall
)
assert_status "$status" 0 "uninstall twice"

# No sudo, including when the directory is not writable.
ro="$tmp/ro"
mkdir -p "$ro"
chmod a-w "$ro"
status=$(
    NATIGEN_INSTALL_DIR="$ro/natigen" NATIGEN_STATE_DIR="$tmp/ro-state" HOME="$p/home" \
        NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_RELEASE_DIR="$old" NATIGEN_VERSION=0.1.0 run_install install
)
assert_status "$status" 1 "unwritable directory"
grep -q 'sudo' "$tmp/err" || fail "unwritable directory did not say sudo is refused"
[ ! -e "$NATIGEN_SUDO_LOG" ] || fail "sudo was invoked: $(cat "$NATIGEN_SUDO_LOG")"

status=$(NATIGEN_OS=darwin NATIGEN_ARCH=x64 NATIGEN_REQUIRE_LIBCLANG=0 run_install install)
assert_status "$status" 1 "intel mac"
grep -q 'Intel macOS is not supported' "$tmp/err" || fail "intel mac was not rejected"

status=$(NATIGEN_OS=windows NATIGEN_ARCH=x64 NATIGEN_REQUIRE_LIBCLANG=0 run_install install)
assert_status "$status" 1 "windows"
grep -q 'unsupported platform' "$tmp/err" || fail "windows was not rejected"

status=$(NATIGEN_REQUIRE_LIBCLANG=0 run_install nosuch)
assert_status "$status" 2 "unknown command"

# Staging a release from the three triples fills the formula with those checksums.
parts="$tmp/parts"
out="$tmp/staged"
staged_version=$(tr -d '[:space:]' < "$script_dir/../VERSION")
i=0
for triple in $(sh -c ". '$script_dir/triples.sh'; natigen_release_triples"); do
    i=$((i + 1))
    write_fake "$staged_version" "$tmp/fake-$i" ok
    NATIGEN_VERSION="$staged_version" sh "$script_dir/package.sh" "$triple" "$tmp/fake-$i" "$parts/$triple" >/dev/null
done
sh "$script_dir/stage-release.sh" "$parts" "$out"
# The published installer is piped into sh, with none of its sibling scripts around.
mkdir -p "$tmp/alone"
(
    cd "$tmp/alone"
    NATIGEN_OS=linux NATIGEN_ARCH=x64 NATIGEN_REQUIRE_LIBCLANG=0 NATIGEN_VERSION="$staged_version" \
        NATIGEN_RELEASE_DIR="$out" NATIGEN_INSTALL_DIR="$tmp/alone/bin" NATIGEN_STATE_DIR="$tmp/alone/share" \
        sh < "$out/install.sh"
) >"$tmp/out" 2>"$tmp/err" || fail "published install.sh does not run on its own: $(cat "$tmp/err")"
[ "$("$tmp/alone/bin/natigen" --version)" = "natigen $staged_version" ] || fail "version after a piped install"
grep -q 'depends_on "llvm"' "$out/natigen.rb" || fail "formula does not depend on llvm"
grep -q 'does not bundle libclang' "$out/RELEASE_NOTES.md" || fail "release notes hide libclang"
grep -q 'aarch64-apple-darwin' "$out/natigen.rb" || fail "formula misses macOS arm64"
grep -q 'x86_64-unknown-linux-gnu' "$out/natigen.rb" || fail "formula misses linux x64"
grep -q 'aarch64-unknown-linux-gnu' "$out/natigen.rb" || fail "formula misses linux arm64"
grep -q 'x86_64-apple-darwin' "$out/natigen.rb" && fail "formula offers Intel macOS"
# Every archived byte is the byte named in the combined checksum file.
while read -r sum name; do
    [ "$(sha256_file "$out/$name")" = "$sum" ] || fail "staged checksum does not match $name"
done < "$out/SHA256SUMS"
[ ! -e "$NATIGEN_SUDO_LOG" ] || fail "sudo was invoked during install tests"

printf 'install_test passed\n'
