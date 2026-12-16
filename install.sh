#!/usr/bin/env bash
# Kronicle Harness Installer (macOS & Linux)
# Installs Kronicle into ~/.kronicle (never modifying ~/.kompile).
set -euo pipefail

GITHUB_REPO="${KRONICLE_GITHUB_REPO:-GetKompile/Kronicle}"
INSTALL_DIR="${KRONICLE_INSTALL_DIR:-$HOME/.kronicle}"
BASE_URL="${KRONICLE_BASE_URL:-https://github.com/${GITHUB_REPO}/releases/latest/download}"

echo "==> Installing Kronicle Harness into ${INSTALL_DIR}"
mkdir -p "${INSTALL_DIR}"
TMP_DIR="$(mktemp -d)"
trap 'rm -rf "${TMP_DIR}"' EXIT

ASSET="kronicle-harness-any.zip"
if [[ "${BASE_URL}" == file://* ]]; then
    cp "${BASE_URL#file://}/${ASSET}" "${TMP_DIR}/${ASSET}"
    cp "${BASE_URL#file://}/${ASSET}.sha256" "${TMP_DIR}/${ASSET}.sha256"
else
    curl -fsSL -o "${TMP_DIR}/${ASSET}" "${BASE_URL}/${ASSET}"
    curl -fsSL -o "${TMP_DIR}/${ASSET}.sha256" "${BASE_URL}/${ASSET}.sha256"
fi

(cd "${TMP_DIR}" && sha256sum -c "${ASSET}.sha256")
python3 - "${TMP_DIR}/${ASSET}" "${INSTALL_DIR}" <<'PY'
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
            raise SystemExit(f"unsafe archive entry: {info.filename}")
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

echo "==> Installed! Add ${INSTALL_DIR}/bin to your PATH and run: kronicle doctor"
