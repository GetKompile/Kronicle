#!/usr/bin/env bash
# Build the self-contained portable JVM distribution for Kronicle Harness.
# Bundles Kompile's public cli-harness-any runtime, Kronicle MCP server + deps,
# recorder role/skills, Kompile-themed zero-Angular web panels, and Obsidian plugin.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VERSION=""
OUTPUT_DIR="${ROOT}/target/dist"
KOMPILE_VERSION="${KRONICLE_KOMPILE_VERSION:-0.1.0-rc.3}"
KOMPILE_REPO="${KRONICLE_KOMPILE_REPO:-GetKompile/kompile}"
KOMPILE_ZIP=""
KOMPILE_HOME="${KRONICLE_KOMPILE_HOME:-}"
NO_BUNDLE_KOMPILE=false
SKIP_TESTS=false
SKIP_FRONTEND=false
SKIP_MAVEN=false

usage() {
    cat <<'USAGE'
Usage: ./build-dist.sh [any|harness-any] [OPTIONS]

Options:
  --version VERSION          Version embedded in archives and VERSION metadata (default: pom.xml version)
  --output-dir DIR           Output directory for archives and .sha256 files (default: target/dist)
  --kompile-version VERSION  Public GetKompile/kompile release version to bundle (default: 0.1.0-rc.3)
  --kompile-zip PATH         Use a pre-downloaded kompile-dist-*-cli-harness-any.zip instead of downloading
  --kompile-home DIR         Do not bundle Kompile: build for installed Kompile at DIR (e.g. ~/.kompile)
  --no-bundle-kompile        Build portable Kronicle archive without bundling runtime/kompile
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
        --kompile-version) KOMPILE_VERSION="${2:?--kompile-version requires a value}"; shift 2 ;;
        --kompile-version=*) KOMPILE_VERSION="${1#*=}"; shift ;;
        --kompile-zip) KOMPILE_ZIP="${2:?--kompile-zip requires a value}"; shift 2 ;;
        --kompile-zip=*) KOMPILE_ZIP="${1#*=}"; shift ;;
        --kompile-home) KOMPILE_HOME="${2:?--kompile-home requires a value}"; shift 2 ;;
        --kompile-home=*) KOMPILE_HOME="${1#*=}"; shift ;;
        --no-bundle-kompile) NO_BUNDLE_KOMPILE=true; shift ;;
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

if [[ ! "${VERSION}" =~ ^[A-Za-z0-9][A-Za-z0-9._-]*$ ]]; then
    echo "error: invalid version: ${VERSION}" >&2
    exit 2
fi

BUNDLE_KOMPILE=true
if [ "${NO_BUNDLE_KOMPILE}" = "true" ] || [ -n "${KOMPILE_HOME}" ]; then
    BUNDLE_KOMPILE=false
fi

if [ "${BUNDLE_KOMPILE}" = "true" ]; then
    echo "==> Building self-contained Kronicle Harness version=${VERSION} (bundling Kompile ${KOMPILE_VERSION})"
    if [ -z "${KOMPILE_ZIP}" ]; then
        CACHE_DIR="${KRONICLE_BUILD_CACHE_DIR:-${RUNNER_TEMP:-${HOME}/.cache/kronicle-build}/kompile}"
        mkdir -p "${CACHE_DIR}"
        KOMPILE_ASSET="kompile-dist-${KOMPILE_VERSION}-cli-harness-any.zip"
        KOMPILE_ZIP="${CACHE_DIR}/${KOMPILE_ASSET}"
        KOMPILE_SHA="${KOMPILE_ZIP}.sha256"
        KOMPILE_URL="https://github.com/${KOMPILE_REPO}/releases/download/v${KOMPILE_VERSION}/${KOMPILE_ASSET}"
        if [ ! -f "${KOMPILE_ZIP}" ] || [ ! -f "${KOMPILE_SHA}" ]; then
            echo "==> Downloading public Kompile runtime ${KOMPILE_ASSET}..."
            curl -fsSL -o "${KOMPILE_ZIP}.part" "${KOMPILE_URL}"
            curl -fsSL -o "${KOMPILE_SHA}.part" "${KOMPILE_URL}.sha256"
            mv "${KOMPILE_ZIP}.part" "${KOMPILE_ZIP}"
            mv "${KOMPILE_SHA}.part" "${KOMPILE_SHA}"
        fi
        (cd "${CACHE_DIR}" && sha256sum -c "$(basename "${KOMPILE_SHA}")")
    elif [ ! -f "${KOMPILE_ZIP}" ]; then
        echo "error: --kompile-zip not found: ${KOMPILE_ZIP}" >&2
        exit 1
    fi
else
    echo "==> Building Kronicle Harness version=${VERSION} (unbundled Kompile mode)"
fi

if [ "${SKIP_FRONTEND}" != "true" ]; then
    if [ ! -d "${ROOT}/frontend/node_modules" ] || [ "${CI:-}" = "true" ]; then
        npm --prefix "${ROOT}/frontend" ci --no-audit --no-fund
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

if [ "${BUNDLE_KOMPILE}" = "true" ]; then
    mkdir -p "${STAGE_ROOT}/runtime/kompile"
    python3 - "${KOMPILE_ZIP}" "${STAGE_ROOT}/runtime/kompile" <<'PY'
import os, sys, zipfile
from pathlib import Path
src, dst = Path(sys.argv[1]), Path(sys.argv[2]).resolve()
with zipfile.ZipFile(src) as zf:
    names = [i.filename for i in zf.infolist() if i.filename.strip('/')]
    prefix = names[0].split('/')[0] + '/' if names and all(n.startswith(names[0].split('/')[0] + '/') for n in names) else ''
    for info in zf.infolist():
        rel = info.filename[len(prefix):] if prefix and info.filename.startswith(prefix) else info.filename
        if not rel:
            continue
        target = (dst / rel).resolve()
        if not str(target).startswith(str(dst)):
            raise SystemExit(f"error: blocked unsafe kompile zip entry: {info.filename}")
        if info.is_dir():
            target.mkdir(parents=True, exist_ok=True)
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            with zf.open(info) as rf, open(target, "wb") as wf:
                wf.write(rf.read())
            mode = (info.external_attr >> 16) & 0o777
            if mode:
                os.chmod(target, mode)
PY
fi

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
PANELS_ZIP="${OUTPUT_DIR}/kronicle-brain-panels.zip"
OBSIDIAN_ZIP="${OUTPUT_DIR}/kronicle-obsidian-bridge.zip"
OUT_JAR="${OUTPUT_DIR}/kronicle-mcp-server.jar"
rm -f "${MAIN_ZIP}" "${LATEST_ZIP}" "${PANELS_ZIP}" "${OBSIDIAN_ZIP}" "${OUT_JAR}" "${OUTPUT_DIR}"/*.sha256

python3 - "${STAGE_PARENT}" "${BASE}" "${MAIN_ZIP}" "${PANELS_DIST}" "${PANELS_ZIP}" "${ROOT}/integrations/obsidian/kronicle-obsidian-bridge" "${OBSIDIAN_ZIP}" <<'PY'
import os, sys, zipfile
from pathlib import Path

stage_parent, base, main_zip, panels_dist, panels_zip, obs_dir, obs_zip = sys.argv[1:8]

def zip_dir(src_root: Path, out_zip: str, prefix: str = "") -> None:
    with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for p in sorted(src_root.rglob("*")):
            if p.is_dir():
                continue
            rel = p.relative_to(src_root).as_posix()
            arc = f"{prefix}/{rel}" if prefix else rel
            info = zipfile.ZipInfo(arc, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            mode = 0o755 if os.access(p, os.X_OK) else 0o644
            info.external_attr = (mode & 0xFFFF) << 16
            zf.writestr(info, p.read_bytes())

zip_dir(Path(stage_parent) / base, main_zip, base)
zip_dir(Path(panels_dist), panels_zip)
zip_dir(Path(obs_dir), obs_zip, "kronicle-obsidian-bridge")
PY

cp "${MAIN_ZIP}" "${LATEST_ZIP}"
cp "${LAUNCHER_JAR}" "${OUT_JAR}"
rm -rf "${STAGE_PARENT}"

(
    cd "${OUTPUT_DIR}"
    for f in "${BASE}.zip" "kronicle-harness-any.zip" "kronicle-brain-panels.zip" "kronicle-obsidian-bridge.zip" "kronicle-mcp-server.jar"; do
        sha256sum "${f}" > "${f}.sha256"
    done
)

VERIFY_ARGS=("${MAIN_ZIP}")
if [ "${BUNDLE_KOMPILE}" != "true" ]; then
    VERIFY_ARGS+=(--no-bundled-kompile)
fi
python3 "${ROOT}/tools/release/verify-dist-any.py" "${VERIFY_ARGS[@]}"
echo "==> Built Kronicle Harness distribution in ${OUTPUT_DIR}"
ls -lh "${OUTPUT_DIR}"
