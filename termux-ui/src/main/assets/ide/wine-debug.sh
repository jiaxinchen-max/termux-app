#!/data/data/com.termux/files/usr/bin/bash
set -eu
IDE_JOB_DIR=$(realpath "$IDE_JOB_DIR")
exec 2>"$IDE_JOB_DIR/debug-agent.log"

export TERMUX_GLIBC_DIR="$PREFIX/glibc"
export TERMUX_OPT_DIR="$TERMUX_GLIBC_DIR/opt"
export TERMUX_BOX_WINE_PACKAGE=glibc_wine_10.0
export GAMES_CUSTOM_BOX64_ID=glibc_box64_0.4.4
export WINEPREFIX="$IDE_JOB_DIR/wine-prefix"
export HOME="$IDE_JOB_DIR/wine-home"
export WINEARCH=win64 WINEDEBUG=-all
export WINEDLLOVERRIDES='mscoree,mshtml,winemenubuilder.exe=d'
export BOX64_PATH="$TERMUX_GLIBC_DIR/bin" BOX64_LOG=0 BOX64_WINEDBG=1
export FONTCONFIG_PATH="$TERMUX_GLIBC_DIR/etc/fonts"

. "$IDE_JOB_DIR/zink_runtime.sh"
. "$IDE_JOB_DIR/native_runtime_components.sh"
require_native_wine_runtime
resolve_native_box64
debugger="$WINE_PATH/lib/wine/x86_64-windows/winedbg.exe"
[ -r "$debugger" ] || { echo 'Wine 10.0 is missing its x64 WineDbg.'; exit 69; }

cleanup() {
    trap - EXIT TERM INT HUP
    if [ -d "$WINEPREFIX" ]; then
        native_run_box64 "$WINE_PATH/bin/wineserver" -k >/dev/null 2>&1 || true
    fi
    rm -rf -- "$WINEPREFIX" "$WINEPREFIX.prebuilt-stage" "$WINEPREFIX.prebuilt-lock" "$HOME"
}
trap cleanup EXIT
trap 'exit 143' TERM INT HUP
mkdir -m 700 "$HOME"

echo 'Preparing private Wine 10.0 debug environment…'
"$PREFIX/bin/python" "$IDE_JOB_DIR/restore_wine_prefix.py" \
    --backend glibc_termux_box --rootfs "$TERMUX_GLIBC_DIR" --wine-root "$WINE_PATH" \
    --assets "$IDE_WINE_PREFIX_ASSETS" --bundle-sha256 "$IDE_WINE_PREFIX_IDENTITY" \
    --destination "$WINEPREFIX" --identity "$IDE_WINE_PREFIX_IDENTITY" \
    --runtime "$TERMUX_GLIBC_DIR" --package "$TERMUX_BOX_WINE_PACKAGE"
require_native_wine_runtime

drive=$(realpath "$WINEPREFIX/dosdevices/z:")
target=${IDE_WINE_TARGET:?Missing Wine executable path}
[ "$drive/$target" -ef "$IDE_DEBUG_EXECUTABLE" ] || {
    echo 'Windows debug executable is outside the Wine project drive.' >&2
    exit 64
}

# An absolute PE path also survives the Box64 Wine preloader's argument filtering.
native_run_box64 "$WINE_PATH/bin/wine" "$debugger" "Z:\\${target//\//\\}" \
    < "$IDE_JOB_DIR/debug.commands" > "$IDE_JOB_DIR/debug.events"
