#!/bin/sh
# Install the requested container packages once. A failed maintainer script remains intact and
# its error is returned; never rewrite dpkg scripts or silently repair package state after failure.
set -u
export DEBIAN_FRONTEND=noninteractive
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

case "${1:-}" in --statx-backend=proc-fdinfo) shift ;;
    *) echo "ERROR: explicitly select --statx-backend=proc-fdinfo" >&2; exit 64 ;;
esac
REINSTALL_OPTION=''
HELD_OPTION=''
NO_INSTALL_RECOMMENDS=0
case "${1:-}" in --no-install-recommends) NO_INSTALL_RECOMMENDS=1; shift ;; esac
case "${1:-}" in --reinstall) REINSTALL_OPTION=--reinstall; shift ;; esac
case "${1:-}" in --allow-change-held-packages)
    [ "$REINSTALL_OPTION" = --reinstall ] || exit 64
    HELD_OPTION=--allow-change-held-packages; shift ;; esac
[ "$#" -gt 0 ] || { echo "ERROR: requested container packages are required" >&2; exit 64; }
for requested in "$@"; do
    case "$requested" in -*) echo "ERROR: unsupported container apt option: $requested" >&2; exit 64 ;; esac
done
STATX_SETUP="$(dirname "$0")/desktop_container_statx_setup.sh"
[ -r "$STATX_SETUP" ] || { echo "ERROR: proot statx setup asset is missing"; exit 66; }
. "$STATX_SETUP"
configure_proot_statx proc-fdinfo "$(dirname "$0")/desktop_container_statx_aarch64.bin" "$(dirname "$0")/desktop_container_run_config.sh" || exit "$?"

# Keep dpkg from trying to start services.
printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d
chmod +x /usr/sbin/policy-rc.d || exit $?

# dbus's postinst needs messagebus before its ownership checks; keep its real maintainer script.
getent group messagebus >/dev/null 2>&1 || groupadd --system messagebus || exit $?
getent passwd messagebus >/dev/null 2>&1 || \
    useradd --system --gid messagebus --home-dir /nonexistent --no-create-home \
        --shell /usr/sbin/nologin messagebus || exit $?

APT_SOURCES_SETUP="$(dirname "$0")/desktop_container_apt_sources.sh"
[ -r "$APT_SOURCES_SETUP" ] || { echo "ERROR: container apt sources setup asset is missing" >&2; exit 66; }
. "$APT_SOURCES_SETUP"
configure_ubuntu_apt_sources || exit "$?"
APT_CA_OPTION=''
if [ "${apt_distro:-}" = ubuntu ]; then
    set -- ca-certificates "$@"
    # Before openssl/ca-certificates are installed the default OpenSSL cert.pem path
    # does not exist, even after seeding the bundle. Use that bundle for this invocation.
    if [ ! -s /usr/lib/ssl/cert.pem ]; then
        [ -s /etc/ssl/certs/ca-certificates.crt ] || {
            echo 'ERROR: initial Ubuntu HTTPS trust has not been prepared' >&2; exit 66;
        }
        APT_CA_OPTION=-oAcquire::https::CaInfo=/etc/ssl/certs/ca-certificates.crt
    fi
fi

run_proot_config proc-fdinfo apt-get update --error-on=any $APT_CA_OPTION
code=$?
[ "$code" -eq 0 ] || exit "$code"
if [ "$REINSTALL_OPTION" = --reinstall ]; then
    . "$(dirname "$0")/desktop_component_uninstall.sh" || exit 66
    desktop_package_command() { run_proot_config proc-fdinfo "$@"; }
    desktop_uninstall_components "$@" || exit "$?"
fi
if [ "$NO_INSTALL_RECOMMENDS" -eq 1 ]; then
    run_proot_config proc-fdinfo apt-get install -y --no-remove $REINSTALL_OPTION $HELD_OPTION $APT_CA_OPTION --no-install-recommends -o Dpkg::Options::=--force-confold -o Dpkg::Options::=--force-confdef "$@"
else
    run_proot_config proc-fdinfo apt-get install -y --no-remove $REINSTALL_OPTION $HELD_OPTION $APT_CA_OPTION -o Dpkg::Options::=--force-confold -o Dpkg::Options::=--force-confdef "$@"
fi
code=$?
if [ "$code" -ne 0 ]; then
    echo "ERROR: container apt install failed (exit $code): $*" >&2
    exit "$code"
fi
for pkg in "$@"; do
    package_info=$(dpkg -s "$pkg" 2>/dev/null)
    code=$?
    if [ "$code" -ne 0 ]; then
        echo "ERROR: package status query failed (exit $code): $pkg" >&2
        exit "$code"
    fi
    printf '%s\n' "$package_info" | grep -Eq '^Status: (install|hold) ok installed$' || {
        echo "ERROR: requested package is not fully installed: $pkg" >&2
        exit 1
    }
done
restore_legacy_postinsts || exit "$?"

for pkg in "$@"; do
    case "$pkg" in
        plasma-*|packagekit|polkitd)
            run_proot_config proc-fdinfo /usr/bin/systemd-sysusers polkit.conf || exit "$?"
            validate_polkit_identity || exit "$?"
            break ;;
    esac
done
