#!/usr/bin/env python3
"""Purpose: read actual page results from retained Android accessibility dumps.
Invocation: parity runtime/uitest, ENGINE SAMPLE KIND XML_DIR PREFIX OUTPUT.
Contract: basic/screen/EME share extraction; write observed JSON before assertions
so failures retain evidence. No simulated browser request replaces a UI result.
Verification: fixture extraction checks and actual CI XML/JSON/screenshots.
"""
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


def extract(folder, prefix, engine, sample):
    """Select the newest matching actual UI result, never another engine/sample.
    Invocation: main. Contract: parse saved XML only; malformed/missing data fails.
    Verification: synthetic XML contract fixture and CI artifacts.
    """
    results = []
    for path in sorted(Path(folder).glob(prefix + "*.xml"), key=lambda p: p.stat().st_mtime_ns):
        for node in ET.parse(path).iter("node"):
            value = node.get("text", "")
            if value.startswith("PARITY_RESULT "):
                result = json.loads(value.removeprefix("PARITY_RESULT "))
                if result.get("engine") == engine and result.get("sample") == sample:
                    results.append(result)
    if not results:
        raise ValueError("No matching result in actual UI dump")
    return results[-1]


def main():
    """Validate the requested real UI result kind after retaining its raw JSON.
    Invocation: CLI. Contract: candidate geometry, Strongest state and encrypted
    decoding are separate assertions. Verification: extractor/CI evidence.
    """
    engine, sample, kind, folder, prefix, output = sys.argv[1:]
    result = extract(folder, prefix, engine, sample)
    Path(output).parent.mkdir(parents=True, exist_ok=True)
    Path(output).write_text(json.dumps(result, indent=2))
    print(json.dumps(result))
    if kind == "basic":
        assert all(result[name]["pass"] for name in ("webm", "mp4", "audio", "canvas", "dates")), result
    elif kind == "screen":
        assert result["webRTCDisabled"], "Strongest state was not observed on the real page"
    elif kind == "eme":
        assert result["harnessStatus"] == 0 and result["tests"], result
        assert all(test["status"] == 0 for test in result["tests"]), result
        assert result["time"] > 1 and result["width"] > 0, result
        if result["frameCallbacksAvailable"]:
            assert result["presentedFrames"] > 0, result
    else:
        raise ValueError("Unknown parity result kind")
    if kind in ("basic", "screen") and engine == "custom":
        assert result["screenPass"], result["screens"]


if __name__ == "__main__":
    main()
