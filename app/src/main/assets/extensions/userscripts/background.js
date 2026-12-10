/* background.js — Settings > User Scripts engine (UserScripts.kt sends the list over native port "safari26US").
 * Every enabled script becomes one contentScripts registration: @match -> matches, @include -> includeGlobs (on
 * <all_urls>), @exclude -> excludeGlobs, @exclude-match -> excludeMatches, @run-at -> runAt, @noframes -> allFrames.
 * Purpose: run scripts in Firefox's page world at their requested phase, even before a DOM root exists.
 * Invocation: UserScripts native port; Noise Engine > AdGuard adds a bundled script independently of the master.
 * Contract: AdGuard uses scripting MAIN-world registration of its packaged closure, avoiding page CSP's eval ban.
 * Ordinary user scripts keep the page <script> element, with window.eval if the page's CSP blocks it; unsafeWindow is the page window in either path.
 * Preact @require is resolved only for our bundled script, locally, before registration. No CDN requests.
 * Registrations are serialized; private permission is granted by Kotlin before the first push.
 * Verification: tools/userscripts-check.js and the Firefox lab test in the coordination answer. */
let regs = [];
let pending = Promise.resolve();
let bundled = null;
const port = browser.runtime.connectNative("safari26US");
const runAt = r => r === "document-start" ? "document_start" : r === "document-end" ? "document_end" : "document_idle";
function pageSource(s) {
  const shim = "var unsafeWindow=window;var GM_info={script:{name:" + JSON.stringify(s.name) + ",version:" + JSON.stringify(s.version || "") + "}};" +
    "var __s26k=" + JSON.stringify("s26us:" + s.id + ":") + ";" +
    "function GM_addStyle(c){var e=document.createElement('style');e.textContent=c;(document.head||document.documentElement).appendChild(e);return e;}" +
    "function GM_getValue(k,d){try{var v=localStorage.getItem(__s26k+k);return v===null?d:JSON.parse(v);}catch(e){return d;}}" +
    "function GM_setValue(k,v){try{localStorage.setItem(__s26k+k,JSON.stringify(v));}catch(e){}}" +
    "function GM_deleteValue(k){try{localStorage.removeItem(__s26k+k);}catch(e){}}" +
    "function GM_listValues(){var r=[];try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k.indexOf(__s26k)===0)r.push(k.slice(__s26k.length));}}catch(e){}return r;}" +
    "var GM={info:GM_info,addStyle:GM_addStyle,getValue:function(k,d){return Promise.resolve(GM_getValue(k,d));}," +
    "setValue:function(k,v){return Promise.resolve(GM_setValue(k,v));},deleteValue:function(k){return Promise.resolve(GM_deleteValue(k));}," +
    "listValues:function(){return Promise.resolve(GM_listValues());}};";
  return "(function(){" + shim + "\n" + (s.prelude || "") + "\n" + s.code + "\n})();";
}
function injector(s) {
  const page = pageSource(s);
  const mark = "data-s26us-" + s.id;
  return "(function(){var c=" + JSON.stringify(page) + ",m=" + JSON.stringify(mark) + ",d=document.documentElement;" +
    "try{var e=document.createElement('script');e.textContent='document.documentElement.setAttribute('+JSON.stringify(m)+',\"1\");'+c;" +
    "(document.head||d).appendChild(e);e.remove();}catch(x){}" +
    "if(d.hasAttribute(m)){d.removeAttribute(m);}else{try{window.eval(c);}catch(x){browser.runtime.sendMessage({userScriptError:" +
    JSON.stringify(s.id) + ",error:String(x)});}}})();";
}
/* Purpose: resolve the built-in @require without adding network loading to arbitrary user scripts.
 * Contract: assets are read once; Preact's CommonJS export stays local to the userscript closure. */
async function adguardScript() {
  if (!bundled) {
    const read = async file => {
      const r = await fetch(browser.runtime.getURL("adguard/" + file));
      if (!r.ok) throw new Error("Missing bundled asset: " + file);
      return r.text();
    };
    bundled = Promise.all([read("preact-8.2.6.min.js"), read("defaults.js"), read("fingerprintingblocker.user.js")])
      .then(([preact, defaults, code]) => ({ id: "builtin-adguard", name: "AdGuard FingerprintingBlocker", version: "1.0.0",
        code, prelude: "var preact=(function(){var module={exports:{}};\n" + preact + "\nreturn module.exports;})();\n" + defaults,
        matches: ["http://*/*", "https://*/*"], runAt: "document-start", noframes: false }));
  }
  return bundled;
}
async function apply(list, adguard) {
  const scripts = adguard ? [await adguardScript(), ...list] : list;
  for (const r of regs) { try { await r.unregister(); } catch (e) {} }
  regs = [];
  let errors = 0;
  for (const s of scripts) {
    if (s.id === "builtin-adguard") {
      // Purpose: register the locally packaged upstream closure in the real page world, without eval or DOM insertion.
      // Invocation: Noise Engine AdGuard. Contract: nonpersistent, all matching frames including inherited origins;
      // the isolated listener reports startup errors through the same bounded native Diag channel as user scripts.
      // Verification: tools/userscripts-check.js validates options and generated bundle equality; Firefox lab runs it.
      try {
        regs.push(await browser.contentScripts.register({ matches: s.matches, allFrames: true, matchAboutBlank: true,
          runAt: "document_start", js: [{ code: "window.addEventListener('s26-adguard-error',e=>browser.runtime.sendMessage({userScriptError:'builtin-adguard',error:String(e.detail).slice(0,500)}));" }] }));
        await browser.scripting.registerContentScripts([{ id: "s26-adguard", matches: s.matches, allFrames: true,
          matchOriginAsFallback: true, runAt: "document_start", world: "MAIN", persistAcrossSessions: false,
          js: ["adguard/bundled.js"] }]);
        regs.push({ unregister: () => browser.scripting.unregisterContentScripts({ ids: ["s26-adguard"] }) });
        port.postMessage({ ok: s.id });
      } catch (e) { errors++; port.postMessage({ error: String(e), id: s.id }); }
      continue;
    }
    const isRe = p => p.length > 1 && p[0] === "/" && p[p.length - 1] === "/";
    const inc = (s.includes || []).filter(p => p !== "*" && !isRe(p));
    const opts = { matches: s.matches && s.matches.length ? s.matches : ["<all_urls>"], js: [{ code: injector(s) }],
      runAt: runAt(s.runAt), allFrames: !s.noframes };
    if (!(s.matches && s.matches.length) && inc.length && !(s.includes || []).includes("*")) opts.includeGlobs = inc;
    const exg = (s.excludes || []).filter(p => !isRe(p)); if (exg.length) opts.excludeGlobs = exg;
    if (s.excludeMatches && s.excludeMatches.length) opts.excludeMatches = s.excludeMatches;
    try { regs.push(await browser.contentScripts.register(opts)); port.postMessage({ ok: s.id }); }
    catch (e) { errors++; port.postMessage({ error: String(e), id: s.id }); }
  }
  if (!errors) port.postMessage({ ready: true, adguard });
}
browser.runtime.onMessage.addListener(m => {
  if (m && m.userScriptError) port.postMessage({ id: m.userScriptError, error: String(m.error).slice(0, 500) });
});
port.onMessage.addListener(m => {
  if (m && Array.isArray(m.scripts)) pending = pending.then(() => apply(m.scripts, m.adguard === true))
    .catch(e => port.postMessage({ error: String(e) }));
});
