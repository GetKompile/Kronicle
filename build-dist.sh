#!/usr/bin/env bash
# Build the portable JVM distribution for Kronicle Harness.
# Mirrors Krucible's packaging contract with isolated ~/.kronicle runtime layout.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VERSION=""
OUTPUT_DIR="${ROOT}/target/dist"
KOMPILE_HOME="${KRONICLE_KOMPILE_HOME:-}"
SKIP_TESTS=false
SKIP_FRONTEND=false
SKIP_MAVEN=false

usage() {
    cat <<'USAGE'
Usage: ./build-dist.sh [any|harness-any] [OPTIONS]

Options:
  --version VERSION          Version embedded in archive and VERSION metadata (default: pom.xml version)
  --output-dir DIR           Output directory for archives and .sha256 files (default: target/dist)
  --kompile-home DIR         Build for an already-installed Kompile at DIR (e.g. ~/.kompile)
  --skip-tests               Skip frontend and Maven unit tests
  --skip-frontend            Reuse built frontend/apps/kronicle-brain-panels/dist assets
  --skip-maven               Reuse built kronicle-mcp-server/target JARs
  -h, --help                 Show this help
USAGE
}

while [ "$#" -gt 0 ]; do
    case "$1" in
        any|harness-any|jbang) shift ;;
        --version) VERSION="${2:?--version requires a value}"; shift 2 ;;
        --version=*) VERSION="${1#*=}"; shift ;;
        --output-dir) OUTPUT_DIR="${2:?--output-dir requires a value}"; shift 2 ;;
        --output-dir=*) OUTPUT_DIR="${1#*=}"; shift ;;
        --kompile-home) KOMPILE_HOME="${2:?--kompile-home requires a value}"; shift 2 ;;
        --kompile-home=*) KOMPILE_HOME="${1#*=}"; shift ;;
        --skip-tests) SKIP_TESTS=true; shift ;;
        --skip-frontend) SKIP_FRONTEND=true; shift ;;
        --skip-maven) SKIP_MAVEN=true; shift ;;
        -h|--help) usage; exit 0 ;;
        *) echo "error: unsupported argument: $1" >&2; usage >&2; exit 2 ;;
    esac
done

if [ -z "${VERSION}" ]; then
    VERSION="$(python3 -c 'import xml.etree.ElementTree as ET, sys; root=ET.parse(sys.argv[1]).getroot(); ns={"m":"http://maven.apache.org/POM/4.0.0"}; print(root.findtext("m:version", namespaces=ns).strip())' "${ROOT}/pom.xml")"
fi

if [ "${SKIP_FRONTEND}" != "true" ]; then
    if [ ! -d "${ROOT}/frontend/node_modules" ] || [ "${CI:-}" = "true" ]; then
        npm --prefix "${ROOT}/frontend" install --no-audit --no-fund
    fi
    if [ "${SKIP_TESTS}" = "true" ]; then
        npm --prefix "${ROOT}/frontend" run build
    else
        npm --prefix "${ROOT}/frontend" test
    fi
fi

PANELS_DIST="${ROOT}/frontend/apps/kronicle-brain-panels/dist"
for req in "${PANELS_DIST}/index.html" "${PANELS_DIST}/main.js" "${PANELS_DIST}/styles.css"; do
    [ -f "${req}" ] || { echo "error: missing built web panel asset: ${req}" >&2; exit 1; }
done

if [ "${SKIP_MAVEN}" != "true" ]; then
    MVN_BIN="${MVN_BIN:-mvn}"
    if ! command -v "${MVN_BIN}" >/dev/null 2>&1 && [ -x "/home/agibsonccc/dev-apps/mvn/bin/mvn" ]; then
        MVN_BIN="/home/agibsonccc/dev-apps/mvn/bin/mvn"
    fi
    MVN_ARGS=(-B -ntp -pl kronicle-mcp-server -am package)
    [ "${SKIP_TESTS}" = "true" ] && MVN_ARGS+=(-DskipTests)
    (cd "${ROOT}" && "${MVN_BIN}" "${MVN_ARGS[@]}")
fi

shopt -s nullglob
candidates=("${ROOT}"/kronicle-mcp-server/target/kronicle-mcp-server-*.jar)
shopt -u nullglob
LAUNCHER_JAR=""
for c in "${candidates[@]}"; do
    case "$(basename "${c}")" in
        original-*|*-sources.jar|*-javadoc.jar|*-tests.jar) continue ;;
    esac
    LAUNCHER_JAR="${c}"
    break
done
[ -n "${LAUNCHER_JAR}" ] || { echo "error: missing built kronicle-mcp-server JAR" >&2; exit 1; }

BASE="kronicle-harness-${VERSION}-any"
STAGE_PARENT="${OUTPUT_DIR}/.staging"
STAGE_ROOT="${STAGE_PARENT}/${BASE}"
rm -rf "${STAGE_ROOT}"
mkdir -p "${OUTPUT_DIR}" \
    "${STAGE_ROOT}/bin" \
    "${STAGE_ROOT}/libexec" \
    "${STAGE_ROOT}/lib/deps" \
    "${STAGE_ROOT}/share/kronicle/harness/.kompile/roles" \
    "${STAGE_ROOT}/share/kronicle/harness/.kompile/skills" \
    "${STAGE_ROOT}/share/kronicle/harness/.web" \
    "${STAGE_ROOT}/share/kronicle/integrations/obsidian/kronicle-obsidian-bridge" \
    "${STAGE_ROOT}/share/kronicle/integrations/mcp-clients" \
    "${STAGE_ROOT}/share/kronicle/config" \
    "${STAGE_ROOT}/share/kronicle/spin"

cp "${ROOT}/kronicle-mcp-server/kronicle" "${STAGE_ROOT}/bin/kronicle"
cp "${ROOT}/kronicle-mcp-server/kronicle-server.cmd" "${STAGE_ROOT}/bin/kronicle-server.cmd"
cp "${ROOT}/kronicle-mcp-server/start-mcp-server.sh" "${STAGE_ROOT}/libexec/kronicle-server"
chmod +x "${STAGE_ROOT}/bin/kronicle" "${STAGE_ROOT}/libexec/kronicle-server"

cp "${LAUNCHER_JAR}" "${STAGE_ROOT}/lib/kronicle-mcp-server.jar"
cp "${ROOT}/kronicle-mcp-server/target/libs"/*.jar "${STAGE_ROOT}/lib/deps/"

printf '%s\n' "${VERSION}" > "${STAGE_ROOT}/share/kronicle/VERSION"
cp "${ROOT}/kronicle-mcp-server/src/main/spin/components.json" "${STAGE_ROOT}/share/kronicle/spin/components.json"
cp "${ROOT}/kronicle-mcp-server/src/main/harness/AGENTS.md" "${STAGE_ROOT}/share/kronicle/harness/AGENTS.md"
cp "${ROOT}/kronicle-mcp-server/src/main/harness/.mcp.json" "${STAGE_ROOT}/share/kronicle/harness/.mcp.json"
cp "${ROOT}/kronicle-mcp-server/src/main/harness/product-mcp.json" "${STAGE_ROOT}/share/kronicle/harness/product-mcp.json"
cp "${ROOT}/kronicle-mcp-server/src/main/harness/product-chat-policy.json" "${STAGE_ROOT}/share/kronicle/harness/product-chat-policy.json"
cp "${ROOT}/kronicle-mcp-server/src/main/harness/.kompile/roles/kronicle-recorder.md" "${STAGE_ROOT}/share/kronicle/harness/.kompile/roles/kronicle-recorder.md"
cp "${ROOT}/kronicle-mcp-server/src/main/harness/.kompile/skills"/kronicle-*.md "${STAGE_ROOT}/share/kronicle/harness/.kompile/skills/"
cp "${PANELS_DIST}/index.html" "${PANELS_DIST}/main.js" "${PANELS_DIST}/styles.css" "${STAGE_ROOT}/share/kronicle/harness/.web/"
cp -a "${ROOT}/integrations/obsidian/kronicle-obsidian-bridge/." "${STAGE_ROOT}/share/kronicle/integrations/obsidian/kronicle-obsidian-bridge/"
cp -a "${ROOT}/integrations/mcp-clients/." "${STAGE_ROOT}/share/kronicle/integrations/mcp-clients/"
cp "${ROOT}/kronicle-mcp-server/src/main/config"/*.json "${STAGE_ROOT}/share/kronicle/config/"

MAIN_ZIP="${OUTPUT_DIR}/${BASE}.zip"
LATEST_ZIP="${OUTPUT_DIR}/kronicle-harness-any.zip"
rm -f "${MAIN_ZIP}" "${LATEST_ZIP}" "${OUTPUT_DIR}"/*.sha256

python3 - "${STAGE_PARENT}" "${BASE}" "${MAIN_ZIP}" <<'PY'
import os, sys, zipfile
from pathlib import Path
stage_parent, base, main_zip = sys.argv[1:4]
root = Path(stage_parent) / base
with zipfile.ZipFile(main_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
    for p in sorted(root.rglob("*")):
        if p.is_dir():
            continue
        arc = f"{base}/{p.relative_to(root).as_posix()}"
        info = zipfile.ZipInfo(arc, date_time=(2026, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        mode = 0o755 if os.access(p, os.X_OK) else 0o644
        info.external_attr = (mode & 0xFFFF) << 16
        zf.writestr(info, p.read_bytes())
PY

cp "${MAIN_ZIP}" "${LATEST_ZIP}"
rm -rf "${STAGE_PARENT}"
(cd "${OUTPUT_DIR}" && sha256sum "${BASE}.zip" > "${BASE}.zip.sha256" && sha256sum "kronicle-harness-any.zip" > "kronicle-harness-any.zip.sha256")

python3 "${ROOT}/tools/release/verify-dist-any.py" "${MAIN_ZIP}"
echo "==> Built Kronicle Harness distribution in ${OUTPUT_DIR}"
