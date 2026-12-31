# Wine side of the on-screen / external controller, shared by the native (GLIBC) and the proot (RootFS)
# launchers. Sourced, POSIX sh.
#
# The controller reaches a game through two pieces that the stock Wine builds do not have:
#   * patched xinput1_1/1_2/1_3/1_4/9_1_0/xinputuap and dinput/dinput8 PE DLLs (wine.tar.gz in the app sources, packaged as wine.tar,
#     x86_64-windows/ and i386-windows/). They carry Wine's "builtin" marker, so Wine only loads them as *builtin* DLLs
#     from its own lib/wine directories: the native launcher installs them there, which makes the default (built-in)
#     load order use them. Wine's "native" mode rejects a file with that marker, and with "native,builtin" it silently
#     falls back to the stock builtin. The rootfs launcher copies marker-free versions into the prefix instead, for
#     the "native" settings of Runtime > Libraries;
#   * for an arm64 Hangover Wine (rootfs launcher) the archive also carries wine-hangover/aarch64-windows and
#     wine-hangover/i386-windows, built from Hangover's own Wine source. Those keep the builtin marker and go both into the
#     guest Wine's lib/wine and into the prefix's system32/syswow64: Wine only loads a builtin DLL when a file of that name
#     exists there, and it must not be switched to "native" (which rejects the marker);
#   * wine-bridge.exe, a wrapper the game is started through: it runs the real program and is the Wine end of
#     the controller / process bridge the app talks to over UDP (WinHandler, ports 7946/7947).
#
# The app installs the payload next to the launcher as controller_wine.tar and wine-bridge.exe.

GAMES_WINE_BRIDGE_WINDOWS_PATH='C:\windows\wine-bridge.exe'

# The Activity publishes this task's marker only after frozen API policy and UDP bind.
# This also handles the legacy display path, whose Activity used to open after spawning Wine.
games_controller_wait_ready() {
    _games_ready_started=$(date +%s)
    while [ "$(cat "$1.controller-ready" 2>/dev/null)" != "$2" ]; do
        [ ! -e "$3" ] || return 2
        [ $(( $(date +%s) - _games_ready_started )) -lt 30 ] || return 1
        sleep 0.1
    done
    [ ! -e "$3" ] || return 2
}

# Checksum of a file that ignores the file name, or nothing when it does not exist.
_games_controller_sum() {
    [ -f "$1" ] || return 0
    cksum < "$1" 2>/dev/null
}

# Removes the "Wine builtin DLL" marker (16 bytes at offset 0x40 of the DOS header) so that Wine treats the file as an
# ordinary native DLL. Files without the marker are left alone.
_games_controller_strip_marker() {
    [ "$(dd if="$1" bs=1 skip=64 count=16 2>/dev/null)" = 'Wine builtin DLL' ] || return 0
    printf '\000\000\000\000\000\000\000\000\000\000\000\000\000\000\000\000' | dd of="$1" bs=1 seek=64 conv=notrunc 2>/dev/null
}

# Copies every *.dll of $1 into $2 unless it is already identical. A symlinked target is replaced rather than
# written through, so a prefix whose stubs link into a shared Wine build never modifies that build. With a third
# argument the replaced file is kept once as <name>.stock.
_games_controller_copy_dlls() {
    _games_controller_validate_tree "$1" || return 1
    mkdir -p "$2" || return 1
    for _source in "$1"/*.dll; do
        [ -f "$_source" ] || continue
        _target="$2/${_source##*/}"
        [ "$(_games_controller_sum "$_source")" = "$(_games_controller_sum "$_target")" ] && continue
        [ -L "$_target" ] && rm -f "$_target"
        if [ -n "${3:-}" ] && [ -f "$_target" ] && [ ! -e "$_target.stock" ]; then
            cp -p "$_target" "$_target.stock" || return 1
        fi
        cp -f "$_source" "$_target" || return 1
    done
}

# A protocol update must include every DLL for each supported architecture.
_games_controller_validate_tree() {
    for _required_dll in dinput dinput8 xinput1_1 xinput1_2 xinput1_3 xinput1_4 xinput9_1_0 xinputuap; do
        [ -s "$1/$_required_dll.dll" ] || return 1
    done
}

# Unpacks the DLL archive next to it, once per archive content: wine/ keeps the DLLs as shipped, wine-native/ holds
# the same DLLs without the builtin marker.
_games_controller_stage() {
    _runtime_dir=$1
    _archive="$_runtime_dir/controller_wine.tar"
    _stage="$_runtime_dir/controller-stage"
    [ -f "$_archive" ] || return 1
    _archive_sum=$(_games_controller_sum "$_archive")
    [ -n "$_archive_sum" ] || return 1
    [ "$(cat "$_stage/.archive-sum" 2>/dev/null)" = "$_archive_sum" ] && [ -d "$_stage/wine-native" ] && \
        _games_controller_validate_tree "$_stage/wine/x86_64-windows" && \
        _games_controller_validate_tree "$_stage/wine/i386-windows" && return 0
    rm -rf "$_stage.tmp"
    mkdir -p "$_stage.tmp" || return 1
    tar -xf "$_archive" -C "$_stage.tmp" || { rm -rf "$_stage.tmp"; return 1; }
    for _required_arch in x86_64-windows i386-windows; do
        _games_controller_validate_tree "$_stage.tmp/wine/$_required_arch" || { rm -rf "$_stage.tmp"; return 1; }
    done
    cp -R "$_stage.tmp/wine" "$_stage.tmp/wine-native" || { rm -rf "$_stage.tmp"; return 1; }
    for _dll in "$_stage.tmp"/wine-native/*/*.dll; do
        [ -f "$_dll" ] && _games_controller_strip_marker "$_dll"
    done
    printf '%s\n' "$_archive_sum" > "$_stage.tmp/.archive-sum"
    rm -rf "$_stage"
    mv "$_stage.tmp" "$_stage"
}

# install_games_controller_runtime <wine prefix> <runtime dir> [wine runtime dir]
# Releases the controller DLLs and wine-bridge.exe. With a Wine runtime directory (native launcher) the DLLs go into
# its lib/wine/x86_64-windows and lib/wine/i386-windows, as shipped, so that Wine loads them as builtin DLLs. Without
# one (rootfs launcher) marker-free copies go into the prefix: a prefix with a syswow64 directory is 64-bit, so
# x86_64 DLLs go to system32 and i386 DLLs to syswow64; otherwise system32 is 32-bit and takes the i386 DLLs.
# Returns non-zero when the payload is missing or cannot be copied; the caller must terminate launch so that
# the selected API policy is never silently ignored.
install_games_controller_runtime() {
    _prefix=$1
    _runtime_dir=$2
    _wine_dir=${3:-}
    _system32="$_prefix/drive_c/windows/system32"
    _syswow64="$_prefix/drive_c/windows/syswow64"
    [ -d "$_system32" ] || return 1
    [ -f "$_runtime_dir/wine-bridge.exe" ] || return 1
    _games_controller_stage "$_runtime_dir" || return 1
    if [ -n "$_wine_dir" ]; then
        _installed=0
        for _arch in x86_64-windows i386-windows; do
            [ -d "$_wine_dir/lib/wine/$_arch" ] || continue
            _games_controller_copy_dlls "$_runtime_dir/controller-stage/wine/$_arch" "$_wine_dir/lib/wine/$_arch" keep || return 1
            _installed=1
        done
        [ "$_installed" = 1 ] || return 1
    elif [ -d "$_syswow64" ]; then
        _games_controller_copy_dlls "$_runtime_dir/controller-stage/wine-native/x86_64-windows" "$_system32" || return 1
        _games_controller_copy_dlls "$_runtime_dir/controller-stage/wine-native/i386-windows" "$_syswow64" || return 1
    else
        _games_controller_copy_dlls "$_runtime_dir/controller-stage/wine-native/i386-windows" "$_system32" || return 1
    fi
    _games_controller_install_bridge "$_prefix" "$_runtime_dir"
}

# install_games_controller_hangover <wine prefix> <runtime dir> <guest wine dir>
# The arm64 Hangover counterpart of install_games_controller_runtime; <guest wine dir> is the Wine's lib/wine directory
# (<rootfs>/usr/lib/wine). The shipped wine-hangover DLLs, builtin marker intact, go into <guest wine dir>/<arch>-windows
# and into the prefix (aarch64 to system32, i386 to syswow64). The x86 DLLs of wine/ are never used here: an arm64 Wine
# cannot load them and they break its processes. A replaced file is kept once as <name>.stock.
# Returns non-zero when the archive has no wine-hangover/ tree or a copy fails; nothing is installed then.
install_games_controller_hangover() {
    _prefix=$1
    _runtime_dir=$2
    _wine_dir=$3
    _system32="$_prefix/drive_c/windows/system32"
    _syswow64="$_prefix/drive_c/windows/syswow64"
    [ -d "$_system32" ] && [ -d "$_wine_dir/aarch64-windows" ] || return 1
    [ -f "$_runtime_dir/wine-bridge.exe" ] || return 1
    _games_controller_stage "$_runtime_dir" || return 1
    _hangover="$_runtime_dir/controller-stage/wine-hangover"
    _games_controller_validate_tree "$_hangover/aarch64-windows" || return 1
    _games_controller_validate_tree "$_hangover/i386-windows" || return 1
    _games_controller_copy_dlls "$_hangover/aarch64-windows" "$_wine_dir/aarch64-windows" keep || return 1
    _games_controller_copy_dlls "$_hangover/aarch64-windows" "$_system32" keep || return 1
    if [ -d "$_wine_dir/i386-windows" ]; then
        _games_controller_copy_dlls "$_hangover/i386-windows" "$_wine_dir/i386-windows" keep || return 1
    fi
    if [ -d "$_syswow64" ]; then
        _games_controller_copy_dlls "$_hangover/i386-windows" "$_syswow64" keep || return 1
    fi
    _games_controller_install_bridge "$_prefix" "$_runtime_dir"
}

# Validates the deployed files without extracting or copying the payload.
games_controller_ready() (
    gc_prefix=$1
    gc_runtime=$2
    gc_wine=${3:-}
    gc_hangover=${4:-0}
    gc_bridge="$gc_prefix/drive_c/windows/wine-bridge.exe"
    [ -s "$gc_bridge" ] && cmp -s "$gc_bridge" "$gc_runtime/wine-bridge.exe" || return 1
    [ "$(cat "$gc_runtime/controller-stage/.archive-sum" 2>/dev/null)" = \
        "$(_games_controller_sum "$gc_runtime/controller_wine.tar")" ] || return 1
    if [ -n "$gc_wine" ]; then
        gc_found=false
        for gc_arch in x86_64-windows i386-windows aarch64-windows; do
            [ -d "$gc_wine/lib/wine/$gc_arch" ] || continue
            _games_controller_validate_tree "$gc_wine/lib/wine/$gc_arch" || return 1
            gc_found=true
        done
        [ "$gc_found" = true ] || return 1
    fi
    if [ -z "$gc_wine" ] || [ "$gc_hangover" = 1 ]; then
        _games_controller_validate_tree "$gc_prefix/drive_c/windows/system32" || return 1
        if [ -d "$gc_prefix/drive_c/windows/syswow64" ]; then
            _games_controller_validate_tree "$gc_prefix/drive_c/windows/syswow64" || return 1
        fi
    fi
)

# Copies wine-bridge.exe into the prefix unless it is already there.
_games_controller_install_bridge() {
    _wine_bridge="$1/drive_c/windows/wine-bridge.exe"
    if [ "$(_games_controller_sum "$2/wine-bridge.exe")" != "$(_games_controller_sum "$_wine_bridge")" ]; then
        cp -f "$2/wine-bridge.exe" "$_wine_bridge" || return 1
    fi
}

# games_controller_dll_overrides [translator]
# Library load orders are independent of the gamepad's axis/button mapping. Both APIs can be used in the same
# process. Unspecified settings use native,builtin. Hangover's marked DLLs support builtin or native,builtin,
# but pure native rejects them; reject that choice before emitting any overrides.
games_controller_dll_overrides() {
    _games_dinput_order=${GAMES_DLL_DINPUT:-native,builtin}
    _games_xinput_order=${GAMES_DLL_XINPUT:-native,builtin}
    if [ "${1:-}" = hangover ]; then
        for _games_input_order in "$_games_dinput_order" "$_games_xinput_order"; do
            case "$_games_input_order" in
                builtin|native,builtin) ;;
                *) printf '%s\n' 'Unsupported controller DLL load order for Hangover.' >&2; return 1 ;;
            esac
        done
    fi
    for _dll in dinput dinput8; do
        printf '%s=%s;' "$_dll" "$_games_dinput_order"
    done
    for _dll in xinput1_1 xinput1_2 xinput1_3 xinput1_4 xinput9_1_0 xinputuap; do
        printf '%s=%s;' "$_dll" "$_games_xinput_order"
    done
    return 0
}

# games_controller_windows_target <absolute Unix path inside the guest>
# wine-bridge.exe starts the program with CreateProcessW, which takes a Windows path: hand it the Z: drive form,
# Z: being the guest root of the Wine prefix.
games_controller_windows_target() {
    printf 'Z:%s' "$(printf '%s' "$1" | tr '/' '\\')"
}
