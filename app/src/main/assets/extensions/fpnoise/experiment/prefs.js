/* prefs.js — Safari26 private experiment API (parent process), loaded only because fpnoise is a built-in, privileged add-on
 * (Extension.sys.mjs canUseAPIExperiment / getIsPrivileged builtIn; pattern = Firefox's webcompat add-on experiments).
 * Purpose: apply Strongest Protection's WebRTC relay-only choice, Settings > Extra Hardening (LibreWolf) and
 * Hide IP Address > Through Tor live, so the user never has to restart the app.
 * Contract: writes only media.peerconnection.ice.relay_only (PeerConnection.sys.mjs reads it for every new
 * RTCPeerConnection and turns iceTransportPolicy "all" into "relay") , the fixed LIBREWOLF list and the TOR_ON / TOR_OFF proxy
 * prefs below; returns what it read back. Nothing else is writable. */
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

this.safari26Prefs = class Safari26PrefsAPI extends ExtensionAPI {
  getAPI() {
    return {
      safari26Prefs: {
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
      },
    };
  }
};
