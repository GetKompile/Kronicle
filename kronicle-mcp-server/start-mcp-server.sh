#!/usr/bin/env bash
# Standalone Kronicle MCP server launcher used by the dedicated `kronicle` harness.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MAIN="ai.kompile.kronicle.mcp.KronicleMcpServerApplication"

TRANSPORT="stdio"
PORT="0"
WORKSPACE="${KRONICLE_WORKSPACE:-$(pwd)}"
EXTRA_ARGS=()

while [ "$#" -gt 0 ]; do
    case "$1" in
        --transport) TRANSPORT="${2:?--transport requires a value}"; shift 2 ;;
        --transport=*) TRANSPORT="${1#*=}"; shift ;;
        --port) PORT="${2:?--port requires a value}"; shift 2 ;;
        --port=*) PORT="${1#*=}"; shift ;;
        --workspace) WORKSPACE="${2:?--workspace requires a value}"; shift 2 ;;
        --workspace=*) WORKSPACE="${1#*=}"; shift ;;
        --version) EXTRA_ARGS+=("--version"); shift ;;
        -h|--help)
            echo "Usage: kronicle server [--transport stdio|http] [--port PORT] [--workspace DIR] [--version]"
            exit 0
            ;;
        *) EXTRA_ARGS+=("$1"); shift ;;
    esac
done

JAVA_BIN="${KRONICLE_JAVA:-${JAVA_HOME:+$JAVA_HOME/bin/java}}"
JAVA_BIN="${JAVA_BIN:-java}"

resolve_classpath() {
    local dist_home="${KRONICLE_DIST_HOME:-}"
    if [ -n "$dist_home" ] && [ -f "$dist_home/lib/kronicle-mcp-server.jar" ]; then
        printf '%s:%s' "$dist_home/lib/kronicle-mcp-server.jar" "$dist_home/lib/deps/*"
        return 0
    fi
    if [ -f "$HERE/../lib/kronicle-mcp-server.jar" ]; then
        printf '%s:%s' "$HERE/../lib/kronicle-mcp-server.jar" "$HERE/../lib/deps/*"
        return 0
    fi
    shopt -s nullglob
    local jars=("$HERE"/target/kronicle-mcp-server-*.jar)
    shopt -u nullglob
    for j in "${jars[@]}"; do
        case "$(basename "$j")" in
            original-*|*-sources.jar|*-javadoc.jar|*-tests.jar) continue ;;
        esac
        printf '%s:%s' "$j" "$HERE/target/libs/*"
        return 0
    done
    echo "error: kronicle-mcp-server JAR not found; build with mvn package first" >&2
    return 1
}

CP="$(resolve_classpath)"
exec "$JAVA_BIN" -Dfile.encoding=UTF-8 -Djava.awt.headless=true -Duser.dir="$WORKSPACE" \
    -cp "$CP" "$MAIN" "--mcp.server.transport=$TRANSPORT" "--server.port=$PORT" "--workspace=$WORKSPACE" "${EXTRA_ARGS[@]}"
