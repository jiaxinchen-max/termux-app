# Keep Termux's login environment and banner. Swap only the final default Bash launch.
set --
exec() {
    if [[ $# == 2 && $2 == -l && $1 -ef $PREFIX/bin/bash ]]; then
        builtin exec "$1" --rcfile "$TERMUX_WISH_DIRECTORY/bashrc" -i
    fi
    unset TERMUX_WISH_DIRECTORY TERMUX_WISH_DISABLED_FILE TERMUX_WISH_LOGIN
    builtin exec "$@"
}

source "$PREFIX/bin/login"
