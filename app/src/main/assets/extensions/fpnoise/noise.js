/* noise.js — Safari's Web Audio fingerprinting noise, ported from WebKit (audit tmp/safari-fp-re/codex/answer.md,
 * source rev cacd76e6 + iOS 27.2.1 WebCore disassembly):
 *  - AudioUtilities::applyNoise: every sample x != 0 is multiplied by m = table[hash(x) % size], each table cell one
 *    normal draw N(1, sd) made lazily; size = 2048 - (random & 0x3ff) = 1025..2048; a fresh table per call.
 *  - OfflineAudioContext: rendered buffer noised once, sd = 0.001 base + 0.01 per oscillator / dynamics compressor /
 *    biquad ("AudioBasicProcessorNode") made on that context (WebKit sums the nodes in the rendered graph).
 *  - AnalyserNode getFloat/ByteFrequencyData: sd 0.25 on the linear FFT magnitude (= +20*log10(m) dB here).
 * Runs in the page's world through exportFunction (Firefox content-script Xrays), so page code sees normal functions.
 * Gecko itself has no audio noise target (box test 2026-12-09), hence this script. Status: phone UNVERIFIED. */
(function () {
  "use strict";
  const all = typeof S26_FP_ALL !== "undefined" && S26_FP_ALL;
  if (!all && !browser.extension.inIncognitoContext) return;
  const W = window.wrappedJSObject;
  if (!W || !W.BaseAudioContext) return;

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
    arr.set(a);
  }

  const nodes = new WeakMap();      // context -> count of oscillator / compressor / biquad nodes
  const done = new WeakSet();       // buffers already noised (WebKit clears the pending multiplier after one pass)
  const BAC = W.BaseAudioContext.prototype;
  for (const name of ["createOscillator", "createDynamicsCompressor", "createBiquadFilter"]) {
    const orig = BAC[name];
    if (typeof orig !== "function") continue;
    exportFunction(function () { nodes.set(this, (nodes.get(this) || 0) + 1); return orig.apply(this, arguments); },
      BAC, { defineAs: name });
  }
  function noiseBuffer(ctx, buf) {
    if (!buf || done.has(buf)) return; done.add(buf);
    const sd = 0.001 + 0.01 * (nodes.get(ctx) || 0);
    for (let c = 0; c < buf.numberOfChannels; c++) noiseSamples(buf.getChannelData(c), sd);
  }
  if (W.OfflineAudioContext) {
    const OP = W.OfflineAudioContext.prototype, start = OP.startRendering;
    exportFunction(function () {
      const ctx = this;
      // capture listener: runs before the page's own oncomplete on the same target
      ctx.addEventListener("complete", exportFunction(e => noiseBuffer(ctx, e.renderedBuffer), window), { capture: true });
      return start.apply(ctx, arguments).then(exportFunction(buf => { noiseBuffer(ctx, buf); return buf; }, window));
    }, OP, { defineAs: "startRendering" });
  }
  if (W.AnalyserNode) {
    const AP = W.AnalyserNode.prototype, gf = AP.getFloatFrequencyData, gb = AP.getByteFrequencyData;
    exportFunction(function (arr) {
      gf.call(this, arr); const a = Float32Array.from(arr), m = makeTable(0.25);
      for (let i = 0; i < a.length; i++) if (isFinite(a[i])) { const k = Math.max(m(a[i]), 0.01); a[i] += 20 * Math.log10(k); }
      arr.set(a);
    }, AP, { defineAs: "getFloatFrequencyData" });
    exportFunction(function (arr) {
      gb.call(this, arr); const range = (this.maxDecibels - this.minDecibels) || 70, a = Uint8Array.from(arr), m = makeTable(0.25);
      for (let i = 0; i < a.length; i++) if (a[i] > 0) { const k = Math.max(m(a[i] + i * 1e-3), 0.01);
        a[i] = Math.max(0, Math.min(255, Math.round(a[i] + 255 * 20 * Math.log10(k) / range))); }
      arr.set(a);
    }, AP, { defineAs: "getByteFrequencyData" });
  }
})();
