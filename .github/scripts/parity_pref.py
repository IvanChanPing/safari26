#!/usr/bin/env python3
"""Purpose: inspect/change one existing boolean through GeckoView's real flags UI.
Invocation: PACKAGE PREF read|true|false CASE OUTPUT_JSON; parity_runtime.sh.
Contract: supported URL filter, visible value, physical select/Toggle, readback.
Never writes profile/preferences files or creates a missing preference. Every UI
snapshot is retained by uidrive; observations precede assertions in the receipt.
Verification: XML boundary fixtures and CI's actual about-config controls.
"""
import json
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import quote

import parity_launch
import uidrive


def observed(root, pref):
    """Read one unambiguous visible boolean on the uniquely filtered page.
    Invocation: actual dump readback. Contract: exact pref label and one boolean;
    reject missing/ambiguous state before deciding whether to tap anything.
    Verification: synthetic correct/missing/ambiguous XML fixtures, then CI.
    """
    nodes = []
    for node in root.iter("node"):
        bounds = uidrive.bounds(node)
        if bounds and bounds[2] - bounds[0] >= 4 and bounds[3] - bounds[1] >= 4:
            nodes.append(node)
    assert any(node.get("text") == pref for node in nodes), "Existing pref row absent"
    values = []
    for node in nodes:
        labels = {node.get("text", ""), node.get("content-desc", "")} & {"true", "false"}
        if labels:
            assert len(labels) == 1, "Ambiguous boolean node"
            values.append(labels.pop())
    assert len(values) == 1, "Expected one visible boolean value"
    return values[0]


def main():
    """Use the intended UI and preserve observed state before/after any change.
    Invocation: CLI. Contract: at most one toggle, then actual value readback;
    locked/missing/unsupported UI fails with retained screenshots/XML/receipt.
    Verification: actual CI actions; on-box checks do not claim Android use.
    """
    package, pref, desired, case, output = sys.argv[1:]
    assert desired in {"read", "true", "false"}
    assert re.fullmatch(r"[A-Za-z0-9._-]+", pref)
    assert re.fullmatch(r"[A-Za-z0-9_-]+", case)
    Path(uidrive.OUT).mkdir(exist_ok=True)
    target = Path(output)
    target.parent.mkdir(parents=True, exist_ok=True)
    receipt = {"pref": pref, "requested": desired}

    def save():
        target.write_text(json.dumps(receipt, indent=2))

    def action(command, text, suffix):
        subprocess.run([sys.executable, str(Path(__file__).with_name("uidrive.py")),
                        command, "--text", text, "--secs", "90", "--name", case + suffix],
                       check=True, timeout=180)

    save()
    url = "about:config?filter=" + quote("^" + re.escape(pref) + "$", safe="")
    subprocess.run(parity_launch.command(package, url), check=True, timeout=90)
    action("wait", pref, "-row")
    # Waiting for either value lets native delayed value setup finish first.
    subprocess.run([sys.executable, str(Path(__file__).with_name("uidrive.py")),
                    "wait", "--regex", "^(true|false)$", "--secs", "90",
                    "--name", case + "-value"], check=True, timeout=180)
    root = uidrive.dump(case + "-before")
    assert root is not None, "No actual preference UI dump"
    receipt["before"] = observed(root, pref)
    save()
    if desired != "read" and receipt["before"] != desired:
        action("tap", pref, "-select")
        action("tap", "Toggle", "-toggle")
        action("wait", desired, "-changed")
    root = uidrive.dump(case + "-after")
    assert root is not None, "No preference UI readback"
    receipt["after"] = observed(root, pref)
    save()
    assert receipt["after"] == (receipt["before"] if desired == "read" else desired), receipt
    print(json.dumps(receipt))


if __name__ == "__main__":
    main()
