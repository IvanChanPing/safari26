#!/usr/bin/env python3
"""Purpose: open a real app URL without remote-shell query splitting.
Invocation: parity/uitest, PACKAGE URL TIMEOUT_SECONDS.
Contract: AOSP adb_shell joins arguments without escaping; shlex.quote protects
the Android mksh argument layer. The activity/package filter stays explicit.
Verification: POSIX token roundtrip with ampersands/quotes; actual CI launch logs.
"""
import shlex
import subprocess
import sys


def command(package, url):
    """Build argv for the documented ADB remote-shell boundary.
    Invocation: main/tests. Contract: quote only remote shell values, not the
    entire command. Verification: join/split roundtrip matches original URL.
    """
    return ["adb", "shell", "am", "start", "-W", "-a", "android.intent.action.VIEW",
            "-d", shlex.quote(url), "-p", shlex.quote(package)]


if __name__ == "__main__":
    package, url, seconds = sys.argv[1:]
    raise SystemExit(subprocess.run(command(package, url), timeout=int(seconds)).returncode)
