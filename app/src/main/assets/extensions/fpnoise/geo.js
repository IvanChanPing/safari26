/* geo.js — DBG/geo (item 65, ChatGPT layout): reports the page's own geometry so the app log shows what the page sees.
 * Top frame only; sent on load, after 3 s and on resize (max once per second) to background.js -> app Diag. Remove when item 65 is fixed. */
(() => {
  if (window !== window.top) return;
  let last = 0;
  const rect = s => { const e = document.querySelector(s); if (!e) return null; const r = e.getBoundingClientRect(); return [r.x, r.y, r.width, r.height].map(Math.round); };
  function report(why) {
    const now = Date.now(); if (why === "resize" && now - last < 1000) return; last = now;
    const v = window.visualViewport, m = document.querySelector("meta[name=viewport]");
    browser.runtime.sendMessage({ type: "geo", why, host: location.host,
      inner: [innerWidth, innerHeight], outer: [outerWidth, outerHeight], dpr: devicePixelRatio,
      screen: [screen.width, screen.height, screen.availWidth, screen.availHeight],
      vv: v ? [v.width, v.height, v.scale, v.offsetTop, v.pageTop].map(x => Math.round(x * 100) / 100) : null,
      doc: [document.documentElement.clientWidth, document.documentElement.clientHeight, document.documentElement.scrollWidth],
      meta: m ? m.content : null, composer: rect("#prompt-textarea") || rect("textarea"), form: rect("form"),
      mq: ["(max-width: 500px)", "(min-width: 768px)", "(orientation: portrait)"].map(q => matchMedia(q).matches) }).catch(() => {});
  }
  if (document.readyState === "complete") report("load"); else addEventListener("load", () => report("load"));
  setTimeout(() => report("3s"), 3000);
  addEventListener("resize", () => report("resize"));
})();
