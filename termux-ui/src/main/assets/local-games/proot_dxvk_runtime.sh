#!/bin/sh
# DXVK is Windows PE code; its ABI is distinct from the native Wine Unix modules.
proot_dxvk_machine() {
    pdm_file=$1
    [ -f "$pdm_file" ] && [ ! -L "$pdm_file" ] || return 1
    [ "$(od -An -tx1 -N2 "$pdm_file" | tr -d ' \n')" = 4d5a ] || return 1
    set -- $(od -An -tu1 -j60 -N4 "$pdm_file")
    [ "$#" = 4 ] || return 1
    pdm_offset=$(($1 + $2 * 256 + $3 * 65536 + $4 * 16777216))
    [ "$pdm_offset" -ge 64 ] && [ "$pdm_offset" -le "$(($(wc -c < "$pdm_file") - 24))" ] || return 1
    [ "$(od -An -tx1 -j "$pdm_offset" -N4 "$pdm_file" | tr -d ' \n')" = 50450000 ] || return 1
    set -- $(od -An -tu1 -j "$((pdm_offset + 22))" -N2 "$pdm_file")
    [ "$#" = 2 ] && [ "$(($2 & 32))" = 32 ] || return 1
    od -An -tx1 -j "$((pdm_offset + 4))" -N2 "$pdm_file" | tr -d ' \n'
}

# Subshell avoids leaking the PE parser's scratch variables into the launcher.
proot_dxvk_validate_directory() (
    pdd_dir=$1 pdd_bits=$2 pdd_translator=$3 pdd_arch=
    [ -d "$pdd_dir" ] && [ "$(realpath "$pdd_dir")" = "$pdd_dir" ] || return 1
    [ -f "$pdd_dir/d3d11.dll" ] && [ -f "$pdd_dir/dxgi.dll" ] || return 1
    for pdd_dll in "$pdd_dir"/*.dll; do
        [ -f "$pdd_dll" ] || return 1
        pdd_machine=$(proot_dxvk_machine "$pdd_dll") || return 1
        case "$pdd_bits:$pdd_translator:$pdd_machine" in
            32:*:4c01) pdd_current=x86 ;;
            64:*:6486) pdd_current=x64 ;;
            64:hangover:41a6|64:hangover:4ea6) pdd_current=arm64ec ;;
            *) return 1 ;;
        esac
        [ -z "$pdd_arch" ] || [ "$pdd_arch" = "$pdd_current" ] || return 1
        pdd_arch=$pdd_current
    done
    [ -n "$pdd_arch" ] || return 1
    printf '%s\n' "$pdd_arch"
)
