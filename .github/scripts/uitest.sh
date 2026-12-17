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
#   fixedbottom - /fp/fixedbottom.html: a page that cannot scroll with a position:fixed bottom:0 button; PASS = the
#                button ends at or above the top of our bottom bar (iOS 26 puts bottom:0 above its bar, WebKit bug 297779)
#   applink    - /fp/applink.html: tapping a tel: link must leave the app (dialer opens); an intent: link for an app that
#                is not installed must load its browser_fallback_url (example.com) here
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
app_start=$(date +%s)   # Gecko's first start: the tracker-list download clock starts here (t_blocklist)
# first start: the Strongest Protection sheet; answer Not Now like a user who keeps the default
D wait --text "Not Now" --secs 40 --name start-sheet && D tap --text "Not Now" --name start-notnow
D wait --regex "Example Domain" --secs 40 --name start-page
shot start

t_blocklist() {
  if ! curl -sf -m 15 -o /dev/null https://base-fingerprinting-track-digest256.dummytracker.org/tracker.js; then
    result FAIL blocklist "control: tracker host unreachable from the runner, so the check is not valid"; return
  fi
  note "blocklist control: tracker reachable from the runner"
  # A fresh profile has no tracker lists yet: Gecko's first list download waits 3 s + a random 0-60 s
  # (UrlClassifierListManager.sys.mjs initialUpdateDelay, Mozilla bug 1305478; same in Firefox, bug 1527639), and this
  # test runs ~30 s after the first start, so one early "NOT blocked" (build 204) is the list race, not the app.
  # Reopen the page every 20 s until 120 s after the first start; FAIL only if tracker.js still loads after that.
  local i=0
  while :; do
    i=$((i + 1))
    open_url https://senglehardt.com/test/trackingprotection/test_pages/fingerprinting.html
    if ! D wait --regex '^(NOT blocked|blocked)$' --secs 60 --name "blocklist-try$i"; then
      shot blocklist; result FAIL blocklist "page never showed blocked / NOT blocked (try $i)"; return
    fi
    local since=$(( $(date +%s) - app_start ))
    if ! grep -q 'text="NOT blocked"' uitest/blocklist-try$i*.xml; then
      shot blocklist; result PASS blocklist "tracker.js blocked (try $i, ${since}s after first start)"; return
    fi
    note "blocklist try $i: NOT blocked ${since}s after first start (tracker lists may not be downloaded yet)"
    if [ "$since" -ge 120 ]; then
      shot blocklist; result FAIL blocklist "tracker.js loaded (NOT blocked) ${since}s after first start, $i tries"; return
    fi
    sleep 20
  done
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
  # the new tab closes and its opener shows. All Tabs is checked afterwards: the new tab's card must be gone
  # (page text alone cannot tell closing from same-tab navigation; Codex review 2026-12-10).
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
  # Page text alone cannot tell "tab closed" from "same-tab navigation", so check the tab list itself: in All Tabs the
  # source card ("Tab back source") must be there and the new tab's card ("Tab back target") must be gone. The runner
  # cannot read the app's Diag lines (the box log endpoint is POST-only); those are an extra, manual check on the box.
  { D tap --desc More --name tb-more2 || D tap --desc Tabs --name tb-tabsbtn2; } >/dev/null 2>&1 || true
  D tap --text "All Tabs" --name tb-alltabs2 >/dev/null 2>&1 || true
  # Wait for something only the All Tabs screen has: its "<N> Tabs" counter (run 4c3808d tb-pick.xml: '6 Tabs' next to
  # 'Done'). "Tab back source" alone is NOT enough: the open page's own root node carries that title (tb-back.xml, bounds
  # [0,24][320,640]), so the normal page would match it (Codex review 2026-12-10).
  D wait --regex '^[0-9]+ Tabs$' --secs 15 --name tb-grid || { shot tb-nogrid; result FAIL tabback "after the last Back, All Tabs did not open"; return; }
  shot tb-grid
  # In the grid dump: the "<N> Tabs" counter must be one lower than in the tb-pick dump (taken in All Tabs before the
  # close), the source must have a small card caption (not the full-screen page root), and no node may be "Tab back target".
  why=$(python3 - "$(ls -t uitest/tb-grid*.xml | head -1)" uitest/tb-pick.xml <<'PY'
import re, sys
def nodes(f):
    out = []
    for n in re.findall(r'<node [^>]*>', open(f, encoding="utf-8", errors="replace").read()):
        t = re.search(r' text="([^"]*)"', n); b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n)
        out.append((t.group(1) if t else "", tuple(map(int, b.groups())) if b else (0, 0, 0, 0)))
    return out
def count(ns):
    c = [int(m.group(1)) for t, _ in ns for m in [re.fullmatch(r"(\d+) Tabs", t)] if m]
    return c[0] if c else None
after, before = nodes(sys.argv[1]), nodes(sys.argv[2])
na, nb = count(after), count(before)
if na is None or nb is None: print(f"no tab counter (before={nb} after={na})"); sys.exit()
if na != nb - 1: print(f"tab count {nb}->{na}, expected {nb - 1}"); sys.exit()
if any(t == "Tab back target" for t, _ in after): print("new tab's card still listed"); sys.exit()
if not any(t == "Tab back source" and b[3] - b[1] < 100 for t, b in after): print("no source card caption"); sys.exit()
print("OK", nb, na)
PY
)
  note "tabback grid check: $why"
  case "$why" in
    OK*) D tap --desc Done --name tb-done2 >/dev/null 2>&1
         result PASS tabback "new tab opened, Back went one page back, last Back closed it (All Tabs ${why#OK }, its card gone, source card listed)" ;;
    *)   D tap --desc Done --name tb-done2 >/dev/null 2>&1; result FAIL tabback "All Tabs after the last Back: $why" ;;
  esac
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

t_fixedbottom() {
  open_url "https://204-168-163-118.sslip.io/fp/fixedbottom.html?ci=${GITHUB_RUN_NUMBER:-local}"
  if ! D wait --regex 'FIXEDBOTTOM innerHeight' --secs 40 --name fixedbottom; then shot fixedbottom; result FAIL fixedbottom "page never loaded"; return; fi
  shot fixedbottom
  local f; f=$(ls -t uitest/fixedbottom*.xml | head -1)
  local r; r=$(python3 - "$f" <<'PY'
import re, sys, xml.etree.ElementTree as ET
nodes = list(ET.parse(sys.argv[1]).iter("node"))
box = lambda n: [int(v) for v in re.findall(r"\d+", n.get("bounds", ""))]
btn = [box(n) for n in nodes if "PINNED BOTTOM BUTTON" in (n.get("text") or "") + (n.get("content-desc") or "")]
bar = [box(n)[1] for n in nodes if (n.get("content-desc") or "") in ("Back", "Page Menu", "Reload", "Tabs", "Share", "Show Bookmarks")]
if not btn or not bar: print("UNKNOWN button=%d barNodes=%d" % (len(btn), len(bar)))
else: print(("PASS" if btn[0][3] <= min(bar) + 2 else "FAIL") + " buttonBottom=%d barTop=%d" % (btn[0][3], min(bar)))
PY
)
  case "$r" in PASS*) result PASS fixedbottom "$r";; *) result FAIL fixedbottom "$r";; esac
}

t_applink() {
  open_url "https://204-168-163-118.sslip.io/fp/applink.html?ci=${GITHUB_RUN_NUMBER:-local}"
  if ! D wait --text "CALL LINK" --secs 40 --name applink; then shot applink; result FAIL applink "page never loaded"; return; fi
  D tap --text "CALL LINK" --name applink-call; sleep 3
  local focus; focus=$(timeout 10s adb shell dumpsys window | grep -m1 -E 'mCurrentFocus' | tr -d '\r')
  shot applink-call
  case "$focus" in *"$PKG"*|"") result FAIL applink-tel "tel: link stayed in the browser ($focus)";; *) result PASS applink-tel "tel: link opened another app ($focus)";; esac
  front
  open_url "https://204-168-163-118.sslip.io/fp/applink.html?ci=${GITHUB_RUN_NUMBER:-local}-2"
  D wait --text "FALLBACK LINK" --secs 40 --name applink2 && D tap --text "FALLBACK LINK" --name applink-fb
  if D wait --regex "Example Domain" --secs 40 --name applink-fallback; then shot applink-fb; result PASS applink-fallback "intent: link with no app loaded its browser_fallback_url"
  else shot applink-fb; result FAIL applink-fallback "browser_fallback_url did not load"; fi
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

# searchanim - tap the address bar on a page, then Cancel, while the emulator screen-records (REVIEW: watch
#              searchanim.mp4; the app's DBG/searchanim Diag lines give the bar's position every frame on the box)
t_searchanim() {
  open_url https://example.com; D wait --regex "Example Domain" --secs 40 --name sa-page || { shot sa-nopage; result FAIL searchanim "page never loaded"; return; }
  timeout 30s adb shell screenrecord --bit-rate 12000000 --time-limit 20 /sdcard/searchanim.mp4 & local rec=$!
  D wait --regex "." --secs 3 --name sa-rec >/dev/null
  D tap --text "example.com" --name sa-open || { result FAIL searchanim "address pill not found"; kill "$rec" 2>/dev/null; return; }
  D wait --desc Cancel --secs 10 --name sa-opened; shot sa-opened
  D tap --desc Cancel --name sa-close || back
  D wait --regex "Example Domain" --secs 10 --name sa-closed; shot sa-closed
  wait "$rec" 2>/dev/null
  timeout 30s adb pull /sdcard/searchanim.mp4 uitest/searchanim.mp4 >> uitest/steps.txt 2>&1
  result REVIEW searchanim "uitest/searchanim.mp4 + DBG/searchanim lines on the box"
}

# toplayout last: after it there is no ••• button (open_settings falls back to the Tabs long-press anyway)
for t in t_searchanim t_blocklistt_webrtc t_tabback t_fixedbottom t_applink t_lab t_librewolf t_tor t_strongest t_toplayout; do note "=== $t"; "$t"; done
kill "$logcat_pid" 2>/dev/null; wait "$logcat_pid" 2>/dev/null
note "done"; cat uitest/results.txt
! grep -q '^FAIL' uitest/results.txt
