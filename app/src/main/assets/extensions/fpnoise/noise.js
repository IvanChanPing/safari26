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
  exportFunction(function () {
    let c = null; try { c = noisedCopy(this); } catch (e) {}   // tainted (cross-origin) canvas: let the real call throw
    return toDataURL.apply(c || this, arguments);
  }, W.HTMLCanvasElement.prototype, { defineAs: "toDataURL" });
  exportFunction(function () {
    let c = null; try { c = noisedCopy(this); } catch (e) {}
    return toBlob.apply(c || this, arguments);
  }, W.HTMLCanvasElement.prototype, { defineAs: "toBlob" });
  const getImageData = CanvasRenderingContext2D.prototype.getImageData;
  exportFunction(function () {
    const img = getImageData.apply(this, arguments);
    if (salt) noiseRGBA(img.data, img.width, img.height);
    return img;
  }, W.CanvasRenderingContext2D.prototype, { defineAs: "getImageData" });
  if (W.OffscreenCanvas && typeof OffscreenCanvas !== "undefined") {
    const convertToBlob = OffscreenCanvas.prototype.convertToBlob;
    exportFunction(function () {
      let c = null; try { c = noisedCopy(this); } catch (e) {}
      if (!c) return convertToBlob.apply(this, arguments);
      const o = new OffscreenCanvas(c.width, c.height); o.getContext("2d").drawImage(c, 0, 0);
      return convertToBlob.apply(o, arguments);
    }, W.OffscreenCanvas.prototype, { defineAs: "convertToBlob" });
  }
  }   // canvasOn

  /* ---- AudioContext.outputLatency: WebKit AudioContext.cpp:222-231 returns 0 when not playing, else 512/sampleRate ---- */
  if (W.AudioContext) {
    const d = Object.getOwnPropertyDescriptor(AudioContext.prototype, "outputLatency");
    if (d && d.get) Object.defineProperty(W.AudioContext.prototype, "outputLatency", { configurable: true, enumerable: true,
      get: exportFunction(function () { return this.state === "running" ? 512 / this.sampleRate : 0; }, window) });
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
    arr.set(cloneInto(a, window));
  }

  const nodes = new WeakMap();      // context -> count of oscillator / compressor / biquad nodes
  const done = new WeakSet();       // buffers already noised (WebKit clears the pending multiplier after one pass)
  const BAC = W.BaseAudioContext.prototype;
  for (const name of ["createOscillator", "createDynamicsCompressor", "createBiquadFilter", "createDelay", "createWaveShaper", "createIIRFilter"]) {
    const orig = BAC[name];
    if (typeof orig !== "function") continue;
    // Use this realm's intrinsic so page apply() never reads privileged arguments.length.
    exportFunction(function () { nodes.set(this, (nodes.get(this) || 0) + 1); return Reflect.apply(orig, this, arguments); },
      BAC, { defineAs: name });
  }
  function noiseBuffer(ctx, buf) {
    if (!buf || done.has(buf)) return;
    const sd = 0.001 + 0.01 * (nodes.get(ctx) || 0);
    for (let c = 0; c < buf.numberOfChannels; c++) noiseSamples(buf.getChannelData(c), sd);
    // Both completion consumers share this buffer; mark it only after successful processing.
    done.add(buf);
  }
  if (W.OfflineAudioContext) {
    const OP = W.OfflineAudioContext.prototype, start = OP.startRendering;
    exportFunction(function () {
      const ctx = this;
      // capture listener: runs before the page's own oncomplete on the same target
      ctx.addEventListener("complete", exportFunction(e => noiseBuffer(ctx, e.renderedBuffer), window), { capture: true });
      return Reflect.apply(start, ctx, arguments).then(exportFunction(buf => { noiseBuffer(ctx, buf); return buf; }, window));
    }, OP, { defineAs: "startRendering" });
  }
  if (W.AnalyserNode) {
    // WebKit RealtimeAnalyser.cpp:175-230: N(1, 0.25) noise on the smoothed LINEAR FFT magnitudes, then the dB (float) or
    // byte conversion. Here: read the native dB values once, go back to linear, noise with one table keyed by the
    // magnitude itself, convert again: byte = clamp(255 * (dB - minDecibels) / (maxDecibels - minDecibels)).
    const AP = AnalyserNode.prototype, gf = AP.getFloatFrequencyData;
    const noisedDb = node => {
      const f = new Float32Array(node.frequencyBinCount); gf.call(node, f); const m = makeTable(0.25);
      for (let i = 0; i < f.length; i++) { const mag = Math.pow(10, f[i] / 20); f[i] = 20 * Math.log10(mag * m(mag)); }
      return f;
    };
    exportFunction(function (arr) {
      const f = noisedDb(this), n = Math.min(arr.length, f.length);
      for (let i = 0; i < n; i++) arr[i] = f[i];
    }, W.AnalyserNode.prototype, { defineAs: "getFloatFrequencyData" });
    exportFunction(function (arr) {
      const f = noisedDb(this), n = Math.min(arr.length, f.length), lo = this.minDecibels, range = this.maxDecibels - lo;
      for (let i = 0; i < n; i++) { let v = 255 * (f[i] - lo) / range; if (!(v > 0)) v = 0; if (v > 255) v = 255; arr[i] = v | 0; }
    }, W.AnalyserNode.prototype, { defineAs: "getByteFrequencyData" });
  }
})();
