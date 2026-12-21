#!/bin/sh
# Registry imports run before the desktop/game, under the launcher's Wine-session lock.
apply_native_wine_theme() {
    case "${TERMUX_BOX_WINE_PACKAGE:-}" in
        glibc_wine_8.18-staging|glibc_wine_9.0-staging|glibc_wine_9.3-vanilla|glibc_wine_10.0|glibc_proton_11.0) ;;
        *)
            # Preserve the previous option behavior for ARM/custom Wine; no x64 asset requirement.
            case "${GAMES_WINE_THEME:-}" in
                light|dark)
                    _desktop_light=1
                    [ "$GAMES_WINE_THEME" != dark ] || _desktop_light=0
                    run_container_wine reg add 'HKCU\Software\Microsoft\Windows\CurrentVersion\ThemeManager' \
                        /v AppsUseLightTheme /t REG_DWORD /d "$_desktop_light" /f >/dev/null 2>&1 || true ;;
            esac
            return 0 ;;
    esac
    _desktop_theme=light
    [ "${GAMES_WINE_THEME:-light}" != dark ] || _desktop_theme=dark
    _desktop_reg="$WINEPREFIX/drive_c/windows/termux-desktop-$_desktop_theme.reg"
    [ -f "$_desktop_reg" ] || { echo 'ERROR: native_desktop_theme_not_prepared'; return 1; }
    # Use C: because Native Z: is intentionally rooted at the app files directory.
    _desktop_dos_reg="C:\\windows\\termux-desktop-$_desktop_theme.reg"
    run_container_wine reg import "$_desktop_dos_reg" || {
        echo 'ERROR: native_desktop_theme_apply_failed'; return 1;
    }
}
