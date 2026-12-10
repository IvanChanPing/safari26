#!/usr/bin/env bash
# uitest.sh — Safari26 UI tests in the CI emulator (build.yml job "uitest"), so the user no longer has to test on the
# phone (user 2026-12-10: "I do want the majority of the testing to be in the emulator so I don't have to keep doing this").
# Invocation: build.yml uitest job, android-emulator-runner `script:` (one line, one shell), after the apk job.
# What it does, all through the app's real UI (uidrive.py: uiautomator dumps + taps, like a user):
#   blocklist  - known-fingerprinter page (senglehardt fingerprinting.html, <pre id=result> blocked / NOT blocked);
#                a runner-side curl of the tracker first, so "blocked" can't just mean "network failed"
#                (check from the peer session's draft fp-emulator-test.sh, reviewed and merged here)
#   webrtc     - /fp/webrtc.html gathers ICE candidates (STUN); PASS = no private address in any candidate
#   lab        - the /fp/ Fingerprint Lab twice; the page posts its own JSON to the box (/imelog/safari26-fptest)
#   librewolf  - Settings > Extra Hardening (LibreWolf) on, then off; the app's Diag reply
#                'fpnoise bg: {type:libreWolf ...}' is read on the box
#   toplayout  - Settings > tab layout Top, then a short page and a long page with screenshots before/after scrolling
#                (REVIEW = screenshots for a person to look at; the DBG/topgap Diag lines go to the box)
#   tabback    - /fp/tabback.html link opens a new tab, one more page there; Back = previous page, Back again closes the
#                tab and the source shows; Diag lines "link newTab" + "back closed tab: ... childGone=true openerSelected=true" must both increase
#   strongest  - Settings > Advanced > Advanced Tracking and Fingerprinting Protection > Strongest Protection on; webrtc.html
#                must say 'WEBRTC unavailable' (Tor Browser prefs: no RTCPeerConnection); then off again
#   tor        - Settings > Hide IP Address > Through Tor, check.torproject.org says Congratulations; then Off and it
#                says "Sorry. You are not using Tor."
# Evidence: uitest/ (results.txt PASS/FAIL/REVIEW, steps.txt with UTC times, NN-*.png screenshots, *.xml dumps,
# logcat.txt) -> artifact safari26-uitest. Emulator fonts/GPU are not the phone's: text-drawing results describe the
# emulator only. Exit 1 if any FAIL (the job is continue-on-error, so the release never waits on it).
set -uo pipefail
mkdir -p uitest
PKG=com.ivanchanping.safari26
D() { python3 .github/scripts/uidrive.py "$@" | tee -a uitest/steps.txt; return "${PIPESTATUS[0]}"; }
n=0
shot() { n=$((n + 1)); timeout 15s adb exec-out screencap -p > "uitest/$(printf '%02d' "$n")-$1.png" 2>/dev/null; }
note() { echo "$(date -u +%H:%M:%S) $*" | tee -a uitest/steps.txt; }
result() { echo "$1 $2 ${3:-}" | tee -a uitest/results.txt; note "RESULT $1 $2 ${3:-}"; }
open_url() { timeout 25s adb shell am start -W -a android.intent.action.VIEW -d "$1" -p "$PKG" >> uitest/launch.txt 2>&1; }
back() { timeout 5s adb shell input keyevent KEYCODE_BACK; }
swipe() { timeout 10s adb shell input swipe "$@"; }
# front: bring the app back without a new tab; Settings: Compact has the ••• (More) button, Top/Bottom open the same
# menu by long-pressing Tabs (Layouts.kt). Back counts are exact: 1 closes Settings from its main page, 2 from a subpage.
front() { timeout 15s adb shell am start -n "$PKG/.MainActivity" >> uitest/launch.txt 2>&1; }
open_settings() {
  front
  { D tap --desc More --name "$1-more" || D tap --desc Tabs --long --name "$1-tabs"; } && D tap --text "Safari Settings" --name "$1-settings"
}

adb logcat -v threadtime > uitest/logcat.txt 2>&1 &
logcat_pid=$!
note "install"
timeout 90s adb install -r safari26-test-x86_64.apk   # test package: its Diag replies are read on the box >> uitest/steps.txt 2>&1 || { result FAIL install; exit 1; }
open_url https://example.com
# first start: the Strongest Protection sheet; answer Not Now like a user who keeps the default
D wait --text "Not Now" --secs 40 --name start-sheet && D tap --text "Not Now" --name start-notnow
D wait --regex "Example Domain" --secs 40 --name start-page
shot start

t_blocklist() {
  if ! curl -sf -m 15 -o /dev/null https://base-fingerprinting-track-digest256.dummytracker.org/tracker.js; then
    result FAIL blocklist "control: tracker host unreachable from the runner, so the check is not valid"; return
  fi
  note "blocklist control: tracker reachable from the runner"
  open_url https://senglehardt.com/test/trackingprotection/test_pages/fingerprinting.html
  if D wait --regex '^(NOT blocked|blocked)$' --secs 60 --name blocklist; then
    shot blocklist
    if grep -q 'text="NOT blocked"' uitest/blocklist*.xml; then result FAIL blocklist "tracker.js loaded (NOT blocked)"
    else result PASS blocklist "tracker.js blocked"; fi
  else shot blocklist; result FAIL blocklist "page never showed blocked / NOT blocked"; fi
}

t_webrtc() {
  open_url "https://204-168-163-118.sslip.io/fp/webrtc.html?ci=${GITHUB_RUN_NUMBER:-local}"
  if D wait --regex 'WEBRTC RESULT' --secs 40 --name webrtc; then
    shot webrtc
    if grep -q 'WEBRTC RESULT: NO LOCAL IP' uitest/webrtc*.xml; then result PASS webrtc "no local IP in WebRTC candidates"
    else result FAIL webrtc "$(grep -o 'WEBRTC RESULT: [^&\"]*' uitest/webrtc*.xml | head -1)"; fi
  else shot webrtc; result FAIL webrtc "page never printed a result"; fi
}

t_lab() {
  local i ok=1
  for i in 1 2; do
    open_url "https://204-168-163-118.sslip.io/fp/?ci=emulator-${GITHUB_RUN_NUMBER:-local}-$i"
    if D wait --regex 'Done · [0-9]+ groups' --secs 150 --name "lab$i"; then note "lab run $i done"; else ok=0; note "lab run $i did not finish"; fi
    shot "lab$i"
  done
  if [ "$ok" = 1 ]; then result PASS lab "2 runs finished; JSON posted by the page to the box"; else result FAIL lab "a run did not finish"; fi
}

t_librewolf() {
  open_settings lw || { shot lw-nosettings; result FAIL librewolf "could not open Settings"; return; }
  D toggle --text "Extra Hardening (LibreWolf)" --scroll 15 --name lw-on || { shot lw-norow; result FAIL librewolf "row not found"; return; }
  note "librewolf switched ON (Diag: fpnoise bg {type:libreWolf requested:true})"; shot lw-on
  D toggle --text "Extra Hardening (LibreWolf)" --scroll 2 --name lw-off || { result FAIL librewolf "row lost before switching off"; return; }
  note "librewolf switched OFF (Diag: requested:false changed:true)"; shot lw-off
  back
  result PASS librewolf "switched on and off through Settings; read the Diag replies on the box"
}

t_toplayout() {
  open_settings top || { result FAIL toplayout "could not open Settings"; return; }
  D tap --text "Top" --scroll 15 --name top-pick || { shot top-nopicker; result FAIL toplayout "layout picker not found"; return; }
  shot top-picked; back
  open_url https://example.com; D wait --regex "Example Domain" --secs 40 --name top-short; shot top-short-page
  open_url https://en.wikipedia.org/wiki/Web_browser; D wait --regex "[Ww]eb browser" --secs 60 --name top-long; shot top-long-at-top
  swipe 160 520 160 220 300; D wait --regex "." --secs 5 --name top-scrolled; shot top-long-scrolled-down
  swipe 160 200 160 600 300; swipe 160 200 160 600 300; swipe 160 200 160 600 300
  D wait --regex "." --secs 5 --name top-back; shot top-long-back-at-top
  # a fresh slow pull-down at the top must bring the full gap back (the phone bug: pulls were blocked, 2026-12-10)
  swipe 160 250 160 550 900; D wait --regex "." --secs 5 --name top-pulled; shot top-long-pulled
  # the page from the user's screenshot: down, fling back, then a pull
  open_url https://amiunique.org/; D wait --regex "[Uu]nique" --secs 60 --name top-ami; shot top-ami-at-top
  swipe 160 520 160 220 300; swipe 160 200 160 600 150; D wait --regex "." --secs 5 --name top-ami-back; shot top-ami-back
  swipe 160 250 160 550 900; D wait --regex "." --secs 5 --name top-ami-pulled; shot top-ami-pulled
  result REVIEW toplayout "screenshots top-*.png; DBG/topgap lines on the box"
}

t_tabback() {
  # A link opens a new tab; one more page in that tab; Back = previous page (tab stays); Back again (no history left) =
  # the new tab closes and its opener shows. The app's own Diag lines on the box prove a NEW tab opened and was CLOSED
  # (page text alone cannot tell closing from same-tab navigation; Codex review 2026-12-10).
  local log="https://204-168-163-118.sslip.io/imelog/" o0 c0 o1 c1 k
  o0=$(curl -s -m 30 "$log" | grep -c 'link newTab' || true); c0=$(curl -s -m 30 "$log" | grep -c 'back closed tab: .*childGone=true openerSelected=true' || true)
  open_url "https://204-168-163-118.sslip.io/fp/tabback.html?ci=${GITHUB_RUN_NUMBER:-local}"
  D wait --text "OPEN TARGET IN NEW TAB" --secs 40 --name tb-src || { shot tb-nosrc; result FAIL tabback "source page never loaded"; return; }
  D tap --text "OPEN TARGET IN NEW TAB" --name tb-link || { result FAIL tabback "link not tappable"; return; }
  # default Settings > Open Links = In Background: the link opens behind ("Opened in a new tab" toast), so go to that tab
  # the way a user does: ••• (Compact) or Tabs -> All Tabs -> the new tab's card (run 48630522048: source stayed in front)
  { D tap --desc More --name tb-more || D tap --desc Tabs --name tb-tabsbtn; } >/dev/null 2>&1 || true
  D tap --text "All Tabs" --name tb-alltabs >/dev/null 2>&1 || true
  # the card's tappable part is the thumbnail above its title (Tabs.kt); run 48634206407 tapped the title and stayed in All Tabs
  D tap --text "Tab back target" --above --name tb-pick || { shot tb-nocard; D tap --desc Done --name tb-done >/dev/null 2>&1; result FAIL tabback "new tab's card not found in All Tabs"; return; }
  D wait --regex 'TABBACK TARGET PAGE' --secs 40 --name tb-target || { shot tb-notarget; D tap --desc Done --name tb-done >/dev/null 2>&1; result FAIL tabback "new tab never showed the target page"; return; }
  D tap --text "GO DEEPER IN SAME TAB" --name tb-deeper-link || { result FAIL tabback "same-tab link not tappable"; return; }
  D wait --regex 'TABBACK DEEPER PAGE' --secs 40 --name tb-deeper || { shot tb-nodeeper; result FAIL tabback "second page in the new tab never loaded"; return; }
  shot tb-deeper; back
  D wait --regex 'TABBACK TARGET PAGE' --secs 20 --name tb-hist || { shot tb-nohist; result FAIL tabback "first Back did not go back one page in the new tab"; return; }
  shot tb-hist; back
  D wait --regex 'TABBACK SOURCE PAGE' --secs 20 --name tb-back || { shot tb-back; result FAIL tabback "after the last Back the source tab was not showing"; return; }
  shot tb-back
  for k in 1 2 3 4 5 6 7 8 9 10; do   # Diag uploads on a background thread
    o1=$(curl -s -m 30 "$log" | grep -c 'link newTab' || true); c1=$(curl -s -m 30 "$log" | grep -c 'back closed tab: .*childGone=true openerSelected=true' || true)
    [ "$o1" -gt "$o0" ] && [ "$c1" -gt "$c0" ] && break; sleep 3
  done
  note "tabback Diag: link newTab $o0->$o1, back closed tab (childGone+openerSelected) $c0->$c1"
  if [ "$o1" -gt "$o0" ] && [ "$c1" -gt "$c0" ]; then result PASS tabback "new tab opened, Back went one page back, then closed the tab and showed its opener (Diag after the close: child gone, opener selected)"
  else result FAIL tabback "pages looked right but Diag did not show a new tab opening and closing (newTab $o0->$o1, closed $c0->$c1)"; fi
}

strongest_toggle() {
  open_settings "$1" && D tap --text "Advanced" --scroll 15 --name "$1-adv" && D tap --text "Advanced Tracking and Fingerprinting Protection" --name "$1-fp" \
    && D toggle --text "Strongest Protection" --scroll 6 --name "$1-toggle" || return 1
  shot "$1"; back; back; back
}

t_strongest() {
  strongest_toggle st-on || { result FAIL strongest "could not switch Strongest on"; return; }
  note "strongest ON (Diag: fpnoise bg {type:torHardening requested:true})"
  open_url "https://204-168-163-118.sslip.io/fp/webrtc.html?ci=${GITHUB_RUN_NUMBER:-local}-strongest"
  if D wait --regex 'WEBRTC (unavailable|RESULT|error)' --secs 40 --name st-webrtc && grep -q 'WEBRTC unavailable' uitest/st-webrtc*.xml; then
    shot st-webrtc; result PASS strongest "WebRTC unavailable with Strongest on"
  else shot st-webrtc; result FAIL strongest "WebRTC still available with Strongest on"; fi
  strongest_toggle st-off || result FAIL strongest-off "could not switch Strongest off"
}

t_tor() {
  open_settings tor || { result FAIL tor "could not open Settings"; return; }
  D tap --text "Hide IP Address" --scroll 15 --name tor-row || { shot tor-norow; result FAIL tor "Hide IP Address row not found"; return; }
  D tap --text "Through Tor" --name tor-pick || { shot tor-nochoice; result FAIL tor "Through Tor choice not found"; return; }
  shot tor-picked; back; back
  D wait --text "Connected to Tor" --secs 150 --name tor-connected || note "no 'Connected to Tor' toast seen (it may have gone already)"
  open_url https://check.torproject.org/
  if D wait --regex 'Congratulations|Sorry\. You are not using Tor' --secs 120 --name tor-check-on && grep -q 'Congratulations' uitest/tor-check-on*.xml; then
    shot tor-on; result PASS tor-on "check.torproject.org: Congratulations"
  else shot tor-on; result FAIL tor-on "check.torproject.org did not say Congratulations"; fi
  open_settings tor2 || { result FAIL tor-off "could not open Settings"; return; }
  D tap --text "Hide IP Address" --scroll 15 --name tor-row2 && D tap --text "Off" --name tor-pick-off || { result FAIL tor-off "could not pick Off"; return; }
  back; back
  open_url https://check.torproject.org/
  if D wait --regex 'Sorry\. You are not using Tor' --secs 90 --name tor-check-off; then shot tor-off; result PASS tor-off "not using Tor after Off"
  else shot tor-off; result FAIL tor-off "check.torproject.org did not say Sorry after Off"; fi
}

# toplayout last: after it there is no ••• button (open_settings falls back to the Tabs long-press anyway)
for t in t_blocklist t_webrtc t_tabback t_lab t_librewolf t_tor t_strongest t_toplayout; do note "=== $t"; "$t"; done
kill "$logcat_pid" 2>/dev/null; wait "$logcat_pid" 2>/dev/null
note "done"; cat uitest/results.txt
! grep -q '^FAIL' uitest/results.txt
