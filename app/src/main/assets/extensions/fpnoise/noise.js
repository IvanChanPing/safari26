/* noise.js — Safari's Web Audio fingerprinting noise, ported from WebKit (audit tmp/safari-fp-re/codex/answer.md,
 * source rev cacd76e6 + iOS 27.2.1 WebCore disassembly):
 *  - AudioUtilities::applyNoise: every sample x != 0 is multiplied by m = table[hash(x) % size], each table cell one
 *    normal draw N(1, sd) made lazily; size = 2048 - (random & 0x3ff) = 1025..2048; a fresh table per call.
 *  - OfflineAudioContext: rendered buffer noised once, sd = 0.001 base + 0.01 per oscillator / dynamics compressor /
 *    AudioBasicProcessorNode (biquad / delay / wave shaper / IIR filter) made on that context (WebKit sums the nodes in the rendered graph).
 *  - AnalyserNode getFloat/ByteFrequencyData: sd 0.25 on the linear FFT magnitude (= +20*log10(m) dB here).
 * Runs in the page's world through exportFunction (Firefox content-script Xrays), so page code sees normal functions.
 * Gecko itself has no audio noise target (box test 2026-12-09), hence this script. Status: phone UNVERIFIED. */
(function () {
  "use strict";
  const all = typeof S26_FP_ALL !== "undefined" && S26_FP_ALL;
  if (!all && !browser.extension.inIncognitoContext) return;
  const W = window.wrappedJSObject;
  if (!W) return;

  /* ---- Canvas: WebKit CanvasNoiseInjection (exact port in canvasnoise.js). WebKit noises the pixels a page reads back
   * (toDataURL / toBlob / convertToBlob: CanvasBase::makeRenderingResultsAvailable; getImageData:
   * postProcessPixelBufferResults on the returned buffer). WebGL readPixels is NOT noised in WebKit, so not here.
   * Salt = per tab per registrable domain from background.js; the noise only starts once the salt has arrived (the
   * request is sent at document_start, before page scripts normally read a canvas). ---- */
  let salt = null;
  const host = location.hostname, parts = host.split(".");
  const two = parts.length > 2 && parts[parts.length - 1].length === 2 && /^(co|com|org|net|gov|ac|edu|ne|or|go)$/.test(parts[parts.length - 2]);
  const domain = /^[0-9.:]+$/.test(host) ? host : parts.slice(two ? -3 : -2).join(".");
  // salt = 64 bits from FNV-1a over (session secret + site), two different offset bases; never 0 (0 = WebKit test mode)
  const fnv = (seed) => { let h = seed >>> 0; const feed = x => { h ^= x & 0xff; h = Math.imul(h, 16777619) >>> 0; };
    for (const w of S26_FP_SECRET) for (let k = 0; k < 4; k++) feed(w >>> (k * 8));
    for (let k = 0; k < domain.length; k++) { const c = domain.charCodeAt(k); feed(c); feed(c >> 8); }
    return h >>> 0; };
  if (typeof S26_FP_SECRET !== "undefined") { salt = [fnv(0x811c9dc5), fnv(0x01000193)]; if (!salt[0] && !salt[1]) salt[0] = 1; }
  const noiseRGBA = (data, w, h) => {      // data = page Uint8ClampedArray (Xray): copy out, noise, copy back
    const a = Uint8Array.from(data); S26CN.noise(a, w, h, salt[0], salt[1]); data.set(a);
  };
  const noisedCopy = canvas => {           // HTML/Offscreen canvas -> a fresh 2D canvas holding the noised pixels
    const w = canvas.width, h = canvas.height;
    if (!salt || !w || !h) return null;
    const t = document.createElement("canvas"); t.width = w; t.height = h;
    const g = t.getContext("2d"); g.drawImage(canvas, 0, 0);
    const img = g.getImageData(0, 0, w, h); noiseRGBA(img.data, w, h); g.putImageData(img, 0, 0);
    return t;
  };
  const canvasOn = typeof S26_FP_CANVAS === "undefined" || S26_FP_CANVAS;
  if (canvasOn) {
  const HC = HTMLCanvasElement.prototype, toDataURL = HC.toDataURL, toBlob = HC.toBlob;
  exportMethod(function () {
    let c = null; try { c = noisedCopy(this); } catch (e) {}   // tainted (cross-origin) canvas: let the real call throw
    return toDataURL.apply(c || this, arguments);
  }, W.HTMLCanvasElement.prototype, "toDataURL", toDataURL);
  exportMethod(function () {
    let c = null; try { c = noisedCopy(this); } catch (e) {}
    return toBlob.apply(c || this, arguments);
  }, W.HTMLCanvasElement.prototype, "toBlob", toBlob);
  const getImageData = CanvasRenderingContext2D.prototype.getImageData;
  exportMethod(function () {
    const img = getImageData.apply(this, arguments);
    if (salt) noiseRGBA(img.data, img.width, img.height);
    return img;
  }, W.CanvasRenderingContext2D.prototype, "getImageData", getImageData);
  if (W.OffscreenCanvas && typeof OffscreenCanvas !== "undefined") {
    const convertToBlob = OffscreenCanvas.prototype.convertToBlob;
    exportMethod(function () {
      let c = null; try { c = noisedCopy(this); } catch (e) {}
      if (!c) return convertToBlob.apply(this, arguments);
      const o = new OffscreenCanvas(c.width, c.height); o.getContext("2d").drawImage(c, 0, 0);
      return convertToBlob.apply(o, arguments);
    }, W.OffscreenCanvas.prototype, "convertToBlob", convertToBlob);
  }
  }   // canvasOn

  /* ---- Frames (2026-12-10 fix): a same-origin about:blank frame is usable by the page before Firefox injects this
   * script into it (bug 1415539 / 1424176), so its first OfflineAudioContext read was un-noised (box RUN 12). The
   * parent therefore applies the audio noise to every same-origin child window itself, synchronously, when the page
   * reaches it: iframe/frame/object contentWindow + contentDocument, and window[i] after any DOM insertion. The
   * child's own copy of this script still runs later and re-wraps the same natives (last one wins, no double noise).
   * Same mechanism as CanvasBlocker lib/iframeProtection.js (MPL-2.0); write/MutationObserver/open parts ported from it. */
  // accessor that reads like the native one: name "get x"/"set x", source "function x() { [native code] }"
  function exportAccessor(fn, win, prop, kind) {
    const f = exportFunction(fn, cloneInto({}, win), { defineAs: prop });
    try { Object.defineProperty(XPCNativeWrapper.unwrap(f), "name", { value: kind + " " + prop, configurable: true }); } catch (e) {}
    return f;
  }
  function exportMethod(fn, target, name, native) {
    const f = exportFunction(fn, target, { defineAs: name });
    try { Object.defineProperty(XPCNativeWrapper.unwrap(f), "length", { value: native.length, configurable: true }); } catch (e) {}
    return f;
  }
  function protectAudio(win) {
    const W = win.wrappedJSObject;
    if (!W) return;
    /* ---- AudioContext.outputLatency: WebKit AudioContext.cpp:222-231 returns 0 when not playing, else 512/sampleRate ---- */
    if (W.AudioContext) {
      const d = Object.getOwnPropertyDescriptor(win.AudioContext.prototype, "outputLatency");
      if (d && d.get) Object.defineProperty(W.AudioContext.prototype, "outputLatency", { configurable: true, enumerable: true,
        get: exportAccessor(function () { return this.state === "running" ? 512 / this.sampleRate : 0; }, win, "outputLatency", "get") });
    }
    if (!W.BaseAudioContext) return;

    function gauss(mean, sd) {       // Box-Muller, like std::normal_distribution<float>(mean, sd)
      let u = 0; while (u === 0) u = Math.random();
      return mean + sd * Math.sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * Math.random());
    }
    const f64 = new Float64Array(1), u32 = new Uint32Array(f64.buffer);
    function makeTable(sd) {
      const size = 2048 - (Math.floor(Math.random() * 4294967296) & 0x3ff);
      const cells = new Float64Array(size), filled = new Uint8Array(size);
      return v => { f64[0] = v; const k = ((u32[0] ^ Math.imul(u32[1], 2654435761)) >>> 0) % size;
        if (!filled[k]) { cells[k] = gauss(1, sd); filled[k] = 1; } return cells[k]; };
    }
    function noiseSamples(arr, sd) {   // arr = page Float32Array (via Xray); copy out, noise, copy back
      const a = Float32Array.from(arr), m = makeTable(sd);
      for (let i = 0; i < a.length; i++) if (a[i] !== 0) a[i] *= m(a[i]);
      // The destination is page-owned; share the sample array into that realm.
      arr.set(cloneInto(a, win));
    }

    const nodes = new WeakMap();      // context -> count of oscillator / compressor / biquad nodes
    const done = new WeakSet();       // buffers already noised (WebKit clears the pending multiplier after one pass)
    const BAC = W.BaseAudioContext.prototype;
    for (const name of ["createOscillator", "createDynamicsCompressor", "createBiquadFilter", "createDelay", "createWaveShaper", "createIIRFilter"]) {
      const orig = win.BaseAudioContext.prototype[name];
      if (typeof orig !== "function") continue;
      // Use this realm's intrinsic so page apply() never reads privileged arguments.length.
      exportMethod(function () { nodes.set(this, (nodes.get(this) || 0) + 1); return Reflect.apply(orig, this, arguments); },
        BAC, name, orig);
    }
    function noiseBuffer(ctx, buf) {
      if (!buf || done.has(buf)) return;
      const sd = 0.001 + 0.01 * (nodes.get(ctx) || 0);
      for (let c = 0; c < buf.numberOfChannels; c++) noiseSamples(buf.getChannelData(c), sd);
      // Both completion consumers share this buffer; mark it only after successful processing.
      done.add(buf);
    }
    if (W.OfflineAudioContext) {
      const OP = W.OfflineAudioContext.prototype, start = win.OfflineAudioContext.prototype.startRendering;
      exportMethod(function () {
        const ctx = this;
        // capture listener: runs before the page's own oncomplete on the same target
        ctx.addEventListener("complete", exportFunction(e => noiseBuffer(ctx, e.renderedBuffer), win), { capture: true });
        return Reflect.apply(start, ctx, arguments).then(exportFunction(buf => { noiseBuffer(ctx, buf); return buf; }, win));
      }, OP, "startRendering", start);
    }
    if (W.AnalyserNode) {
      // WebKit RealtimeAnalyser.cpp:175-230: N(1, 0.25) noise on the smoothed LINEAR FFT magnitudes, then the dB (float) or
      // byte conversion. Here: read the native dB values once, go back to linear, noise with one table keyed by the
      // magnitude itself, convert again: byte = clamp(255 * (dB - minDecibels) / (maxDecibels - minDecibels)).
      const AP = win.AnalyserNode.prototype, gf = AP.getFloatFrequencyData;
      const noisedDb = node => {
        const f = new Float32Array(node.frequencyBinCount); gf.call(node, f); const m = makeTable(0.25);
        for (let i = 0; i < f.length; i++) { const mag = Math.pow(10, f[i] / 20); f[i] = 20 * Math.log10(mag * m(mag)); }
        return f;
      };
      exportMethod(function (arr) {
        const f = noisedDb(this), n = Math.min(arr.length, f.length);
        for (let i = 0; i < n; i++) arr[i] = f[i];
      }, W.AnalyserNode.prototype, "getFloatFrequencyData", gf);
      exportMethod(function (arr) {
        const f = noisedDb(this), n = Math.min(arr.length, f.length), lo = this.minDecibels, range = this.maxDecibels - lo;
        for (let i = 0; i < n; i++) { let v = 255 * (f[i] - lo) / range; if (!(v > 0)) v = 0; if (v > 255) v = 255; arr[i] = v | 0; }
      }, W.AnalyserNode.prototype, "getByteFrequencyData", AP.getByteFrequencyData);
    }
  }
  const patchedDocs = new WeakSet();
  const failedDocs = new WeakMap();   // doc -> { tries, error } for same-origin installs that threw (retried, max 3)
  function protectWindow(win) {    // win = Xray of a window; skip cross-origin and already-protected documents
    let doc; try { doc = win.document; } catch (e) { return; }   // cross-origin: its own copy of this script covers it
    if (!doc || patchedDocs.has(doc)) return;
    const f = failedDocs.get(doc);
    if (f && f.tries >= 3) return;
    // re-running is safe: both installers read the natives from the Xray, so a retry replaces, never stacks, wrappers
    // S26_VISIT (visit.js, same registration): per-page-load changes to sizes, fonts, math, screen, media queries...
    try { if (typeof S26_VISIT === "function") { try { S26_VISIT(win); } catch (e) { console.error("visit.js", e); } } protectAudio(win); protectFrames(win); patchedDocs.add(doc); failedDocs.delete(doc); }
    catch (e) { failedDocs.set(doc, { tries: (f ? f.tries : 0) + 1, error: String(e) }); }   // NOT marked: next access retries
  }
  function scanFrames(win) { let n = 0; try { n = win.length; } catch (e) { return; } for (let i = 0; i < n; i++) { let c; try { c = win[i]; } catch (e) { continue; } if (c) protectWindow(c); } }
  function protectFrames(win) {
    const W = win.wrappedJSObject;
    for (const cls of ["HTMLIFrameElement", "HTMLFrameElement", "HTMLObjectElement"]) {
      if (!W[cls] || !win[cls]) continue;
      for (const prop of ["contentWindow", "contentDocument"]) {
        const d = Object.getOwnPropertyDescriptor(win[cls].prototype, prop);
        if (!d || !d.get) continue;
        const get = d.get;
        Object.defineProperty(W[cls].prototype, prop, { configurable: true, enumerable: d.enumerable,
          get: exportAccessor(function () { const v = Reflect.apply(get, this, []);
            if (v) { try { protectWindow(prop === "contentWindow" ? v : v.defaultView); } catch (e) {} }
            return v; }, win, prop, "get") });
      }
    }
    // window[i] / frames[i] cannot be intercepted, so check the child frames right after anything that can insert one
    const after = (cls, name) => { if (!W[cls] || !win[cls]) return; const f = Object.getOwnPropertyDescriptor(win[cls].prototype, name);
      if (!f || typeof f.value !== "function") return; const orig = f.value;
      exportMethod(function () { const r = Reflect.apply(orig, this, arguments); scanFrames(win); return r; },
        W[cls].prototype, name, orig); };
    // every DOM method that can connect a frame (Node / ParentNode / ChildNode / Element / ShadowRoot / Range / Document)
    for (const n of ["appendChild", "insertBefore", "replaceChild"]) after("Node", n);
    for (const n of ["append", "prepend", "replaceChildren", "moveBefore", "after", "before", "replaceWith", "insertAdjacentElement", "insertAdjacentHTML", "insertAdjacentText", "setHTMLUnsafe"]) after("Element", n);
    for (const n of ["append", "prepend", "replaceChildren", "moveBefore"]) after("Document", n);
    for (const n of ["append", "prepend", "replaceChildren", "moveBefore", "setHTMLUnsafe"]) after("ShadowRoot", n);
    for (const n of ["insertNode", "surroundContents"]) after("Range", n);
    // document.write / writeln: written piece by piece with a frame check after each piece, so a frame written early in
    // the string is protected before a script later in the same string runs (ported from CanvasBlocker
    // lib/iframeProtection.js protectDocumentWrite, MPL-2.0)
    for (const n of ["write", "writeln"]) {
      const cls = W.HTMLDocument && Object.getOwnPropertyDescriptor(win.HTMLDocument.prototype, n) ? "HTMLDocument" : "Document";
      const f = Object.getOwnPropertyDescriptor(win[cls].prototype, n), write = Object.getOwnPropertyDescriptor(win[cls].prototype, "write").value;
      if (!f || typeof f.value !== "function") continue;
      exportMethod(function () {
        for (let i = 0; i < arguments.length; i++) {
          const str = "" + arguments[i];
          const parts = n === "write" && /^\s*<!doctype/i.test(str) && !/frame/i.test(str) ? [str] : str.split(/(?=<)/);
          for (const part of parts) { Reflect.apply(write, this, [part]); scanFrames(win); }
        }
        if (n === "writeln") Reflect.apply(write, this, ["\n"]);
      }, W[cls].prototype, n, f.value);
    }
    // frames the HTML parser creates while the page loads (CanvasBlocker enableMutationObserver: until DOMContentLoaded)
    try {
      const mo = new win.MutationObserver(exportFunction(() => scanFrames(win), win));
      mo.observe(win.document, { subtree: true, childList: true });
      win.document.addEventListener("DOMContentLoaded", exportFunction(() => mo.disconnect(), win), { once: true });
    } catch (e) {}
    // window.open: a same-origin popup (e.g. about:blank) is usable before its own script runs (CanvasBlocker protectWindowOpen)
    // call the PAGE's open (the content-script one gives the page a cross-origin-looking window, box RUN 15), then reach
    // the new window through the Xray document getter, exactly like CanvasBlocker
    { const f = Object.getOwnPropertyDescriptor(W, "open"), getDocument = (Object.getOwnPropertyDescriptor(win, "document") || {}).get;
      if (f && typeof f.value === "function" && getDocument) { const open = f.value;
        exportMethod(function () { const nw = Reflect.apply(open, this, arguments);
          if (nw) { try { protectWindow(getDocument.call(nw).defaultView); } catch (e) {} } return nw; },
          W, "open", open); } }
    for (const [cls, prop] of [["Element", "innerHTML"], ["Element", "outerHTML"], ["ShadowRoot", "innerHTML"]]) {
      if (!W[cls] || !win[cls]) continue;
      const d = Object.getOwnPropertyDescriptor(win[cls].prototype, prop);
      if (!d || !d.set) continue; const set = d.set;
      Object.defineProperty(W[cls].prototype, prop, { configurable: true, enumerable: d.enumerable, get: d.get && exportAccessor(function () { return Reflect.apply(d.get, this, []); }, win, prop, "get"),
        set: exportAccessor(function (v) { Reflect.apply(set, this, [v]); scanFrames(win); }, win, prop, "set") });
    }
  }
  protectWindow(window);
})();
