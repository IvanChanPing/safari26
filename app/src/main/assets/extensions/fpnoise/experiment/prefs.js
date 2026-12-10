/* prefs.js — Safari26 private experiment API (parent process), loaded only because fpnoise is a built-in, privileged add-on
 * (Extension.sys.mjs canUseAPIExperiment / getIsPrivileged builtIn; pattern = Firefox's webcompat add-on experiments).
 * Purpose: apply Strongest Protection's WebRTC relay-only choice live, so the user never has to restart the app.
 * Contract: writes exactly ONE pref, media.peerconnection.ice.relay_only (PeerConnection.sys.mjs reads it for every new
 * RTCPeerConnection and turns iceTransportPolicy "all" into "relay"); returns the value read back. Nothing else is writable. */
"use strict";

/* global ExtensionAPI, Services */

this.safari26Prefs = class Safari26PrefsAPI extends ExtensionAPI {
  getAPI() {
    return {
      safari26Prefs: {
        async setRelayOnly(value) {
          Services.prefs.setBoolPref("media.peerconnection.ice.relay_only", !!value);
          return Services.prefs.getBoolPref("media.peerconnection.ice.relay_only");
        },
      },
    };
  }
};
