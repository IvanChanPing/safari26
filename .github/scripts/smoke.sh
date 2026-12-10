#!/usr/bin/env bash
# Purpose: run the signed R8 APK through real page startup before a release is published.
# Invocation: build.yml's emulator-runner script; all checks stay within this one shell.
# Contract: stream logcat before install; allow at most 120 seconds for example.com's actual body in the UI.
# EXIT always collects evidence before the action kills the emulator; any missing evidence, page,
# app/content process or listed runtime error fails the job. All ADB calls have host deadlines.
# Verification: bash syntax/static workflow checks locally; actual emulator execution is GitHub-only.
set -euo pipefail
mkdir -p smoke

capture() {
  result=$?
  trap - EXIT
  set +e
  # smoke/steps.txt records the main body's exit status and each capture step's, so a failure names its step.
  printf 'main exit=%s\n' "$result" > smoke/steps.txt
  timeout 15s adb shell ps -A > smoke/processes.txt 2>&1; rc=$?; printf 'ps exit=%s\n' "$rc" >> smoke/steps.txt; [ "$rc" = 0 ] || result=1
  timeout 15s adb exec-out screencap -p > smoke/screen.png 2> smoke/screencap-error.txt; rc=$?; printf 'screencap exit=%s\n' "$rc" >> smoke/steps.txt; [ "$rc" = 0 ] || result=1
  # Build 186 (2026-12-10): the final dump stopped after about 1 s at a 4096-byte boundary (last entry 15:09:49 of a log
  # running to 15:10:06) while the emulator's lowmemorykiller was killing apps, and the job failed with no other fault.
  # One retry, as Mozilla's mozdevice retries getLogcat once for intermittent logcat failures (bugzilla 1156422).
  for try in 1 2; do
    timeout 15s adb logcat -d -v threadtime > smoke/logcat-final.txt 2>&1; rc=$?
    printf 'logcat-d try%s exit=%s\n' "$try" "$rc" >> smoke/steps.txt
    [ "$rc" = 0 ] && break
  done
  [ "$rc" = 0 ] || result=1
  if [ -n "${logcat_pid:-}" ]; then kill "$logcat_pid" 2>/dev/null; wait "$logcat_pid" 2>/dev/null; fi
  # Runtime errors count only from Safari26's own processes, found the way pidcat does it: `ps` plus ActivityManager
  # "Start proc <pid>:<package>" lines (catches processes that already died). Build 181 (2026-12-10) failed on the
  # emulator Settings app's own SliceDataConverter ClassNotFoundException (pid 1078 = com.android.settings).
  app_pids=" $( { sed -nE 's/.*Start proc ([0-9]+):com\.ivanchanping\.safari26[:/].*/\1/p' smoke/logcat*.txt; awk '$NF ~ /^com\.ivanchanping\.safari26(:|$)/ { print $2 }' smoke/processes.txt; } | sort -u | tr '\n' ' ')"
  printf '%s\n' "app pids:$app_pids" > smoke/app-pids.txt
  awk -v pids="$app_pids" 'index(pids, " " $3 " ") && /FATAL EXCEPTION|ClassNotFoundException|NoClassDefFoundError|NoSuchMethodError|NoSuchFieldError|AbstractMethodError|UnsatisfiedLinkError/ { print FILENAME ":" $0 }' smoke/logcat*.txt > smoke/runtime-errors.txt
  if test -s smoke/runtime-errors.txt; then result=1; fi
  if test -z "${app_pids// /}"; then result=1; fi
  test -s smoke/logcat-live.txt && test -s smoke/logcat-final.txt && test -s smoke/screen.png || result=1
  awk '$NF == "com.ivanchanping.safari26" { found=1 } END { exit !found }' smoke/processes.txt || result=1
  # Names verified in GeckoView 162's manifest; a GPU/crash helper alone is not a content process.
  awk '$NF ~ /^com\.ivanchanping\.safari26:(sandboxed_tab|isolatedTab|zygoteTab)_disable_art_image_/ { found=1 } END { exit !found }' smoke/processes.txt || result=1
  cat smoke/steps.txt
  printf 'smoke exit=%s\n' "$result" | tee smoke/result.txt
  exit "$result"
}
trap capture EXIT

adb logcat -v threadtime > smoke/logcat-live.txt 2>&1 &
logcat_pid=$!
timeout 60s adb install -r safari26-x86_64.apk
timeout 20s adb shell am start -W -a android.intent.action.VIEW -d https://example.com -p com.ivanchanping.safari26 > smoke/launch.txt
# Each iteration performs a real accessibility inspection; UIAutomator itself waits for UI idle.
# Delete the previous device dump so a failed inspection cannot reuse stale page evidence.
timeout 120s bash -c '
  while true; do
    timeout 5s adb shell rm -f /sdcard/safari26-smoke.xml || exit 1
    if timeout 15s adb shell uiautomator dump /sdcard/safari26-smoke.xml > smoke/uiautomator.txt 2>&1 && timeout 5s adb exec-out cat /sdcard/safari26-smoke.xml > smoke/ui.xml && grep -q "This domain is for use in documentation examples without needing permission" smoke/ui.xml; then exit 0; fi
  done
'
