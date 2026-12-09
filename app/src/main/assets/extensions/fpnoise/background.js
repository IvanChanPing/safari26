/* background.js — gets the fingerprinting mode from the app (FpNoiseExt.kt, native app "safari26Fp") and registers
 * noise.js only when Web Audio noise should apply: mode "all" (All Browsing / Strongest) -> every tab; "private" ->
 * registered too, but noise.js only acts in Private Browsing (browser.extension.inIncognitoContext); "off" -> nothing. */
let reg = null;
const SECRET = Array.from(crypto.getRandomValues(new Uint32Array(4)));
async function apply(mode) {
  if (reg) { try { await reg.unregister(); } catch (e) {} reg = null; }
  if (mode !== "all" && mode !== "private" && mode !== "strongest") return;
  reg = await browser.contentScripts.register({
    matches: ["<all_urls>"], allFrames: true, matchAboutBlank: true, runAt: "document_start",
    // S26_FP_SECRET: random 128 bits made once per browser session, so noise.js can derive the canvas salt for a site
    // synchronously at document_start (no gap before the first canvas read). S26_FP_CANVAS false in Strongest mode,
    // where Gecko's own canvas randomization (+AllTargets) already runs.
    js: [{ code: "var S26_FP_ALL = " + (mode !== "private") + "; var S26_FP_CANVAS = " + (mode !== "strongest") +
                 "; var S26_FP_SECRET = [" + SECRET.join(",") + "];" }, { file: "canvasnoise.js" }, { file: "noise.js" }]
  });
}
const port = browser.runtime.connectNative("safari26Fp");
port.onMessage.addListener(m => { if (m && m.mode) apply(m.mode).catch(e => port.postMessage({ error: String(e) })); });

