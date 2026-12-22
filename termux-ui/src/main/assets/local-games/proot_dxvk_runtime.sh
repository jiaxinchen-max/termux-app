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

# Hangover needs its PE builtins in the prefix even when DXVK supplies d3d9/d3d11.
# In particular, its builtin d3dcompiler imports wined3d. Keep the source tied to
# the selected Wine, whose native ARM64 modules must never come from a DXVK pack.
proot_reset_d3d_dlls() {
    PROOT_D3D_ERROR=rootfs_dx_cleanup_failed
    prd_names='d3d8 d3d9 d3d10 d3d10_1 d3d10core d3d11 dxgi d3d12 d3d12core ddraw wined3d'
    if [ "$RUNTIME_TRANSLATOR" = hangover ]; then
        PROOT_D3D_ERROR=hangover_builtin_d3d_invalid
        prd_wine="${SELECTED_CUSTOM_WINE_ROOT:-/usr}/lib/wine"
        prd_source64=$(rootfs_component_host "$prd_wine/aarch64-windows") || return 1
        prd_source32=$(rootfs_component_host "$prd_wine/i386-windows") || return 1
        # Validate every source before clearing anything in the existing prefix.
        for prd_bits in 64 32; do
            case "$prd_bits" in
                64) prd_source=$prd_source64; prd_expected=64aa ;;
                32) prd_source=$prd_source32; prd_expected=4c01 ;;
            esac
            [ -f "$prd_source/wined3d.dll" ] || return 1
            for prd_name in $prd_names; do
                prd_file="$prd_source/$prd_name.dll"
                [ -e "$prd_file" ] || [ -L "$prd_file" ] || continue
                prd_machine=$(proot_dxvk_machine "$prd_file") || return 1
                [ "$prd_machine" = "$prd_expected" ] || return 1
            done
        done
    fi

    PROOT_D3D_ERROR=rootfs_dx_cleanup_failed
    for prd_name in $prd_names; do
        rm -f "$PREFIX_PATH/drive_c/windows/system32/$prd_name.dll" \
            "$PREFIX_PATH/drive_c/windows/syswow64/$prd_name.dll" || return 1
    done
    if [ "$RUNTIME_TRANSLATOR" = hangover ]; then
        PROOT_D3D_ERROR=hangover_builtin_d3d_restore_failed
        for prd_bits in 64 32; do
            case "$prd_bits" in
                64) prd_source=$prd_source64; prd_target="$PREFIX_PATH/drive_c/windows/system32" ;;
                32) prd_source=$prd_source32; prd_target="$PREFIX_PATH/drive_c/windows/syswow64" ;;
            esac
            mkdir -p "$prd_target" || return 1
            for prd_name in $prd_names; do
                [ -f "$prd_source/$prd_name.dll" ] || continue
                cp "$prd_source/$prd_name.dll" "$prd_target/" || return 1
            done
        done
        printf 'PRoot Hangover: restored selected Wine ARM64/x86 builtin D3D dependencies\n'
    fi
    PROOT_D3D_ERROR=
}
