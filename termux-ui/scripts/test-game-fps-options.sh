#!/bin/sh
# Execute both launchers' real option functions: the host owns the FPS switch,
# while explicit driver HUD variables remain advanced user configuration.
set -eu
project_root=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT INT TERM

for backend in native rootfs; do
    case "$backend" in
        native) launcher=start_termux_box_game.sh; function=apply_game_options ;;
        rootfs) launcher=start_rootfs_game.sh; function=apply_rootfs_game_options ;;
    esac
    sed -n "/^$function() {/,/^}/p" \
        "$project_root/termux-ui/src/main/assets/local-games/$launcher" > "$work/options.sh"
    test -s "$work/options.sh"
    for setting in unset 0 1; do
        (
            unset GALLIUM_HUD DXVK_HUD GAMES_SHOW_FPS
            if [ "$setting" != unset ]; then export GAMES_SHOW_FPS="$setting"; fi
            run_container_wine() { :; }
            run_rootfs_wine() { :; }
            apply_native_wine_theme() { :; }
            LOG_PATH=/dev/null
            . "$work/options.sh"
            "$function"
            test "${GALLIUM_HUD+set}" != set
            test "${DXVK_HUD+set}" != set
            export GALLIUM_HUD=cpu DXVK_HUD=devinfo
            "$function"
            test "$GALLIUM_HUD" = cpu
            test "$DXVK_HUD" = devinfo
        )
    done
done
echo 'FPS host ownership and explicit driver HUD checks passed (2 backends x 3 settings)'
