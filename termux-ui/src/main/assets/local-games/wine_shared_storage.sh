#!/bin/sh
# Shared by Native GLIBC and PRoot Wine. Paths are arguments, never shell code.
wine_shared_storage_resolve() {
    WINE_SHARED_SOURCE=
    for wss_candidate in "${2:-/sdcard}" "$1/storage/shared"; do
        [ -d "$wss_candidate" ] && [ -r "$wss_candidate" ] && [ -x "$wss_candidate" ] || continue
        wss_real=$(realpath "$wss_candidate" 2>/dev/null) || continue
        # ':' is PRoot's bind delimiter; newlines must not become extra arguments/receipts.
        case "$wss_real" in ''|/|*:*|*'\'*|*'
'*|*"$(printf '\r')"*) continue ;; esac
        ls "$wss_real" >/dev/null 2>&1 || continue
        WINE_SHARED_SOURCE=$wss_real
        return 0
    done
    return 1
}

# Desktop-only G: replaces only our previous link or the launcher's old game-root link.
# Empty source retires our link after revoked access, leaving private Wine usable.
wine_shared_storage_drive() {
    wsd_prefix=$1 wsd_target=$2 wsd_legacy=$3
    wsd_drives="$wsd_prefix/dosdevices"
    wsd_drive="$wsd_drives/g:"
    wsd_receipt="$wsd_prefix/.games-shared-drive-g"
    if [ -L "$wsd_drives" ] || [ ! -d "$wsd_drives" ] || [ -L "$wsd_receipt" ] ||
        { [ -e "$wsd_receipt" ] && [ ! -f "$wsd_receipt" ]; }; then
        printf '%s\n' 'Shared storage G: unavailable: invalid drive directory or ownership receipt.' >&2
        return 1
    fi
    wsd_previous=
    wsd_current=
    if [ -f "$wsd_receipt" ]; then IFS= read -r wsd_previous < "$wsd_receipt" || true; fi
    if [ -L "$wsd_drive" ]; then
        wsd_current=$(readlink "$wsd_drive") || return 1
        if [ "$wsd_current" != "$wsd_legacy" ] &&
            { [ -z "$wsd_previous" ] || [ "$wsd_current" != "$wsd_previous" ]; }; then
            printf '%s\n' 'Shared storage G: unavailable: an existing custom drive was preserved.' >&2
            return 1
        fi
    elif [ -e "$wsd_drive" ]; then
        printf '%s\n' 'Shared storage G: unavailable: an existing file or directory was preserved.' >&2
        return 1
    fi
    if [ -z "$wsd_target" ]; then
        [ ! -L "$wsd_drive" ] || rm -f "$wsd_drive" || return 1
        rm -f "$wsd_receipt"
        printf '%s\n' 'Shared storage G: unavailable. Grant Android storage access, then reopen the desktop.' >&2
        return 1
    fi
    # Prefixes live in private storage. -T replaces a link itself, never its directory target.
    wsd_link_temp=$(mktemp "$wsd_drives/.shared-g.XXXXXX") || return 1
    if ! wsd_owner_temp=$(mktemp "$wsd_prefix/.shared-g-owner.XXXXXX"); then
        rm -f "$wsd_link_temp"
        return 1
    fi
    if ! printf '%s\n' "$wsd_target" > "$wsd_owner_temp"; then
        rm -f "$wsd_link_temp" "$wsd_owner_temp"
        return 1
    fi
    rm -f "$wsd_link_temp"
    if ! ln -s "$wsd_target" "$wsd_link_temp" || ! mv -fT "$wsd_link_temp" "$wsd_drive"; then
        rm -f "$wsd_link_temp" "$wsd_owner_temp"
        printf '%s\n' 'Shared storage G: mapping failed.' >&2
        return 1
    fi
    if ! mv -fT "$wsd_owner_temp" "$wsd_receipt"; then
        rm -f "$wsd_owner_temp"
        # A failed receipt must not strand an unowned shared link on the next launch.
        if [ -n "$wsd_current" ]; then
            ln -s "$wsd_current" "$wsd_link_temp" && mv -fT "$wsd_link_temp" "$wsd_drive"
            rm -f "$wsd_link_temp"
        else
            rm -f "$wsd_drive"
        fi
        printf '%s\n' 'Shared storage G: ownership receipt could not be saved.' >&2
        return 1
    fi
    printf 'Shared storage G: ready (%s).\n' "$wsd_target"
}

wine_shared_proot_exec() {
    if [ -n "${WINE_SHARED_SOURCE:-}" ]; then
        # '!' binds the named guest entry itself, including existing /sdcard/home symlinks.
        set -- -b "$WINE_SHARED_SOURCE:/sdcard!" \
            -b "$WINE_SHARED_SOURCE:$WINE_SHARED_SOURCE!" \
            -b "$WINE_SHARED_SOURCE:/root/storage/shared!" "$@"
    fi
    proot_exec_bound "$@"
}
