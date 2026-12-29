#!/bin/sh
# Installs the independent libxserver X server packages for this device's architecture, from the
# manifest x-server-packages.txt. Runs under a Termux terminal or an IDE task.
#
# Spec (KEY=value, sourced): XSERVER_ARCH, XSERVER_BASE_URL, XSERVER_MANIFEST, XSERVER_LOG_FILE

set -u

SPEC_PATH="${1:?Usage: $0 <xserver_install_spec>}"
[ -f "$SPEC_PATH" ] || exit 64
. "$SPEC_PATH"

PREFIX="${PREFIX:-/data/data/com.termux/files/usr}"
HOME="${HOME:-/data/data/com.termux/files/home}"
PATH="$PREFIX/bin:$PREFIX/bin/applets:${PATH:-}"
export PREFIX HOME PATH DEBIAN_FRONTEND=noninteractive

mkdir -p "$(dirname "$XSERVER_LOG_FILE")"
log() { printf '%s\n' "$*" | tee -a "$XSERVER_LOG_FILE"; }
fail() { log "libxserver install failed: $*"; exit 1; }

run() {
    status_file="$XSERVER_LOG_FILE.status.$$"
    rm -f "$status_file"
    (
        "$@"
        printf '%s\n' "$?" > "$status_file"
    ) 2>&1 | tee -a "$XSERVER_LOG_FILE"
    status=$(cat "$status_file" 2>/dev/null || printf '1')
    rm -f "$status_file"
    return "$status"
}

[ -f "$XSERVER_MANIFEST" ] || fail "manifest missing: $XSERVER_MANIFEST"
DEB_DIR="${TMPDIR:-$PREFIX/tmp}/libxserver-debs"
mkdir -p "$DEB_DIR" || fail "cannot create $DEB_DIR"
set --
count=0
temporary=
trap '[ -z "$temporary" ] || rm -f -- "$temporary"' EXIT
while read -r arch name digest; do
    case "$arch" in ''|\#*) continue ;; esac
    [ "$arch" = "$XSERVER_ARCH" ] || continue
    count=$((count + 1))
    target="$DEB_DIR/$name"
    if [ -f "$target" ] && printf '%s  %s\n' "$digest" "$target" | sha256sum -c - >/dev/null 2>&1; then
        log "Cached $name"
    else
        temporary=$(mktemp "$target.part.XXXXXXXX") || fail "stage $name"
        run curl -fL --retry 3 -o "$temporary" "$XSERVER_BASE_URL/$name" || fail "download $name"
        printf '%s  %s\n' "$digest" "$temporary" | sha256sum -c - >/dev/null 2>&1 || fail "checksum $name"
        mv -f -- "$temporary" "$target" || fail "publish $name"
        temporary=
    fi
    set -- "$@" "$target"
done < "$XSERVER_MANIFEST"
[ "$count" -gt 0 ] || fail "no libxserver packages are published for $XSERVER_ARCH yet"

log "Installing libxserver ($count packages)"
run apt-get update -o APT::Update::Error-Mode=any || fail "package indexes"
if [ "$(dpkg-query -W -f='${db:Status-Status}' x11-repo 2>/dev/null)" != installed ]; then
    run apt-get install -y --no-remove x11-repo || fail "x11-repo"
    run apt-get update -o APT::Update::Error-Mode=any || fail "X11 package indexes"
fi
run apt-get install -y --no-remove --allow-downgrades --allow-change-held-packages \
    -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold \
    xkeyboard-config "$@" || fail "apt install"
run apt-mark hold xorg-server
[ -x "$PREFIX/bin/Xlorie" ] && [ -s "$PREFIX/lib/libtermux-render.so" ] &&
    [ "$(cat "$PREFIX/share/libxserver/protocol-version" 2>/dev/null)" = 3 ] &&
    [ "$(cat "$PREFIX/share/termux-render/protocol-version" 2>/dev/null)" = 3 ] ||
    fail "libxserver executable/bridge protocol 3 is not installed after apt finished"

audit=$(dpkg --audit 2>&1)
[ -z "$audit" ] || fail "dpkg --audit reported problems: $audit"
log "libxserver install finished."
exit 0
