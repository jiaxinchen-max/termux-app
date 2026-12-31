#!/bin/sh
# FPS belongs to the Android host. Persistent Wine preparation handles only owned prefix settings.
set -eu
project_root=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
assets="$project_root/termux-ui/src/main/assets/local-games"
codec="$project_root/termux-ui/src/main/java/com/termux/ui/wine/data/PreparedWineOptions.java"
for file in start_termux_box_game.sh start_rootfs_game.sh wine_prepared_options.py; do
    if grep -q GAMES_SHOW_FPS "$assets/$file"; then
        printf 'Unexpected FPS handling in %s\n' "$file" >&2
        exit 1
    fi
done
if grep -Eq 'GAMES_SHOW_FPS|GALLIUM_HUD|DXVK_HUD' "$codec"; then
    printf 'Session HUD options were included in prefix preparation\n' >&2
    exit 1
fi
echo 'FPS host ownership and session HUD boundaries passed'
