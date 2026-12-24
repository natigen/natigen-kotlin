#!/bin/sh
# Install, upgrade, or remove the natigen binary in a user directory.
# The archive is verified against SHA256SUMS before the previous binary is replaced.
# libclang is not in the archive; a missing library is reported, not papered over.
set -eu

script_dir=$(CDPATH='' cd -- "$(dirname "$0")" && pwd)
# shellcheck disable=SC1091
. "$script_dir/lib.sh"
# shellcheck disable=SC1091
. "$script_dir/triples.sh"

repo=${NATIGEN_REPO:-natigen/natigen-kotlin}
install_dir=${NATIGEN_INSTALL_DIR:-${HOME:?HOME is not set}/.local/bin}
state_dir=${NATIGEN_STATE_DIR:-${XDG_DATA_HOME:-$HOME/.local/share}/natigen}
require_libclang=${NATIGEN_REQUIRE_LIBCLANG:-1}

usage() {
    cat <<'EOF'
usage: install.sh [install|upgrade|uninstall]

  install     download the selected version (default: latest) and install it
  upgrade     install the selected version, or the latest release when unset
  uninstall   remove the binary and its recorded version

Environment:
  NATIGEN_INSTALL_DIR        directory for the binary (default: ~/.local/bin)
  NATIGEN_VERSION            version without a leading v (default: latest)
  NATIGEN_REPO               GitHub owner/name (default: natigen/natigen-kotlin)
  NATIGEN_RELEASE_DIR        local directory of archives, for tests and offline use
  NATIGEN_OS                 darwin or linux (default: uname -s)
  NATIGEN_ARCH               arm64 or x64 (default: uname -m)
  NATIGEN_REQUIRE_LIBCLANG   1 (default) or 0

The script never uses sudo. A directory you cannot write is an error.
EOF
}

detect_platform() {
    os=${NATIGEN_OS:-}
    arch=${NATIGEN_ARCH:-}
    if [ -z "$os" ]; then
        case $(uname -s) in
            Darwin) os=darwin ;;
            Linux) os=linux ;;
            *) die "unsupported operating system: $(uname -s)" ;;
        esac
    fi
    if [ -z "$arch" ]; then
        case $(uname -m) in
            arm64 | aarch64) arch=arm64 ;;
            x86_64 | amd64) arch=x64 ;;
            *) die "unsupported architecture: $(uname -m)" ;;
        esac
    fi
    case "$os:$arch" in
        darwin:x64) die "Intel macOS is not supported" ;;
    esac
    triple=$(natigen_triple_for "$os" "$arch") || die "unsupported platform: $os $arch"
}

resolve_version() {
    if [ -n "${NATIGEN_VERSION:-}" ]; then
        version=${NATIGEN_VERSION#v}
        return
    fi
    if [ -n "${NATIGEN_RELEASE_DIR:-}" ]; then
        [ -f "$NATIGEN_RELEASE_DIR/VERSION" ] || die "NATIGEN_RELEASE_DIR has no VERSION file; set NATIGEN_VERSION"
        version=$(tr -d '[:space:]' < "$NATIGEN_RELEASE_DIR/VERSION")
        version=${version#v}
        return
    fi
    body=$(mktemp "${TMPDIR:-/tmp}/natigen-release.XXXXXX")
    if [ -n "${GITHUB_TOKEN:-}" ]; then
        _auth="Authorization: Bearer $GITHUB_TOKEN"
    elif [ -n "${GH_TOKEN:-}" ]; then
        _auth="Authorization: Bearer $GH_TOKEN"
    else
        _auth=
    fi
    if [ -n "$_auth" ]; then
        curl --proto '=https' --fail --location --retry 3 --retry-delay 2 --silent --show-error \
            -H "Accept: application/vnd.github+json" -H "$_auth" \
            -o "$body" "https://api.github.com/repos/$repo/releases/latest" \
            || die "could not read the latest $repo release"
    else
        curl --proto '=https' --fail --location --retry 3 --retry-delay 2 --silent --show-error \
            -H "Accept: application/vnd.github+json" \
            -o "$body" "https://api.github.com/repos/$repo/releases/latest" \
            || die "could not read the latest $repo release"
    fi
    version=$(awk -F '"' '/"tag_name"/ { sub(/^v/, "", $4); print $4; exit }' "$body") || true
    rm -f "$body"
    [ -n "$version" ] || die "the latest release response had no tag_name"
}

fetch_asset() {
    _name=$1
    _dest=$2
    if [ -n "${NATIGEN_RELEASE_DIR:-}" ]; then
        [ -f "$NATIGEN_RELEASE_DIR/$_name" ] || die "missing $_name in $NATIGEN_RELEASE_DIR; existing install was left untouched"
        cp "$NATIGEN_RELEASE_DIR/$_name" "$_dest"
    else
        _url="https://github.com/$repo/releases/download/v$version/$_name"
        curl --proto '=https' --fail --location --retry 3 --retry-delay 2 --silent --show-error \
            -o "$_dest" "$_url" \
            || die "download failed: $_url; existing install was left untouched"
    fi
    [ -s "$_dest" ] || die "download was empty: $_name; existing install was left untouched"
}

libclang_instructions() {
    cat >&2 <<'EOF'
natigen: the binary is installed, but libclang is not available.
natigen does not bundle libclang. Install the system package, then run this script again:
  macOS: brew install llvm
  Debian/Ubuntu: sudo apt-get install libclang-18-dev
Or set LIBCLANG_PATH to the directory that contains the libclang shared library.
EOF
}

install_release() {
    detect_platform
    resolve_version
    case $version in
        '' | *[!0-9A-Za-z.+-]*) die "refusing version '$version'" ;;
    esac
    asset="natigen-${version}-${triple}.tar.gz"

    work=$(mktemp -d "${TMPDIR:-/tmp}/natigen-install.XXXXXX")
    stage=
    cleanup() {
        rm -rf "$work"
        if [ -n "$stage" ] && [ -f "$stage" ]; then
            rm -f "$stage"
        fi
    }
    trap cleanup EXIT INT TERM

    fetch_asset "$asset" "$work/$asset"
    fetch_asset SHA256SUMS "$work/SHA256SUMS"
    expected=$(lookup_sha256 "$work/SHA256SUMS" "$asset") \
        || die "SHA256SUMS has no single sha256 for $asset; existing install was left untouched"
    actual=$(sha256_file "$work/$asset")
    [ "$actual" = "$expected" ] \
        || die "checksum mismatch for $asset; existing install was left untouched"

    tar -xzf "$work/$asset" -C "$work" \
        || die "could not unpack $asset; existing install was left untouched"
    count=$(find "$work" -name natigen -type f | awk 'END { print NR + 0 }')
    [ "$count" -eq 1 ] \
        || die "archive must contain exactly one regular file named natigen (found $count); existing install was left untouched"
    packed=$(find "$work" -name natigen -type f)

    if ! mkdir -p "$install_dir"; then
        die "cannot create $install_dir (refusing to use sudo)"
    fi
    if [ ! -w "$install_dir" ]; then
        die "cannot write $install_dir (refusing to use sudo). Set NATIGEN_INSTALL_DIR to a directory you own."
    fi

    stage="$install_dir/natigen.$$.new"
    rm -f "$stage"
    cp "$packed" "$stage"
    chmod 755 "$stage"
    if ! reported=$("$stage" --version 2>"$work/version.err"); then
        rm -f "$stage"
        stage=
        die "downloaded binary failed --version; existing install was left untouched"
    fi
    case $reported in
        "natigen $version") ;;
        *)
            rm -f "$stage"
            stage=
            die "binary reports '$reported', expected 'natigen $version'; existing install was left untouched"
            ;;
    esac
    mv -f "$stage" "$install_dir/natigen"
    stage=

    if ! mkdir -p "$state_dir"; then
        die "installed the binary, but cannot record the version in $state_dir"
    fi
    printf '%s\n' "$version" > "$state_dir/VERSION"

    if [ "$require_libclang" = 1 ]; then
        probe_h="$work/probe.h"
        probe_def="$work/probe.def"
        printf '%s\n' 'int natigen_libclang_probe(void);' > "$probe_h"
        # `if !` would hide the real exit code; exit 5 is the binary's "libclang missing".
        _status=0
        printf '{"contract_version":1,"base_dir":"%s","name":"probe","output":"gen","platforms":{"linux":{"driver":"c","headers":["%s"]}}}\n' "$work" "$probe_h" \
            | "$install_dir/natigen" --worker >"$work/probe.out" 2>"$work/probe.err" || _status=$?
        if [ "$_status" -ne 0 ]; then
            if [ "$_status" -eq 5 ]; then
                libclang_instructions
                exit 5
            fi
            cat "$work/probe.err" >&2 || true
            die "libclang probe failed with exit $_status"
        fi
    fi

    case ":$PATH:" in
        *":$install_dir:"*) ;;
        *) printf 'natigen: add %s to PATH\n' "$install_dir" ;;
    esac
    printf 'natigen: installed %s to %s\n' "$version" "$install_dir/natigen"
}

uninstall_release() {
    if [ ! -e "$install_dir/natigen" ] && [ ! -e "$state_dir/VERSION" ]; then
        printf 'natigen: nothing to remove from %s\n' "$install_dir"
        exit 0
    fi
    rm -f "$install_dir/natigen"
    rm -f "$state_dir/VERSION"
    rmdir "$state_dir" 2>/dev/null || true
    printf 'natigen: removed %s\n' "$install_dir/natigen"
}

cmd=${1:-install}
case $cmd in
    install | upgrade) install_release ;;
    uninstall) uninstall_release ;;
    -h | --help | help) usage ;;
    *)
        usage >&2
        die "unknown command: $cmd" 2
        ;;
esac
