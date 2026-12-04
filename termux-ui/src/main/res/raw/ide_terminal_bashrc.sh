# Bash loads the system bashrc before this file. Keep its prompt colors and use the directory basename.
PS1=${PS1//\\w/\\W}
if [[ -r "$HOME/.bashrc" ]]; then
    source "$HOME/.bashrc"
fi
