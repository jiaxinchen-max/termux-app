#!/data/data/com.termux/files/usr/bin/bash
set -eu
if [ "$IDE_DEBUG_KIND" = java ]; then tty > "$IDE_JOB_DIR/debug.tty";
else printf '%s\n' "${IDE_DEBUG_INFERIOR_TTY:?Missing inferior PTY}" > "$IDE_JOB_DIR/debug.tty"; fi
unset JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS
if [ "$IDE_DEBUG_KIND" = java ]; then
    "$JAVA_HOME/bin/java" --add-modules jdk.jdi -jar "$IDE_DEBUG_HELPER" \
        < "$IDE_JOB_DIR/debug.commands" > "$IDE_JOB_DIR/debug.events" 2> "$IDE_JOB_DIR/debug-agent.log" &
    # Applied only after Gradle and the helper have launched; this is the target JVM's environment.
    export JAVA_OPTS="-agentlib:jdwp=transport=dt_socket,server=y,suspend=y,address=127.0.0.1:0"
    "$PREFIX/bin/bash" "$IDE_DEBUG_EXECUTABLE"
else
    exec "$PREFIX/bin/gdb" --interpreter=mi2 --quiet --nx --nh -iex 'set auto-load off' -iex 'set style enabled off' \
        < "$IDE_JOB_DIR/debug.commands" > "$IDE_JOB_DIR/debug.events" 2> "$IDE_JOB_DIR/debug-agent.log"
fi
