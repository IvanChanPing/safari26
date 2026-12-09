# Safari26

An Android browser that recreates the look and behaviour of Safari on iOS 26, written in Kotlin + Jetpack Compose,
using Mozilla GeckoView (the Firefox engine) for its privacy controls.

Builds run on GitHub Actions; the newest APK is attached to the **latest** release.

## Privacy features
Everything below is built in. The Safari-named switches are in **Settings**, laid out like Safari's settings on iOS 26.

**Tracking protection** (Settings > Prevent Cross-Site Tracking, on by default)
- Blocks known trackers, including social-media trackers and the scripts on Firefox's tracker and fingerprinting lists.
- Keeps each website's cookies separate, so a tracker can't follow you from one site to the next (Total Cookie Protection).
- Regularly clears cookies left by trackers you never visit directly.
- Stops "bounce" trackers: sites that quickly send you through a tracking address on the way to the page you wanted.
- Blocks email trackers in Private Browsing.
- Asks every website not to sell or share your data (Global Privacy Control, as Brave does).
- Skips AMP copies: links to Google AMP pages open the publisher's own page instead (Brave's "de-AMP"); can be turned off.
- Hide IP Address > From Trackers turns on the strongest tracker blocking (websites you visit directly still see your
  IP address). Hide IP Address > Through Tor sends all browsing through Tor, which is built into the app (Guardian
  Project tor-android; DNS through Tor too), so no website sees your IP address. Applies after reopening the app.

**Fingerprinting protection**
- Always on: hides some details about your device from websites, and the known fingerprinting scripts are blocked
  (Safari 26 also blocks known fingerprinting scripts everywhere).
- Advanced Tracking and Fingerprinting Protection (Settings > Advanced): Off / Private Browsing / All Browsing (default).
  Where it applies it covers what Safari 26 protects: websites get fixed screen and window sizes and processor
  count, no list of speech voices, and slightly randomised web audio, canvas and WebGL readings. The graphics chip name is hidden too, as in Safari. Canvas pictures get exactly Safari's tiny colour changes (the same formula as Safari). A Noise Engine switch (Safari or Firefox) on the same page lets you compare it with Firefox's own noise (docs/NOISE_COMPARISON.md). Web audio readings get the same small random changes Safari makes (sound processing and frequency analysis), and websites only see your main language.
- Strongest Protection (same page, on by default): every fingerprinting protection the engine has, in all browsing, so every user
  looks alike (like Firefox's resistFingerprinting and LibreWolf). Video calls then only use relay servers.
- Video-call code (WebRTC) never sees your local IP address, and stays inside a proxy when you use one.
- Fonts installed on the phone are hidden from websites where fingerprinting protection applies.
- Extra Hardening (LibreWolf), off by default: no link prefetching or early connections, other sites only get the site name of the page you came from, no TLS early data, stricter certificate checks, lookalike web addresses shown in their real letters (punycode), no scripts in PDFs, no WebGPU, and pages can't move or resize the window (settings from LibreWolf's librewolf.cfg).
- Link tracking protection: removes click-tracking codes from web addresses (fbclid, gclid, msclkid, ttclid, twclid,
  igshid, mc_eid, HubSpot, Marketo and more). It applies in Private Browsing, or everywhere with All Browsing.

**Ads** (Settings > Block Ads, off by default because Safari doesn't block ads)
- Turns on the uBlock Origin ad blocker, the same kind of filter lists Brave Shields uses. You confirm the install once.

**Private Browsing**
- Private tabs aren't saved, history and searches aren't recorded, and their cookies and website data stay separate
  and are thrown away.
- Screenshots and screen recording are blocked while Private Browsing is on.
- Require Passcode to Unlock Private Browsing: fingerprint, face or screen lock (Android 9 and later).
- Private Browsing can use a different search engine (Settings > Also Use in Private Browsing > off).
- No search suggestions are fetched while you type in Private Browsing.

**Your data**
- Saved passwords, cards and addresses are encrypted on the phone (Android Keystore, AES-GCM).
- Clear History: last hour / today / today and yesterday / all history, which also removes those sites' cookies and
  data. It can close all tabs too.
- Website Data (Settings > Advanced): remove one site's data, or all of it.
- Block All Cookies, JavaScript on/off, and per-site Camera, Microphone and Location permissions (Ask / Deny / Allow).
- Search Engine Suggestions can be turned off, so nothing you type is sent to the suggestion service.
- User Scripts (Settings): add Greasemonkey style scripts from a web address or a file, or tap a .user.js link. Each script has its own switch. Scripts run only on the sites they name.
- Profiles keep cookies, website data, tabs and history separate for each profile (for example Work and Personal).
- Settings > AutoFill can turn off the phone's AutoFill service for websites.
- The app opts out of Android cloud backup, so your browsing data isn't copied off the phone.

**Safety**
- Fraudulent Website Warning: Google Safe Browsing warns about phishing and malware sites.
- Block Dangerous Sites (Quad9): encrypted DNS through Quad9, which refuses known malware and phishing domains with no
  Google involved; also hides your DNS lookups from the network. Applies after reopening the app.
- Not Secure Connection Warning: HTTPS-Only mode, which asks before opening a page that isn't encrypted. By default,
  HTTPS-First already tries the secure version of every site.
- Block Pop-ups: pop-ups a page opens on its own are blocked.
- Settings > Safari & Privacy explains each of these in plain words.

## Third-party code
- `app/src/main/assets/extensions/readerview/` — Firefox reader view extension from Mozilla android-components (MPL 2.0).
- `WebPrompts.kt` — Kotlin port of `BasicGeckoViewPrompt.java` from Mozilla's GeckoView example app (MPL 2.0), drawn as
  Safari-style glass alerts, with a save-password question and login picker added.
- uBlock Origin (GPL-3.0) is not bundled: Settings > Block Ads installs it from addons.mozilla.org.
