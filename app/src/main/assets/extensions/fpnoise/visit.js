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
 * Also: navigator.language/languages follow the tab's per-visit language (the page's own Intl default locale, which the
 * parent sets per visit through BrowsingContext.languageOverride, experiment/prefs.js setVisitProfiles), speechSynthesis
 * .getVoices() returns a random subset of the real voices (Gecko's voice hiding is off, FingerprintPolicy), PermissionStatus
 * .state reads "denied" instead of "prompt" for notifications / push / persistent-storage on some visits, and system colour
 * keywords (Canvas, ButtonFace, ...) read back from getComputedStyle with a small per-visit shift.
 * Timezone, language (Intl + Accept-Language) and user agent (navigator + header) are per-visit NATIVE overrides set by
 * experiment/prefs.js, not here. NOT covered: values read inside workers other than what Gecko itself passes on.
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
  const cores = [2, 3, 4, 6, 8, 10, 12][pick(7, "cores")];
  const quotaFrac = (1 + pick(512, "quota")) / 4096;   // quota reads 0.02 %..12.5 % lower (emulator quota 622 MB was below the old fixed cut)
  const gamut = pick(3, "gamut"), hdr = !!pick(2, "hdr"), vhdr = !!pick(2, "vhdr"), rt = !!pick(2, "rt");
  // 2 more JS-only answers (CSS unchanged): 24 -> 144 profiles (4d7481d drew the same profile on both Lab loads)
  const contrast = ["no-preference", "more", "less"][pick(3, "contrast")], inverted = pick(4, "inv") === 0;
  const f64 = new Float64Array(1), i64 = new BigInt64Array(f64.buffer);
  const permDeny = { "notifications": !!pick(2, "pn"), "push": null, "persistent-storage": !!pick(2, "ps") };
  permDeny.push = permDeny.notifications;            // push follows notifications, like Firefox
  const SYS = /^(canvas|canvastext|buttonface|buttontext|buttonborder|field|fieldtext|highlight|highlighttext|selecteditem|selecteditemtext|linktext|visitedtext|activetext|mark|marktext|graytext|accentcolor|accentcolortext|activeborder|activecaption|appworkspace|background|buttonhighlight|buttonshadow|captiontext|inactiveborder|inactivecaption|inactivecaptiontext|infobackground|infotext|menu|menutext|scrollbar|threeddarkshadow|threedface|threedhighlight|threedlightshadow|threedshadow|window|windowframe|windowtext)$/i;
  function shiftColor(s, kw) {                      // "rgb(r, g, b)" / "rgba(r, g, b, a)": one channel moved 1..3, same per visit
    const m = /^(rgba?\()(\d+), (\d+), (\d+)(.*)$/.exec(s); if (!m) return s;
    const c = [+m[2], +m[3], +m[4]], h = hash("sys:" + kw), ch = h % 3, d = 1 + ((h >>> 2) % 3);
    c[ch] = c[ch] + d <= 255 ? c[ch] + d : c[ch] - d;
    return m[1] + c[0] + ", " + c[1] + ", " + c[2] + m[5];
  }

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
    // a native setter is re-exported too (as noise.js does for innerHTML): putting the Xray-side setter itself on the page
    // object made every page `el.style.color = x` throw "Permission denied to access object" (build 215, CSSStyleProperties)
    const set = d.set;
    Object.defineProperty(W[cls].prototype, prop, { configurable: true, enumerable: d.enumerable,
      set: set && exportAccessor(function (v) { Reflect.apply(set, this, [v]); }, win, prop, "set"),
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
  const MQ = /^\s*\(\s*(color-gamut|dynamic-range|video-dynamic-range|prefers-reduced-transparency|prefers-contrast|inverted-colors)\s*:\s*([a-z0-9-]+)\s*\)\s*$/i;
  function mq(media, v) {
    const m = MQ.exec(media); if (!m) return v;
    const f = m[1].toLowerCase(), val = m[2].toLowerCase();
    if (f === "color-gamut") { const i = ["srgb", "p3", "rec2020"].indexOf(val); return i < 0 ? v : i <= gamut; }
    if (f === "dynamic-range" || f === "video-dynamic-range") { const on = f === "dynamic-range" ? hdr : vhdr; return val === "high" ? on : val === "standard" ? true : v; }
    if (f === "prefers-contrast") return ["no-preference", "more", "less", "custom"].indexOf(val) < 0 ? v : val === contrast;
    if (f === "inverted-colors") return val === "inverted" ? inverted : val === "none" ? !inverted : v;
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
        // width only, 1 family in 12: a random SUBSET of fonts reads as present (1bd121a used 2 in 5 for width and height: every font read as present)
        return ff && prop === "offsetWidth" && hash(prop + ":" + ff) % 12 === 0 ? v + 1 : v;
      });
    }
    if (W.Math) {
      for (const name of ["acos", "acosh", "asin", "asinh", "atan", "atanh", "atan2", "cbrt", "cos", "cosh", "exp", "expm1",
                          "log", "log1p", "log10", "log2", "sin", "sinh", "tan", "tanh"]) {
        // Math is a plain JS object: read the native from the Xray, else from the page's own Math (document_start, untouched)
        const d = Object.getOwnPropertyDescriptor(win.Math, name) || Object.getOwnPropertyDescriptor(W.Math, name);
        if (!d || typeof d.value !== "function") continue;
        const orig = d.value;
        // Reflect.apply with our own array: the page's Function.prototype.apply cannot read this realm's arguments object
        // (build 1bd121a threw "Permission denied to access property length" on every Math call, CI Lab 12:10Z)
        putMethod(win, W.Math, name, d, function (a, b) { return step(Reflect.apply(orig, null, [a, b]), name + ":" + a + "," + b); });
      }
    }
    for (const [prop, add] of [["width", screenDx], ["availWidth", screenDx], ["height", screenDy], ["availHeight", screenDy]]) {
      wrapGetter(win, "Screen", prop, v => typeof v === "number" ? v + add : v);
    }
    wrapGetter(win, "MediaQueryList", "matches", (v, l) => mq(l.media, v));
    wrapGetter(win, "Navigator", "hardwareConcurrency", () => cores);
    // language(s) = the page's own Intl default locale, which follows the native per-visit languageOverride
    let langs = null;
    const pageLocale = () => { try { return new W.Intl.DateTimeFormat().resolvedOptions().locale; } catch (e) { return null; } };
    wrapGetter(win, "Navigator", "language", v => pageLocale() || v);
    wrapGetter(win, "Navigator", "languages", v => {
      const l = pageLocale(); if (!l) return v;
      if (!langs || langs[0] !== l) { const a = l.split("-")[0]; langs = W.Object.freeze(cloneInto(a !== l ? [l, a] : [l], win)); }
      return langs;
    });
    if (win.SpeechSynthesis) wrapMethod(win, win.SpeechSynthesis.prototype, "getVoices", list => {
      const out = new W.Array();
      for (let i = 0; i < list.length; i++) if (hash("voice:" + list[i].name + list[i].lang) % 5 < 3) out.push(list[i]);
      if (!out.length && list.length) out.push(list[hash("voice0") % list.length]);
      return out;
    });
    wrapGetter(win, "PermissionStatus", "state", (v, st) => v === "prompt" && permDeny[st.name] ? "denied" : v);
    // system colour keywords: remember computed declarations of elements whose inline colour is a system keyword
    const sysDecls = new WeakMap();
    const gcsOwner = Object.getOwnPropertyDescriptor(win, "getComputedStyle") ? win : (win.Window && win.Window.prototype);
    if (gcsOwner) wrapMethod(win, gcsOwner, "getComputedStyle", (decl, self, args) => {
      const el = args[0], kw = el && el.style && (el.style.color || "").trim();
      if (decl && kw && SYS.test(kw)) sysDecls.set(decl, kw.toLowerCase());
      return decl;
    });
    // Gecko 162 names the computed-style interface CSSStyleProperties (libxul has no "CSS2Properties"; 4d7481d wrapped the
    // old name, so the Lab cssSystem row never changed); both names tried
    for (const cls of ["CSSStyleProperties", "CSS2Properties"]) wrapGetter(win, cls, "color", (v, d) => sysDecls.has(d) ? shiftColor(v, sysDecls.get(d)) : v);
    if (win.CSSStyleDeclaration) wrapMethod(win, win.CSSStyleDeclaration.prototype, "getPropertyValue",
      (v, d, args) => sysDecls.has(d) && String(args[0]).toLowerCase() === "color" ? shiftColor(v, sysDecls.get(d)) : v);
    if (win.HTMLMediaElement) wrapMethod(win, win.HTMLMediaElement.prototype, "canPlayType",
      (r, el, args) => r === "probably" && hash("type:" + args[0]) % 3 === 0 ? "maybe" : r);
    if (win.StorageManager) {
      const d = Object.getOwnPropertyDescriptor(win.StorageManager.prototype, "estimate");
      if (d && typeof d.value === "function") {
        const orig = d.value;
        putMethod(win, W.StorageManager.prototype, "estimate", d, function () {
          return Reflect.apply(orig, this, arguments).then(exportFunction(r => {
            try { if (r && typeof r.quota === "number" && r.quota > 0) r.wrappedJSObject.quota = Math.floor(r.quota * (1 - quotaFrac)); } catch (e) {}
            return r; }, win));
        });
      }
    }
  };
})();
