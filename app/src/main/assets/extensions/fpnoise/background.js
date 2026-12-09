/* background.js — gets the fingerprinting mode from the app (FpNoiseExt.kt, native app "safari26Fp") and registers
 * noise.js only when Web Audio noise should apply: mode "all" (All Browsing / Strongest) -> every tab; "private" ->
 * registered too, but noise.js only acts in Private Browsing (browser.extension.inIncognitoContext); "off" -> nothing. */
let reg = null;
async function apply(mode) {
  if (reg) { try { await reg.unregister(); } catch (e) {} reg = null; }
  if (mode !== "all" && mode !== "private") return;
  reg = await browser.contentScripts.register({
    matches: ["<all_urls>"], allFrames: true, matchAboutBlank: true, runAt: "document_start",
    js: [{ code: "var S26_FP_ALL = " + (mode === "all") + ";" }, { file: "canvasnoise.js" }, { file: "noise.js" }]
  });
}
const port = browser.runtime.connectNative("safari26Fp");
port.onMessage.addListener(m => { if (m && m.mode) apply(m.mode).catch(e => port.postMessage({ error: String(e) })); });

/* Canvas noise salt, like WebKit Page::noiseInjectionHashSaltForDomain (Page.cpp:4386): one random 64-bit value per
 * tab ("Page") per registrable domain, made on first use, kept only in memory, dropped when the tab closes. */
const salts = new Map();   // tabId -> Map(domain -> [lo, hi])
browser.runtime.onMessage.addListener((m, sender) => {
  if (!m || !m.saltFor) return;
  const tab = sender.tab ? sender.tab.id : -1;
  if (!salts.has(tab)) salts.set(tab, new Map());
  const t = salts.get(tab);
  if (!t.has(m.saltFor)) { const r = new Uint32Array(2); crypto.getRandomValues(r); if (!r[0] && !r[1]) r[0] = 1; t.set(m.saltFor, [r[0], r[1]]); }
  return Promise.resolve({ salt: t.get(m.saltFor) });
});
browser.tabs.onRemoved.addListener(id => salts.delete(id));
