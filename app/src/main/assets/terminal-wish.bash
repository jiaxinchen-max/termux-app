# App-managed interactive Bash rc. The user's normal startup files stay in place.
__termux_wish_directory=$TERMUX_WISH_DIRECTORY
__termux_wish_disabled_file=${TERMUX_WISH_DISABLED_FILE:-}
__termux_wish_login=${TERMUX_WISH_LOGIN:-}
unset TERMUX_WISH_DIRECTORY TERMUX_WISH_DISABLED_FILE TERMUX_WISH_LOGIN
if [[ $__termux_wish_login == 1 ]]; then
    [[ -r $PREFIX/etc/profile ]] && source "$PREFIX/etc/profile"
    for __termux_wish_profile in ~/.bash_profile ~/.bash_login ~/.profile; do
        if [[ -f $__termux_wish_profile && -r $__termux_wish_profile ]]; then
            source "$__termux_wish_profile"
            break
        fi
    done
    unset __termux_wish_profile
else
    [[ -r ~/.bashrc ]] && source ~/.bashrc
fi
unset __termux_wish_login

__termux_wish_token=${__termux_wish_directory##*/}
__termux_wish_prompt=0
__termux_wish_ready=0
__termux_wish_staged=

__termux_wish_emit() {
    printf '\033]777;termux-wish;%s;%s;%s;%s\007' "$__termux_wish_token" "$1" "$2" "$3"
}

__termux_wish_on_prompt() {
    local last=$?
    __termux_wish_ready=1
    __termux_wish_staged=
    ((__termux_wish_prompt += 1))
    __termux_wish_emit ready "$__termux_wish_prompt" ''
    return "$last"
}

__termux_wish_is_question() {
    local line=$1 first conjunction other remaining
    [[ ${#line} -le 1000 && $line != *[[:cntrl:]]* ]] || return 1
    [[ $line == '? '* && ${#line} -gt 2 ]] && return 0
    # Keep shell grammar and known commands in Bash, even with Unicode arguments.
    case $line in
        *[\"\'\`\$\|\;\&\<\>\(\)\{\}\[\]\\\=\*\#]*|[./~-]*) return 1 ;;
    esac
    case $line in
        *'有什么区别'|*'有什么区别？'|*'有什么区别?')
            read -r first conjunction other remaining <<< "${line%%有什么区别*}"
            if [[ $conjunction == 和 && -n $other && -z $remaining ]] &&
                type -t -- "$first" >/dev/null && type -t -- "$other" >/dev/null; then
                return 0
            fi
            ;;
    esac
    read -r first _ <<< "$line"
    [[ -n $first ]] && ! type -t -- "$first" >/dev/null || return 1
    [[ $line =~ [一-龯].*[一-龯] ]] && return 0
    [[ $line =~ ^([Ww]hat|[Ww]hy|[Hh]ow|[Ss]how|[Ll]ist|[Ff]ind|[Cc]reate|[Ee]xplain|[Tt]ell|[Cc]an|[Cc]ould|[Pp]lease)[[:space:]]+.+[[:space:]]+.+$ ]]
}

__termux_wish_before_enter() {
    local line=${READLINE_LINE#"${READLINE_LINE%%[![:space:]]*}"}
    if (( __termux_wish_ready )) && [[ -n $line ]]; then
        __termux_wish_ready=0
        if [[ ! -e $__termux_wish_disabled_file && $line != "$__termux_wish_staged" ]] && __termux_wish_is_question "$line"; then
            # Readline will accept an empty line. Keep the actual question visible in scrollback.
            printf '\r\033[2K$ %s\r\n' "$line"
            line=${line#\? }
            __termux_wish_emit question "$__termux_wish_prompt" "$line"
            READLINE_LINE=
            READLINE_POINT=0
        else
            __termux_wish_emit busy "$__termux_wish_prompt" ''
        fi
    fi
    __termux_wish_staged=
}

__termux_wish_stage() {
    local epoch request command
    [[ ! -e $__termux_wish_disabled_file ]] || return 0
    {
        IFS= read -r epoch && IFS= read -r request && IFS= read -r command
    } 2>/dev/null < "$__termux_wish_directory/action" || return 0
    command rm -f -- "$__termux_wish_directory/action"
    if (( __termux_wish_ready )) && [[ $epoch == "$__termux_wish_prompt" && -z $READLINE_LINE && -n $command ]]; then
        READLINE_LINE=$command
        READLINE_POINT=${#command}
        __termux_wish_staged=$command
        __termux_wish_emit staged "$__termux_wish_prompt" "$request"
    else
        __termux_wish_emit rejected "$__termux_wish_prompt" "$request"
    fi
}

__termux_wish_print() {
    local id line
    if [[ -e $__termux_wish_disabled_file ]] || (( ! __termux_wish_ready )); then return 0; fi
    {
        IFS= read -r id || return 0
        # Bash/Readline redraws the prompt and preserves READLINE_LINE on return.
        printf '\r\033[2K'
        while IFS= read -r line; do printf '%s\r\n' "$line"; done
    } 2>/dev/null < "$__termux_wish_directory/display" || return 0
    __termux_wish_emit printed "$__termux_wish_prompt" "$id"
}

# Prepend our hook so existing hooks still observe the previous command's status.
if [[ $(declare -p PROMPT_COMMAND 2>/dev/null) == 'declare -a '* ]]; then
    PROMPT_COMMAND=(__termux_wish_on_prompt "${PROMPT_COMMAND[@]}")
else
    PROMPT_COMMAND="__termux_wish_on_prompt${PROMPT_COMMAND:+; $PROMPT_COMMAND}"
fi

bind -x '"\e[?777;1~":__termux_wish_before_enter'
bind -x '"\e[?777;2~":__termux_wish_stage'
bind -x '"\e[?777;4~":__termux_wish_print'
bind '"\e[?777;3~":accept-line'
bind '"\C-m":"\e[?777;1~\e[?777;3~"'
bind '"\C-j":"\e[?777;1~\e[?777;3~"'
