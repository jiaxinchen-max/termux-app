# Apply individual overrides after the graphics, media and controller groups are assembled.
# The canonical custom format matches WineDllOverrides.java.
games_merge_wine_dll_overrides() {
    if [ -z "$2" ]; then
        printf '%s' "$1"
        return
    fi

    printf '%s\n%s\n' "$2" "$1" | LC_ALL=C awk -v translator="$3" '
        function append(entry) {
            result = result (result == "" ? "" : ";") entry
        }

        NR == 1 {
            if (length($0) > 32768) exit 1
            custom_count = split($0, custom, ";")
            for (i = 1; i <= custom_count; i++) {
                if (split(custom[i], pair, "=") != 2) exit 1
                module = pair[1]
                order = pair[2]
                if (module !~ /^[a-z0-9_]([a-z0-9_.-]*[a-z0-9_-])?$/ ||
                    module ~ /\.dll$/ || module in replaced) exit 1
                if (order != "builtin" && order != "native" && order != "native,builtin") exit 1
                if (translator == "hangover" && order == "native" &&
                    module ~ /^(dinput8?|xinput1_[1-4]|xinput9_1_0|xinputuap)$/) exit 1
                replaced[module] = 1
            }
        }

        NR == 2 {
            group_count = split($0, groups, ";")
            for (i = 1; i <= group_count; i++) {
                if (groups[i] == "") continue
                sep = index(groups[i], "=")
                if (!sep) {
                    append(groups[i])
                    continue
                }
                module_count = split(substr(groups[i], 1, sep - 1), modules, ",")
                remaining = ""
                for (j = 1; j <= module_count; j++) {
                    module = tolower(modules[j])
                    sub(/\.dll$/, "", module)
                    if (!(module in replaced))
                        remaining = remaining (remaining == "" ? "" : ",") modules[j]
                }
                if (remaining != "") append(remaining substr(groups[i], sep))
            }
        }

        NR > 2 { exit 1 }
        END {
            if (NR != 2) exit 1
            for (i = 1; i <= custom_count; i++) append(custom[i])
            printf "%s", result
        }
    '
}
