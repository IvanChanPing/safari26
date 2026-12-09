/* canvasnoise.js — exact port of WebKit's canvas fingerprinting noise (Source/WebCore/html/CanvasNoiseInjection.cpp,
 * source rev cacd76e6; shipped iOS 27.2.1 WebCore postPixel matches the hash + integer scaling) plus WTF::computeHash
 * (Hasher.h -> SuperFastHash.h -> StringHasher::finalize). Pure functions only, so it can be tested outside the browser.
 *  s26CanvasNoise(bytes, width, height, saltLo, saltHi): bytes = unpremultiplied RGBA8 (Uint8Array), changed in place
 *  in scan order, exactly like postProcessPixelBufferResults (later pixels see earlier pixels' new values). */
var S26CN = (function () {
  "use strict";
  // SuperFastHash::calculateWithTwoCharacters, uint32 arithmetic
  function two(h, a, b) {
    h = (h + a) >>> 0;
    h = ((h << 16) ^ ((b << 11) ^ h)) >>> 0;
    h = (h + (h >>> 11)) >>> 0;
    return h;
  }
  // add(Hasher&, uint32): addCharactersAssumingAligned(char16_t(x), char16_t(x >> 16))
  function add32(h, x) { x >>>= 0; return two(h, x & 0xffff, (x >>> 16) & 0xffff); }
  // StringHasher::finalize = avoidZero(avalancheBits(h))
  function finalize(h) {
    h = (h ^ (h << 3)) >>> 0; h = (h + (h >>> 5)) >>> 0; h = (h ^ (h << 2)) >>> 0;
    h = (h + (h >>> 15)) >>> 0; h = (h ^ (h << 10)) >>> 0;
    return h || (0x80000000 >>> 8);
  }
  // computeHash(uint64 salt, uint8 r, g, b, a): uint64 = add(low 32) then add(high 32)
  function pixelHash(saltLo, saltHi, r, g, b, a) {
    let h = 0x9E3779B9;
    h = add32(h, saltLo); h = add32(h, saltHi);
    h = add32(h, r); h = add32(h, g); h = add32(h, b); h = add32(h, a);
    return finalize(h);
  }
  function inB(size, i) { return i >= 0 && i < size; }   // isIndexInBounds (+ negative indexes are out of the span)
  function setTightnessBounds(by, diff, i1, i2, i3) {
    const d = k => Math.abs(by[i1 + k] - by[i3 + k]), n1 = k => Math.abs(by[i1 + k] - by[i2 + k]), n2 = k => Math.abs(by[i2 + k] - by[i3 + k]);
    if (d(0) <= 1 && d(1) <= 1 && d(2) <= 1 && d(3) <= 1 && n1(0) <= 1 && n1(1) <= 1 && n1(2) <= 1 && n1(3) <= 1
        && n2(0) <= 1 && n2(1) <= 1 && n2(2) <= 1 && n2(3) <= 1) { diff[0] = diff[1] = diff[2] = diff[3] = 0; return true; }
    if (d(0) < diff[0] && d(1) < diff[1] && d(2) < diff[2] && d(3) < diff[3]) { diff[0] = d(0); diff[1] = d(1); diff[2] = d(2); diff[3] = d(3); return true; }
    return false;
  }
  function boundingNeighbors(index, by, w, h) {
    const size = by.length, p = index / 4 | 0;
    const top = p < w, bottom = p >= (h - 1) * w, left = !(p % w), right = (p % w) === w - 1;
    const L = index - 4, R = index + 4, A = index - w * 4, B = index + w * 4;
    const related = (i1, i2, i3) => {
      if (!inB(size, i1) || !inB(size, i1 + 3) || !inB(size, i2) || !inB(size, i2 + 3) || !inB(size, i3) || !inB(size, i3 + 3)) return false;
      const near = (x, y) => Math.abs(by[x] - by[y]) <= 8 && Math.abs(by[x + 1] - by[y + 1]) <= 8 && Math.abs(by[x + 2] - by[y + 2]) <= 8 && Math.abs(by[x + 3] - by[y + 3]) <= 8;
      return near(i1, i2) || near(i3, i2);
    };
    let colors = [[0, 0, 0, 0], [255, 255, 255, 255]];
    const diff = [255, 255, 255, 255];
    const cmp = (c, n1, n2) => {
      if (related(n1, c, n2) && setTightnessBounds(by, diff, n1, c, n2)) {
        if (diff.every(x => !x)) colors = [[by[c], by[c + 1], by[c + 2], by[c + 3]], [by[c], by[c + 1], by[c + 2], by[c + 3]]];
        else colors = [[by[n1], by[n1 + 1], by[n1 + 2], by[n1 + 3]], [by[n2], by[n2 + 1], by[n2 + 2], by[n2 + 3]]];
      }
      return colors;
    };
    if ((top && left) || (bottom && left) || (top && right) || (bottom && right)) return colors;
    if (top || bottom) return cmp(index, L, R);
    if (left || right) return cmp(index, A, B);
    cmp(index, L, R); cmp(index, A, B); cmp(index, A - 4, B + 4); cmp(index, A + 4, B - 4);
    return colors;
  }
  function lowerAndUpper(c1, c2, c3) {
    if (c1 <= c3) {
      if (c1 === c2 || c2 === c3) return [c2, c2];
      if (c1 <= c2 && c2 <= c3) return [c1, c3];
      if (c1 >= c2 && c2 <= c3) return [c2, c1];
      if (c1 <= c2 && c2 >= c3) return [c3, c2];
    } else {
      if (c1 >= c2 && c2 >= c3) return [c3, c1];
      if (c1 > c2 && c2 < c3) return [c2, c3];
      if (c1 < c2 && c2 > c3) return [c1, c2];
    }
    return [c2, c2];
  }
  const eq = (x, y) => x[0] === y[0] && x[1] === y[1] && x[2] === y[2] && x[3] === y[3];
  function clampOff(off, v, mn, mx) {
    if (v > mx) mx = 255; if (v < mn) mn = 0;
    if (off + v > mx) off = mx - v; else if (off + v < mn) off = mn - v;
    return off;
  }
  function noise(by, w, h, saltLo, saltHi) {
    if (!saltLo && !saltHi) return true;            // "Salt value 0 is used for testing."
    let modified = false;
    for (let i = 0; i < by.length; i += 4) {
      const isBlack = !by[i] && !by[i + 1] && !by[i + 2];
      if (!by[i + 3]) continue;
      let [n1, n2] = boundingNeighbors(i, by, w, h);
      n1 = n1.slice(); n2 = n2.slice();
      let M = 3;
      if (!eq(n1, n2) && !eq(n1, [0, 0, 0, 0]) && !eq(n2, [255, 255, 255, 255])) {
        M = 1;
        for (let k = 0; k < 4; k++) { const [lo, hi] = lowerAndUpper(n1[k], by[i + k], n2[k]); n1[k] = lo; n2[k] = hi; }
      }
      const ph = pixelHash(saltLo, saltHi, by[i], by[i + 1], by[i + 2], by[i + 3]);
      const nv = ((Math.floor((ph * 2 * M) / 4294967295) - M) << 24) >> 24;   // static_cast<int8_t>
      if (isBlack) by[i + 3] += clampOff(nv, by[i + 3], n1[3], n2[3]);
      else for (let k = 0; k < 4; k++) by[i + k] += clampOff(nv, by[i + k], n1[k], n2[k]);
      modified = true;
    }
    return modified;
  }
  return { noise, pixelHash };
})();
if (typeof module !== "undefined") module.exports = S26CN;
