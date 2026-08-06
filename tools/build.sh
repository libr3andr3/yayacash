#!/usr/bin/env bash
#
# yaya build runner — builds on node.yaya.tech inside a detached tmux session so
# a dropped ssh connection never kills a build in flight. Start it, walk away,
# come back and ask for status.
#
#   ./tools/build.sh start [gradle tasks...]   default: both release APKs
#   ./tools/build.sh status                    running / OK / FAIL + tail
#   ./tools/build.sh log [-f]                  full log, -f to follow
#   ./tools/build.sh apks                      what was produced, with versions
#   ./tools/build.sh stop                      kill the running build
#
set -euo pipefail

REPO="${YAYA_REPO:-$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)}"
SESSION="yaya-build"
LOGDIR="$REPO/build-logs"
STATUS="$LOGDIR/latest.status"

# Whichever JDK 21 this host happens to have. node.yaya.tech uses the Debian
# package; the workstation has a Temurin tarball in ~/jdk21.
detect_java() {
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then echo "$JAVA_HOME"; return; fi
    for candidate in /usr/lib/jvm/java-21-openjdk-amd64 "$HOME/jdk21"; do
        [ -x "$candidate/bin/javac" ] && { echo "$candidate"; return; }
    done
    echo "No JDK 21 found. Set JAVA_HOME." >&2
    exit 1
}

cmd_start() {
    local tasks="${*:-:app:assembleCashRelease :app:assembleAgentRelease}"

    command -v tmux >/dev/null || { echo "tmux is not installed." >&2; exit 1; }
    if tmux has-session -t "$SESSION" 2>/dev/null; then
        echo "A build is already running. './tools/build.sh status' or 'stop' it first." >&2
        exit 1
    fi

    mkdir -p "$LOGDIR"
    local log="$LOGDIR/$(date +%Y%m%d-%H%M%S).log"
    ln -sfn "$log" "$LOGDIR/latest.log"
    printf 'RUNNING %s\n' "$tasks" > "$STATUS"

    local java_home; java_home="$(detect_java)"

    # The exit code has to be recorded from inside the session — once ssh drops,
    # nothing out here is left to observe it.
    tmux new-session -d -s "$SESSION" bash -lc "
        cd '$REPO' || exit 1
        export JAVA_HOME='$java_home'
        export PATH=\"\$JAVA_HOME/bin:\$PATH\"
        ./gradlew $tasks > '$log' 2>&1
        code=\$?
        if [ \$code -eq 0 ]; then echo 'OK' > '$STATUS'; else echo \"FAIL \$code\" > '$STATUS'; fi
    "
    echo "Started: $tasks"
    echo "Log:     $log"
}

cmd_status() {
    [ -f "$STATUS" ] || { echo "No build has been run yet."; exit 0; }
    local state; state="$(cat "$STATUS")"

    if tmux has-session -t "$SESSION" 2>/dev/null; then
        echo "STATUS: running — $state"
    else
        echo "STATUS: $state"
    fi

    if [ -f "$LOGDIR/latest.log" ]; then
        echo "--- last lines ---"
        grep -E "^e: |error:|BUILD |FAILED|Execution failed|^> Task" "$LOGDIR/latest.log" 2>/dev/null | tail -12 \
            || tail -12 "$LOGDIR/latest.log"
    fi
}

cmd_log() {
    [ -f "$LOGDIR/latest.log" ] || { echo "No log yet."; exit 0; }
    if [ "${1:-}" = "-f" ]; then tail -f "$LOGDIR/latest.log"; else cat "$LOGDIR/latest.log"; fi
}

cmd_apks() {
    shopt -s nullglob
    local found=0
    for apk in "$REPO"/app/build/outputs/apk/*/*/*.apk; do
        found=1
        printf '%s\n    %s  %s\n' "$apk" \
            "$(du -h "$apk" | cut -f1)" \
            "$(date -r "$apk" '+%Y-%m-%d %H:%M')"
    done
    [ "$found" -eq 1 ] || echo "No APKs built yet."
}

cmd_stop() {
    tmux has-session -t "$SESSION" 2>/dev/null || { echo "Nothing running."; exit 0; }
    tmux kill-session -t "$SESSION"
    echo "STOPPED" > "$STATUS"
    echo "Build killed."
}

case "${1:-status}" in
    start)  shift; cmd_start "$@" ;;
    status) cmd_status ;;
    log)    shift; cmd_log "$@" ;;
    apks)   cmd_apks ;;
    stop)   cmd_stop ;;
    *)      sed -n '2,14p' "${BASH_SOURCE[0]}" | sed 's/^# \?//' ;;
esac
