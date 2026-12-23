#!/bin/sh
# The publisher must read a draft via `gh release view`. The tags API hides drafts and 404s.
set -eu

script_dir=$(CDPATH='' cd -- "$(dirname "$0")" && pwd)
# shellcheck disable=SC1091
. "$script_dir/lib.sh"
# shellcheck disable=SC1091
. "$script_dir/triples.sh"

tmp=$(mktemp -d "${TMPDIR:-/tmp}/natigen-publish-test.XXXXXX")
cleanup() { rm -rf "$tmp"; }
trap cleanup EXIT INT TERM

fail() {
    printf 'publish_test: %s\n' "$1" >&2
    exit 1
}

cat > "$tmp/fake" <<'EOF'
#!/bin/sh
exit 0
EOF
chmod 755 "$tmp/fake"

parts="$tmp/parts"
version=$(tr -d '[:space:]' < "$script_dir/../VERSION")
for triple in $(natigen_release_triples); do
    NATIGEN_VERSION="$version" sh "$script_dir/package.sh" "$triple" "$tmp/fake" "$parts/$triple" >/dev/null
done
out="$tmp/release"
sh "$script_dir/stage-release.sh" "$parts" "$out" >/dev/null

cat > "$tmp/gh" <<'EOF'
#!/bin/sh
printf '%s\n' "$*" >> "$NATIGEN_GH_LOG"
case $1 in
    api)
        printf 'Not Found\n' >&2
        exit 1
        ;;
    release) ;;
    *)
        printf 'unexpected gh command\n' >&2
        exit 99
        ;;
esac
case $2 in
    create | upload | edit | delete)
        exit 0
        ;;
    view) ;;
    *)
        printf 'unexpected gh release command\n' >&2
        exit 99
        ;;
esac
python3 - "$NATIGEN_FAKE_SUMS" "${NATIGEN_FAKE_DIGEST:-ok}" <<'PY'
import json, sys
sums, mode = sys.argv[1:]
assets = []
for line in open(sums):
    parts = line.split()
    if len(parts) >= 2 and len(parts[0]) == 64:
        digest = "0" * 64 if mode == "bad" else parts[0]
        assets.append({"name": parts[1], "digest": "sha256:" + digest})
json.dump({"isDraft": True, "assets": assets}, sys.stdout)
PY
EOF
chmod 755 "$tmp/gh"

export PATH="$tmp:$PATH"
export NATIGEN_GH_LOG="$tmp/gh.log"
export NATIGEN_FAKE_SUMS="$out/SHA256SUMS"
export NATIGEN_DIGEST_RETRIES=2
export NATIGEN_DIGEST_SLEEP=0

: > "$NATIGEN_GH_LOG"
sh "$script_dir/publish-draft.sh" "$out" "v$version" "natigen/natigen-kotlin" >"$tmp/out" 2>"$tmp/err"
grep -q "published v$version" "$tmp/out" || fail "did not publish; $(cat "$tmp/out" "$tmp/err")"
grep -q '^api ' "$NATIGEN_GH_LOG" && fail "digest check used the tags API, which hides drafts"
grep -q 'release edit ' "$NATIGEN_GH_LOG" || fail "draft was not published"
grep -q 'release delete ' "$NATIGEN_GH_LOG" && fail "published release was deleted"

: > "$NATIGEN_GH_LOG"
export NATIGEN_FAKE_DIGEST=bad
export NATIGEN_DIGEST_RETRIES=1
status=0
sh "$script_dir/publish-draft.sh" "$out" "v$version" "natigen/natigen-kotlin" >"$tmp/out" 2>"$tmp/err" || status=$?
[ "$status" -ne 0 ] || fail "bad digest was published"
grep -q 'release delete ' "$NATIGEN_GH_LOG" || fail "bad digest left the draft in place; $(cat "$tmp/err")"
grep -q 'release edit ' "$NATIGEN_GH_LOG" && fail "bad digest cleared the draft flag"
grep -q 'did not match' "$tmp/err" || fail "bad digest did not explain the mismatch; $(cat "$tmp/err")"

printf 'publish_test passed\n'
