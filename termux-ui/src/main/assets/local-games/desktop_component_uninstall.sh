#!/bin/sh
# Sourced by host/container installers. Only desktop-owned packages are removal targets.
desktop_owned_package() {
    case "$1" in
        xfce4|xfce4-terminal|thunar|xfdesktop|xfdesktop4|xfwm4|xfce4-panel|xfce4-session|xfce4-settings|xfconf|\
        plasma-desktop|plasma-workspace|kactivitymanagerd|dolphin|konsole|kubuntu-settings-desktop|\
        ubuntu-session|ubuntu-settings|gnome-shell|mutter|gnome-session|gnome-settings-daemon|nautilus|\
        gnome-terminal|gnome-text-editor|gnome-control-center|gnome-calculator|gnome-clocks|eog|\
        ubuntu-wallpapers|ubuntu-wallpapers-resolute|yaru-theme-gtk|yaru-theme-icon|yaru-theme-sound|\
        yaru-theme-gnome-shell|gnome-shell-ubuntu-extensions) return 0 ;;
        *) return 1 ;;
    esac
}
desktop_package_command() { "$@"; }

desktop_uninstall_components() {
    desktop_targets=''
    for desktop_package in "$@"; do
        desktop_owned_package "$desktop_package" || continue
        desktop_status=$(dpkg-query -W -f='${Status}' "$desktop_package" 2>/dev/null) || continue
        case "${desktop_status##* }" in
            installed|config-files|unpacked|half-installed|half-configured|triggers-awaited|triggers-pending) ;;
            not-installed) continue ;;
            *) echo "ERROR: invalid desktop package status: $desktop_package" >&2; return 65 ;;
        esac
        [ "$(dpkg-query -W -f='${Essential}' "$desktop_package" 2>/dev/null)" != yes ] || return 65
        desktop_targets="$desktop_targets $desktop_package"
    done
    [ -n "$desktop_targets" ] || return 0
    # Source availability is checked while the existing installation is still intact.
    desktop_download_targets="$desktop_targets"
    for desktop_deb in ${DESKTOP_REPLACEMENT_DEBS:-}; do
        [ -f "$desktop_deb" ] || return 66
        desktop_deb_package=$(dpkg-deb -f "$desktop_deb" Package) || return $?
        desktop_download_targets=$(printf '%s\n' "$desktop_download_targets" | awk -v target="$desktop_deb_package" '{for(i=1;i<=NF;i++) if($i!=target) printf " %s",$i}')
    done
    desktop_package_command apt-get install --download-only --reinstall --no-remove --allow-change-held-packages -y $desktop_download_targets ${DESKTOP_REPLACEMENT_DEBS:-} || return $?
    desktop_plan=$(LC_ALL=C desktop_package_command apt-get -s purge $desktop_targets) || return $?
    desktop_removals=$(printf '%s\n' "$desktop_plan" | awk '$1 == "Remv" || $1 == "Purg" {print $2}')
    for desktop_removed in $desktop_removals; do
        case " $desktop_targets " in *" ${desktop_removed%%:*} "*) ;; *)
            echo "ERROR: desktop uninstall would remove shared/dependent package: $desktop_removed" >&2; return 65 ;;
        esac
    done
    printf 'Uninstalling desktop components:%s\n' "$desktop_targets"
    desktop_package_command apt-get purge --allow-change-held-packages -y $desktop_targets || return $?
    for desktop_package in $desktop_targets; do
        desktop_status=$(dpkg-query -W -f='${Status}' "$desktop_package" 2>/dev/null) || continue
        case "${desktop_status##* }" in not-installed) ;; *)
            echo "ERROR: desktop uninstall incomplete: $desktop_package" >&2; return 74 ;;
        esac
    done
}
