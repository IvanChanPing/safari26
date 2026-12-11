#!/usr/bin/env python3
"""Purpose: verify the immutable stock-first publication before app compilation.
Invocation: engine-parity.yml after downloading the exact overlay CI artifact.
Contract: validate stock pin, all parity rows, Maven file hash and every ARM64
native hash; no normalization or stock/profile edits. Print validated coordinate.
Verification: exercised against the real retained CI48863374851 publication.
"""
import hashlib
import json
from pathlib import Path
import re
import shutil
import sys
import zipfile


def prepare(root, evidence):
    """Purpose: bind app dependencies and APK verification to one producer result.
    Invocation: CLI below. Contract: reject missing/skipped parity, foreign module,
    changed Maven bytes or any non-ARM64 library before starting Gradle.
    Verification: output receipt retains the actual producer hashes unchanged.
    """
    receipt = json.loads((root / "candidate.overlay.json").read_text())
    assert receipt["stock_sha256"] == "5ce783e36c790be586759716aa1813050b786710875a880bc2d3e0af4a18ee91"
    assert receipt["abi"] == "arm64-v8a"
    rows = json.loads((root / "parity.json").read_text())["rows"]
    assert {r[0] for r in rows} == {"permissions", "omni-files", "locales", "prefs", "java-api", "native-libs", "native-exports", "other-files"}
    assert all(r[3] in ("SAME", "DIFF") and r[4] == 0 for r in rows)
    coordinate = (root / "maven/coordinate.txt").read_text().strip()
    assert re.fullmatch(r"org\.mozilla\.geckoview:geckoview-default-omni:162\.0\.stock-overlay-[0-9a-f]{12}", coordinate)
    group, artifact, version = coordinate.split(":")
    base = root / "maven" / group.replace(".", "/") / artifact / version
    aar = base / (artifact + "-" + version + ".aar")
    actual = hashlib.sha256(aar.read_bytes()).hexdigest()
    assert actual == receipt["candidate_sha256"]
    model = json.loads(aar.with_suffix(".module").read_text())
    assert model["component"]["version"] == version
    assert all(f["sha256"] == actual for v in model["variants"] for f in v["files"])
    assert all({"group": group, "name": artifact, "version": version}
               in v.get("capabilities", []) for v in model["variants"])
    with zipfile.ZipFile(aar) as archive:
        native = {n: hashlib.sha256(archive.read(n)).hexdigest()
                  for n in archive.namelist() if n.startswith("jni/") and n.endswith(".so")}
    assert native == receipt["native_sha256"]
    assert len(native) == 15 and all(n.startswith("jni/arm64-v8a/") for n in native)
    evidence.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(root / "candidate.overlay.json", evidence / "normalization.json")
    shutil.copyfile(root / "parity.json", evidence / "engine-static-parity.json")
    assert json.loads((evidence / "normalization.json").read_text()) == receipt
    print(coordinate)


if __name__ == "__main__":
    prepare(Path(sys.argv[1]), Path(sys.argv[2]))
