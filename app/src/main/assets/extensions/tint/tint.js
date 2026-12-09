// Safari26 website tinting (Settings > Tabs > Allow Website Tinting). Safari 26 tints the area above the page with the
// colour of a fixed/sticky element touching the top edge (WebKit bug 301756), otherwise the page background.
// Reports that colour to the app on native port "safari26Tint" whenever it changes (load, scroll, resize).
(function () {
  function opaque(c) {
    var m = /rgba?\(([^)]+)\)/.exec(c || "");
    if (!m) return false;
    var p = m[1].split(",").map(parseFloat);
    return p.length < 4 || p[3] >= 0.99;
  }
  function pick() {
    var w = window.innerWidth;
    var xs = [w * 0.25, w * 0.5, w * 0.75];
    for (var i = 0; i < xs.length; i++) {
      var el = document.elementFromPoint(xs[i], 1);
      while (el && el !== document.documentElement && el !== document.body) {
        var cs = getComputedStyle(el);
        if ((cs.position === "fixed" || cs.position === "sticky") && el.getBoundingClientRect().top <= 1 && opaque(cs.backgroundColor)) {
          return cs.backgroundColor;
        }
        el = el.parentElement;
      }
    }
    var roots = [document.body, document.documentElement];
    for (var j = 0; j < roots.length; j++) {
      if (roots[j] && opaque(getComputedStyle(roots[j]).backgroundColor)) return getComputedStyle(roots[j]).backgroundColor;
    }
    return "rgb(255, 255, 255)";
  }
  var port = browser.runtime.connectNative("safari26Tint");
  var last = null, timer = null;
  function report() {
    timer = null;
    var c = pick();
    if (c !== last) { last = c; port.postMessage({ color: c }); }
  }
  function later() { if (!timer) timer = setTimeout(report, 250); }
  report();
  window.addEventListener("scroll", later, { passive: true });
  window.addEventListener("resize", later);
  window.addEventListener("load", later);
})();
