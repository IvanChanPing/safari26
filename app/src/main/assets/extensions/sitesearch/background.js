/* background.js — Quick Website Search: fetch a reported OpenSearch description (through Gecko's network, so Tor / proxy
 * settings apply), take its text/html <Url template>, and send {host, template} to the app (port "safari26Sites",
 * SiteSearchExt.kt). Each description is fetched at most once per session; errors are reported, not swallowed. */
const seen = new Set();
let port = null;
function connect() {
  port = browser.runtime.connectNative("safari26Sites");
  port.onDisconnect.addListener(() => { port = null; setTimeout(connect, 2000); });
}
connect();
function send(m) { try { if (port) port.postMessage(m); } catch (e) { console.error("sitesearch send", e); } }
browser.runtime.onMessage.addListener(async m => {
  if (!m || m.type !== "osd" || typeof m.href !== "string" || seen.has(m.href)) return;
  seen.add(m.href);
  try {
    const r = await fetch(m.href, { credentials: "omit" });
    if (!r.ok) { send({ type: "error", host: m.host, href: m.href, code: "HTTP_" + r.status }); return; }
    const doc = new DOMParser().parseFromString(await r.text(), "application/xml");
    const url = Array.from(doc.getElementsByTagNameNS("*", "Url"))
      .find(u => (u.getAttribute("type") || "") === "text/html" && (u.getAttribute("method") || "get").toLowerCase() === "get");
    const t = url && url.getAttribute("template");
    if (!t || t.indexOf("{searchTerms}") < 0) { send({ type: "error", host: m.host, href: m.href, code: "NO_HTML_TEMPLATE" }); return; }
    const name = (doc.getElementsByTagNameNS("*", "ShortName")[0] || {}).textContent || "";
    send({ type: "osd", host: m.host, template: t, name: name.trim() });
  } catch (e) { send({ type: "error", host: m.host, href: m.href, code: "FETCH_FAILED", detail: String(e) }); }
});
