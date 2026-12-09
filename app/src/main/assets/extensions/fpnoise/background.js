/* background.js — gets the fingerprinting mode from the app (FpNoiseExt.kt, native app "safari26Fp") and registers
 * noise.js only when Web Audio noise should apply: mode "all" (All Browsing / Strongest) -> every tab; "private" ->
 * registered too, but noise.js only acts in Private Browsing (browser.extension.inIncognitoContext); "off" -> nothing. */
let reg = null;
async function apply(mode) {
  if (reg) { try { await reg.unregister(); } catch (e) {} reg = null; }
  if (mode !== "all" && mode !== "private") return;
  reg = await browser.contentScripts.register({
    matches: ["<all_urls>"], allFrames: true, matchAboutBlank: true, runAt: "document_start",
    js: [{ code: "var S26_FP_ALL = " + (mode === "all") + ";" }, { file: "noise.js" }]
  });
}
const port = browser.runtime.connectNative("safari26Fp");
port.onMessage.addListener(m => { if (m && m.mode) apply(m.mode).catch(e => port.postMessage({ error: String(e) })); });
