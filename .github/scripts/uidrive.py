#!/usr/bin/env python3
"""uidrive.py — small UI driver for Safari26's CI emulator tests (.github/scripts/uitest.sh).

Purpose: drive the app's real UI the way a user does (user 2026-12-10: "the majority of the testing to be in the
emulator so I don't have to keep doing this"): find on-screen text or an accessibility label, tap it, scroll to it,
flip the switch on the same row, or wait for text. Every UI dump it reads is kept as uitest/<name>.xml (numbered
when it retries), so a failed step can be read afterwards.
Invocation: python3 .github/scripts/uidrive.py <tap|toggle|wait> (--text T | --desc D | --regex R)
            [--scroll N] [--secs S] [--long] --name STEP   (--long = long-press, e.g. the Tabs button's ••• menu)        exit 0 = done, 1 = not found / timed out.
Contract (read 2026-12-10 from the CI smoke dump smoke-0523094/art/ui.xml): `adb shell uiautomator dump` XML nodes
carry text, content-desc, clickable and bounds "[x1,y1][x2,y2]"; Compose Text -> text, Icon contentDescription ->
content-desc, and GeckoView exposes page text the same way. Taps = `adb shell input tap`, scrolling = `input swipe`.
Every adb call has a deadline. Verification: CI only (the box runs no emulator).
"""
import argparse
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

OUT = "uitest"
BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def adb(*args, t=20):
    try:
        return subprocess.run(["adb", *args], capture_output=True, timeout=t)
    except subprocess.TimeoutExpired:
        return None


def dump(name):
    """One UI dump saved as uitest/<name>.xml; None when uiautomator fails 3 times (e.g. the screen never idles)."""
    for _ in range(3):
        adb("shell", "rm", "-f", "/sdcard/uid.xml", t=5)
        r = adb("shell", "uiautomator", "dump", "/sdcard/uid.xml", t=25)
        if r is None or r.returncode != 0:
            continue
        c = adb("exec-out", "cat", "/sdcard/uid.xml", t=10)
        if c is None or c.returncode != 0 or not c.stdout.lstrip().startswith(b"<?xml"):
            continue
        with open(f"{OUT}/{name}.xml", "wb") as f:
            f.write(c.stdout)
        try:
            return ET.fromstring(c.stdout)
        except ET.ParseError:
            continue
    return None


def bounds(n):
    m = BOUNDS.match(n.get("bounds", ""))
    return tuple(int(v) for v in m.groups()) if m else None


def matches(n, a):
    if a.text is not None:
        return n.get("text", "") == a.text or n.get("content-desc", "") == a.text
    if a.desc is not None:
        return n.get("content-desc", "") == a.desc
    return bool(re.search(a.regex, n.get("text", "")) or re.search(a.regex, n.get("content-desc", "")))


def find(root, a):
    """First visible node (at least 4 px each way) that matches, with its bounds."""
    for n in root.iter("node"):
        b = bounds(n)
        if b and b[2] - b[0] >= 4 and b[3] - b[1] >= 4 and matches(n, a):
            return n, b
    return None


def screen(root):
    for n in root.iter("node"):
        b = bounds(n)
        if b:
            return b[2], b[3]
    return 320, 640


def tap(x, y, long=False):
    if long:   # long-press = a swipe that does not move
        adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "900", t=10)
    else:
        adb("shell", "input", "tap", str(x), str(y), t=10)


def swipe_up(root):
    w, h = screen(root)
    adb("shell", "input", "swipe", str(w // 2), str(int(h * 0.72)), str(w // 2), str(int(h * 0.32)), "400", t=10)


def locate(a):
    """Dump, find the target, scroll up to a.scroll times; returns (root, node, bounds) or None."""
    for i in range(a.scroll + 1):
        root = dump(a.name if i == 0 else f"{a.name}-{i}")
        if root is None:
            continue
        hit = find(root, a)
        if hit:
            return root, hit[0], hit[1]
        if i < a.scroll:
            swipe_up(root)
    return None


def main():
    p = argparse.ArgumentParser()
    p.add_argument("cmd", choices=["tap", "toggle", "wait"])
    g = p.add_mutually_exclusive_group(required=True)
    g.add_argument("--text")
    g.add_argument("--desc")
    g.add_argument("--regex")
    p.add_argument("--scroll", type=int, default=0)
    p.add_argument("--secs", type=int, default=30)
    p.add_argument("--long", action="store_true")
    # --above: tap the clickable node just above the label (a tab card's thumbnail sits over its title row)
    p.add_argument("--above", action="store_true")
    p.add_argument("--name", required=True)
    a = p.parse_args()
    what = a.text or a.desc or a.regex

    if a.cmd == "wait":
        end, i = time.time() + a.secs, 0
        while time.time() < end:
            root = dump(a.name if i == 0 else f"{a.name}-last")
            i += 1
            if root is not None and find(root, a):
                print(f"{a.name}: found {what!r}")
                return 0
        print(f"{a.name}: NOT found {what!r} within {a.secs}s")
        return 1

    hit = locate(a)
    if hit is None:
        print(f"{a.name}: NOT found {what!r} (scrolled {a.scroll}x)")
        return 1
    root, node, (x1, y1, x2, y2) = hit
    cy = (y1 + y2) // 2
    if a.cmd == "tap" and a.above:
        cx, best = (x1 + x2) // 2, None
        for n in root.iter("node"):
            b = bounds(n)
            if b and n.get("clickable") == "true" and b[0] <= cx <= b[2] and y1 - 60 <= b[3] <= y1 + 5:
                if best is None or (b[2] - b[0]) * (b[3] - b[1]) < (best[2] - best[0]) * (best[3] - best[1]):
                    best = b
        tx, ty = ((best[0] + best[2]) // 2, (best[1] + best[3]) // 2) if best else (cx, y1 - 40)
        tap(tx, ty)
        print(f"{a.name}: tapped above {what!r} at {tx},{ty} ({'clickable found' if best else 'fallback 40px above'})")
        return 0
    if a.cmd == "tap":
        tap((x1 + x2) // 2, cy, a.long)
        print(f"{a.name}: {'long-pressed' if a.long else 'tapped'} {what!r} at {(x1 + x2) // 2},{cy}")
        return 0
    # toggle: the clickable control to the right of the label on the same row (iosToggle in Settings.kt)
    best = None
    for n in root.iter("node"):
        b = bounds(n)
        if b and n.get("clickable") == "true" and b[0] >= x2 - 5 and b[1] <= cy <= b[3]:
            if best is None or (b[2] - b[0]) < (best[2] - best[0]):
                best = b
    w, _ = screen(root)
    tx, ty = ((best[0] + best[2]) // 2, (best[1] + best[3]) // 2) if best else (w - max(48, w // 7), cy)
    tap(tx, ty)
    print(f"{a.name}: toggled row {what!r} at {tx},{ty} ({'control found' if best else 'fallback position'})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
