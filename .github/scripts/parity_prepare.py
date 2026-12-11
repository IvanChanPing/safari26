#!/usr/bin/env python3
"""Purpose: adapt the PGO omni container for Safari26's existing Java caret hook.

Invocation: engine-parity.yml after downloading the immutable full Maven artifact.
Contract: native libraries/classes and every decompressed omni entry remain identical.
Info-ZIP understands Gecko's optimized layout; reconcile names, lengths and CRCs
before repacking a standard ZIP. Preserve the original and update Maven checksums.
Verification: every output entry is read back and hashed; CI also checks APK libxul.
This changes container layout, as the existing caret hook already does for stock.
"""
import hashlib
import io
import json
from pathlib import Path
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
import zlib


def digest(data, algorithm="sha256"):
    return hashlib.new(algorithm, data).hexdigest()


def prepare(repo, evidence):
    """Normalize only the metadata-selected snapshot; abort before replacement on any mismatch."""
    metadata = list(repo.glob("org/mozilla/geckoview/geckoview-default-omni/*/maven-metadata.xml"))
    assert len(metadata) == 1, metadata
    root = ET.parse(metadata[0]).getroot()
    version = next(s.findtext("value") for s in root.findall("./versioning/snapshotVersions/snapshotVersion")
                   if s.findtext("extension") == "aar" and s.find("classifier") is None)
    aar = metadata[0].parent / ("geckoview-default-omni-" + version + ".aar")
    original = aar.read_bytes()
    assert digest(original) == "08b358eb7387f9d7cc726bcba70954cb0496350a0b0490e199f222b4d0763d5b"
    scratch = evidence / "normalization"
    scratch.mkdir(parents=True, exist_ok=True)
    omni = scratch / "input-omni.ja"
    with zipfile.ZipFile(io.BytesIO(original)) as archive:
        omni.write_bytes(archive.read("assets/omni.ja"))
    listing = subprocess.run(["unzip", "-v", str(omni)], capture_output=True, text=True)
    entries = {}
    for line in listing.stdout.splitlines():
        fields = line.split(None, 7)
        if len(fields) == 8 and fields[0].isdigit() and re.fullmatch("[0-9a-f]{8}", fields[6]):
            name = fields[7]
            assert not Path(name).is_absolute() and ".." not in Path(name).parts
            assert name not in entries
            entries[name] = (int(fields[0]), int(fields[6], 16))
    assert entries and listing.returncode in (0, 2), listing.stderr
    extracted = scratch / "entries"
    extracted.mkdir(exist_ok=True)
    extraction = subprocess.run(["unzip", "-o", "-qq", str(omni), "-d", str(extracted)], capture_output=True, text=True)
    assert extraction.returncode in (0, 2), extraction.stderr
    actual = {p.relative_to(extracted).as_posix() for p in extracted.rglob("*") if p.is_file()}
    assert actual == entries.keys()
    output = io.BytesIO()
    hashes = {}
    with zipfile.ZipFile(output, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, (size, crc) in entries.items():
            data = (extracted / name).read_bytes()
            assert len(data) == size and zlib.crc32(data) == crc, name
            hashes[name] = digest(data)
            archive.writestr(name, data)
    with zipfile.ZipFile(output) as archive:
        assert archive.testzip() is None
        assert {n: digest(archive.read(n)) for n in archive.namelist()} == hashes
    normalized = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(original)) as source, zipfile.ZipFile(normalized, "w") as target:
        for info in source.infolist():
            target.writestr(info, output.getvalue() if info.filename == "assets/omni.ja" else source.read(info))
    candidate = normalized.getvalue()
    with zipfile.ZipFile(io.BytesIO(original)) as source, zipfile.ZipFile(io.BytesIO(candidate)) as target:
        assert source.namelist() == target.namelist()
        assert all(source.read(n) == target.read(n) for n in source.namelist() if n != "assets/omni.ja")
        native = {n: digest(target.read(n)) for n in target.namelist() if n.startswith("jni/")}
    aar.with_suffix(".aar.original").write_bytes(original)
    aar.write_bytes(candidate)
    assert aar.read_bytes() == candidate
    module = aar.with_suffix(".module")
    model = json.loads(module.read_text())
    for variant in model["variants"]:
        for file in variant.get("files", []):
            if file["url"].endswith(".aar"):
                file.update(url=aar.name, size=len(candidate))
                for algorithm in ("sha512", "sha256", "sha1", "md5"):
                    file[algorithm] = digest(candidate, algorithm)
    module.write_text(json.dumps(model, indent=2) + "\n")
    for file in (aar, module):
        for algorithm in ("sha512", "sha256", "sha1", "md5"):
            sidecar = Path(str(file) + "." + algorithm)
            sidecar.write_text(digest(file.read_bytes(), algorithm))
            assert sidecar.read_text() == digest(file.read_bytes(), algorithm)
    receipt = {"input_sha256": digest(original), "normalized_sha256": digest(candidate),
               "entries": len(entries), "native_sha256": native, "coordinate":
               "org.mozilla.geckoview:geckoview-default-omni:" + root.findtext("version")}
    (evidence / "normalization.json").write_text(json.dumps(receipt, indent=2) + "\n")
    print(json.dumps(receipt, indent=2))


if __name__ == "__main__":
    prepare(Path(sys.argv[1]), Path(sys.argv[2]))
