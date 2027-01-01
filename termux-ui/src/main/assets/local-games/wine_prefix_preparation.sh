#!/bin/sh
# Shared by configuration preparation and launch. The caller owns the prefix for the duration.
wine_options_tool() {
    GAMES_WALLPAPER_DIRECTORY="$TERMUX_FILES_DIR/front/wine-wallpapers" \
    "$TERMUX_FILES_DIR/usr/bin/python" -I "$WINE_PREPARATION_DIR/wine_prepared_options.py" "$@"
}

wine_options_field() {
    sed -n "s/^$2=//p" "$1" | "$TERMUX_FILES_DIR/usr/bin/base64" -d
}

wine_options_receipt() {
    case "$2" in ''|.|..|*[!A-Za-z0-9._-]*) return 1 ;; esac
    printf '%s/.games-runtime/wine-options/%s\n' "$1" "$2"
}

wine_options_require_prepared() {
    wo_receipt=$(wine_options_receipt "$1" "$2") || return 1
    [ -f "$wo_receipt" ] && [ ! -L "$wo_receipt" ] &&
        cmp -s "$wo_receipt" "$3"
}

wine_options_publish() (
    wo_receipt=$(wine_options_receipt "$1" "$2") || return 1
    wo_dir=${wo_receipt%/*}
    mkdir -p "$wo_dir" && [ ! -L "$wo_dir" ] || return 1
    wo_temporary=$(mktemp "$wo_dir/.receipt.XXXXXX") || return 1
    trap 'rm -f "$wo_temporary"' EXIT
    cat "$3" > "$wo_temporary" && mv -f "$wo_temporary" "$wo_receipt"
)

wine_resources_match() {
    wine_options_tool resource-check "$@"
}

wine_resources_publish() {
    wine_options_tool resource-publish "$@"
}

wine_native_dx_resources() {
    case "$TERMUX_BOX_DXWRAPPER" in
        wined3d) wo_dx_source="" ;;
        *) wo_dx_source="$TERMUX_GLIBC_DIR/components/$TERMUX_BOX_DXWRAPPER" ;;
    esac
    if ! wine_resources_match "$WINEPREFIX" native-dx "$TERMUX_BOX_DXWRAPPER" "$wo_dx_source"; then
        apply_native_dx_component || return 1
        wine_resources_publish "$WINEPREFIX" native-dx "$TERMUX_BOX_DXWRAPPER" "$wo_dx_source" || return 1
    fi
    native_dx_overrides
}

wine_native_controller_resources() {
    case "$1" in
        prepare)
            install_games_controller_runtime "$WINEPREFIX" "$WINE_PREPARATION_DIR" "$WINE_PATH" ;;
        check)
            games_controller_ready "$WINEPREFIX" "$WINE_PREPARATION_DIR" "$WINE_PATH" ;;
        *) return 1 ;;
    esac
}
