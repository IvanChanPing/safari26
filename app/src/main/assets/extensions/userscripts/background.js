/* background.js — Settings > User Scripts engine (UserScripts.kt sends the list over native port "safari26US").
 * Every enabled script becomes one contentScripts registration: @match -> matches, @include -> includeGlobs (on
 * <all_urls>), @exclude -> excludeGlobs, @exclude-match -> excludeMatches, @run-at -> runAt, @noframes -> allFrames.
 * The injected content script puts the script into the PAGE (a <script> element, like Greasemonkey "@grant none");
 * if the page's Content-Security-Policy blocks that, it runs in the content-script sandbox instead. */
let regs = [];
const port = browser.runtime.connectNative("safari26US");
const runAt = r => r === "document-start" ? "document_start" : r === "document-end" ? "document_end" : "document_idle";
function injector(s) {
  const shim = "var GM_info={script:{name:" + JSON.stringify(s.name) + ",version:" + JSON.stringify(s.version || "") + "}};" +
    "var __s26k=" + JSON.stringify("s26us:" + s.id + ":") + ";" +
    "function GM_addStyle(c){var e=document.createElement('style');e.textContent=c;(document.head||document.documentElement).appendChild(e);return e;}" +
    "function GM_getValue(k,d){try{var v=localStorage.getItem(__s26k+k);return v===null?d:JSON.parse(v);}catch(e){return d;}}" +
    "function GM_setValue(k,v){try{localStorage.setItem(__s26k+k,JSON.stringify(v));}catch(e){}}" +
    "function GM_deleteValue(k){try{localStorage.removeItem(__s26k+k);}catch(e){}}" +
    "function GM_listValues(){var r=[];try{for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);if(k.indexOf(__s26k)===0)r.push(k.slice(__s26k.length));}}catch(e){}return r;}" +
    "var GM={info:GM_info,addStyle:GM_addStyle,getValue:function(k,d){return Promise.resolve(GM_getValue(k,d));}," +
    "setValue:function(k,v){return Promise.resolve(GM_setValue(k,v));},deleteValue:function(k){return Promise.resolve(GM_deleteValue(k));}," +
    "listValues:function(){return Promise.resolve(GM_listValues());}};";
  const page = "(function(){" + shim + "\n" + s.code + "\n})();";
  const mark = "data-s26us-" + s.id;
  return "(function(){var c=" + JSON.stringify(page) + ",m=" + JSON.stringify(mark) + ",d=document.documentElement;" +
    "try{var e=document.createElement('script');e.textContent='document.documentElement.setAttribute('+JSON.stringify(m)+',\"1\");'+c;" +
    "(document.head||d).appendChild(e);e.remove();}catch(x){}" +
    "if(d.hasAttribute(m)){d.removeAttribute(m);}else{try{window.eval(c);}catch(x){console.error('user script " + s.id + "',x);}}})();";
}
async function apply(list) {
  for (const r of regs) { try { await r.unregister(); } catch (e) {} }
  regs = [];
  for (const s of list) {
    const isRe = p => p.length > 1 && p[0] === "/" && p[p.length - 1] === "/";
    const inc = (s.includes || []).filter(p => p !== "*" && !isRe(p));
    const opts = { matches: s.matches && s.matches.length ? s.matches : ["<all_urls>"], js: [{ code: injector(s) }],
      runAt: runAt(s.runAt), allFrames: !s.noframes };
    if (!(s.matches && s.matches.length) && inc.length && !(s.includes || []).includes("*")) opts.includeGlobs = inc;
    const exg = (s.excludes || []).filter(p => !isRe(p)); if (exg.length) opts.excludeGlobs = exg;
    if (s.excludeMatches && s.excludeMatches.length) opts.excludeMatches = s.excludeMatches;
    try { regs.push(await browser.contentScripts.register(opts)); port.postMessage({ ok: s.id }); }
    catch (e) { port.postMessage({ error: String(e), id: s.id }); }
  }
}
port.onMessage.addListener(m => { if (m && Array.isArray(m.scripts)) apply(m.scripts); });
