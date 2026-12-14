/* visit.js — per-PAGE-LOAD fingerprint changes (user 2026-12-14: "every value must change on every visit", both noise
 * engines, stock engine). A new random seed is drawn for every document, so the values below differ on every visit and
 * stay the same inside one page (a page reading twice sees the same answer, layouts stay consistent).
 * Method: exportFunction wrappers defined on the page's prototypes, the same Xray method noise.js uses for audio; the Lab
 * "lies" row (native toString, no .prototype, no own navigator props) stayed empty with those (phone, build 211).
 * Covered: DOMRect sizes (getBoundingClientRect / getClientRects on Element + Range, x/y/width/height scaled by one tiny
 * factor), font probing (offsetWidth/offsetHeight of elements with an inline font-family get +1 px for some families),
 * Math (transcendental results moved by at most one last-bit step), screen size (screen.* height + up to 120 px, width +
 * up to 8 px), matchMedia().matches for colour-gamut / dynamic-range / video-dynamic-range / prefers-reduced-transparency
 * (CSS itself unchanged), canPlayType ("probably" -> "maybe" for some types), storage quota (minus 1..2048 MiB),
 * navigator.hardwareConcurrency (2/4/6/8).
 * NOT covered (stable or uniform): workers (a content script cannot run there), timezone / language / user agent,
 * system colours, speech voices.
 * Invocation: noise.js protectWindow(win) calls S26_VISIT(win) for the page and every same-origin child frame. */
var S26_VISIT = (function () {
  "use strict";
  const seed = crypto.getRandomValues(new Uint32Array(4));
  function hash(str) {                       // 32-bit mix of the page seed and a string
    let h = (seed[0] ^ 0x9e3779b9) >>> 0;
    for (let i = 0; i < str.length; i++) { h = Math.imul(h ^ str.charCodeAt(i), 0x85ebca6b); h ^= h >>> 13; }
    h = Math.imul(h ^ seed[1], 0xc2b2ae35); h ^= h >>> 16;
    return h >>> 0;
  }
  const pick = (n, salt) => hash("pick:" + salt) % n;
  // one tiny DOMRect factor per page: 1 +/- (1e-6 .. 1e-5)
  const rectF = 1 + ((seed[2] % 9000) + 1000) * 1e-9 * (seed[2] & 1 ? 1 : -1);
  const screenDy = 8 + (seed[3] % 113), screenDx = seed[3] >>> 29;   // 8..120 and 0..7 px
  const cores = [2, 4, 6, 8][pick(4, "cores")];
  const quotaCut = (1 + pick(2048, "quota")) * 1048576;
  const gamut = pick(3, "gamut"), hdr = !!pick(2, "hdr"), vhdr = !!pick(2, "vhdr"), rt = !!pick(2, "rt");
  const f64 = new Float64Array(1), i64 = new BigInt64Array(f64.buffer);

  function exportAccessor(fn, win, prop, kind) {
    const f = exportFunction(fn, cloneInto({}, win), { defineAs: prop });
    try { Object.defineProperty(XPCNativeWrapper.unwrap(f), "name", { value: kind + " " + prop, configurable: true }); } catch (e) {}
    return f;
  }
  // a method that reads like the native one; defined with the native property's own attributes (not enumerable)
  function putMethod(win, target, name, nativeDesc, fn) {
    const f = exportFunction(fn, cloneInto({}, win), { defineAs: name });
    try { Object.defineProperty(XPCNativeWrapper.unwrap(f), "length", { value: nativeDesc.value.length, configurable: true }); } catch (e) {}
    Object.defineProperty(target, name, { value: f, writable: nativeDesc.writable, enumerable: nativeDesc.enumerable, configurable: true });
  }
  function wrapGetter(win, cls, prop, fn) {   // fn(nativeValue, thisXray) -> value
    const W = win.wrappedJSObject;
    if (!W[cls] || !win[cls]) return;
    const d = Object.getOwnPropertyDescriptor(win[cls].prototype, prop);
    if (!d || !d.get) return;
    const get = d.get;
    Object.defineProperty(W[cls].prototype, prop, { configurable: true, enumerable: d.enumerable, set: d.set,
      get: exportAccessor(function () { const v = Reflect.apply(get, this, []); try { return fn(v, this); } catch (e) { return v; } }, win, prop, "get") });
  }
  function wrapMethod(win, owner, name, fn) { // owner = Xray object holding the native (e.g. win.Element.prototype)
    const d = owner && Object.getOwnPropertyDescriptor(owner, name);
    if (!d || typeof d.value !== "function") return;
    const orig = d.value;
    putMethod(win, owner.wrappedJSObject || XPCNativeWrapper.unwrap(owner), name, d, function () {
      const r = Reflect.apply(orig, this, arguments); try { return fn(r, this, arguments); } catch (e) { return r; } });
  }

  function scaleRect(r) { if (r) { const x = r.x, y = r.y, w = r.width, h = r.height; r.x = x * rectF; r.y = y * rectF; r.width = w * rectF; r.height = h * rectF; } return r; }
  function scaleList(l) { if (l) for (let i = 0; i < l.length; i++) scaleRect(l[i]); return l; }
  function step(r, key) {                    // r moved by -1, 0 or +1 last-bit step, the same way for the same input
    if (typeof r !== "number" || !isFinite(r) || r === 0 || Number.isInteger(r)) return r;
    const k = hash(key) % 3;
    if (k === 0) return r;
    f64[0] = r; i64[0] += ((k === 1) === (r > 0)) ? 1n : -1n; return f64[0];
  }
  const MQ = /^\s*\(\s*(color-gamut|dynamic-range|video-dynamic-range|prefers-reduced-transparency)\s*:\s*([a-z0-9-]+)\s*\)\s*$/i;
  function mq(media, v) {
    const m = MQ.exec(media); if (!m) return v;
    const f = m[1].toLowerCase(), val = m[2].toLowerCase();
    if (f === "color-gamut") { const i = ["srgb", "p3", "rec2020"].indexOf(val); return i < 0 ? v : i <= gamut; }
    if (f === "dynamic-range" || f === "video-dynamic-range") { const on = f === "dynamic-range" ? hdr : vhdr; return val === "high" ? on : val === "standard" ? true : v; }
    return val === "reduce" ? rt : val === "no-preference" ? !rt : v;
  }

  return function protect(win) {
    const W = win.wrappedJSObject;
    if (!W) return;
    for (const cls of ["Element", "Range"]) {
      if (!win[cls]) continue;
      wrapMethod(win, win[cls].prototype, "getBoundingClientRect", r => scaleRect(r));
      wrapMethod(win, win[cls].prototype, "getClientRects", l => scaleList(l));
    }
    for (const prop of ["offsetWidth", "offsetHeight"]) {
      wrapGetter(win, "HTMLElement", prop, (v, el) => {
        const ff = el.style && el.style.fontFamily;
        return ff && hash(prop + ":" + ff) % 5 < 2 ? v + 1 : v;
      });
    }
    if (W.Math) {
      for (const name of ["acos", "acosh", "asin", "asinh", "atan", "atanh", "atan2", "cbrt", "cos", "cosh", "exp", "expm1",
                          "log", "log1p", "log10", "log2", "sin", "sinh", "tan", "tanh"]) {
        // Math is a plain JS object: read the native from the Xray, else from the page's own Math (document_start, untouched)
        const d = Object.getOwnPropertyDescriptor(win.Math, name) || Object.getOwnPropertyDescriptor(W.Math, name);
        if (!d || typeof d.value !== "function") continue;
        const orig = d.value;
        putMethod(win, W.Math, name, d, function (a, b) { return step(orig.apply(null, arguments), name + ":" + a + "," + b); });
      }
    }
    for (const [prop, add] of [["width", screenDx], ["availWidth", screenDx], ["height", screenDy], ["availHeight", screenDy]]) {
      wrapGetter(win, "Screen", prop, v => typeof v === "number" ? v + add : v);
    }
    wrapGetter(win, "MediaQueryList", "matches", (v, l) => mq(l.media, v));
    wrapGetter(win, "Navigator", "hardwareConcurrency", () => cores);
    if (win.HTMLMediaElement) wrapMethod(win, win.HTMLMediaElement.prototype, "canPlayType",
      (r, el, args) => r === "probably" && hash("type:" + args[0]) % 3 === 0 ? "maybe" : r);
    if (win.StorageManager) {
      const d = Object.getOwnPropertyDescriptor(win.StorageManager.prototype, "estimate");
      if (d && typeof d.value === "function") {
        const orig = d.value;
        putMethod(win, W.StorageManager.prototype, "estimate", d, function () {
          return Reflect.apply(orig, this, arguments).then(exportFunction(r => {
            try { if (r && typeof r.quota === "number" && r.quota > quotaCut) r.wrappedJSObject.quota = r.quota - quotaCut; } catch (e) {}
            return r; }, win));
        });
      }
    }
  };
})();
