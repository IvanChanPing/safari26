/* Purpose: select upstream FAKE=1, PER_DOMAIN=2 and silent operation without modifying the LGPL userscript.
 * Invocation: local prelude in userscripts/background.js, before FingerprintingBlocker initializes storage.
 * Contract: settings are upstream JSON strings in GM storage; bootstrap creates the initial random keys.
 * Writes also stay in this document's memory so denied page storage cannot restore upstream ALLOW/notify defaults.
 * No storage permission is requested or bypassed; without storage the keys last only for this document.
 * Keep its 24-hour rotation and existing salts, but enforce faking/no notifications for this built-in engine.
 * Verification: upstream storage/GlobalSettingsStorage.ts, FakingModesEnum.ts and notifier/BlockEvent.ts. */
const storedGetValue = GM_getValue;
const storedSetValue = GM_setValue;
const volatileValues = new Map();
GM_setValue = function (key, value) {
  volatileValues.set(key, value);
  storedSetValue(key, value);
};
GM_getValue = function (key, fallback) {
  const value = volatileValues.has(key) ? volatileValues.get(key) : storedGetValue(key);
  if (typeof value === "undefined") return fallback;
  if (typeof value !== "string") return value;
  const settings = JSON.parse(value);
  if (key === "settings") {
    settings.defaultAction = 1;
    settings.defaultNotify = false;
    settings.defaultWhitelisted = false;
    settings.defaultFakingMode = 2;
    settings.defaultUpdateInterval = 86400000;
  } else if (key.indexOf("stats#") !== 0) {
    settings.action = 1;
    settings.notify = false;
    settings.whitelisted = false;
    settings.fakingMode = 2;
  }
  return JSON.stringify(settings);
};
if (typeof storedGetValue("settings") === "undefined") {
  const randomKey = () => btoa(String.fromCharCode.apply(null, crypto.getRandomValues(new Uint8Array(16))));
  GM_setValue("settings", JSON.stringify({ defaultAction: 1, defaultNotify: false, defaultWhitelisted: false,
    defaultFakingMode: 2, defaultUpdateInterval: 86400000, defaultSalt: randomKey(),
    lastUpdated: Date.now(), iframeKey: randomKey() }));
}
