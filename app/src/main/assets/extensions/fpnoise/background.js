/* background.js — Safari noise preview registration (FpNoiseExt.kt, native port "safari26Fp"; peer design §4).
 * ONE serialized reconciler: the newest "configure" wins; registrations are swapped one at a time and every result is
 * acknowledged with its generation ("ready" or "error"), so an old answer can never mark a newer policy ready.
 * Modes: off | private-audio | all-audio | private-preview | all-preview ("all" = every tab; "private" = noise.js only
 * acts in Private Browsing; "preview" = canvas + audio, "audio" = audio only because Gecko owns canvas (Strongest)).
 * Registration affects NEW documents only; open pages keep the policy they started with.
 * relayOnly (Strongest): set live through the add-on's own privileged experiment API (experiment/prefs.js, built-in
 * add-ons are privileged: Extension.sys.mjs getIsPrivileged builtIn). PeerConnection.sys.mjs reads the pref for every
 * new RTCPeerConnection, so new calls follow it at once; the result goes back to the app as {type:"relayOnly"}.
 * libreWolf (Settings > Extra Hardening): same route, experiment/prefs.js setLibreWolf sets or clears its fixed pref list;
 * the result goes back as {type:"libreWolf", requested, count, mismatched} or {..., error}.
 * tor (Settings > Hide IP Address > Through Tor): same route, setTorProxy points Gecko's proxy at the app's Tor or back;
 * answer {type:"tor", requested, mismatched, changed} or {..., error}.
 * torHardening (Strongest Protection, 2026-12-10): same route, setTorHardening sets or clears the Tor Browser prefs list;
 * answer {type:"torHardening", requested, count, mismatched, changed, restartNeeded} or {..., error}.
 * rekey (2026-12-14, user "every value must change on every visit"): after every top-level page commit, Gecko's
 * fingerprinting random keys are thrown away (experiment/prefs.js clearRandomKeys), so the next page load gets new canvas /
 * WebGL noise. Always on, independent of the configure mode. Reported as {type:"rekey", count, error?} for the 1st, every
 * 25th and every failing call (Diag "fpnoise bg:"). */
const SECRET = Array.from(crypto.getRandomValues(new Uint32Array(4)));
const VERSION = browser.runtime.getManifest().version;
let desired = null, applied = null, failed = null, blocked = null, reg = null, running = false, port = null, retry = 0;
function send(m) { try { if (port) port.postMessage(m); } catch (e) { console.error("fpnoise send", e); } }
function caps(mode) { return mode.endsWith("preview") ? ["page-canvas-preview", "page-audio-preview"] : mode.endsWith("audio") ? ["page-audio-preview"] : []; }
function options(mode) {
  return {
    matches: ["<all_urls>"], allFrames: true, matchAboutBlank: true, runAt: "document_start",
    // S26_FP_SECRET: random 128 bits per browser session so noise.js derives a site's canvas salt synchronously
    js: [{ code: "var S26_FP_ALL = " + mode.startsWith("all") + "; var S26_FP_CANVAS = " + mode.endsWith("preview") +
                 "; var S26_FP_SECRET = [" + SECRET.join(",") + "];" }, { file: "canvasnoise.js" }, { file: "visit.js" }, { file: "noise.js" }]
  };
}
function ack(want) { send({ type: "ready", generation: want.generation, schema: 1, capabilities: caps(want.mode), extensionVersion: VERSION }); }
function nack(want, stage, code, e) { send({ type: "error", generation: want.generation, schema: 1, stage, code, detail: String(e) }); }
/* Rules (peer review 2026-12-09): an unregister failure is NOT swallowed — the old registration may still be live, so we
 * report UNREGISTER_FAILED and stop (no new registration on top, no "ready"); Firefox marks the handle unregistered before
 * the parent call finishes, so retrying the same handle is pointless. A failed registration is NOT marked applied, so
 * re-sending the same generation retries it. */
async function reconcile() {
  if (running) return;
  running = true;
  try {
    while (desired && !blocked && (!applied || applied.generation !== desired.generation)) {
      const want = desired;
      if (failed && failed.generation === want.generation && failed.mode === want.mode && !want.retry) break;
      want.retry = false;
      if (reg) {
        try { await reg.unregister(); reg = null; }
        catch (e) { blocked = { generation: want.generation, detail: String(e) }; nack(want, "unregister", "UNREGISTER_FAILED", e); break; }
      }
      if (want !== desired) continue;
      let r = null;
      if (want.mode !== "off") {
        try { r = await browser.contentScripts.register(options(want.mode)); }
        catch (e) { failed = want; nack(want, "register", "REGISTRATION_FAILED", e); continue; }
      }
      if (want !== desired) {
        if (r) { try { await r.unregister(); } catch (e) { reg = r; blocked = { generation: want.generation, detail: String(e) }; nack(desired, "unregister", "UNREGISTER_FAILED", e); break; } }
        continue;
      }
      reg = r; applied = want; failed = null;
      ack(want);
    }
  } finally { running = false; }
}
let relaySet = null;
async function applyRelay(v) {
  relaySet = v;
  if (!browser.safari26Prefs) { relaySet = null; send({ type: "relayOnly", requested: v, error: "privileged API unavailable" }); return; }
  try { send({ type: "relayOnly", requested: v, value: await browser.safari26Prefs.setRelayOnly(v) }); }
  catch (e) { relaySet = null; send({ type: "relayOnly", requested: v, error: String(e) }); }
}
let libreWolfSet = null;
async function applyLibreWolf(v) {
  libreWolfSet = v;
  if (!browser.safari26Prefs) { libreWolfSet = null; send({ type: "libreWolf", requested: v, error: "privileged API unavailable" }); return; }
  try { const r = await browser.safari26Prefs.setLibreWolf(v); send({ type: "libreWolf", requested: v, count: r.count, mismatched: r.mismatched, changed: r.changed }); }
  catch (e) { libreWolfSet = null; send({ type: "libreWolf", requested: v, error: String(e) }); }
}
let torSet = null;
async function applyTor(v) {
  torSet = v;
  if (!browser.safari26Prefs) { torSet = null; send({ type: "tor", requested: v, error: "privileged API unavailable" }); return; }
  try { const r = await browser.safari26Prefs.setTorProxy(v); send({ type: "tor", requested: v, mismatched: r.mismatched, changed: r.changed }); }
  catch (e) { torSet = null; send({ type: "tor", requested: v, error: String(e) }); }
}
let torHardSet = null;
async function applyTorHardening(v) {
  torHardSet = v;
  if (!browser.safari26Prefs) { torHardSet = null; send({ type: "torHardening", requested: v, error: "privileged API unavailable" }); return; }
  try { const r = await browser.safari26Prefs.setTorHardening(v); send({ type: "torHardening", requested: v, count: r.count, mismatched: r.mismatched, changed: r.changed, restartNeeded: r.restartNeeded }); }
  catch (e) { torHardSet = null; send({ type: "torHardening", requested: v, error: String(e) }); }
}
function onConfigure(m) {
  if (!m || m.type !== "configure" || typeof m.generation !== "number") return;
  if (typeof m.relayOnly === "boolean" && m.relayOnly !== relaySet) applyRelay(m.relayOnly);
  if (typeof m.libreWolf === "boolean" && m.libreWolf !== libreWolfSet) applyLibreWolf(m.libreWolf);
  if (typeof m.tor === "boolean" && m.tor !== torSet) applyTor(m.tor);
  if (typeof m.torHardening === "boolean" && m.torHardening !== torHardSet) applyTorHardening(m.torHardening);
  const mode = String(m.mode || "off");
  applyVisitProfiles(mode === "off" ? "off" : mode.startsWith("all") ? "all" : "private");
  if (blocked) { nack({ generation: m.generation }, "unregister", "UNREGISTER_FAILED", blocked.detail); return; }
  if (applied && applied.generation === m.generation && applied.mode === mode) { ack(applied); return; }   // re-send after reconnect
  desired = { generation: m.generation, mode, retry: true };
  reconcile();
}
function connect() {
  port = browser.runtime.connectNative("safari26Fp");
  port.onMessage.addListener(onConfigure);
  port.onDisconnect.addListener(() => {
    port = null;
    const wait = Math.min(30000, 500 * Math.pow(2, retry++));   // the app re-sends its policy on the new port
    console.warn("fpnoise port disconnected; reconnecting in " + wait + " ms");
    setTimeout(() => { connect(); retry = 0; }, wait);
  });
}
/* visitProfiles (2026-12-14): per-visit native timezone / language / user agent per tab (experiment/prefs.js
 * setVisitProfiles), same scope as the page scripts. Answer {type:"visitProfiles", scope, applied, errors}. */
let visitScope = null;
async function applyVisitProfiles(scope) {
  if (scope === visitScope) return;
  visitScope = scope;
  try { const r = await browser.safari26Prefs.setVisitProfiles(scope); send(Object.assign({ type: "visitProfiles" }, r)); }
  catch (e) { visitScope = null; send({ type: "visitProfiles", scope, error: String(e) }); }
}
let rekeys = 0;
browser.webNavigation.onCommitted.addListener(async d => {
  if (d.frameId !== 0 || !/^https?:/.test(d.url)) return;
  rekeys++;
  try {
    await browser.safari26Prefs.clearRandomKeys();
    if (rekeys === 1 || rekeys % 25 === 0) {
      send({ type: "rekey", count: rekeys });
      if (visitScope) { const r = await browser.safari26Prefs.setVisitProfiles(visitScope); send(Object.assign({ type: "visitProfiles" }, r)); }
    }
  }
  catch (e) { send({ type: "rekey", count: rekeys, error: String(e) }); }
});
connect();
