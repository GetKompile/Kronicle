#!/usr/bin/env python3
"""Verify the staged Kronicle Harness portable distribution archive."""
import json
import sys
import zipfile
from pathlib import Path

REQUIRED = [
    "bin/kronicle",
    "libexec/kronicle-server",
    "lib/kronicle-mcp-server.jar",
    "share/kronicle/VERSION",
    "share/kronicle/spin/components.json",
    "share/kronicle/harness/AGENTS.md",
    "share/kronicle/harness/.mcp.json",
    "share/kronicle/harness/product-mcp.json",
    "share/kronicle/harness/product-chat-policy.json",
    "share/kronicle/harness/.kompile/roles/kronicle-recorder.md",
    "share/kronicle/harness/.web/index.html",
    "share/kronicle/harness/.web/main.js",
    "share/kronicle/harness/.web/styles.css",
    "share/kronicle/config/kronicle-profile.json",
    "share/kronicle/config/model-presets.json",
    "share/kronicle/config/nd4j-environment-config.json",
]


def main() -> int:
    if len(sys.argv) < 2:
        print("Usage: verify-dist-any.py <zip-path>", file=sys.stderr)
        return 2
    zip_path = Path(sys.argv[1])
    if not zip_path.is_file():
        print(f"error: archive not found: {zip_path}", file=sys.stderr)
        return 1

    with zipfile.ZipFile(zip_path) as zf:
        names = set(zf.namelist())
        top = next((n.split("/")[0] for n in names if "/" in n), "")
        missing = [r for r in REQUIRED if f"{top}/{r}" not in names]
        if missing:
            print(f"error: missing required entries in {zip_path.name}: {missing}", file=sys.stderr)
            return 1
        nd4j_cfg = json.loads(zf.read(f"{top}/share/kronicle/config/nd4j-environment-config.json").decode("utf-8"))
        if nd4j_cfg.get("optimizerFp16") is not False:
            print("error: nd4j-environment-config.json must set optimizerFp16=false", file=sys.stderr)
            return 1
        bad = zf.testzip()
        if bad is not None:
            print(f"error: corrupt entry {bad}", file=sys.stderr)
            return 1

    print(f"verified: {zip_path.name} ({len(names)} entries, all required Kronicle spin assets present)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
