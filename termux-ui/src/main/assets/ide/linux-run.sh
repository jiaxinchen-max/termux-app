#!/bin/bash
# All children stay in this task's private process group. Never stop other X servers.
set -eu
binary=${1:?Missing executable}
socket="$PREFIX/tmp/.X11-unix/X85"
lock="$PREFIX/tmp/.X85-lock"
server=
application=
adapter=
inode=
lock_identity=
cleanup() {
    trap - EXIT TERM INT HUP
    for child in "$application" "$adapter" "$server"; do
        [ -n "$child" ] || continue
        kill "$child" 2>/dev/null || true
        for attempt in {1..5}; do
            kill -0 "$child" 2>/dev/null || break
            sleep 0.1
        done
        kill -0 "$child" 2>/dev/null && kill -KILL "$child" 2>/dev/null || true
        wait "$child" 2>/dev/null || true
    done
    # Remove only the socket created by this launch, never a replacement server's socket.
    if [ -n "$inode" ] && [ "$(stat -c %i "$socket" 2>/dev/null || true)" = "$inode" ]; then
        rm -f "$socket"
    fi
    if [ -n "$lock_identity" ] && [ "$(stat -c %d:%i "$lock" 2>/dev/null || true)" = "$lock_identity" ]; then rm -f "$lock"; fi
}
trap cleanup EXIT
trap 'exit 143' TERM INT HUP
[ ! -e "$socket" ] && [ ! -e "$lock" ] || { echo 'Linux Run display :85 is occupied. Stop its owner first.'; exit 73; }
export DISPLAY=:85 GDK_BACKEND=x11 QT_QPA_PLATFORM=xcb
display_size=${IDE_LINUX_DISPLAY:?Missing private display size}
[[ "$display_size" =~ ^[1-9][0-9]{0,3}x[1-9][0-9]{0,3}$ ]] || { echo 'Invalid private display size.'; exit 64; }
window_adapter="$IDE_JOB_DIR/linux-window"
[ -x "$window_adapter" ] || { echo 'Missing Linux window adapter. Check Clang and libx11.'; exit 69; }
unset WAYLAND_DISPLAY SESSION_MANAGER
export XDG_RUNTIME_DIR="$IDE_JOB_DIR/runtime"
mkdir -p "$XDG_RUNTIME_DIR"
chmod 700 "$XDG_RUNTIME_DIR"
if [ "${IDE_X_SERVER:-legacy}" = xlorie ]; then
    command -v Xlorie >/dev/null 2>&1 || { echo 'Prepare the selected Xlorie backend first.'; exit 69; }
    export XLORIE_GL_MODE=system XLORIE_GLX=0 TERMUX_RENDER_AHB_RECEIVE=native
    for attempt in {1..100}; do
        [ -S "$HOME/tmp/termux-render" ] && break
        sleep 0.1
    done
    set -- :85 -noreset -screen 0 "${display_size}x24" -framerate 60 -nolisten tcp -render-socket "$HOME/tmp/termux-render"
    for xkb in "$PREFIX/share/X11/xkb" "$PREFIX/share/xkeyboard-config-2"; do
        if [ -f "$xkb/rules/evdev" ]; then export XKB_CONFIG_ROOT="$xkb"; set -- "$@" -xkbdir "$xkb"; break; fi
    done
    Xlorie "$@" &
else
    command -v termux-x11 >/dev/null 2>&1 || { echo 'Prepare X11 first: Xlorie or termux-x11 is required.'; exit 69; }
    termux-x11 :85 -nolisten tcp &
fi
server=$!
for attempt in {1..300}; do
    if [ -S "$socket" ]; then inode=$(stat -c %i "$socket"); break; fi
    kill -0 "$server" 2>/dev/null || { echo 'X11 server exited before becoming ready.'; exit 70; }
    sleep 0.1
done
[ -n "$inode" ] || { echo 'X11 server did not become ready within 30 seconds.'; exit 124; }
lock_identity=$(stat -c %d:%i "$lock" 2>/dev/null || true)
printf 'socket=%s\nlock=%s\n' "$(stat -c %d:%i "$socket")" "$lock_identity" > "$IDE_JOB_DIR/linux-display.properties"
geometry="$IDE_JOB_DIR/linux-window.size"
"$window_adapter" "$geometry" &
adapter=$!
for attempt in {1..100}; do
    kill -0 "$adapter" 2>/dev/null || { echo 'Linux window adapter exited before becoming ready.'; exit 70; }
    [ -f "$geometry.ready" ] && break
    sleep 0.1
done
[ -f "$geometry.ready" ] || { echo 'Linux window adapter did not become ready.'; exit 124; }
echo "Running $binary on $DISPLAY"
if command -v dbus-run-session >/dev/null 2>&1; then
    dbus-run-session -- "$binary" &
else
    "$binary" &
fi
application=$!
while kill -0 "$application" 2>/dev/null; do
    kill -0 "$server" 2>/dev/null || { echo 'The X11 server stopped.'; exit 70; }
    kill -0 "$adapter" 2>/dev/null || { echo 'The Linux window adapter stopped.'; exit 70; }
    sleep 0.2
done
set +e
wait "$application"
result=$?
set -e
echo "Linux program exited: $result"
exit "$result"
