/* osd.js — Quick Website Search (Settings > Search, iOS sim 1395): report the page's OpenSearch description link
 * (<link rel="search" type="application/opensearchdescription+xml">) to background.js. Top frame only. This extension is
 * NOT allowed in Private Browsing, so private pages are never reported. */
(() => {
  if (window !== window.top) return;
  const l = document.querySelector('link[rel~="search"][type="application/opensearchdescription+xml"][href]');
  if (!l) return;
  browser.runtime.sendMessage({ type: "osd", host: location.hostname, href: new URL(l.getAttribute("href"), location.href).href }).catch(() => {});
})();
