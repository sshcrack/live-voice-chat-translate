#!/usr/bin/env bash
# Local offline-mode test setup: one dedicated server bound to 127.0.0.1 (online-mode=false) and offline-profile
# clients ("Listener", "Speaker"), all with Simple Voice Chat. No accounts, no secrets, nothing reachable from
# outside this machine.
#
# Expected behaviour with a release build: on an offline-mode server player identities can't be verified, so
# NOBODY is translated, even players who switched on "My voice". Voice chat itself works normally.
# This is not a substitute for an online-mode test (see docs/testing/consent-online-two-client.md).
#
#   scripts/offline-test.sh neo|forge setup --accept-eula   download and install server, mods, client folders
#   scripts/offline-test.sh neo|forge start [--speaker-without-mod]   server + Listener + Speaker clients
#   scripts/offline-test.sh neo|forge server                 server only (background)
#   scripts/offline-test.sh neo|forge client NAME [--without-mod]     one more offline client
#   scripts/offline-test.sh neo|forge cmd "time set day"     server console command
#   scripts/offline-test.sh neo|forge stop                   stop clients and server
#   scripts/offline-test.sh neo|forge status
#
# The mod jar comes from this checkout's release build (./gradlew buildReleaseTargets) unless LVT_MOD_JAR is set.
# Environment (all optional):
#   LVT_TEST_DIR         where everything lives (default ~/.local/share/lvt-offline-test)
#   JAVA_HOME            Java 21 for both targets (default: java on PATH)
#   LVT_MOD_JAR          use this live_voice_translate jar instead of the build output
#   PMC_MAIN_DIR         portablemc cache for Minecraft downloads (default $LVT_TEST_DIR/portablemc)
#   LVT_SERVER_JVM_ARGS / LVT_CLIENT_JVM_ARGS   extra JVM arguments
#   LVT_CLIENT_ARGS      extra portablemc arguments, e.g. "--resolution 854x480"
# The Gemini API key is entered in the game (Listener's setup), never here.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
BASE="${LVT_TEST_DIR:-$HOME/.local/share/lvt-offline-test}"
PMC_MAIN="${PMC_MAIN_DIR:-$BASE/portablemc}"
PORT=25565
VOICE_PORT=24454

usage() { sed -n '2,25p' "$0" | sed 's/^# \{0,1\}//'; exit 1; }
[ $# -ge 2 ] || usage
TARGET="$1"; CMD="$2"; shift 2

case "$TARGET" in
neo)
    MC=1.21.1; LOADER=neoforge; PMC_VERSION="neoforge::21.1.233"
    ARGS_FILE="libraries/net/neoforged/neoforge/21.1.233/unix_args.txt"
    INSTALLER_URL="https://maven.neoforged.net/releases/net/neoforged/neoforge/21.1.233/neoforge-21.1.233-installer.jar"
    INSTALLER_SHA256=311475c8315ed0be6b5f1dbbf5a377b6c0976457c0bd5aa6d19b0fe25fd77148
    SVC_URL="https://cdn.modrinth.com/data/9eGKb6K1/versions/eFhbQnrh/voicechat-neoforge-1.21.1-2.6.18.jar"
    SVC_SHA512=9990a758a9c1044af1dce3b96feaf7eeab91a8180fbf9e77388c1ee9983c2c0919710d87b917eb815457d926f00e68557c6a85eb8193d895ac8fe78fd7abb4c1
    LIB_URL="https://cdn.modrinth.com/data/qUJFGi0e/versions/epZ2Hb0a/gemini_live_lib-2.6.0-neoforge%2B1.21.1.jar"
    LIB_SHA512=2137cb4d775884647963603e768bcc1b5ae7a673ad4de75505fe6e22e79283297e0895a5fe9088c3c175422a05990eb73d8deefa28ff63733e9ae98807efd4aa
    ;;
forge)
    MC=1.20.1; LOADER=forge; PMC_VERSION="forge::1.20.1-47.4.20"
    ARGS_FILE="libraries/net/minecraftforge/forge/1.20.1-47.4.20/unix_args.txt"
    INSTALLER_URL="https://maven.minecraftforge.net/net/minecraftforge/forge/1.20.1-47.4.20/forge-1.20.1-47.4.20-installer.jar"
    INSTALLER_SHA256=0ebcf198609f925e0018842a79473ef74fda78534f86d82f2c0fdb26449c1fa4
    SVC_URL="https://cdn.modrinth.com/data/9eGKb6K1/versions/8jZe6s12/voicechat-forge-1.20.1-2.6.18.jar"
    SVC_SHA512=c07e9d593c3092aa05ecc8f666a19ab547ee0b0278f18b019fce6af7878f11a6e6c3c1408a7e124c96644ada2528f2f947720ac68795a7feec4e03107bb6a2cb
    LIB_URL="https://cdn.modrinth.com/data/qUJFGi0e/versions/vc6eniKD/gemini_live_lib-2.6.0-forge%2B1.20.1.jar"
    LIB_SHA512=217806466ef8f9176a370fa661660a74470fc67cdded0ddda45d3c862131321b6a2cc661298b9fefca8d4b6abbf4e98407735c9a1be35dd33c0e3dcd5074081e
    ;;
*) usage ;;
esac

DIR="$BASE/$TARGET"
SRV="$DIR/server"
DL="$BASE/downloads"
LOGS="$DIR/logs"
FIFO="$SRV/console.fifo"
VENV="$BASE/venv"
MOD_JAR="${LVT_MOD_JAR:-$ROOT/versions/$MC-$LOADER/build/libs/live_voice_translate-0.1.0-$LOADER+$MC.jar}"
JAVA_BIN="${JAVA_HOME:+$JAVA_HOME/bin/}java"

die() { echo "error: $*" >&2; exit 1; }

fetch() { # url file algo hash
    local url="$1" out="$2" algo="$3" want="$4"
    if [ ! -f "$out" ] || [ "$("${algo}sum" "$out" | cut -d' ' -f1)" != "$want" ]; then
        echo "  downloading $(basename "$out")"
        curl -fsSL -A "lvt-offline-test" -o "$out.part" "$url"
        [ "$("${algo}sum" "$out.part" | cut -d' ' -f1)" = "$want" ] || { rm -f "$out.part"; die "checksum mismatch for $url"; }
        mv "$out.part" "$out"
    fi
}

java_ok() {
    local v
    v=$("$JAVA_BIN" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)
    [ -n "$v" ] && [ "$v" -ge 21 ] || die "Java 21+ needed (found '${v:-none}' at $JAVA_BIN); set JAVA_HOME"
}

# Processes started from this target's folder (server and clients), found by their own command line.
our_pids() {
    local p
    for p in $(pgrep -x java 2>/dev/null || true); do
        tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null | grep -qF -- "$DIR/" && echo "$p"
    done
    return 0
}

server_running() { [ -f "$SRV/server.pid" ] && kill -0 "$(cat "$SRV/server.pid")" 2>/dev/null; }

setup() {
    [ "${1:-}" = "--accept-eula" ] || die "run 'setup --accept-eula' to accept the Minecraft EULA (https://aka.ms/MinecraftEULA)"
    java_ok
    command -v curl >/dev/null || die "curl is needed"
    mkdir -p "$DL" "$SRV/mods" "$LOGS" "$SRV/config/voicechat"
    echo "[$TARGET] downloads (checksums pinned)"
    fetch "$INSTALLER_URL" "$DL/$(basename "$INSTALLER_URL")" sha256 "$INSTALLER_SHA256"
    fetch "$SVC_URL" "$DL/$(basename "$SVC_URL")" sha512 "$SVC_SHA512"
    fetch "$LIB_URL" "$DL/$(basename "${LIB_URL//%2B/+}")" sha512 "$LIB_SHA512"
    if [ ! -f "$SRV/run.sh" ]; then
        echo "[$TARGET] installing the $LOADER server"
        (cd "$SRV" && "$JAVA_BIN" -jar "$DL/$(basename "$INSTALLER_URL")" --installServer > "$LOGS/install.log" 2>&1) \
            || die "server install failed, see $LOGS/install.log"
    fi
    echo "eula=true" > "$SRV/eula.txt"
    # Loopback only, offline mode, small flat creative world.
    cat > "$SRV/server.properties" <<EOF
server-ip=127.0.0.1
server-port=$PORT
online-mode=false
enforce-secure-profile=false
enable-query=false
enable-rcon=false
motd=Live Voice Chat Translate offline test (127.0.0.1)
level-type=minecraft\:flat
gamemode=creative
force-gamemode=true
difficulty=peaceful
spawn-protection=0
view-distance=4
simulation-distance=4
EOF
    # Simple Voice Chat's UDP port binds to all interfaces by default; keep it on loopback.
    cat > "$SRV/config/voicechat/voicechat-server.properties" <<EOF
port=$VOICE_PORT
bind_address=127.0.0.1
voice_host=
EOF
    printf -- '-Xmx2G\n' > "$SRV/user_jvm_args.txt"
    rm -f "$SRV"/mods/*.jar
    cp "$DL/$(basename "$SVC_URL")" "$DL/$(basename "${LIB_URL//%2B/+}")" "$SRV/mods/"
    if [ ! -x "$VENV/bin/portablemc" ]; then
        echo "[$TARGET] installing portablemc (client launcher) into $VENV"
        python3 -m venv "$VENV" && "$VENV/bin/pip" install -q "portablemc==5.0.6"
    fi
    echo "[$TARGET] ready in $DIR. Build the mod (./gradlew buildReleaseTargets) and run: $0 $TARGET start"
}

install_mod() { # dest_mods_dir with_mod
    local mods="$1" with="$2"
    [ -f "$MOD_JAR" ] || die "mod jar not found: $MOD_JAR (build it, or set LVT_MOD_JAR)"
    mkdir -p "$mods"; rm -f "$mods"/*.jar
    cp "$DL/$(basename "$SVC_URL")" "$mods/"
    if [ "$with" = yes ]; then
        cp "$DL/$(basename "${LIB_URL//%2B/+}")" "$mods/"
        cp "$MOD_JAR" "$mods/"
    fi
}

server() {
    [ -f "$SRV/run.sh" ] || die "run '$0 $TARGET setup --accept-eula' first"
    java_ok
    if server_running; then echo "[$TARGET] server already running"; return; fi
    install_mod "$SRV/mods" yes
    echo "[$TARGET] mod jar: $(sha256sum "$MOD_JAR" | cut -c1-64)  $(basename "$MOD_JAR")"
    rm -f "$FIFO"; mkfifo "$FIFO"
    local java; java="$(command -v "$JAVA_BIN")"
    # Keep the console pipe open so the server never sees end of input.
    (setsid bash -c "echo \$\$ > '$SRV/console.pid'; exec 3>'$FIFO'; exec sleep infinity" >/dev/null 2>&1 &)
    (cd "$SRV" && setsid bash -c "echo \$\$ > server.pid; exec '$java' @user_jvm_args.txt ${LVT_SERVER_JVM_ARGS:-} @$ARGS_FILE nogui < '$FIFO' > '$LOGS/server.out' 2>&1" &)
    echo -n "[$TARGET] starting server on 127.0.0.1:$PORT "
    for _ in $(seq 1 120); do
        grep -q "Done (" "$SRV/logs/latest.log" 2>/dev/null && [ "$SRV/logs/latest.log" -nt "$FIFO" ] && break
        server_running || die "server exited, see $LOGS/server.out"
        echo -n "."; sleep 2
    done
    echo " up"
    grep -E "\[Consent\]" "$SRV/logs/latest.log" | sed 's/.*\]: /  /' || true
    if command -v ss >/dev/null; then
        echo "  listening: $(ss -Hltnu 2>/dev/null | awk -v a=":$PORT|:$VOICE_PORT" '$5 ~ a {print $1" "$5}' | sort -u | tr '\n' ' ')"
    fi
}

client() { # name [--without-mod]
    local name="$1" with=yes sub
    [ "${2:-}" = "--without-mod" ] && with=no
    [ -x "$VENV/bin/portablemc" ] || die "run '$0 $TARGET setup --accept-eula' first"
    sub="client-$name"; [ "$with" = no ] && sub="client-$name-nomod"
    local mc="$DIR/$sub"
    install_mod "$mc/mods" "$with"
    [ -f "$mc/options.txt" ] || printf 'skipMultiplayerWarning:true\njoinedFirstServer:true\nonboardAccessibility:false\npauseOnLostFocus:false\n' > "$mc/options.txt"
    local jvm=() a
    for a in ${LVT_CLIENT_JVM_ARGS:-}; do jvm+=("--jvm-arg=$a"); done
    echo "[$TARGET] client $name ($([ "$with" = yes ] && echo "with the mod" || echo "WITHOUT the mod"), offline profile) -> $LOGS/$sub.log"
    (setsid env -u GEMINI_API_KEY "$VENV/bin/portablemc" --main-dir "$PMC_MAIN" start --mc-dir "$mc" "$PMC_VERSION" \
        -u "$name" --join-server 127.0.0.1 --join-server-port "$PORT" ${LVT_CLIENT_ARGS:-} "${jvm[@]}" \
        > "$LOGS/$sub.log" 2>&1 &)
}

stop() {
    local p
    for p in $(our_pids); do
        [ -f "$SRV/server.pid" ] && [ "$p" = "$(cat "$SRV/server.pid")" ] && continue
        tr '\0' ' ' < "/proc/$p/cmdline" 2>/dev/null | grep -qF -- "$DIR/client-" || continue
        kill "$p" 2>/dev/null && echo "[$TARGET] stopped client pid $p"
    done
    if server_running; then
        echo stop > "$FIFO"
        for _ in $(seq 1 60); do server_running || break; sleep 1; done
        server_running && kill "$(cat "$SRV/server.pid")"
        echo "[$TARGET] server stopped"
    fi
    [ -f "$SRV/console.pid" ] && kill "$(cat "$SRV/console.pid")" 2>/dev/null || true
    rm -f "$SRV/server.pid" "$SRV/console.pid" "$FIFO"
}

case "$CMD" in
setup) setup "$@" ;;
server) server ;;
client) [ $# -ge 1 ] || usage; client "$@" ;;
start)
    server
    client Listener
    sleep 20
    if [ "${1:-}" = "--speaker-without-mod" ]; then client Speaker --without-mod; else client Speaker; fi
    cat <<EOF
[$TARGET] Both clients are joining 127.0.0.1:$PORT (they share this machine's microphone).
  Listener: finish the mod setup, enter your Gemini key, switch translation on.
  Speaker:  Mods > Live Voice Chat Translate > Config > My voice (optional), press V for voice chat.
  Expected: voice chat works, nobody is translated (offline-mode server), no Gemini session.
  Server console: $0 $TARGET cmd "tp Speaker Listener"     Stop: $0 $TARGET stop
EOF
    ;;
cmd) server_running || die "server not running"; echo "$*" > "$FIFO" ;;
stop) stop ;;
status)
    server_running && echo "[$TARGET] server running (pid $(cat "$SRV/server.pid"))" || echo "[$TARGET] server not running"
    for p in $(our_pids); do echo "  java pid $p"; done ;;
*) usage ;;
esac
