/* prefs.js — Safari26 private experiment API (parent process), loaded only because fpnoise is a built-in, privileged add-on
 * (Extension.sys.mjs canUseAPIExperiment / getIsPrivileged builtIn; pattern = Firefox's webcompat add-on experiments).
 * Purpose: apply Strongest Protection's WebRTC relay-only choice, Settings > Extra Hardening (LibreWolf) and
 * Hide IP Address > Through Tor live, so the user never has to restart the app.
 * Contract: writes only media.peerconnection.ice.relay_only (PeerConnection.sys.mjs reads it for every new
 * RTCPeerConnection and turns iceTransportPolicy "all" into "relay") , the fixed LIBREWOLF and TOR_ADVANCED lists and the
 * TOR_ON / TOR_OFF proxy prefs below; returns what it read back. Nothing else is writable. */
"use strict";

/* global ExtensionAPI, Services */

/* LIBREWOLF — Settings > Extra Hardening (LibreWolf), engine prefs from librewolf.cfg v8.6 (codeberg librewolf/settings,
 * read 2026-12-10): no link/DNS prefetching, speculative or early-hint connections; other sites get only the site name
 * of the page you came from; no TLS or HTTP/3 0-RTT; safe renegotiation + strict pinning; punycode for lookalike domains;
 * no PDF scripts, WebGPU or CSP report pings; CHIPS opt-in partitioning; no cross-site auth prompts for page parts;
 * HTTPS-Only also for local addresses; pages can't move/resize windows. NOT taken: their ice.default_address_only=false
 * (ours true closed the WebRTC IP leak), OCSP off/CRLite, disk cache off, autoplay block-all,
 * privacy.antitracking.isolateContentScriptResources (would hit our own content scripts).
 * Written as USER values when on, cleared when off. Why not the app's startup config: GeckoView hands that file to Gecko
 * as MOZ_DEFAULT_PREFS (GeckoLoader.setupInitialPrefs), parsed as DEFAULT values (Preferences.cpp parsePrefData
 * PrefValueKind::Default), so turning the switch off could never undo it. User values are the layer Firefox's own
 * settings use: Preferences::HandleDirty saves them to the profile's prefs.js 500 ms later, and clearing one returns
 * to Gecko's own default. Every pref is read live in Gecko 162 (git 28eab01, read 2026-12-10): StaticPrefList
 * "mirror: always" for 15 of them, network.http.speculative-parallel-limit via nsHttpHandler's network.http. prefix
 * callback, network.prefetch-next via nsPrefetchService's pref observer, dom.disable_window_move_resize per call
 * (nsGlobalWindowOuter CanSetProperty; geckoview-prefs.js already defaults it to true). pdfjs.enableScripting is read
 * when a PDF opens. */
const LIBREWOLF = {
  "network.prefetch-next": false,
  "network.dns.disablePrefetch": true,
  "network.dns.disablePrefetchFromHTTPS": true,
  "network.http.referer.XOriginTrimmingPolicy": 2,
  "network.http.speculative-parallel-limit": 0,
  "network.early-hints.preconnect.max_connections": 0,
  "security.tls.enable_0rtt_data": false,
  "network.http.http3.enable_0rtt": false,
  "security.ssl.require_safe_negotiation": true,
  "security.cert_pinning.enforcement_level": 2,
  "network.IDN_show_punycode": true,
  "pdfjs.enableScripting": false,
  "dom.webgpu.enabled": false,
  "security.csp.reporting.enabled": false,
  "network.cookie.cookieBehavior.optInPartitioning": true,
  "network.auth.subresource-http-auth-allow": 1,
  "dom.security.https_only_mode.upgrade_local": true,
  "dom.disable_window_move_resize": true,
};
/* Set (user value) while the LIBREWOLF values above are ours; the only other pref this API writes. */
const LIBREWOLF_MARK = "safari26.libreWolf.applied";
/* TOR_ON / TOR_OFF — Settings > Hide IP Address > Through Tor, live. Browser.kt startupNetPrefs writes TOR_ON at engine
 * start as DEFAULT values (MOZ_DEFAULT_PREFS); setTorProxy writes the DEFAULT branch the same way, so a hand-set
 * about:config value still wins, as before. TOR_ON port = TorProxy.SOCKS_PORT (9149, the app's own Tor). TOR_OFF =
 * Gecko 162's own defaults (StaticPrefList network.proxy.type 5 + socks_remote_dns false; all.js socks "", socks_port 0,
 * socks_version 5). nsProtocolProxyService observes the whole network.proxy branch (AddObserver PROXY_PREF_BRANCH ->
 * PrefsChanged) and a default-value change notifies it (Preferences.cpp pref_SetPref valueChanged -> NotifyCallbacks),
 * so new connections follow at once. Order matters: type first, so turning on never sends a request direct. */
const TOR_ON = { "network.proxy.type": 1, "network.proxy.socks": "127.0.0.1", "network.proxy.socks_port": 9149,
  "network.proxy.socks_version": 5, "network.proxy.socks_remote_dns": true };
const TOR_OFF = { "network.proxy.type": 5, "network.proxy.socks": "", "network.proxy.socks_port": 0,
  "network.proxy.socks_version": 5, "network.proxy.socks_remote_dns": false };
/* TOR_ADVANCED — Strongest Protection (the app's "Advanced" tier: the real strongest, may break sites; user 2026-12-10,
 * agreed with the peer session from REUSE_INVENTORY.md rows 1/2/4/5/6). Tor Browser 001-base-profile.js prefs Safari26 did not
 * set; values as Tor ships them except the emoji list. Gecko 162 (git 28eab01, read 2026-12-10):
 *  - webgl.enable-webgl2 false (Tor #16404): no WebGL2 parameter surface; StaticPrefList mirror always -> new contexts.
 *  - dom.postMessage.sharedArrayBuffer.withCOOP_COEP false: no SharedArrayBuffer high-resolution timer on cross-origin-
 *    isolated pages. mirror: ONCE -> takes effect at the next app start (reported in restartNeeded).
 *  - media.peerconnection.enabled + media.navigator.enabled false (Tor l.688/702): no WebRTC and no camera/microphone
 *    for pages; both mirror always. relay_only (setRelayOnly) stays set too.
 *  - privacy.fingerprintingProtection.remoteOverrides.enabled false (Tor #43178): ignore Mozilla's per-site loosening list
 *    (Remote Settings 'fingerprinting-protection-overrides', 376 records 2026-12-10, e.g. google.com -CanvasRandomization).
 *    GeckoView does load it: nsRFPService creates FingerprintingWebCompatService, which reads RemoteSettings, and
 *    services/settings/servicesSettings.manifest registers the 6-24 h update-timer in every build (no Android dump).
 *    The service observes this pref, so it applies live. Cost: those sites' webcompat fixes are gone (Advanced only).
 *  - font.name-list.emoji (Tor #43023): Gecko's Android default is "SamsungColorEmoji, Noto Color Emoji, Noto Color Emoji
 *    Flags" (all.js 2857); dropping Samsung's font makes Samsung phones draw emoji like every other Android. Tor sets
 *    "Noto Color Emoji" alone; we keep the Flags font so flags still draw where Android ships them separately. On phones
 *    without SamsungColorEmoji (e.g. the OnePlus 12) nothing changes.
 * Written as USER values when on, cleared when off (marker TOR_ADVANCED_MARK), exactly like LIBREWOLF. */
const TOR_ADVANCED = {
  "webgl.enable-webgl2": false,
  "dom.postMessage.sharedArrayBuffer.withCOOP_COEP": false,
  "media.peerconnection.enabled": false,
  "media.navigator.enabled": false,
  "privacy.fingerprintingProtection.remoteOverrides.enabled": false,
  "font.name-list.emoji": "Noto Color Emoji, Noto Color Emoji Flags",
  // Safari26 engine patch 0002 (tor-browser#30541): web content may not use WebGL readPixels.
  // Only our own engine reads it; on Mozilla's published engine it is an unused pref.
  "webgl.safari26.block-readpixels": true,
};
const TOR_ADVANCED_MARK = "safari26.torAdvanced.applied";
const TOR_ADVANCED_RESTART = ["dom.postMessage.sharedArrayBuffer.withCOOP_COEP"];

/* VISIT PROFILES (user 2026-12-14 "every value must change on every visit", stock engine): at the start of every
 * top-level page load (http-on-modify-request, TYPE_DOCUMENT, top BrowsingContext) the tab gets a new random profile:
 * timezone, language and Firefox version. Applied with the NATIVE per-tab overrides Gecko 162 has for WebDriver BiDi
 * emulation (remote/webdriver-bidi/modules/root/emulation.sys.mjs setTimezoneOverrideForBrowsingContext ->
 * context.timezoneOverride, setLocaleOverrideForBrowsingContext -> context.languageOverride,
 * setUserAgentOverrideForBrowsingContext -> context.customUserAgent), so Intl/Date/navigator.userAgent change inside
 * Gecko and nothing in the page is wrapped. Every request of that tab then carries the same User-Agent and
 * Accept-Language headers. Scope follows the noise mode: "all" tabs, "private" tabs only, or "off".
 * Status: UNVERIFIED whether RFP's UTC / en-US spoofing (JSDateTimeUTC / JSLocale) or the per-tab override wins;
 * the Lab intl / headers rows show it. */
const VISIT_TZ = ["America/New_York", "America/Chicago", "America/Denver", "America/Los_Angeles", "America/Toronto",
  "America/Sao_Paulo", "America/Mexico_City", "Europe/London", "Europe/Dublin", "Europe/Paris", "Europe/Berlin",
  "Europe/Madrid", "Europe/Rome", "Europe/Amsterdam", "Europe/Stockholm", "Europe/Warsaw", "Europe/Athens",
  "Africa/Johannesburg", "Asia/Dubai", "Asia/Kolkata", "Asia/Bangkok", "Asia/Singapore", "Asia/Tokyo", "Asia/Seoul",
  "Australia/Sydney", "Pacific/Auckland", "Atlantic/Reykjavik", "UTC"];
const VISIT_LANG = ["en-US", "en-GB", "en-CA", "en-AU", "en-IE", "en-NZ", "en-IN", "en-ZA"];
const VISIT_RV = [158, 159, 160, 161, 162];
/* timer step per visit (privacy.resistFingerprinting.reduceTimerPrecision.microseconds, StaticPrefList mirror: always,
 * 162 default 1000): written to the DEFAULT branch so nothing is saved to the profile. Global: open tabs follow too. */
const VISIT_TIMER_US = [1000, 2000, 2500, 4000, 5000, 8000, 10000, 16667];
const VISIT = { scope: "off", observer: null, profiles: new Map(), applied: 0, errors: [] };
const visitPick = list => list[Math.floor(Math.random() * list.length)];
function visitProfile() {
  const lang = visitPick(VISIT_LANG), rv = visitPick(VISIT_RV);
  return { tz: visitPick(VISIT_TZ), lang, al: lang === "en-US" ? "en-US,en;q=0.5" : lang + ",en;q=0.5",
    ua: `Mozilla/5.0 (Android 10; Mobile; rv:${rv}.0) Gecko/${rv}.0 Firefox/${rv}.0` };
}
function visitObserve(subject) {
  if (VISIT.scope === "off") return;
  let ch; try { ch = subject.QueryInterface(Ci.nsIHttpChannel); } catch (e) { return; }
  const li = ch.loadInfo; if (!li) return;
  if (VISIT.scope === "private" && !(li.originAttributes && li.originAttributes.privateBrowsingId > 0)) return;
  let bc = null; try { bc = li.targetBrowsingContext || li.browsingContext; } catch (e) {}
  const top = bc && bc.top; if (!top) return;
  let p = null;
  if (li.externalContentPolicyType === Ci.nsIContentPolicy.TYPE_DOCUMENT && bc === top) {
    p = visitProfile(); VISIT.profiles.set(top.id, p); VISIT.applied++;
    try { Services.prefs.getDefaultBranch("").setIntPref("privacy.resistFingerprinting.reduceTimerPrecision.microseconds", visitPick(VISIT_TIMER_US)); }
    catch (e) { if (VISIT.errors.length < 10) VISIT.errors.push("timer: " + e); }
    for (const [k, v] of [["timezoneOverride", p.tz], ["languageOverride", p.lang], ["customUserAgent", p.ua]]) {
      try { top[k] = v; } catch (e) { if (VISIT.errors.length < 10) VISIT.errors.push(k + ": " + e); }
    }
  } else p = VISIT.profiles.get(top.id);
  if (!p) return;
  try { ch.setRequestHeader("User-Agent", p.ua, false); ch.setRequestHeader("Accept-Language", p.al, false); }
  catch (e) { if (VISIT.errors.length < 10) VISIT.errors.push("headers: " + e); }
}

this.safari26Prefs = class Safari26PrefsAPI extends ExtensionAPI {
  onShutdown() {
    if (VISIT.observer) { try { Services.obs.removeObserver(VISIT.observer, "http-on-modify-request"); } catch (e) {} VISIT.observer = null; }
  }
  getAPI() {
    return {
      safari26Prefs: {
        /* clearRandomKeys — user 2026-12-14 "every value must change on every visit": Gecko keeps ONE random session key per
         * top-level site (nsRFPService mBrowsingSessionKeys, parent process) and derives the canvas / WebGL noise key from
         * it when a load starts; cleanAllRandomKeys (nsRFPService.cpp:1541, the call ClearDataService makes) empties that
         * map, so the NEXT load of any site gets a brand-new key. Pages already open keep the key they loaded with.
         * Native noise, so nothing in the page changes shape. Called by background.js after every top-level commit. */
        /* setVisitProfiles(scope): "all" | "private" | "off"; installs the request observer once. Returns
         * {scope, applied, errors} (applied = top-level loads that got a profile so far). */
        async setVisitProfiles(scope) {
          VISIT.scope = scope === "all" || scope === "private" ? scope : "off";
          if (!VISIT.observer) { VISIT.observer = { observe: visitObserve }; Services.obs.addObserver(VISIT.observer, "http-on-modify-request"); }
          if (VISIT.scope === "off") VISIT.profiles.clear();
          return { scope: VISIT.scope, applied: VISIT.applied, errors: VISIT.errors.slice() };
        },
        async clearRandomKeys() {
          Services.rfp.cleanAllRandomKeys();
          return true;
        },
        async setRelayOnly(value) {
          Services.prefs.setBoolPref("media.peerconnection.ice.relay_only", !!value);
          return Services.prefs.getBoolPref("media.peerconnection.ice.relay_only");
        },
        /* on: every LIBREWOLF pref gets its user value; off: every user value is cleared, but only if this API set them
         * (marker LIBREWOLF_MARK), so a value the user typed into about:config is not wiped at every start. One failing
         * pref does not stop the rest. Returns {count, mismatched, changed}: mismatched = names whose read-back value is
         * wrong, or which threw; changed = false when off was asked and nothing of ours was set. */
        async setLibreWolf(on) {
          if (!on && !Services.prefs.getBoolPref(LIBREWOLF_MARK, false)) {
            return { count: Object.keys(LIBREWOLF).length, mismatched: [], changed: false };
          }
          const mismatched = [];
          for (const [name, value] of Object.entries(LIBREWOLF)) {
            try {
              if (!on) Services.prefs.clearUserPref(name);
              else if (typeof value === "boolean") Services.prefs.setBoolPref(name, value);
              else Services.prefs.setIntPref(name, value);
              const now = typeof value === "boolean" ? Services.prefs.getBoolPref(name, !value) : Services.prefs.getIntPref(name, -1);
              if (on ? now !== value : Services.prefs.prefHasUserValue(name)) mismatched.push(name);
            } catch (e) {
              mismatched.push(name + ": " + e);
            }
          }
          if (on) Services.prefs.setBoolPref(LIBREWOLF_MARK, true);
          else Services.prefs.clearUserPref(LIBREWOLF_MARK);
          return { count: Object.keys(LIBREWOLF).length, mismatched, changed: true };
        },
        /* on: Gecko's DEFAULT proxy values point at the app's Tor; off: back to Gecko's own defaults, but only if the
         * defaults are ours (127.0.0.1:9149), so Gecko's real defaults are never rewritten when Tor was never on.
         * Returns {mismatched, changed}: names whose effective value is not the wanted one (a hand-set about:config
         * user value stays on top and is reported "(user value)"), or which threw. */
        async setTorProxy(on) {
          const d = Services.prefs.getDefaultBranch("");
          if (!on && !(d.getStringPref("network.proxy.socks", "") === TOR_ON["network.proxy.socks"] &&
                       d.getIntPref("network.proxy.socks_port", 0) === TOR_ON["network.proxy.socks_port"])) {
            return { mismatched: [], changed: false };
          }
          const mismatched = [];
          for (const [name, value] of Object.entries(on ? TOR_ON : TOR_OFF)) {
            try {
              if (typeof value === "boolean") d.setBoolPref(name, value);
              else if (typeof value === "number") d.setIntPref(name, value);
              else d.setStringPref(name, value);
              const now = typeof value === "boolean" ? Services.prefs.getBoolPref(name)
                : typeof value === "number" ? Services.prefs.getIntPref(name) : Services.prefs.getStringPref(name);
              if (now !== value) mismatched.push(name + (Services.prefs.prefHasUserValue(name) ? " (user value)" : ""));
            } catch (e) {
              mismatched.push(name + ": " + e);
            }
          }
          return { mismatched, changed: true };
        },
        /* on: every TOR_ADVANCED pref gets its user value; off: cleared, but only if this API set them (TOR_ADVANCED_MARK).
         * Returns {count, mismatched, changed, restartNeeded}; restartNeeded = prefs Gecko reads only at start. */
        async setTorHardening(on) {
          const count = Object.keys(TOR_ADVANCED).length;
          if (!on && !Services.prefs.getBoolPref(TOR_ADVANCED_MARK, false)) {
            return { count, mismatched: [], changed: false, restartNeeded: [] };
          }
          const mismatched = [];
          for (const [name, value] of Object.entries(TOR_ADVANCED)) {
            try {
              if (!on) Services.prefs.clearUserPref(name);
              else if (typeof value === "boolean") Services.prefs.setBoolPref(name, value);
              else Services.prefs.setStringPref(name, value);
              const now = typeof value === "boolean" ? Services.prefs.getBoolPref(name, !value) : Services.prefs.getStringPref(name, "");
              if (on ? now !== value : Services.prefs.prefHasUserValue(name)) mismatched.push(name);
            } catch (e) {
              mismatched.push(name + ": " + e);
            }
          }
          if (on) Services.prefs.setBoolPref(TOR_ADVANCED_MARK, true);
          else Services.prefs.clearUserPref(TOR_ADVANCED_MARK);
          return { count, mismatched, changed: true, restartNeeded: TOR_ADVANCED_RESTART };
        },
      },
    };
  }
};
